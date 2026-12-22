package pt.aguiarvieira.sigil.core.nostr

import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NostrContentTest {
    private val npub = "npub10elfcs4fr0l0r8af98jlmgdh9c8tcxjvz9qkw038js35mp4dma8qzvjptg"

    @Test
    fun `splits text, links, images and mentions`() {
        val parts = NostrContent.parse("gm nostr:$npub see https://example.com/a. and https://x.io/cat.JPG?w=2 !")

        assertEquals(ContentPart.Text("gm "), parts[0])
        assertTrue(parts[1] is ContentPart.Mention)
        assertEquals(ContentPart.Text(" see "), parts[2])
        // Trailing punctuation stays out of the link.
        assertEquals(ContentPart.Link("https://example.com/a"), parts[3])
        assertEquals(ContentPart.Text(". and "), parts[4])
        assertEquals(ContentPart.Image("https://x.io/cat.JPG?w=2"), parts[5])
        assertEquals(ContentPart.Text(" !"), parts[6])
    }

    @Test
    fun `a broken nostr uri stays text`() {
        assertEquals(listOf(ContentPart.Text("hi nostr:npub1qqqq there")), NostrContent.parse("hi nostr:npub1qqqq there"))
    }

    @Test
    fun `an naddr to an article is an article part`() {
        val author = "c".repeat(64)
        val naddr = NAddress.create(NostrContent.KIND_ARTICLE, author, "my-post", emptyList())
        val part = NostrContent.parse("read nostr:$naddr").last()
        assertEquals(ContentPart.Article(PublicKey.parse(author)!!, "my-post", "nostr:$naddr"), part)
    }

    @Test
    fun `an naddr to something else stays text`() {
        val naddr = NAddress.create(30000, "c".repeat(64), "list", emptyList())
        assertEquals(listOf(ContentPart.Text("nostr:$naddr")), NostrContent.parse("nostr:$naddr"))
    }

    @Test
    fun `plain text is one part`() {
        assertEquals(listOf(ContentPart.Text("just words")), NostrContent.parse("just words"))
    }

    @Test
    fun `hashtags, but not fragments, entities or numbers`() {
        val parts = NostrContent.parse("New #Wallpapers and #nostr_art! see https://x.io/a#frag, a#b &#39; #1")

        assertEquals(ContentPart.Text("New "), parts[0])
        assertEquals(ContentPart.Hashtag("wallpapers", "#Wallpapers"), parts[1])
        assertEquals(ContentPart.Text(" and "), parts[2])
        assertEquals(ContentPart.Hashtag("nostr_art", "#nostr_art"), parts[3])
        assertEquals(ContentPart.Text("! see "), parts[4])
        assertEquals(ContentPart.Link("https://x.io/a#frag"), parts[5])
        assertEquals(ContentPart.Text(", a#b &#39; #1"), parts[6])
        assertEquals(7, parts.size)
    }
}
