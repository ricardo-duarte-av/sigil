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
    fun `an naddr to a calendar event or stream is an address part`() {
        val author = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
        val naddr = NAddress.create(NostrContent.KIND_CALENDAR_TIME, author, "meetup", emptyList())
        assertEquals(
            listOf(ContentPart.Address(NostrContent.KIND_CALENDAR_TIME, PublicKey.parse(author)!!, "meetup", "nostr:$naddr")),
            NostrContent.parse("nostr:$naddr"),
        )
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

    // As njump.me links them: with relay hints, the author and the kind.
    private val author = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
    private val nevent =
        "nevent1qqs2h2at4w46h2at4w46h2at4w46h2at4w46h2at4w46h2at4w46h2cpz3mhxue69uhhyetvv9ujuerpd46hxtnfduqs6amnwvaz7tmwdaejumr0" +
            "dspzq7d7vel0nh9m4326qc54e6rskpczn07dktww9rv4nu5ptvt0s9ucqvzqqqqqqy04ase4"
    private val naddr =
        "naddr1qq9x67fdv9e8g6trd3jsz9rhwden5te0wfjkccte9ejxzmt4wvhxjmczypumuen7l8wthtz45p3ftn58pvrs9xlumvkuu2xet8egzkcklqtesqcyqqq823cpnsxaf"

    @Test
    fun `an nevent with relay hints is a quote`() {
        assertEquals(
            listOf(ContentPart.Quote("ab".repeat(32), PublicKey.parse(author), "nostr:$nevent")),
            NostrContent.parse("nostr:$nevent"),
        )
    }

    @Test
    fun `an naddr with relay hints is an article`() {
        assertEquals(
            listOf(ContentPart.Article(PublicKey.parse(author)!!, "my-article", "nostr:$naddr")),
            NostrContent.parse("nostr:$naddr"),
        )
    }
}
