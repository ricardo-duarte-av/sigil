package pt.aguiarvieira.sigil.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PublicKeyTest {
    // The vector from NIP-19 itself.
    private val npub = "npub10elfcs4fr0l0r8af98jlmgdh9c8tcxjvz9qkw038js35mp4dma8qzvjptg"
    private val hex = "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"

    @Test
    fun `npub decodes to the NIP-19 hex`() {
        assertEquals(hex, PublicKey.parse(npub)?.hex)
    }

    @Test
    fun `hex encodes to the NIP-19 npub`() {
        assertEquals(npub, PublicKey.parse(hex)?.npub)
    }

    @Test
    fun `nostr uri and surrounding whitespace are accepted`() {
        assertEquals(hex, PublicKey.parse("  nostr:$npub\n")?.hex)
    }

    @Test
    fun `an nsec is refused`() {
        // The NIP-19 nsec vector.
        assertNull(PublicKey.parse("nsec1vl029mgpspedva04g90vltkh6fvh240zqtv9k0t9af8935ke9laqsnlfe5"))
    }

    @Test
    fun `garbage is refused`() {
        assertNull(PublicKey.parse("npub1nope"))
        assertNull(PublicKey.parse("abc"))
    }

    @Test
    fun `short npub keeps head and tail`() {
        assertEquals("npub10elf…jptg", PublicKey.parse(npub)?.shortNpub)
    }

    @Test
    fun `a new account key round-trips`() {
        var secret: ByteArray? = null
        val key = newAccountKey { secret = it }
        assertEquals(32, secret?.size)
        assertNotNull(PublicKey.parse(key.npub))
        assertEquals(key, PublicKey.parse(key.npub))
    }
}
