package com.xern.xrncal.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A held and dragged event: where the finger puts it, and the draft a drop saves through the
 * editor's path (Edits.update and Edits.split), in the event's zone, its length kept, one date of a
 * series or all of them, across summer-time changes.
 */
class MovesTest {
    private val sydney = ZoneId.of("Australia/Sydney")
    private val now = Instant.parse("2026-11-20T00:00:00Z")

    private fun d(s: String) = LocalDate.parse(s)

    private fun at(s: String, zone: ZoneId = sydney) = java.time.LocalDateTime.parse(s).atZone(zone).toInstant()

    private fun minute(h: Int, m: Int = 0) = h * 60 + m

    private fun only(text: String, day: String) = expand(text, day, day, sydney).single()

    /** The event's draft as the editor opens it, moved by [move], saved for [scope]. */
    private fun drop(text: String, occ: Occurrence, scope: Scope, move: (EventDraft) -> EventDraft): String =
        Edits.update(text, occ, move(Edits.draftOf(ParsedResource.parse(text, sydney), occ, sydney)), scope, now)

    private fun timed(text: String, occ: Occurrence, scope: Scope, toDay: String, toMinute: Int): String = drop(text, occ, scope) {
        Moves.timed(it, occ, sydney, occ.firstDay, ClockMinutes.ofDay(occ.start.atZone(sydney), occ.firstDay), d(toDay), toMinute)
    }

    private fun starts(text: String, from: String, to: String) = expand(text, from, to, sydney).map { it.start.atZone(sydney).toLocalDateTime().toString() }

    private val meeting = ics(vevent("UID:m-1", "SUMMARY:Planning", "DTSTART;TZID=Australia/Sydney:20261124T090000", "DTEND;TZID=Australia/Sydney:20261124T103000"))

    private val mondays = ics(
        vevent("UID:s-1", "SUMMARY:Standup", "RRULE:FREQ=WEEKLY;BYDAY=MO;COUNT=5", "DTSTART;TZID=Australia/Sydney:20261102T090000", "DTEND;TZID=Australia/Sydney:20261102T093000"),
    )

    @Test
    fun theStartSnapsToTheNearestQuarterHourWithinTheDay() {
        assertEquals(minute(10), Moves.snap(607f))
        assertEquals(minute(10, 15), Moves.snap(608f))
        assertEquals(0, Moves.snap(-20f))
        assertEquals(minute(23, 45), Moves.snap(1439f))
        // 40 px an hour, days 50 px wide: held 30 px below its top, the finger at (130, 430) puts the
        // top at 400 px, 10:00, on the third day.
        assertEquals(Moves.Slot(2, minute(10)), Moves.slot(130f, 430f, 30f, 50f, 7, 40f))
        assertEquals(Moves.Slot(2, minute(10, 15)), Moves.slot(130f, 440f, 30f, 50f, 7, 40f))
        // Past either side, the side's day.
        assertEquals(0, Moves.column(-5f, 50f, 7))
        assertEquals(6, Moves.column(1000f, 50f, 7))
        assertEquals(0, Moves.column(399f, 400f, 1))
    }

    @Test
    fun theHoursScrollNearTheEdgesFasterTheCloser() {
        assertEquals(-16f, Moves.autoScroll(10f, 600f, 50f, 20f), 0.001f)
        assertEquals(0f, Moves.autoScroll(300f, 600f, 50f, 20f), 0f)
        assertEquals(10f, Moves.autoScroll(575f, 600f, 50f, 20f), 0.001f)
        assertEquals(20f, Moves.autoScroll(700f, 600f, 50f, 20f), 0f)
    }

    @Test
    fun aTimedEventDroppedOnAnotherDayAndTimeKeepsItsLengthAndZone() {
        val occ = only(meeting, "2026-11-24")
        val text = timed(meeting, occ, Scope.ALL, "2026-11-26", minute(14, 15))
        assertTrue(text, text.contains("DTSTART;TZID=Australia/Sydney:20261126T141500\r\n"))
        assertTrue(text, text.contains("DTEND;TZID=Australia/Sydney:20261126T154500\r\n"))
        assertTrue(text, text.contains("SUMMARY:Planning"))
        assertEquals(emptyList<Occurrence>(), expand(text, "2026-11-24", "2026-11-24", sydney))
        assertEquals(listOf("2026-11-26T14:15"), starts(text, "2026-11-26", "2026-11-26"))
    }

