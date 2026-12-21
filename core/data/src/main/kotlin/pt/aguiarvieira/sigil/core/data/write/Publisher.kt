package pt.aguiarvieira.sigil.core.data.write

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.flow.Flow
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.database.OutboxEntity
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.PublishResult
import pt.aguiarvieira.sigil.core.relay.RelayPool
import javax.inject.Inject
import javax.inject.Singleton

/** How a publish went: which relays took the event. */
data class PublishOutcome(
    val accepted: Int,
    val tried: Int,
    /** True when no relay took it: it stays queued and is retried later. */
    val queued: Boolean,
)

/**
 * Sends signed events out, NIP-65 style: to the author's own write relays (the outbox), plus the
 * read relays (inboxes) of everyone the event tags, so they see the reply or reaction.
 *
 * The event goes into the local cache first, so it shows at once, and into the outbox table, so
 * it survives the app dying before any relay answered. It leaves the outbox once a relay accepts it.
 */
@Singleton
class Publisher
    @Inject
    constructor(
        private val dao: NostrDao,
        private val pool: RelayPool,
        private val ingestor: EventIngestor,
    ) {
        val queued: Flow<Int> = dao.outboxSize()

        /** Sends [event] where it belongs (see the class doc), plus [extraRelays]. */
        suspend fun publish(
            event: Event,
            extraRelays: List<RelayUrl> = emptyList(),
        ): PublishOutcome {
            // Routes are computed before ingesting: a new relay list must not hide the old relays.
            val relays = (relaysFor(event) + extraRelays).distinct()
            ingestor.ingest(event)
            val relayLines = relays.joinToString("\n") { it.value }
            dao.enqueue(OutboxEntity(event.id, event.toJson(), relayLines, event.createdAt, attempts = 0))
            return send(event, relays)
        }

        /** Sends [event] to exactly [relays] (queued like any other), without caching it as ours. */
        suspend fun publishTo(
            event: Event,
            relays: List<RelayUrl>,
        ): PublishOutcome {
            val targets = relays.distinct()
            dao.enqueue(
                OutboxEntity(event.id, event.toJson(), targets.joinToString("\n") { it.value }, event.createdAt, 0)
            )
            return send(event, targets)
        }

        /** Tries every queued event again. */
        suspend fun retryQueued() {
            dao.outbox().forEach { queued ->
                val event = Event.fromJsonOrNull(queued.json)
                val relays =
                    queued.relays
                        .lineSequence()
                        .mapNotNull(RelayUrl::parse)
                        .toList()
                if (event == null || relays.isEmpty() || queued.attempts >= MAX_ATTEMPTS) {
                    dao.dequeue(queued.id)
                } else {
                    send(event, relays)
                }
            }
        }

        private suspend fun send(
            event: Event,
            relays: List<RelayUrl>,
        ): PublishOutcome {
            val results = pool.publish(relays, event)
            val accepted = results.count { it is PublishResult.Accepted }
            if (accepted > 0) dao.dequeue(event.id) else dao.countAttempt(event.id)
            return PublishOutcome(accepted = accepted, tried = relays.size, queued = accepted == 0)
        }

        private suspend fun relaysFor(event: Event): List<RelayUrl> {
            val author = event.pubKey
            val tagged =
                event.tags
                    .filter { it.size > 1 && it[0] == "p" && it[1] != author }
                    .map { it[1] }
                    .distinct()
                    .take(MAX_INBOXES)
            val lists = dao.relayLists(tagged + author).associateBy { it.pubkey }
            val outbox = lists[author]?.write.toRelays().ifEmpty { DefaultRelays.starters }
            val inboxes = tagged.flatMap { lists[it]?.read.toRelays().take(PER_INBOX) }
            // Replaceable account events also go to the indexers, where other clients look for them.
            val indexers = if (event.kind in INDEXED_KINDS) DefaultRelays.indexers else emptyList()
            return (outbox + inboxes + indexers).distinct().filterNot { it.isLocalOrOnion() }
        }

        private fun String?.toRelays(): List<RelayUrl> =
            this
                ?.lineSequence()
                ?.mapNotNull(RelayUrl::parse)
                ?.toList()
                .orEmpty()

        private fun RelayUrl.isLocalOrOnion(): Boolean {
            val host = value.substringAfter("://").substringBefore('/').substringBefore(':')
            return host.endsWith(".onion") || host == "localhost" || host.startsWith("127.")
        }

        companion object {
            private const val MAX_ATTEMPTS = 10
            private const val MAX_INBOXES = 20
            private const val PER_INBOX = 2
            private val INDEXED_KINDS = setOf(0, 3, 10002, 10050)
        }
    }

/** Thrown when an action needs a signature but the account is read-only. */
class ReadOnlyAccountException : IllegalStateException("This account can't sign: it was added with only a public key")
