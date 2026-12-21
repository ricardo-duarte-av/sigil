package pt.aguiarvieira.sigil.core.relay

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Every relay connection the app has, keyed by URL. Subscriptions fan out to the relays asked for
 * and come back as one stream, with each event's id and signature checked and duplicates (the same
 * event from several relays) dropped. Connections open on demand and close when nothing uses them.
 */
class RelayPool(
    private val client: OkHttpClient = defaultClient(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val verifyDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val connections = ConcurrentHashMap<RelayUrl, RelayConnection>()
    private val nextSubId = AtomicLong()

    /** Signs NIP-42 AUTH for relays that require it; set by the app for the signed-in account. */
    @Volatile var authenticator: Authenticator? = null

    fun connection(url: RelayUrl): RelayConnection =
        connections.getOrPut(url) { RelayConnection(url, client, scope, authenticator = { authenticator }) }

    fun state(url: RelayUrl): StateFlow<RelayState> = connection(url).state

    /**
     * Streams what [relays] have for [filters] until the collector stops. Each relay's
     * [RelayMessage.EndOfStored] arrives once; events keep coming live after it.
     */
    fun subscribe(
        relays: Collection<RelayUrl>,
        filters: List<Filter>,
    ): Flow<RelayMessage> =
        channelFlow {
            val subId = "s${nextSubId.incrementAndGet()}"
            val seen = ConcurrentHashMap.newKeySet<String>()
            val targets = relays.toSet().map(::connection)
            targets.forEach { relay ->
                val incoming = Channel<RelayConnection.Incoming>(Channel.UNLIMITED)
                relay.subscribe(subId, filters, incoming)
                launch {
                    try {
                        var open = true
                        while (open) {
                            when (val item = incoming.receive()) {
                                is RelayConnection.Incoming.Ev -> {
                                    val event = item.event
                                    // Matching the filter guards against relays that ignore part of it.
                                    val fresh = seen.add(event.id) && filters.any { it.match(event) }
                                    when {
                                        !fresh -> {}

                                        event.verify() -> {
                                            send(RelayMessage.Received(relay.url, event))
                                        }

                                        else -> {
                                            seen.remove(event.id)
                                        }
                                    }
                                }

                                RelayConnection.Incoming.Eose -> {
                                    send(RelayMessage.EndOfStored(relay.url))
                                }

                                is RelayConnection.Incoming.Closed -> {
                                    send(RelayMessage.Closed(relay.url, item.reason))
                                    open = false
                                }
                            }
                        }
                    } finally {
                        relay.unsubscribe(subId)
                    }
                }
            }
        }.flowOn(verifyDispatcher)

    /** Sends [event] to every one of [relays] at once and reports each relay's answer. */
    suspend fun publish(
        relays: Collection<RelayUrl>,
        event: Event,
    ): List<PublishResult> =
        coroutineScope {
            relays.toSet().map { url -> async { connection(url).publish(event) } }.awaitAll()
        }

    companion object {
        private const val PING_SECONDS = 30L

        fun defaultClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
                .build()
    }
}
