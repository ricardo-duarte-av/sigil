package pt.aguiarvieira.sigil.core.relay

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NoticeMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * One relay's WebSocket. Opens lazily (the first subscription or publish), reconnects with
 * exponential backoff and jitter while anything still needs it, re-sends every open `REQ` after a
 * reconnect, and closes when the last subscription and publish are gone.
 *
 * Frames are decoded on OkHttp's reader thread with Quartz's NIP-01 decoder and routed by
 * subscription id (events, `EOSE`, `CLOSED`) or event id (`OK`). Signature checks happen later,
 * in [RelayPool], off this thread.
 */
class RelayConnection(
    val url: RelayUrl,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<RelayState>(RelayState.Idle)
    val state: StateFlow<RelayState> = _state.asStateFlow()

    /** The latest NIP-42 challenge; answered once signing exists (M2). */
    @Volatile var authChallenge: String? = null
        private set

    private class Sub(
        val filters: List<Filter>,
        val sink: SendChannel<Incoming>,
    )

    /** What the connection hands a subscription, before verification. */
    internal sealed interface Incoming {
        data class Ev(
            val event: Event,
        ) : Incoming

        data object Eose : Incoming

        data class Closed(
            val reason: String,
        ) : Incoming
    }

    private val subs = ConcurrentHashMap<String, Sub>()
    private val pendingOks = ConcurrentHashMap<String, CompletableDeferred<OkMessage>>()
    private val lock = Any()
    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var attempt = 0

    internal fun subscribe(
        subId: String,
        filters: List<Filter>,
        sink: SendChannel<Incoming>,
    ) {
        subs[subId] = Sub(filters, sink)
        val open = synchronized(lock) { socket.takeIf { _state.value == RelayState.Connected } }
        if (open != null) open.send(ReqCmd(subId, filters).toJson()) else ensureConnecting()
    }

    internal fun unsubscribe(subId: String) {
        if (subs.remove(subId) != null) {
            synchronized(lock) { socket.takeIf { _state.value == RelayState.Connected } }
                ?.send(CloseCmd(subId).toJson())
        }
        closeIfUnused()
    }

    /** Sends [event] and waits up to [timeoutMillis] for the relay's `OK`. */
    suspend fun publish(
        event: Event,
        timeoutMillis: Long = PUBLISH_TIMEOUT_MS,
    ): PublishResult {
        val answer = CompletableDeferred<OkMessage>()
        pendingOks[event.id] = answer
        try {
            val result =
                withTimeoutOrNull(timeoutMillis) {
                    // Wait for a socket, then send; a reconnect in between re-sends nothing, so retry once.
                    sendWhenConnected(EventCmd(event))
                    answer.await()
                }
            return when {
                result == null -> PublishResult.NoAnswer(url)
                result.success -> PublishResult.Accepted(url, result.message)
                else -> PublishResult.Rejected(url, result.message)
            }
        } finally {
            pendingOks.remove(event.id)
            closeIfUnused()
        }
    }

    private suspend fun sendWhenConnected(command: Command) {
        ensureConnecting()
        while (true) {
            val open = synchronized(lock) { socket.takeIf { _state.value == RelayState.Connected } }
            if (open != null && open.send(command.toJson())) return
            delay(SEND_POLL_MS)
        }
    }

    private fun ensureConnecting() {
        synchronized(lock) {
            if (socket != null || reconnectJob?.isActive == true) return
            open()
        }
    }

    /** Caller holds [lock]. */
    private fun open() {
        _state.value = RelayState.Connecting
        val request = Request.Builder().url(url.value).build()
        socket = client.newWebSocket(request, Listener())
    }

    private fun closeIfUnused() {
        synchronized(lock) {
            if (subs.isNotEmpty() || pendingOks.isNotEmpty()) return
            reconnectJob?.cancel()
            reconnectJob = null
            socket?.close(NORMAL_CLOSURE, null)
            socket = null
            attempt = 0
            _state.value = RelayState.Idle
        }
    }

    private fun onFailure(
        ws: WebSocket,
        reason: String,
    ) {
        synchronized(lock) {
            if (socket !== ws) return
            socket = null
            if (subs.isEmpty() && pendingOks.isEmpty()) {
                _state.value = RelayState.Idle
                return
            }
            attempt += 1
            val shift = (attempt - 1).coerceAtMost(MAX_BACKOFF_SHIFT)
            val backoff = (BASE_BACKOFF_MS shl shift).coerceAtMost(MAX_BACKOFF_MS)
            val wait = backoff / 2 + Random.nextLong(backoff / 2 + 1)
            _state.value = RelayState.Waiting(reason, clock() + wait, attempt)
            reconnectJob =
                scope.launch {
                    delay(wait)
                    synchronized(lock) {
                        reconnectJob = null
                        if (socket == null && (subs.isNotEmpty() || pendingOks.isNotEmpty())) open()
                    }
                }
        }
    }

    private fun route(message: Message) {
        when (message) {
            is EventMessage -> {
                subs[message.subId]?.sink?.trySend(Incoming.Ev(message.event))
            }

            is EoseMessage -> {
                subs[message.subId]?.sink?.trySend(Incoming.Eose)
            }

            is ClosedMessage -> {
                subs.remove(message.subId)?.sink?.trySend(Incoming.Closed(message.message))
            }

            is OkMessage -> {
                pendingOks[message.eventId]?.complete(message)
            }

            is AuthMessage -> {
                authChallenge = message.challenge
            }

            is NoticeMessage -> {}

            else -> {}
        }
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(
            webSocket: WebSocket,
            response: Response,
        ) {
            val resend =
                synchronized(lock) {
                    if (socket !== webSocket) return
                    attempt = 0
                    _state.value = RelayState.Connected
                    subs.entries.map { (id, sub) -> ReqCmd(id, sub.filters) }
                }
            resend.forEach { webSocket.send(it.toJson()) }
        }

        override fun onMessage(
            webSocket: WebSocket,
            text: String,
        ) {
            val message = runCatching { Message.fromJson(text) }.getOrNull() ?: return
            route(message)
        }

        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            webSocket.close(NORMAL_CLOSURE, null)
            onFailure(webSocket, "closed ($code${if (reason.isNotEmpty()) ": $reason" else ""})")
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?,
        ) {
            onFailure(webSocket, t.message ?: t::class.simpleName.orEmpty())
        }
    }

    companion object {
        private const val NORMAL_CLOSURE = 1000
        private const val BASE_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 60_000L
        private const val MAX_BACKOFF_SHIFT = 6
        private const val SEND_POLL_MS = 50L
        const val PUBLISH_TIMEOUT_MS = 10_000L
    }
}
