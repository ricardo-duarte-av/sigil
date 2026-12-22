package pt.aguiarvieira.sigil.core.data.search

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import pt.aguiarvieira.sigil.core.data.identity.Nip05
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/** What a query found: people's keys and note ids (both hex), most relevant first. */
data class SearchResults(
    val people: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    /** Who wrote [notes], for fetching profiles the cache lacks. */
    val authors: Set<String> = emptySet(),
)

/** A query that names one thing: a profile or a note to open directly. */
sealed interface SearchTarget {
    data class Profile(
        val key: PublicKey,
    ) : SearchTarget

    data class Note(
        val id: String,
        val author: PublicKey?,
    ) : SearchTarget

    /** A `#hashtag`, lowercased: its feed. */
    data class Hashtag(
        val tag: String,
    ) : SearchTarget
}

/**
 * Search: NIP-50 full text on the search relays, `#hashtag` through `t` tags on the starter
 * relays, and direct lookups for npub/nprofile/note/nevent links and NIP-05 addresses. What's
 * found lands in the cache like anything else fetched; screens read it from there.
 */
@Singleton
class Search
    @Inject
    constructor(
        private val sync: NostrSync,
        private val nip05: Nip05,
    ) {
        /** The profile, note or hashtag [query] names outright, if it does. */
        suspend fun target(query: String): SearchTarget? {
            val text = query.trim()
            val bech32 = text.removePrefix("nostr:")
            val part = NostrContent.parse("nostr:$bech32").singleOrNull()
            val hashtag = NostrContent.parse(text).singleOrNull() as? ContentPart.Hashtag
            return when {
                hashtag != null -> SearchTarget.Hashtag(hashtag.tag)
                part is ContentPart.Mention -> SearchTarget.Profile(part.key)
                part is ContentPart.Quote -> SearchTarget.Note(part.noteId, part.author)
                Nip05.isAddress(text) -> nip05.lookup(text)?.let(SearchTarget::Profile)
                else -> PublicKey.parse(text)?.let(SearchTarget::Profile)
            }
        }

        suspend fun run(query: String): SearchResults {
            val text = query.trim()
            if (text.length < MIN_QUERY) return SearchResults()
            if (text.startsWith("#") && text.length > 1) return hashtag(text.drop(1).lowercase())
            return coroutineScope {
                val people =
                    async {
                        collect(
                            Filter(kinds = listOf(EventIngestor.KIND_METADATA), search = text, limit = PEOPLE)
                        )
                    }
                val notes =
                    async { collect(Filter(kinds = listOf(EventIngestor.KIND_NOTE), search = text, limit = NOTES)) }
                val found = notes.await()
                SearchResults(
                    people.await().map { it.first }.distinct(),
                    found.map { it.second },
                    found.map { it.first }.toSet()
                )
            }
        }

        private suspend fun hashtag(tag: String): SearchResults {
            val found = mutableListOf<String>()
            sync.fetch(
                (DefaultRelays.starters + DefaultRelays.search).distinct(),
                listOf(
                    Filter(kinds = listOf(EventIngestor.KIND_NOTE), tags = mapOf("t" to listOf(tag)), limit = NOTES)
                ),
            ) { found += it.id }
            return SearchResults(notes = found.distinct())
        }

        /** (author, id) of what the search relays send, in the order they rank it. */
        private suspend fun collect(filter: Filter): List<Pair<String, String>> {
            val found = mutableListOf<Pair<String, String>>()
            sync.fetch(DefaultRelays.search, listOf(filter)) { found += it.pubKey to it.id }
            return found.distinctBy { it.second }
        }

        private companion object {
            const val MIN_QUERY = 2
            const val PEOPLE = 30
            const val NOTES = 60
        }
    }
