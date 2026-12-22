package pt.aguiarvieira.sigil.core.data.embed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkPreviewsTest {
    @Test
    fun readsOpenGraph() {
        val html =
            """
            <html><head>
            <title>Ignored</title>
            <meta property="og:title" content="Sigil &amp; Nostr" />
            <meta content='A client &#8212; for you' property='og:description'>
            <meta property="og:image" content="/cover.png">
            <meta property="og:site_name" content="Example">
            </head><body><meta property="og:title" content="Body"></body></html>
            """.trimIndent()
        val preview = LinkPreviews.parse(html, "https://example.com/post/1")!!
        assertEquals("Sigil & Nostr", preview.title)
        assertEquals("A client — for you", preview.description)
        assertEquals("https://example.com/cover.png", preview.image)
        assertEquals("Example", preview.site)
    }

    @Test
    fun fallsBackToTitleAndHost() {
        val html = "<html><head><title>\n  Plain   page </title><meta name=\"description\" content=\"About\"></head>"
        val preview = LinkPreviews.parse(html, "https://plain.example/")!!
        assertEquals("Plain page", preview.title)
        assertEquals("About", preview.description)
        assertNull(preview.image)
        assertEquals("plain.example", preview.site)
    }

    @Test
    fun noTitleNoPreview() {
        assertNull(LinkPreviews.parse("<html><head></head><body>hi</body></html>", "https://x.example/"))
    }

    @Test
    fun insecureImagesAreDropped() {
        val html = "<head><meta property=\"og:title\" content=\"T\"><meta property=\"og:image\" content=\"http://x.example/a.png\">"
        assertNull(LinkPreviews.parse(html, "https://x.example/")!!.image)
    }
}
