package pt.aguiarvieira.sigil.core.data.reaction

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.aguiarvieira.sigil.core.data.CustomEmoji
import pt.aguiarvieira.sigil.core.data.Reaction
import pt.aguiarvieira.sigil.core.data.ReactionTally
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Emoji reactions (NIP-25) beyond the like: what a note drew, and the account's own custom emoji
 * (NIP-30: its kind-10030 list and the kind-30030 sets it names), fetched once a session.
 */
@Singleton
class Reactions
    @Inject
    constructor(
        private val dao: NostrDao,
        private val sync: NostrSync,
        private val router: OutboxRouter,
    ) {
        private val loading = Mutex()
        private var cached: Pair<String, List<CustomEmoji>>? = null

        /** [noteId]'s reactions by emoji, most used first. */
        fun tallies(noteId: String): Flow<List<ReactionTally>> =
            dao.reactionCounts(noteId, TALLY_LIMIT).map { rows ->
                rows.map { ReactionTally(Reaction(it.content, it.emojiUrl), it.count) }
            }

        /** [account]'s custom emoji, in list order (empty when it has none). */
        suspend fun customEmoji(account: PublicKey): List<CustomEmoji> =
            loading.withLock {
                cached?.let { (key, emoji) -> if (key == account.hex) return@withLock emoji }
                val relays = (DefaultRelays.indexers + router.route(listOf(account.hex)).keys).distinct()
                var newest: Event? = null
                sync.fetch(
                    relays,
                    listOf(Filter(authors = listOf(account.hex), kinds = listOf(KIND_EMOJI_LIST))),
                    ingest = false,
                ) { event -> if (event.createdAt > (newest?.createdAt ?: -1)) newest = event }
                val tags = newest?.tags?.map { it.toList() }.orEmpty()
                val own = NostrEmoji.emoji(tags)
                val sets = NostrEmoji.setAddresses(tags).take(MAX_SETS)
                val fromSets = mutableListOf<CustomEmoji>()
                if (sets.isNotEmpty()) {
                    val filters =
                        sets.map { (author, d) ->
                            Filter(
                                authors = listOf(author),
                                kinds = listOf(KIND_EMOJI_SET),
                                tags =
                                    mapOf("d" to listOf(d))
                            )
                        }
                    sync.fetch(relays, filters, ingest = false) { set ->
                        fromSets += NostrEmoji.emoji(set.tags.map { it.toList() })
                    }
                }
                (own + fromSets).distinctBy { it.shortcode }.also { cached = account.hex to it }
            }

        private companion object {
            const val KIND_EMOJI_LIST = 10030
            const val KIND_EMOJI_SET = 30030
            const val TALLY_LIMIT = 12
            const val MAX_SETS = 20
        }
    }
