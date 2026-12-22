package pt.aguiarvieira.sigil.core.data.reaction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.aguiarvieira.sigil.core.data.CustomEmoji
import pt.aguiarvieira.sigil.core.data.Reaction

class NostrEmojiTest {
    private val tags =
        listOf(
            listOf("emoji", "soapbox", "https://example.com/soapbox.png"),
            listOf("emoji", "bad code", "https://example.com/x.png"),
            listOf("emoji", "plain", "http://example.com/plain.png"),
            listOf("a", "30030:${"c".repeat(64)}:blobs"),
            listOf("a", "30023:${"c".repeat(64)}:article"),
        )

    @Test
    fun `keeps only valid shortcodes with https images`() {
        assertEquals(listOf(CustomEmoji("soapbox", "https://example.com/soapbox.png")), NostrEmoji.emoji(tags))
    }

    @Test
    fun `finds emoji set addresses only`() {
        assertEquals(listOf("c".repeat(64) to "blobs"), NostrEmoji.setAddresses(tags))
    }

    @Test
    fun `a shortcode reaction finds its image`() {
        assertEquals("https://example.com/soapbox.png", NostrEmoji.reactionImage(":soapbox:", tags))
        assertNull(NostrEmoji.reactionImage(":missing:", tags))
        assertNull(NostrEmoji.reactionImage("🔥", tags))
        assertNull(NostrEmoji.reactionImage("::", tags))
    }

    @Test
    fun `a custom reaction carries its shortcode`() {
        val reaction = Reaction.custom(CustomEmoji("soapbox", "https://example.com/soapbox.png"))
        assertEquals(":soapbox:", reaction.content)
        assertEquals("soapbox", reaction.shortcode)
        assertEquals(true, Reaction("+").isLike)
        assertEquals(false, reaction.isLike)
    }
}
