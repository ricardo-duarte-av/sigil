package pt.aguiarvieira.sigil.core.data.poll

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteKindsTest {
    @Test
    fun `a poll needs two options`() {
        assertNull(NoteKinds.poll(listOf(listOf("option", "a", "Yes"))))
        val poll =
            NoteKinds.poll(
                listOf(
                    listOf("option", "a", "Yes"),
                    listOf("option", "b", "No"),
                    listOf("option", "a", "Duplicate"),
                    listOf("polltype", "multiplechoice"),
                    listOf("endsAt", "1700000000"),
                    listOf("relay", "wss://relay.example"),
                ),
            )!!
        assertEquals(listOf(PollOption("a", "Yes"), PollOption("b", "No")), poll.options)
        assertTrue(poll.multiple)
        assertEquals(1_700_000_000L, poll.endsAt)
        assertEquals(listOf("wss://relay.example"), poll.relays)
    }

    @Test
    fun `a picture post shows every picture, a video only its first variant`() {
        val tags =
            listOf(
                listOf("title", "Sunset"),
                listOf("imeta", "url https://x.example/a.jpg", "m image/jpeg"),
                listOf("imeta", "url https://x.example/b.jpg", "m image/jpeg"),
            )
        assertEquals(
            "Sunset\n\nAt the beach\n\nhttps://x.example/a.jpg\n\nhttps://x.example/b.jpg",
            NoteKinds.mediaPost(NoteKinds.KIND_PICTURE, "At the beach", tags),
        )
        assertEquals(
            "Sunset\n\nhttps://x.example/a.jpg",
            NoteKinds.mediaPost(NoteKinds.KIND_VIDEO, "Sunset", tags),
        )
    }

    @Test
    fun `a single choice response counts its first pick only`() {
        val tags = listOf(listOf("e", "x"), listOf("response", "b"), listOf("response", "a"))
        assertEquals(listOf("b"), NoteKinds.responses(tags, multiple = false))
        assertEquals(listOf("b", "a"), NoteKinds.responses(tags, multiple = true))
    }

    @Test
    fun `a highlight names its source`() {
        val highlight =
            NoteKinds.highlight(
                listOf(listOf("r", "https://example.com/post"), listOf("comment", "So true"), listOf("e", "")),
            )
        assertEquals("https://example.com/post", highlight.url)
        assertEquals("So true", highlight.comment)
        assertNull(highlight.eventId)
    }

    @Test
    fun `a file event reads as its description and an attachment`() {
        val (text, tags) =
            NoteKinds.file("My photo", listOf(listOf("url", "https://x.example/p.jpg"), listOf("m", "image/jpeg"), listOf("x", "ab")))
        assertEquals("My photo\n\nhttps://x.example/p.jpg", text)
        assertEquals(listOf("imeta", "url https://x.example/p.jpg", "m image/jpeg"), tags.last())
    }
}
