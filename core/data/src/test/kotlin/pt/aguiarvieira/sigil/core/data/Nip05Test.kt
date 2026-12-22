package pt.aguiarvieira.sigil.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.aguiarvieira.sigil.core.data.identity.Nip05

class Nip05Test {
    @Test
    fun `splits addresses, bare domains are the underscore name`() {
        assertEquals("daedric" to "aguiarvieira.pt", Nip05.split(" Daedric@AguiarVieira.pt "))
        assertEquals("_" to "aguiarvieira.pt", Nip05.split("aguiarvieira.pt"))
        assertEquals("_" to "sub.example.com", Nip05.split("_@sub.example.com"))
    }

    @Test
    fun `rejects what isn't an address`() {
        assertNull(Nip05.split("not an address"))
        assertNull(Nip05.split("a@b"))
        assertNull(Nip05.split("a@b@c.com"))
        assertNull(Nip05.split("https://example.com"))
    }

    @Test
    fun `search treats only name-at-domain as an address`() {
        assertTrue(Nip05.isAddress("daedric@aguiarvieira.pt"))
        assertFalse(Nip05.isAddress("aguiarvieira.pt"))
    }

    @Test
    fun `display drops the underscore name`() {
        assertEquals("aguiarvieira.pt", Nip05.display("_@aguiarvieira.pt"))
        assertEquals("daedric@aguiarvieira.pt", Nip05.display("daedric@aguiarvieira.pt"))
    }
}
