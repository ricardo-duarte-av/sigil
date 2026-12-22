package pt.aguiarvieira.sigil.core.data.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class CalendarEventsTest {
    private val author = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"

    @Test
    fun `a date based event has days`() {
        val event =
            CalendarEvents.parse(
                CalendarEvents.KIND_DATE,
                author,
                listOf(
                    listOf("d", "fest"),
                    listOf("title", "Festival"),
                    listOf("start", "2027-06-01"),
                    listOf("end", "2027-06-03"),
                    listOf("location", "Lisboa"),
                ),
                "Bring friends",
            )!!
        assertEquals("Festival", event.title)
        assertEquals(CalendarTime.Day(LocalDate.of(2027, 6, 1)), event.start)
        assertEquals(CalendarTime.Day(LocalDate.of(2027, 6, 3)), event.end)
        assertEquals(listOf("Lisboa"), event.locations)
        assertEquals("31922:$author:fest", event.address)
    }

    @Test
    fun `a time based event keeps its zone, and needs a start`() {
        val tags = listOf(listOf("d", "x"), listOf("start", "1800000000"), listOf("start_tzid", "Europe/Lisbon"))
        val event = CalendarEvents.parse(CalendarEvents.KIND_TIME, author, tags, "")!!
        assertEquals(CalendarTime.Moment(1_800_000_000L, "Europe/Lisbon"), event.start)
        assertEquals("x", event.title)
        assertNull(CalendarEvents.parse(CalendarEvents.KIND_TIME, author, listOf(listOf("d", "x")), ""))
    }
}
