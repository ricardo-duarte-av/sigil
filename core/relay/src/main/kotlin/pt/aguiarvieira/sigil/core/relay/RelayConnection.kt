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
import kotlinx.coroutines.CancellationException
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
 *
 * NIP-42: the relay's challenge is kept, but answered only when the relay says a request needs it
 * (`auth-required:` on `CLOSED` or `OK`). Relays that don't ask never learn who is reading. After
 * a successful AUTH the refused subscription is sent again, and a refused publish is retried once.
 */
class RelayConnection(
    val url: RelayUrl,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val authenticator: () -> Authenticator? = { null },
) {
    private val _state = MutableStateFlow<RelayState>(RelayState.Idle)
    val state: StateFlow<RelayState> = _state.asStateFlow()

    /** The current connection's NIP-42 challenge. */
    @Volatile var authChallenge: String? = null
        private set

    /** This connection's AUTH attempt: true once the relay accepted it. Reset on reconnect. */
    @Volatile private var auth: CompletableDeferred<Boolean>? = null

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
            var result =
                withTimeoutOrNull(timeoutMillis) {
                    // Wait for a socket, then send; a reconnect in between re-sends nothing, so retry once.
                    sendWhenConnected(EventCmd(event))
                    answer.await()
                }
            if (result != null && result.needsAuth() && authenticate()) {
                val retry = CompletableDeferred<OkMessage>()
                pendingOks[event.id] = retry
                result =
                    withTimeoutOrNull(timeoutMillis) {
                        sendWhenConnected(EventCmd(event))
                        retry.await()
                    } ?: result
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

    private suspend fun sendWhenConnected(command: Command) = sendWhenConnected(command.toJson())

    private suspend fun sendWhenConnected(frame: String) {
        ensureConnecting()
        while (true) {
            val open = synchronized(lock) { socket.takeIf { _state.value == RelayState.Connected } }
            if (open != null && open.send(frame)) return
            delay(SEND_POLL_MS)
        }
    }

    /**
     * Authenticates this connection (once; later callers share the attempt). False when there is
     * no challenge, nobody to sign, or the relay refused.
     */
    private suspend fun authenticate(): Boolean {
        val attempt =
            synchronized(lock) {
                auth ?: CompletableDeferred<Boolean>().also {
                    auth = it
                    scope.launch { it.complete(runAuth()) }
                }
            }
        return withTimeoutOrNull(AUTH_TIMEOUT_MS) { attempt.await() } ?: false
    }

    @Suppress("TooGenericExceptionCaught") // A signer can fail in any way; all mean "not authenticated".
    private suspend fun runAuth(): Boolean {
        val challenge = authChallenge ?: return false
        val signer = authenticator() ?: return false
        val event =
            try {
                signer.authEvent(url, challenge)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return false
        val answer = CompletableDeferred<OkMessage>()
        pendingOks[event.id] = answer
        return try {
            withTimeoutOrNull(AUTH_TIMEOUT_MS) {
                sendWhenConnected("[\"AUTH\",${event.toJson()}]")
                answer.await().success
            } ?: false
        } finally {
            pendingOks.remove(event.id)
        }
    }

    /** A subscription the relay closed for want of AUTH: authenticate, then ask again. */
    private fun retryAfterAuth(
        subId: String,
        reason: String,
    ) {
        scope.launch {
            val sub = subs[subId] ?: return@launch
            if (authenticate()) {
                sendWhenConnected(ReqCmd(subId, sub.filters))
            } else {
                subs.remove(subId)?.sink?.trySend(Incoming.Closed(reason))
            }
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
                // Once an AUTH attempt has finished, a refusal is final: no retry loops.
                val authSettled = auth?.isCompleted == true
                if (message.message.startsWith(AUTH_REQUIRED) && !authSettled && authenticator() != null) {
                    retryAfterAuth(message.subId, message.message)
                } else {
                    subs.remove(message.subId)?.sink?.trySend(Incoming.Closed(message.message))
                }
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
                    // A new connection gets a new challenge and must authenticate again.
                    authChallenge = null
                    auth = null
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

        /** Long enough for the user to approve in a signer app. */
        private const val AUTH_TIMEOUT_MS = 60_000L
        private const val AUTH_REQUIRED = "auth-required:"

        private fun OkMessage.needsAuth() = !success && message.startsWith(AUTH_REQUIRED)
    }
}
