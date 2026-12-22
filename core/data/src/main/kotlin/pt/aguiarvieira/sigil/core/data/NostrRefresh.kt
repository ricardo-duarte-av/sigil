package pt.aguiarvieira.sigil.core.data

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.dm.Nip17
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_FOLLOWS
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_GENERIC_REPOST
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_METADATA
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_MUTE_LIST
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_NOTE
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_REACTION
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_RELAY_LIST
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_REPOST
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fills the cache from relays for what screens show. Each `sync*` returns when the relays have
 * answered (or timed out), so a screen can show its refresh indicator for exactly that long.
 */
@Singleton
class NostrRefresh
    @Inject
    constructor(
        private val dao: NostrDao,
        private val sync: NostrSync,
        private val router: OutboxRouter,
    ) {
        /** An account's profile, follow list and relay list, from the indexers. */
        suspend fun syncAccount(account: PublicKey) =
            coroutineScope {
                launch {
                    sync.fetch(
                        DefaultRelays.indexers,
                        listOf(Filter(authors = listOf(account.hex), kinds = ACCOUNT_KINDS)),
                    )
                }
                // What this account reacted to and reposted, so those buttons show as done.
                launch {
                    sync.fetch(
                        router.route(listOf(account.hex)).keys,
                        listOf(
                            Filter(authors = listOf(account.hex), kinds = OWN_ACTION_KINDS, limit = OWN_ACTIONS_LIMIT)
                        ),
                    )
                }
            }

        /** The newest notes of everyone [account] follows, each read from their own write relays. */
        suspend fun syncHome(account: PublicKey) {
            val authors = followedAuthors(account)
            syncProfilesAndRelayLists(authors)
            val routes = router.route(authors)
            sync.fetchRouted(
                routes.mapValues { (_, served) ->
                    served.chunked(AUTHORS_PER_FILTER).map { chunk ->
                        Filter(authors = chunk, kinds = FEED_KINDS, limit = HOME_LIMIT)
                    }
                },
            )
        }

        /** Keeps the home feed live: new notes from followed authors, while collected. */
        fun liveHome(
            account: PublicKey,
            sinceSeconds: Long,
        ): Flow<RelayMessage> =
            flow {
                val routes = router.route(followedAuthors(account))
                val relays = routes.keys
                if (relays.isEmpty()) return@flow
                // One subscription over every routed relay; each relay is asked only for the authors it serves.
                val filters =
                    routes.values.flatten().distinct().chunked(AUTHORS_PER_FILTER).map { chunk ->
                        Filter(authors = chunk, kinds = FEED_KINDS, since = sinceSeconds)
                    }
                sync.live(relays, filters).collect { emit(it) }
            }

        /** Recent notes from the starter relays, for Global. */
        suspend fun syncGlobal() {
            sync.fetch(DefaultRelays.starters, listOf(Filter(kinds = listOf(KIND_NOTE), limit = GLOBAL_LIMIT)))
            syncMissingProfiles()
        }

        /**
         * Fetches profiles for the authors of recent notes the cache has no profile for (Global and
         * threads bring in strangers). Asked of the indexers and the starter relays, where most
         * profiles are; someone who never published one stays a short npub.
         */
        suspend fun syncMissingProfiles() {
            val missing = dao.authorsWithoutProfile(MISSING_PROFILES)
            if (missing.isEmpty()) return
            sync.fetch(
                DefaultRelays.indexers + DefaultRelays.starters,
                missing.chunked(AUTHORS_PER_FILTER).map { chunk ->
                    Filter(authors = chunk, kinds = listOf(KIND_METADATA, KIND_RELAY_LIST))
                },
            )
        }

        /** A profile, its lists, and its recent notes from the author's own write relays. */
        suspend fun syncProfile(key: PublicKey) {
            syncAccount(key)
            val routes = router.route(listOf(key.hex))
            sync.fetch(
                routes.keys,
                listOf(Filter(authors = listOf(key.hex), kinds = FEED_KINDS, limit = PROFILE_LIMIT)),
            )
        }

        /** A note, its thread root, and every reply to the root. */
        suspend fun syncThread(
            noteId: String,
            author: PublicKey?,
        ) {
            val relays =
                buildSet {
                    addAll(DefaultRelays.starters)
                    if (author != null) addAll(router.route(listOf(author.hex)).keys)
                }
            sync.fetch(relays, listOf(Filter(ids = listOf(noteId))))
            val root = dao.rootOf(noteId) ?: noteId
            sync.fetch(
                relays,
                listOf(
                    Filter(ids = listOf(root)),
                    Filter(kinds = listOf(KIND_NOTE), tags = mapOf("e" to listOf(root)), limit = THREAD_LIMIT),
                ),
            )
            syncMissingProfiles()
        }

        /** Profiles (and relay lists, for routing) of whichever [pubkeys] the cache doesn't know yet. */
        suspend fun syncMissingProfiles(pubkeys: Collection<String>) {
            val wanted = pubkeys.distinct()
            if (wanted.isEmpty()) return
            val known = wanted.chunked(QUERY_CHUNK).flatMap { dao.knownProfiles(it) }.toSet()
            syncProfilesAndRelayLists(wanted.filterNot { it in known })
        }

        private suspend fun syncProfilesAndRelayLists(pubkeys: List<String>) {
            if (pubkeys.isEmpty()) return
            sync.fetch(
                DefaultRelays.indexers,
                pubkeys.chunked(AUTHORS_PER_FILTER).map { chunk ->
                    Filter(authors = chunk, kinds = listOf(KIND_METADATA, KIND_RELAY_LIST, Nip17.KIND_DM_RELAYS))
                },
            )
        }

        private suspend fun followedAuthors(account: PublicKey): List<String> =
            dao
                .followListNow(account.hex)
                ?.follows
                ?.lines()
                ?.filter(String::isNotEmpty)
                .orEmpty() + account.hex

        private companion object {
            const val AUTHORS_PER_FILTER = 250
            const val QUERY_CHUNK = 500
            const val HOME_LIMIT = 200

            // Public relays' kind-1 stream is about half machine traffic (dropped at ingest).
            const val GLOBAL_LIMIT = 300
            const val MISSING_PROFILES = 400
            const val PROFILE_LIMIT = 100
            const val THREAD_LIMIT = 500
            val FEED_KINDS = listOf(KIND_NOTE, KIND_REPOST, KIND_GENERIC_REPOST)
            val ACCOUNT_KINDS =
                listOf(KIND_METADATA, KIND_FOLLOWS, KIND_RELAY_LIST, Nip17.KIND_DM_RELAYS, KIND_MUTE_LIST)
            val OWN_ACTION_KINDS = listOf(KIND_REACTION, KIND_REPOST)
            const val OWN_ACTIONS_LIMIT = 500
        }
    }
