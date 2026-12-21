package pt.aguiarvieira.sigil.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.nostr.RelayUrl

class OutboxRouterTest {
    private fun r(host: String) = RelayUrl.of("wss://$host")

    private val fallback = listOf(r("fallback.one"), r("fallback.two"))

    @Test
    fun `picks the fewest relays that cover everyone twice`() {
        val lists =
            mapOf(
                "a" to listOf(r("big"), r("x")),
                "b" to listOf(r("big"), r("y")),
                "c" to listOf(r("big"), r("other"), r("z")),
            )
        val routes = OutboxRouter.route(listOf("a", "b", "c"), lists, fallback)

        assertEquals(setOf("a", "b", "c"), routes.getValue(r("big")).toSet())
        // Each author's second relay is added for redundancy; no fallback is needed.
        assertTrue(fallback.none { it in routes })
        assertEquals(4, routes.size)
    }

    @Test
    fun `authors without a relay list go to the fallback relays`() {
        val routes = OutboxRouter.route(listOf("known", "unknown"), mapOf("known" to listOf(r("k"))), fallback)

        assertEquals(listOf("known"), routes.getValue(r("k")))
        fallback.forEach { assertEquals(listOf("unknown"), routes.getValue(it)) }
    }

    @Test
    fun `never opens more than the cap`() {
        val authors = (1..100).map { "author$it" }
        val lists = authors.associateWith { listOf(r("$it.relay")) }
        val routes = OutboxRouter.route(authors, lists, fallback)

        assertEquals(OutboxRouter.MAX_RELAYS + fallback.size, routes.size)
        // Everyone not covered by the capped set is read from the fallback relays.
        assertEquals(100 - OutboxRouter.MAX_RELAYS, routes.getValue(fallback.first()).size)
    }
}
