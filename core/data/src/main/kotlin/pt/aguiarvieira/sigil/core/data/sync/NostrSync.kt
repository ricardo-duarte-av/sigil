package pt.aguiarvieira.sigil.core.data.sync

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeoutOrNull
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import pt.aguiarvieira.sigil.core.relay.RelayPool
import javax.inject.Inject
import javax.inject.Singleton

/** Moves events from relays into the cache: one-off fetches that end at EOSE, and live tails. */
@Singleton
class NostrSync
    @Inject
    constructor(
        private val pool: RelayPool,
        private val ingestor: EventIngestor,
    ) {
        /**
         * Fetches what [relays] have stored for [filters] into the cache, returning once every relay
         * has sent EOSE (or refused), or after [timeoutMillis] — slow relays don't hold the UI hostage.
         * Returns the number of events received.
         */
        suspend fun fetch(
            relays: Collection<RelayUrl>,
            filters: List<Filter>,
            timeoutMillis: Long = FETCH_TIMEOUT_MS,
        ): Int {
            if (relays.isEmpty() || filters.isEmpty()) return 0
            var received = 0
            val pending = relays.toMutableSet()
            withTimeoutOrNull(timeoutMillis) {
                pool
                    .subscribe(relays, filters)
                    .takeWhile { message ->
                        when (message) {
                            is RelayMessage.Received -> {
                                ingestor.ingest(message.event)
                                received++
                            }

                            is RelayMessage.EndOfStored, is RelayMessage.Closed -> {
                                pending.remove(message.relay)
                            }
                        }
                        pending.isNotEmpty()
                    }.collect()
            }
            return received
        }

        /** Fetches per relay with that relay's own filters (from outbox routing), all at once. */
        suspend fun fetchRouted(
            routes: Map<RelayUrl, List<Filter>>,
            timeoutMillis: Long = FETCH_TIMEOUT_MS,
        ): Int =
            coroutineScope {
                routes
                    .map { (relay, filters) -> async { fetch(listOf(relay), filters, timeoutMillis) } }
                    .sumOf { it.await() }
            }

        /** Ingests everything [relays] send for [filters] until the collector stops. */
        fun live(
            relays: Collection<RelayUrl>,
            filters: List<Filter>,
        ): Flow<RelayMessage> =
            pool.subscribe(relays, filters).onEach { message ->
                if (message is RelayMessage.Received) ingestor.ingest(message.event)
            }

        companion object {
            const val FETCH_TIMEOUT_MS = 8_000L
        }
    }
