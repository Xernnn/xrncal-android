package com.xern.xrncal.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourcesTest {
    /** The laptop app's calendar-move.test.ts: a UID Radicale won't take in a path gets a hashed name. */
    @Test
    fun aUidTheServerWouldRefuseInAPathIsNamedByItsHash() {
        assertEquals("0b9d2c5a-1f4e-4c3a-9a1e-6b2f0d8e7c11", ResourceNames.of("0b9d2c5a-1f4e-4c3a-9a1e-6b2f0d8e7c11"))
        for (uid in listOf("urn:uuid:9f3c/77,a", "a'b", "a\"b", "star*", "what?", "x,y", ".hidden", "trailing ", "tab\tin", "x".repeat(181))) {
            val name = ResourceNames.of(uid)
            assertTrue(uid, name.matches(Regex("[0-9a-f]{40}")))
            assertEquals("the same name every time", name, ResourceNames.of(uid))
        }
        assertEquals("http://h/alex/work/abc%40example.com.ics", ResourceNames.href("http://h/alex/work/", "abc@example.com"))
    }

    @Test
    fun theIndexCoversASingleEventsSpanAndAnEndlessSeriesForever() {
        val one = ResourceIndex.of(ics(vevent("UID:a", "SUMMARY:Cà phê", "LOCATION:Đà Lạt", "DTSTART:20261126T020000Z", "DTEND:20261126T030000Z")))
        assertEquals(Instant.parse("2026-11-26T02:00:00Z").toEpochMilli(), one.rangeStart)
        assertEquals(Instant.parse("2026-11-26T03:00:00Z").toEpochMilli(), one.rangeEnd)
        assertEquals("ca phe da lat", one.search)
        assertEquals("a", one.uid)
        val endless = ResourceIndex.of(ics(vevent("UID:b", "DTSTART:20200101T020000Z", "DTEND:20200101T030000Z", "RRULE:FREQ=WEEKLY")))
        assertTrue(endless.recurring)
        assertEquals(ResourceIndex.OPEN_END, endless.rangeEnd)
        val until = ResourceIndex.of(ics(vevent("UID:c", "DTSTART:20200101T020000Z", "DTEND:20200101T030000Z", "RRULE:FREQ=WEEKLY;UNTIL=20201231T000000Z")))
        assertTrue(until.rangeEnd < Instant.parse("2021-01-03T00:00:00Z").toEpochMilli())
        // A floating or all-day date is a day somewhere: the span covers every zone.
        val day = ResourceIndex.of(ics(vevent("UID:d", "DTSTART;VALUE=DATE:20261126", "DTEND;VALUE=DATE:20261127")))
        assertTrue(day.rangeStart <= Instant.parse("2026-11-25T10:00:00Z").toEpochMilli())
        assertTrue(day.rangeEnd >= Instant.parse("2026-11-27T14:00:00Z").toEpochMilli())
    }

    // ---- two copies of a resource read the same (a lost answer to a PUT) ----

    private val sent = ics(
        vevent("UID:choir-1", "DTSTAMP:20261203T010000Z", "CREATED:20261201T010000Z", "LAST-MODIFIED:20261203T010000Z", "SUMMARY:Choir, hall B",
            "DTSTART;TZID=Asia/Ho_Chi_Minh:20261123T180000", "DTEND;TZID=Asia/Ho_Chi_Minh:20261123T190000", "RRULE:FREQ=WEEKLY;COUNT=4",
            "EXDATE;TZID=Asia/Ho_Chi_Minh:20261207T180000", "BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:Choir", "TRIGGER:-PT15M", "END:VALARM"),
        vevent("UID:choir-1", "DTSTAMP:20261203T010000Z", "RECURRENCE-ID;TZID=Asia/Ho_Chi_Minh:20261130T180000", "SUMMARY:Choir (moved)",
            "DTSTART;TZID=Asia/Ho_Chi_Minh:20261130T190000", "DTEND;TZID=Asia/Ho_Chi_Minh:20261130T200000"),
    )

    /** The same resource as a server writes it back: its own property order, folded, the changed date first, new stamps. */
    private val storedBack = ics(
        vevent("UID:choir-1", "RECURRENCE-ID;TZID=Asia/Ho_Chi_Minh:20261130T180000", "DTSTART;TZID=Asia/Ho_Chi_Minh:20261130T190000",
            "DTEND;TZID=Asia/Ho_Chi_Minh:20261130T200000", "DTSTAMP:20261203T020000Z", "SUMMARY:Choir (moved)"),
        vevent("UID:choir-1", "DTSTART;TZID=Asia/Ho_Chi_Minh:20261123T180000", "DTEND;TZID=Asia/Ho_Chi_Minh:20261123T190000",
            "CREATED:20261201T010000Z", "DTSTAMP:20261203T020000Z", "EXDATE;TZID=Asia/Ho_Chi_Minh:20261207T180000", "LAST-MODIFIED:20261203T020000Z",
            "RRULE:FREQ=WEEKLY;COUNT=4", "SUMMARY:Choir\\, hall B", "BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:Choir", "TRIGGER:-PT15M", "END:VALARM"),
    )

    @Test
    fun aCopyWrittenBackInAnotherOrderWithNewStampsReadsTheSame() {
        assertTrue(Readings.same(sent, storedBack))
        assertTrue(Readings.same(sent, sent))
    }

    @Test
    fun anyChangeTheAppShowsReadsDifferent() {
        for ((what, other) in listOf(
            "title" to storedBack.replace("SUMMARY:Choir (moved)", "SUMMARY:Choir (moved again)"),
            "time" to storedBack.replace("DTSTART;TZID=Asia/Ho_Chi_Minh:20261123T180000", "DTSTART;TZID=Asia/Ho_Chi_Minh:20261123T183000"),
            "zone" to storedBack.replace("DTSTART;TZID=Asia/Ho_Chi_Minh:20261123T180000\r\nDTEND;TZID=Asia/Ho_Chi_Minh:20261123T190000", "DTSTART;TZID=Asia/Bangkok:20261123T180000\r\nDTEND;TZID=Asia/Bangkok:20261123T190000"),
            "rule" to storedBack.replace("COUNT=4", "COUNT=5"),
            "deleted date" to storedBack.replace("EXDATE;TZID=Asia/Ho_Chi_Minh:20261207T180000\r\n", ""),
            "changed date" to storedBack.replace("DTSTART;TZID=Asia/Ho_Chi_Minh:20261130T190000", "DTSTART;TZID=Asia/Ho_Chi_Minh:20261130T193000"),
            "reminder" to storedBack.replace("TRIGGER:-PT15M", "TRIGGER:-PT30M"),
            "a date cancelled" to storedBack.replace("SUMMARY:Choir (moved)", "SUMMARY:Choir (moved)\r\nSTATUS:CANCELLED"),
            "not readable" to "not a calendar",
        )) assertTrue(what, !Readings.same(sent, other))
    }
}
