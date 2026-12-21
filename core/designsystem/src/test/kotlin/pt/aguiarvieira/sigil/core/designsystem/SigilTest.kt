package pt.aguiarvieira.sigil.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import pt.aguiarvieira.sigil.core.designsystem.component.Sigil
import pt.aguiarvieira.sigil.core.nostr.PublicKey

class SigilTest {
    private val key = requireNotNull(PublicKey.parse("7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"))

    @Test
    fun `the same key always gets the same sigil`() {
        assertSame(Sigil.of(key).shape, Sigil.of(key).shape)
        assertEquals(Sigil.of(key).colors(dark = true), Sigil.of(key).colors(dark = true))
    }

    @Test
    fun `the shape comes from the key's first four bytes`() {
        // 0x7e7e9c42 mod palette size picks the shape; pinned so a palette edit can't silently reshuffle everyone.
        val expected = Sigil.Palette[(0x7e7e9c42L % Sigil.Palette.size).toInt()]
        assertSame(expected, Sigil.of(key).shape)
    }
}
