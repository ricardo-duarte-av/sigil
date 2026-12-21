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
            val command = Command.fromJson(text)
            commands += command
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
        ) = Unit
    }
}
