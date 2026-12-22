package pt.aguiarvieira.sigil.core.data.write

import org.junit.Assert.assertEquals
import org.junit.Test

class HighlightsTest {
    @Test
    fun `a highlight names its source, its author and the comment`() {
        val tags = Highlights.tags(" So true ", HighlightSource(author = "abc", address = "30023:abc:post"))
        assertEquals(
            listOf(listOf("a", "30023:abc:post"), listOf("p", "abc", "", "author"), listOf("comment", "So true")),
            tags,
        )
        assertEquals(
            listOf(listOf("e", "id"), listOf("p", "abc", "", "author")),
            Highlights.tags("", HighlightSource(author = "abc", eventId = "id")),
        )
    }
}