    @Test
    fun anEventMadeInAnotherZoneStaysInThatZone() {
        // 09:00 in Hanoi is 13:00 in Sydney's summer; dropped at 15:00 on the Sydney phone it is
        // 11:00 in Hanoi, still written in Hanoi's time.
        val hanoiCall = ics(vevent("UID:h-1", "SUMMARY:Call", "DTSTART;TZID=Asia/Ho_Chi_Minh:20261124T090000", "DTEND;TZID=Asia/Ho_Chi_Minh:20261124T100000"))
        val occ = only(hanoiCall, "2026-11-24")
        assertEquals(minute(13), ClockMinutes.ofDay(occ.start.atZone(sydney), occ.firstDay))
        val text = timed(hanoiCall, occ, Scope.ALL, "2026-11-24", minute(15))
        assertTrue(text, text.contains("DTSTART;TZID=Asia/Ho_Chi_Minh:20261124T110000\r\n"))
        assertTrue(text, text.contains("DTEND;TZID=Asia/Ho_Chi_Minh:20261124T120000\r\n"))
        assertEquals(at("2026-11-24T15:00"), only(text, "2026-11-24").start)
    }

    @Test
    fun aDropOnASummerTimeDayKeepsTheClockTimeAndTheHoursElapsed() {
        // Sydney's clocks go from 02:00 to 03:00 on Sunday 4 October 2026.
        val sat = ics(vevent("UID:d-1", "SUMMARY:Swim", "DTSTART;TZID=Australia/Sydney:20261003T090000", "DTEND;TZID=Australia/Sydney:20261003T100000"))
        val occ = only(sat, "2026-10-03")
        val sun = timed(sat, occ, Scope.ALL, "2026-10-04", minute(9))
        assertEquals(listOf("2026-10-04T09:00"), starts(sun, "2026-10-04", "2026-10-04"))
        val o = only(sun, "2026-10-04")
        assertEquals(java.time.Duration.ofHours(1), java.time.Duration.between(o.start, o.end))
        // 02:30 isn't on that day's clock: the editor's reading, after the change.
        val skipped = timed(sat, occ, Scope.ALL, "2026-10-04", minute(2, 30))
        assertEquals(ZonedDateTime.parse("2026-10-04T03:30+11:00").toInstant(), only(skipped, "2026-10-04").start)
        // A night over the change, 23:00 to 04:00 (four hours), is still four hours a day later.
        val night = ics(vevent("UID:n-1", "SUMMARY:Night shift", "DTSTART;TZID=Australia/Sydney:20261003T230000", "DTEND;TZID=Australia/Sydney:20261004T040000"))
        val n = expand(night, "2026-10-03", "2026-10-03", sydney).single()
        val later = timed(night, n, Scope.ALL, "2026-10-04", minute(23))
        assertTrue(later, later.contains("DTSTART;TZID=Australia/Sydney:20261004T230000\r\n"))
        assertTrue(later, later.contains("DTEND;TZID=Australia/Sydney:20261005T030000\r\n"))
    }

    @Test
    fun anOvernightEventDraggedByItsSecondDayMovesByAsMuch() {
        val late = ics(vevent("UID:l-1", "SUMMARY:Gig", "DTSTART;TZID=Australia/Sydney:20261124T220000", "DTEND;TZID=Australia/Sydney:20261125T020000"))
        val occ = expand(late, "2026-11-25", "2026-11-25", sydney).single()
        // Its Wednesday part is drawn from midnight; dropped on Thursday at 01:00: a day and an hour later.
        val text = drop(late, occ, Scope.ALL) { Moves.timed(it, occ, sydney, d("2026-11-25"), 0, d("2026-11-26"), minute(1)) }
        assertTrue(text, text.contains("DTSTART;TZID=Australia/Sydney:20261125T230000\r\n"))
        assertTrue(text, text.contains("DTEND;TZID=Australia/Sydney:20261126T030000\r\n"))
    }

    @Test
    fun thisEventMovesOneDateOfASeriesAsAChangedDate() {
        val occ = only(mondays, "2026-11-09")
        val text = timed(mondays, occ, Scope.THIS, "2026-11-11", minute(14))
        assertTrue(text, text.contains("RECURRENCE-ID;TZID=Australia/Sydney:20261109T090000\r\n"))
        assertTrue(text, text.contains("DTSTART;TZID=Australia/Sydney:20261111T140000\r\n"))
        assertTrue(text, text.contains("RRULE:FREQ=WEEKLY;BYDAY=MO;COUNT=5\r\n"))
        assertEquals(
            listOf("2026-11-02T09:00", "2026-11-11T14:00", "2026-11-16T09:00", "2026-11-23T09:00", "2026-11-30T09:00"),
            starts(text, "2026-11-01", "2026-12-06"),
        )
        val moved = only(text, "2026-11-11")
        assertTrue(moved.exception)
        assertEquals("Standup", moved.title)
        // Dragged again, it is the same changed date, not a second one.
        val again = timed(text, moved, Scope.THIS, "2026-11-12", minute(10))
        assertEquals(1, Regex("RECURRENCE-ID").findAll(again).count())
        assertEquals(
            listOf("2026-11-02T09:00", "2026-11-12T10:00", "2026-11-16T09:00", "2026-11-23T09:00", "2026-11-30T09:00"),
            starts(again, "2026-11-01", "2026-12-06"),
        )
    }

