package pt.aguiarvieira.sigil.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.aguiarvieira.sigil.core.nostr.PublicKey

class MutesTest {
    private val alice = PublicKey.parse("a".repeat(64))!!
    private val bob = PublicKey.parse("b".repeat(64))!!

    private fun note(
        author: PublicKey = alice,
        content: String = "hello",
        rootId: String? = null,
        reposted: Note? = null,
    ) = Note("1".repeat(64), author, null, null, 0, content, rootId, null, reposted != null, reposted)

    private val mutes =
        Mutes.from(
            listOf(
                listOf("p", bob.hex),
                listOf("t", "Spam"),
                listOf("word", "Crypto"),
                listOf("e", "f".repeat(64)),
            ),
        )

    @Test
    fun `hides muted people, also when reposted`() {
        assertTrue(mutes.hides(note(author = bob)))
        assertTrue(mutes.hides(note(reposted = note(author = bob))))
        assertFalse(mutes.hides(note()))
    }

    @Test
    fun `hides muted words and hashtags, case aside`() {
        assertTrue(mutes.hides(note(content = "buy CRYPTO now")))
        assertTrue(mutes.hides(note(content = "lots of #SPAM here")))
        assertFalse(mutes.hides(note(content = "#spammer is a different tag")))
    }

    @Test
    fun `hides muted threads`() {
        assertTrue(mutes.hides(note(rootId = "f".repeat(64))))
    }

    @Test
    fun `private mutes count and are marked`() {
        val merged = Mutes.from(listOf(listOf("word", "spam")), hidden = listOf(listOf("word", "secret"), listOf("t", "Nsfw")))
        assertTrue(merged.hides(note(content = "a SECRET thing")))
        assertTrue(merged.hides(note(content = "look #nsfw")))
        assertEquals(setOf("word:secret", "t:nsfw"), merged.private)
        assertFalse("word:spam" in merged.private)
    }
}
