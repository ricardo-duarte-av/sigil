package pt.aguiarvieira.sigil.core.relay

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RelayPoolTest {
    private val serverA = MockWebServer()
    private val serverB = MockWebServer()
    private lateinit var relayA: FakeRelay
    private lateinit var relayB: FakeRelay
    private val client = RelayPool.defaultClient()
    private val pool = RelayPool(client)
    private val signer = NostrSignerInternal(KeyPair())

    @Before
    fun start() {
        serverA.start()
        serverB.start()
        relayA = FakeRelay(serverA)
        relayB = FakeRelay(serverB)
    }

    @After
    fun stop() {
        // Sockets a test left open would keep the servers from shutting down.
        client.dispatcher.cancelAll()
        serverA.close()
        serverB.close()
    }

    private fun note(
        text: String,
        createdAt: Long = 1_700_000_000,
    ): Event = runBlocking { signer.sign<Event>(createdAt, 1, emptyArray(), text) }

    private val notes = Filter(kinds = listOf(1))

    /** Collects until every relay in [relays] has sent EOSE (or CLOSED). */
    private fun storedFrom(vararg relays: FakeRelay): List<RelayMessage> =
        runBlocking {
            withTimeout(TIMEOUT) {
                val pending = relays.map { it.url }.toMutableSet()
                pool
                    .subscribe(pending.toSet(), listOf(notes))
                    .takeWhile { message ->
                        if (message !is RelayMessage.Received) pending.remove(message.relay)
                        pending.isNotEmpty()
                    }.toList()
            }
        }

    @Test
    fun `merges two relays and drops the duplicate`() {
        val shared = note("on both")
        relayA.stored += listOf(shared, note("only on A"))
        relayB.stored += listOf(shared, note("only on B"))
        relayA.enqueueConnection()
        relayB.enqueueConnection()

        val received = storedFrom(relayA, relayB).filterIsInstance<RelayMessage.Received>()

        assertEquals(setOf("on both", "only on A", "only on B"), received.map { it.event.content }.toSet())
        assertEquals(3, received.size)
    }

    @Test
    fun `drops events with a bad signature`() {
        val good = note("genuine")
        val forged = note("forged").toJson().replace("\"content\":\"forged\"", "\"content\":\"tampered\"")
        relayA.stored += good
        relayA.extraFrames += """["EVENT","SUB",$forged]"""
        relayA.enqueueConnection()

        val received = storedFrom(relayA).filterIsInstance<RelayMessage.Received>()

        assertEquals(listOf("genuine"), received.map { it.event.content })
    }

    @Test
    fun `drops events the filter did not ask for`() {
        relayA.stored += note("a note")
        relayA.extraFrames += """["EVENT","SUB",${runBlocking { signer.sign<Event>(1, 7, emptyArray(), "+") }.toJson()}]"""
        relayA.enqueueConnection()

        val received = storedFrom(relayA).filterIsInstance<RelayMessage.Received>()

        assertEquals(listOf(1), received.map { it.event.kind })
    }

    @Test
    fun `sends CLOSE when the collector stops`() {
        relayA.stored += note("x")
        relayA.enqueueConnection()

        runBlocking { withTimeout(TIMEOUT) { pool.subscribe(listOf(relayA.url), listOf(notes)).first() } }

        runBlocking {
            withTimeout(TIMEOUT) {
                while (relayA.commands.none { it is CloseCmd }) kotlinx.coroutines.delay(20)
            }
        }
        val req = relayA.commands.filterIsInstance<ReqCmd>().single()
        assertEquals(
            req.subId,
            relayA.commands
                .filterIsInstance<CloseCmd>()
                .single()
                .subId
        )
    }

    private val authenticator =
        Authenticator { relay, challenge ->
            signer.sign<Event>(
                1_700_000_000,
                22242,
                arrayOf(arrayOf("relay", relay.value), arrayOf("challenge", challenge)),
                "",
            )
        }

    @Test
    fun `authenticates when a relay requires it, then subscribes again`() {
        relayA.requireAuth = true
        relayA.stored += note("members only")
        relayA.enqueueConnection()
        pool.authenticator = authenticator

        val received = storedFrom(relayA).filterIsInstance<RelayMessage.Received>()

        assertEquals(listOf("members only"), received.map { it.event.content })
        assertEquals(1, relayA.authEvents.size)
    }

    @Test
    fun `without a signer an auth-required subscription is closed`() {
        relayA.requireAuth = true
        relayA.stored += note("members only")
        relayA.enqueueConnection()

        val first = runBlocking { withTimeout(TIMEOUT) { pool.subscribe(listOf(relayA.url), listOf(notes)).first() } }

        assertTrue(first is RelayMessage.Closed)
        assertTrue(relayA.authEvents.isEmpty())
    }

    @Test
    fun `a publish refused for auth is retried after authenticating`() {
        relayA.requireAuth = true
        relayA.enqueueConnection()
        pool.authenticator = authenticator
        val event = note("hello members")

        val results = runBlocking { withTimeout(TIMEOUT) { pool.publish(listOf(relayA.url), event) } }

        assertTrue(results.single() is PublishResult.Accepted)
        assertEquals(listOf(event.id), relayA.stored.map { it.id })
    }

    @Test
    fun `publish reports each relay's answer`() {
        relayA.enqueueConnection()
        relayB.enqueueConnection()
        relayB.acceptPublishes = false
        val event = note("hello relays")

        val results = runBlocking { withTimeout(TIMEOUT) { pool.publish(listOf(relayA.url, relayB.url), event) } }

        assertTrue(results.any { it is PublishResult.Accepted && it.relay == relayA.url })
        assertTrue(results.any { it is PublishResult.Rejected && it.relay == relayB.url && it.message.startsWith("blocked") })
        assertEquals(listOf(event.id), relayA.stored.map { it.id })
    }

    @Test
    fun `reconnects and re-sends the subscription after the relay drops`() {
        relayA.stored += note("before")
        // First connection fails outright; the second is a working relay.
        serverA.enqueue(
            mockwebserver3.MockResponse
                .Builder()
                .code(503)
                .build()
        )
        relayA.enqueueConnection()

        val received = storedFrom(relayA).filterIsInstance<RelayMessage.Received>()

        assertEquals(listOf("before"), received.map { it.event.content })
    }

    private companion object {
        const val TIMEOUT = 10_000L
    }
}
