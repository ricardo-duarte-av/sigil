package pt.aguiarvieira.sigil.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelayUrlTest {
    @Test
    fun `normalises scheme host and trailing slash`() {
        assertEquals("wss://relay.example.com", RelayUrl.parse("WSS://Relay.Example.com/")?.value)
    }

    @Test
    fun `bare host gets wss`() {
        assertEquals("wss://nos.lol", RelayUrl.parse("nos.lol")?.value)
    }

    @Test
    fun `keeps port and path case`() {
        assertEquals("ws://10.0.0.2:7777/Inbox", RelayUrl.parse("ws://10.0.0.2:7777/Inbox")?.value)
    }

    @Test
    fun `refuses other schemes and empty hosts`() {
        assertNull(RelayUrl.parse("https://relay.example.com"))
        assertNull(RelayUrl.parse("wss://"))
        assertNull(RelayUrl.parse("wss://:443"))
        assertNull(RelayUrl.parse("relay example.com"))
        assertNull(RelayUrl.parse(""))
    }
}
