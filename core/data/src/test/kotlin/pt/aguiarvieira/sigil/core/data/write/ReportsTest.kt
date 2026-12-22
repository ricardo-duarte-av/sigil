package pt.aguiarvieira.sigil.core.data.write

import org.junit.Assert.assertEquals
import org.junit.Test

class ReportsTest {
    private val person = "a".repeat(64)
    private val note = "b".repeat(64)

    @Test
    fun `a note report puts the reason on the note`() {
        assertEquals(
            listOf(listOf("e", note, "spam"), listOf("p", person)),
            Reports.tags(person, note, ReportReason.Spam),
        )
    }

    @Test
    fun `a person report puts the reason on the person`() {
        assertEquals(listOf(listOf("p", person, "impersonation")), Reports.tags(person, null, ReportReason.Impersonation))
    }
}
