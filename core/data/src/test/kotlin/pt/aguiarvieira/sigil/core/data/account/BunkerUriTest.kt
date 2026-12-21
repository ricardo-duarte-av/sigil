package pt.aguiarvieira.sigil.core.data.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BunkerUriTest {
    private val hex = "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"

    @Test
    fun `parses remote key, relays and secret`() {
        val uri = BunkerUri.parse("bunker://$hex?relay=wss%3A%2F%2Frelay.example.com&relay=wss://nos.lol&secret=abc123")!!
        assertEquals(hex, uri.remote.hex)
        assertEquals(listOf("wss://relay.example.com", "wss://nos.lol"), uri.relays.map { it.value })
        assertEquals("abc123", uri.secret)
    }

    @Test
    fun `a bunker address needs a relay and a key`() {
        assertNull(BunkerUri.parse("bunker://$hex"))
        assertNull(BunkerUri.parse("bunker://notakey?relay=wss://nos.lol"))
        assertNull(BunkerUri.parse("nostrconnect://$hex?relay=wss://nos.lol"))
    }
}
