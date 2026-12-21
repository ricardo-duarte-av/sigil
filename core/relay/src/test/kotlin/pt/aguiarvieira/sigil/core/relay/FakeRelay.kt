package pt.aguiarvieira.sigil.core.relay

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A minimal NIP-01 relay on MockWebServer: answers `REQ` with the stored events that match and
 * `EOSE`, stores published events and answers `OK`, and records every command it got.
 */
class FakeRelay(
    private val server: MockWebServer,
) {
    val stored = CopyOnWriteArrayList<Event>()
    val commands = CopyOnWriteArrayList<Command>()

    /** Extra raw frames sent right after the stored events (before EOSE), e.g. a forged event. */
    val extraFrames = CopyOnWriteArrayList<String>()

    @Volatile var acceptPublishes = true

    /** NIP-42: send a challenge on connect and refuse REQ and EVENT until a valid AUTH. */
    @Volatile var requireAuth = false

    /** The AUTH events received, in order. */
    val authEvents = CopyOnWriteArrayList<Event>()

    @Volatile private var authed = false

    val url: RelayUrl get() = RelayUrl.of("ws://${server.hostName}:${server.port}")

    /** Queues one connection's worth of relay behaviour; call once per expected (re)connection. */
    fun enqueueConnection() {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(Listener()).build())
    }

    private inner class Listener : WebSocketListener() {
        /** Answer the client's close frame, so the connection finishes and the server can shut down. */
        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            webSocket.close(code, null)
        }

        override fun onMessage(
            webSocket: WebSocket,
            text: String,
        ) {
            if (text.startsWith(AUTH_PREFIX)) {
                onAuth(webSocket, Event.fromJson(text.removePrefix(AUTH_PREFIX).removeSuffix("]")))
                return
            }
            val command = Command.fromJson(text)
            commands += command
            if (requireAuth && !authed && refuse(webSocket, command)) return
            when (command) {
                is ReqCmd -> {
                    stored.filter { ev -> command.filters.any { it.match(ev) } }.forEach {
                        webSocket.send(EventMessage(command.subId, it).toJson())
                    }
                    extraFrames.forEach { webSocket.send(it.replace("SUB", command.subId)) }
                    webSocket.send(EoseMessage(command.subId).toJson())
                }

                is EventCmd -> {
                    if (acceptPublishes) stored += command.event
                    webSocket.send(
                        OkMessage(command.event.id, acceptPublishes, if (acceptPublishes) "" else "blocked: test").toJson(),
                    )
                }

                is CloseCmd -> {}

                else -> {}
            }
        }

        override fun onOpen(
            webSocket: WebSocket,
            response: Response,
        ) {
            authed = false
            if (requireAuth) webSocket.send("""["AUTH","$CHALLENGE"]""")
        }

        private fun onAuth(
            webSocket: WebSocket,
            event: Event,
        ) {
            authEvents += event
            authed = event.kind == AUTH_KIND && event.tags.any { it.toList() == listOf("challenge", CHALLENGE) }
            webSocket.send(OkMessage(event.id, authed, if (authed) "" else "invalid: bad auth").toJson())
        }

        private fun refuse(
            webSocket: WebSocket,
            command: Command,
        ): Boolean {
            when (command) {
                is ReqCmd -> webSocket.send("""["CLOSED","${command.subId}","auth-required: test"]""")
                is EventCmd -> webSocket.send(OkMessage(command.event.id, false, "auth-required: test").toJson())
                else -> return false
            }
            return true
        }
    }

    companion object {
        const val CHALLENGE = "challenge-1"
        private const val AUTH_KIND = 22242
        private const val AUTH_PREFIX = "[\"AUTH\","
    }
}
