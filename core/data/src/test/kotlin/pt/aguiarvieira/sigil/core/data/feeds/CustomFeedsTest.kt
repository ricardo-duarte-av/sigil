package pt.aguiarvieira.sigil.core.data.feeds

import com.vitorpamplona.quartz.nip01Core.core.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomFeedsTest {
    private val dvm = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
    private val note = "a".repeat(64)

    private fun event(
        kind: Int,
        content: String,
        tags: Array<Array<String>> = emptyArray(),
    ) = Event("0".repeat(64), dvm, 1L, kind, tags, content, "")

    @Test
    fun `a result lists the notes it picked`() {
        val result = CustomFeeds.answer(event(CustomFeeds.KIND_RESULT, """[["e","$note"],["e","bad"],["p","x"]]"""))
        assertEquals(FeedResult.Notes(listOf(note)), result)
    }

    @Test
    fun `feedback ends the wait only when it says so`() {
        val processing = event(CustomFeeds.KIND_FEEDBACK, "", arrayOf(arrayOf("status", "processing")))
        assertNull(CustomFeeds.answer(processing))
        val pay = event(CustomFeeds.KIND_FEEDBACK, "", arrayOf(arrayOf("status", "payment-required")))
        assertEquals(FeedResult.PaymentRequired, CustomFeeds.answer(pay))
    }

    @Test
    fun `a provider needs a name`() {
        val tags = arrayOf(arrayOf("d", "trending"), arrayOf("k", "5300"))
        val provider = CustomFeeds.parse(event(31990, """{"name":"Trending","about":"Hot now"}""", tags))
        assertEquals("Trending", provider?.name)
        assertNull(CustomFeeds.parse(event(31990, "{}", tags)))
    }
}
