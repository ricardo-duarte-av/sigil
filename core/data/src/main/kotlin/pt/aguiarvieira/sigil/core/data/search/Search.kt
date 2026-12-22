package pt.aguiarvieira.sigil.core.data.search

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.nostr.ContentPart
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.util.concurrent.TimeUnit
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
    ) {
        private val http by lazy {
            OkHttpClient
                .Builder()
                .callTimeout(NIP05_TIMEOUT_S, TimeUnit.SECONDS)
                .followRedirects(false) // NIP-05: the answer must come from the domain itself.
                .build()
        }

        /** The profile or note [query] names outright, if it does. */
        suspend fun target(query: String): SearchTarget? {
            val text = query.trim()
            val bech32 = text.removePrefix("nostr:")
            val part = NostrContent.parse("nostr:$bech32").singleOrNull()
            return when {
                part is ContentPart.Mention -> SearchTarget.Profile(part.key)
                part is ContentPart.Quote -> SearchTarget.Note(part.noteId, part.author)
                NIP05.matches(text) -> nip05(text)?.let(SearchTarget::Profile)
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

        /** NIP-05: `name@domain` → the key the domain's `nostr.json` gives for that name. */
        private suspend fun nip05(address: String): PublicKey? =
            withContext(Dispatchers.IO) {
                val (name, domain) = address.lowercase().split("@", limit = 2)
                val url =
                    HttpUrl
                        .Builder()
                        .scheme("https")
                        .host(domain)
                        .addPathSegments(".well-known/nostr.json")
                        .addQueryParameter("name", name)
                        .build()
                runCatching {
                    http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                        if (!response.isSuccessful) return@use null
                        val names = Json.parseToJsonElement(response.body.string()).jsonObject["names"] as? JsonObject
                        (names?.get(name) as? JsonPrimitive)?.contentOrNull?.let(PublicKey::parse)
                    }
                }.getOrNull()
            }

        private companion object {
            const val MIN_QUERY = 2
            const val PEOPLE = 30
            const val NOTES = 60
            const val NIP05_TIMEOUT_S = 8L
            val NIP05 = Regex("""^[a-z0-9._-]+@[a-z0-9.-]+\.[a-z]{2,}$""", RegexOption.IGNORE_CASE)
        }
    }
