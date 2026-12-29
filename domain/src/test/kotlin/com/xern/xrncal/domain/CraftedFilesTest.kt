package com.xern.xrncal.domain

import com.xern.xrncal.domain.ical.ICalParseException
import com.xern.xrncal.domain.ical.ICalParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Files made to cost more than they should, or to stop the app: an invitation, a feed and a
 * resource on the server are all other people's writing, read again at every start.
 */
class CraftedFilesTest {
    private val from = "2026-12-01"
    private val to = "2026-12-31"

    @Test(timeout = 20_000)
    fun aRuleWithDatesCenturiesApartShowsItsFirst() {
        for (rule in listOf("FREQ=DAILY;INTERVAL=2147483647", "FREQ=MONTHLY;INTERVAL=2147483647", "FREQ=WEEKLY;INTERVAL=100001")) {
            assertThrows(rule, Recurrence.Unexpandable::class.java) { Recurrence.parse(rule) }
            val shown = expand(ics(vevent("UID:a", "DTSTART:20261203T090000Z", "DTEND:20261203T100000Z", "RRULE:$rule")), from, to)
            assertEquals(rule, listOf("2026-12-03T09:00:00Z"), shown.map { it.start.toString() })
        }
        // Leap days and centennials are real.
        assertNotNull(Recurrence.parse("FREQ=YEARLY;INTERVAL=100"))
        assertNotNull(Recurrence.parse("FREQ=DAILY;INTERVAL=36524"))
    }

    @Test
    fun anEventThatLastsForEverIsReadAsOneWithoutALength() {
        assertNull(IcalDuration.parse("P999999999W"))
        assertNull(IcalDuration.parse("P9999999999999999999D"))
        assertNull(IcalDuration.parse("PT9999999999H"))
        assertEquals(IcalDuration(365_000, 0), IcalDuration.parse("P365000D"))
        for (start in listOf("DTSTART:20261203T090000Z", "DTSTART;VALUE=DATE:20261203")) for (length in listOf("P999999999W", "P1000000000D", "PT9999999999H")) {
            val text = ics(vevent("UID:a", "SUMMARY:Long", start, "DURATION:$length"))
            assertTrue("$start $length", ResourceIndex.of(text).rangeEnd < Instant.parse("2026-12-06T00:00:00Z").toEpochMilli())
            assertEquals("$start $length", listOf(LocalDate.of(2026, 12, 3)), expand(text, from, to).map { it.lastDay })
        }
    }

    @Test
    fun componentsInComponentsWithoutEndAreRefused() {
        val deep = "BEGIN:VCALENDAR\r\n" + "BEGIN:VEVENT\r\n".repeat(100_000) + "END:VEVENT\r\n".repeat(100_000) + "END:VCALENDAR\r\n"
        assertThrows(ICalParseException::class.java) { ICalParser.parse(deep) }
        assertEquals(IcsFiles.Read.Unreadable(IcsFiles.NOT_CALENDAR), IcsFiles.read(deep, ZoneOffset.UTC, Reminders.Defaults(timed = 15, allDay = 720)))
    }

    /** Three hundred changed dates of a daily series counting from 1500: one walk of it, not three hundred more. */
    @Test(timeout = 20_000)
    fun aSeriesChangedDatesAreLookedUpInOneWalk() {
        val first = LocalDate.of(1500, 1, 1)
        val start = LocalDate.parse(from)
        val days = ChronoUnit.DAYS.between(first, start)
        val changes = (0 until 300).map { i ->
            val day = start.plusDays(i / 10L).toString().replace("-", "")
            // The tenth of each day's is of the date there is; the others name times the series doesn't have.
            val at = if (i % 10 == 0) "090000Z" else "1${i % 10}0000Z"
            vevent("UID:a", "SUMMARY:Changed", "RECURRENCE-ID:${day}T$at", "DTSTART:${day}T200000Z", "DTEND:${day}T210000Z")
        }
        // It ends on the 20th.
        val text = ics(vevent("UID:a", "SUMMARY:Daily", "DTSTART:15000101T090000Z", "DTEND:15000101T100000Z", "RRULE:FREQ=DAILY;COUNT=${days + 20}"), *changes.toTypedArray())
        val res = ParsedResource.parse(text, ZoneOffset.UTC)
        val budget = Recurrence.budget(start, LocalDate.parse(to))
        val before = budget.remaining
        val shown = Occurrences.expand(res, "r", "c", start, LocalDate.parse(to), ZoneOffset.UTC, budget)
        assertEquals(List(20) { "Changed" }, shown.map { it.title })
        assertTrue("${before - budget.remaining} steps", before - budget.remaining in 2 * days..3 * days)
    }
}