    @Test
    fun allEventsMovesTheWholeSeriesWeekdayAndTime() {
        val occ = only(mondays, "2026-11-09")
        // An hour later on the same day: every Monday at 10:00.
        val later = timed(mondays, occ, Scope.ALL, "2026-11-09", minute(10))
        assertEquals(
            listOf("2026-11-02T10:00", "2026-11-09T10:00", "2026-11-16T10:00", "2026-11-23T10:00", "2026-11-30T10:00"),
            starts(later, "2026-11-01", "2026-12-06"),
        )
        // To the Tuesday: every Tuesday, its rule's day moved with it.
        val tuesdays = timed(mondays, occ, Scope.ALL, "2026-11-10", minute(9))
        assertTrue(tuesdays, tuesdays.contains("BYDAY=TU"))
        assertEquals(
            listOf("2026-11-03T09:00", "2026-11-10T09:00", "2026-11-17T09:00", "2026-11-24T09:00", "2026-12-01T09:00"),
            starts(tuesdays, "2026-11-01", "2026-12-06"),
        )
    }

    @Test
    fun thisAndFollowingSplitsTheSeriesAtTheDraggedDate() {
        val occ = only(mondays, "2026-11-16")
        val moved = Moves.timed(Edits.draftOf(ParsedResource.parse(mondays, sydney), occ, sydney), occ, sydney, occ.firstDay, minute(9), occ.firstDay, minute(10))
        val (before, after) = Edits.split(mondays, occ, moved, "s-2", now)!!
        assertEquals(listOf("2026-11-02T09:00", "2026-11-09T09:00"), starts(before, "2026-11-01", "2026-12-06"))
        assertEquals(listOf("2026-11-16T10:00", "2026-11-23T10:00", "2026-11-30T10:00"), starts(after, "2026-11-01", "2026-12-06"))
    }

    @Test
    fun anAllDayEventMovesByWholeDaysAsManyDaysLong() {
        val trip = ics(vevent("UID:t-1", "SUMMARY:Trip", "DTSTART;VALUE=DATE:20261124", "DTEND;VALUE=DATE:20261126"))
        val occ = expand(trip, "2026-11-24", "2026-11-24", sydney).single()
        val text = drop(trip, occ, Scope.ALL) { Moves.allDay(it, 3) }
        assertTrue(text, text.contains("DTSTART;VALUE=DATE:20261127\r\n"))
        assertTrue(text, text.contains("DTEND;VALUE=DATE:20261129\r\n"))
        val o = expand(text, "2026-11-20", "2026-12-06", sydney).single()
        assertEquals(d("2026-11-27") to d("2026-11-28"), o.firstDay to o.lastDay)
        // And back before where it began.
        val back = drop(trip, occ, Scope.ALL) { Moves.allDay(it, -2) }
        assertTrue(back, back.contains("DTSTART;VALUE=DATE:20261122\r\n"))
    }

    @Test
    fun oneDateOfAnAllDaySeriesMovesAsAChangedDate() {
        val bins = ics(vevent("UID:b-1", "SUMMARY:Bin night", "RRULE:FREQ=WEEKLY", "DTSTART;VALUE=DATE:20261102", "DTEND;VALUE=DATE:20261103"))
        val occ = expand(bins, "2026-11-09", "2026-11-09", sydney).single()
        val text = drop(bins, occ, Scope.THIS) { Moves.allDay(it, -1) }
        assertTrue(text, text.contains("RECURRENCE-ID;VALUE=DATE:20261109\r\n"))
        assertTrue(text, text.contains("DTSTART;VALUE=DATE:20261108\r\n"))
        assertEquals(
            listOf(d("2026-11-02"), d("2026-11-08"), d("2026-11-16")),
            expand(text, "2026-11-01", "2026-11-17", sydney).map { it.firstDay },
        )
    }
}
