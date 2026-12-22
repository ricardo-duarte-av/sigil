package pt.aguiarvieira.sigil.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTest {
    @Test
    fun `reads imeta tags by url`() {
        val tags =
            listOf(
                listOf("p", "abc"),
                listOf(
                    "imeta",
                    "url https://x.example/a.jpg",
                    "m image/jpeg",
                    "dim 1920x1080",
                    "blurhash LEHV6nWB2yk8pyo0adR*.7kCMdnj",
                    "alt A cat on a mat",
                ),
                listOf("imeta", "url https://x.example/v", "m video/mp4"),
                listOf("imeta", "m image/png"),
            )
        val media = NoteMedia.imeta(tags)
        assertEquals(2, media.size)
        val image = media.getValue("https://x.example/a.jpg")
        assertEquals(1920f / 1080f, image.aspectRatio!!, 0.001f)
        assertEquals("A cat on a mat", image.alt)
        assertEquals(true, image.isImage)
        assertEquals(true, media.getValue("https://x.example/v").isVideo)
    }

    @Test
    fun `content warning with and without a reason`() {
        assertNull(NoteMedia.contentWarning(listOf(listOf("t", "x"))))
        assertEquals("", NoteMedia.contentWarning(listOf(listOf("content-warning"))))
        assertEquals("spoilers", NoteMedia.contentWarning(listOf(listOf("content-warning", "spoilers"))))
    }

    @Test
    fun `decodes the reference blurhash`() {
        val pixels = Blurhash.decode("LEHV6nWB2yk8pyo0adR*.7kCMdnj", 4, 3)
        assertNotNull(pixels)
        assertEquals(12, pixels!!.size)
        pixels.forEach { assertEquals(0xFF, it ushr 24) }
    }

    @Test
    fun `encodes what it decodes`() {
        val red = IntArray(16 * 16) { 0xFFCC2020.toInt() }
        val hash = Blurhash.encode(red, 16, 16)
        assertEquals(4 + 2 * 4 * 3, hash.length)
        // Single pixels carry the cosine terms; the image's average is the colour.
        val back = Blurhash.decode(hash, 32, 32)!!
        assertEquals(0xCC.toDouble(), back.map { (it shr 16) and 255 }.average(), 8.0)
        assertEquals(0x20.toDouble(), back.map { it and 255 }.average(), 8.0)
    }

    @Test
    fun `rejects malformed blurhashes`() {
        assertNull(Blurhash.decode("LEHV6nWB2yk8", 4, 3))
        assertNull(Blurhash.decode("!!!!!!", 4, 3))
    }
}
