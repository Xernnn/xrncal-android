package com.xern.xrncal.domain

import com.xern.xrncal.domain.ical.ICalParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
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

    /** The second Tuesday of each month at 09:00 to 9 Feb 2027, without 10 Nov, 12 Jan moved to 11:00. */
    private val secondTuesdays = ics(
        vevent(
            "UID:n-1", "SUMMARY:Review", "RRULE:FREQ=MONTHLY;BYDAY=2TU;UNTIL=20270209T125959Z", "EXDATE;TZID=Australia/Sydney:20261110T090000",
            "DTSTART;TZID=Australia/Sydney:20261013T090000", "DTEND;TZID=Australia/Sydney:20261013T100000",
        ),
        vevent(
            "UID:n-1", "SUMMARY:Review", "RECURRENCE-ID;TZID=Australia/Sydney:20270112T090000",
            "DTSTART;TZID=Australia/Sydney:20270112T110000", "DTEND;TZID=Australia/Sydney:20270112T120000",
        ),
    )

    @Test
    fun allEventsOfAnNthWeekdaySeriesGoWhereTheDraggedDateWent() {
        // The second Tuesday, 8 Dec, dragged to Monday the 7th: the first Monday, every month. It
        // went by the series' first date, 13 Oct, a day earlier the second Monday: the 7th became the 14th.
        val occ = only(secondTuesdays, "2026-12-08")
        val text = timed(secondTuesdays, occ, Scope.ALL, "2026-12-07", minute(9))
        assertTrue(text, text.contains("BYDAY=1MO"))
        // 2 Nov stays deleted, the changed 12 Jan keeps its 11:00, the last is 1 Feb (1 Mar isn't).
        assertEquals(
            listOf("2026-10-05T09:00", "2026-12-07T09:00", "2027-01-12T11:00", "2027-02-01T09:00"),
            starts(text, "2026-09-01", "2027-03-31"),
        )
    }

    @Test
    fun anNthWeekdaySeriesDraggedIntoTheMonthBeforeGoesThereEveryMonth() {
        // 8 Dec dragged back to Monday 30 Nov, the last Monday of November: each date to the last
        // Monday of the month before its own.
        val occ = only(secondTuesdays, "2026-12-08")
        val text = timed(secondTuesdays, occ, Scope.ALL, "2026-11-30", minute(9))
        assertTrue(text, text.contains("BYDAY=-1MO"))
        assertEquals(
            listOf("2026-09-28T09:00", "2026-11-30T09:00", "2027-01-12T11:00", "2027-01-25T09:00"),
            starts(text, "2026-09-01", "2027-03-31"),
        )
    }

    /** An all-day "Rent" on [rule] from [first], without [deleted]. */
    private fun rent(first: String, rule: String, vararg deleted: String) = ics(
        vevent(
            *listOf("UID:q-1", "SUMMARY:Rent", "RRULE:$rule").toTypedArray(),
            *deleted.map { "EXDATE;VALUE=DATE:" + it.replace("-", "") }.toTypedArray(),
            "DTSTART;VALUE=DATE:" + first.replace("-", ""),
        ),
    )

    private fun allDay(text: String, from: String, to: String): String {
        val occ = only(text, from)
        return drop(text, occ, Scope.ALL) { Moves.allDay(it, ChronoUnit.DAYS.between(occ.firstDay, d(to))) }
    }

    private fun days(text: String, from: String, to: String) = expand(text, from, to, sydney).map { it.firstDay.toString() }

    // The laptop's series-month-move.test.ts.
    @Test
    fun aMonthlySeriesPutOverAMonthsEndGoesOnWithTheDayItWasPutOn() {
        // Five days on from 28 June is 3 July: it went on with the 3rd, put on the 2nd.
        for (rule in listOf("FREQ=MONTHLY", "FREQ=MONTHLY;BYMONTHDAY=28")) {
            val text = allDay(rent("2026-06-28", rule, "2026-09-28", "2027-02-28"), "2026-12-28", "2027-01-02")
            assertEquals(listOf("2026-07-02", "2026-08-02", "2026-09-02", "2026-11-02"), days(text, "2026-06-01", "2026-11-30"))
            assertEquals(listOf("2027-01-02", "2027-02-02", "2027-04-02"), days(text, "2026-12-20", "2027-04-30"))
        }
        // Back over one, to a day not every month has.
        val back = allDay(rent("2026-07-02", "FREQ=MONTHLY"), "2027-01-02", "2026-12-31")
        assertEquals(listOf("2026-07-31", "2026-08-31", "2026-10-31", "2026-12-31"), days(back, "2026-05-01", "2026-12-31"))
        // Every third month keeps to its months.
        val third = allDay(rent("2026-06-28", "FREQ=MONTHLY;INTERVAL=3", "2026-09-28"), "2026-12-28", "2027-01-02")
        assertEquals(listOf("2026-07-02", "2027-01-02", "2027-04-02"), days(third, "2026-06-01", "2027-04-30"))
    }

    @Test
    fun aMonthlySeriesPutOverAMonthsEndKeepsItsLastDateAndGainsNone() {
        val text = allDay(rent("2026-06-28", "FREQ=MONTHLY;UNTIL=20270328"), "2026-12-28", "2027-01-02")
        assertEquals(listOf("2027-02-02", "2027-03-02", "2027-04-02"), days(text, "2027-01-10", "2028-01-01"))
        // April had no 31st, so May has no 1st.
        val ends = allDay(rent("2026-01-31", "FREQ=MONTHLY;UNTIL=20260430"), "2026-03-31", "2026-04-01")
        assertEquals(listOf("2026-02-01", "2026-03-01", "2026-04-01"), days(ends, "2026-01-01", "2026-12-31"))
    }

    @Test
    fun aYearlyDatePutOverNewYearOrInALeapYearIsThatDateEveryYear() {
        val text = allDay(rent("2020-12-28", "FREQ=YEARLY", "2025-12-28"), "2026-12-28", "2027-01-02")
        assertEquals(listOf("2021-01-02", "2022-01-02", "2023-01-02"), days(text, "2020-01-01", "2023-12-31"))
        assertEquals(listOf("2025-01-02", "2027-01-02", "2028-01-02"), days(text, "2025-01-01", "2028-12-31"))
        val leap = allDay(rent("2023-02-28", "FREQ=YEARLY"), "2024-02-28", "2024-03-01")
        assertEquals(listOf("2023-03-01", "2024-03-01", "2025-03-01"), days(leap, "2023-01-01", "2025-12-31"))
    }

    @Test
    fun thisAndFollowingOverAMonthsEndTakesTheDeletedDatesAlong() {
        val text = rent("2026-06-28", "FREQ=MONTHLY", "2027-02-28")
        val occ = only(text, "2026-12-28")
        val moved = Moves.allDay(Edits.draftOf(ParsedResource.parse(text, sydney), occ, sydney), ChronoUnit.DAYS.between(occ.firstDay, d("2027-01-02")))
        val (before, after) = Edits.split(text, occ, moved, "q-2", now)!!
        assertEquals(listOf("2026-10-28", "2026-11-28"), days(before, "2026-10-01", "2027-06-30"))
        assertEquals(listOf("2027-01-02", "2027-02-02", "2027-04-02"), days(after, "2026-10-01", "2027-04-30"))
    }

    @Test
    fun anNthWeekdaySeriesPutAMonthLaterIsStillThatWeekday() {
        // The second Tuesday of December to January's, five weeks on: from 13 October that is a third Tuesday.
        val text = timed(secondTuesdays, only(secondTuesdays, "2026-12-08"), Scope.ALL, "2027-01-12", minute(9))
        assertTrue(text, text.contains("BYDAY=2TU"))
        assertEquals("2026-12-08T09:00", starts(text, "2026-10-01", "2026-12-31").first())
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

    // ---- the end dragged by the block's bottom edge ----

    private fun end(text: String, occ: Occurrence, scope: Scope, day: String, toMinute: Int) =
        drop(text, occ, scope) { Moves.end(it, occ, sydney, d(day), toMinute) }

    private fun lasts(text: String, from: String, to: String = from) =
        expand(text, from, to, sydney).map { "${it.start.atZone(sydney).toLocalDateTime()} ${java.time.Duration.between(it.start, it.end).toMinutes()}" }

    @Test
    fun anEndSnapsToTheQuarterHourBetweenTheStartAndMidnight() {
        assertEquals(minute(11), Moves.snapEnd(667f, minute(9)))
        assertEquals(minute(11, 15), Moves.snapEnd(668f, minute(9)))
        assertEquals(minute(9, 15), Moves.snapEnd(100f, minute(9)))
        // A start off the grid: the next quarter at least a quarter hour on.
        assertEquals(minute(9, 30), Moves.snapEnd(100f, minute(9, 7)))
        assertEquals(1440, Moves.snapEnd(1500f, minute(9)))
        assertEquals(1440, Moves.snapEnd(0f, minute(23, 50)))
    }

    @Test
    fun aDraggedEndChangesOnlyTheEnd() {
        val occ = only(meeting, "2026-11-24")
        val text = end(meeting, occ, Scope.ALL, "2026-11-24", minute(12, 15))
        assertTrue(text, text.contains("DTSTART;TZID=Australia/Sydney:20261124T090000\r\n"))
        assertTrue(text, text.contains("DTEND;TZID=Australia/Sydney:20261124T121500\r\n"))
        // To midnight: the next day's 00:00, still a one-day event.
        val late = end(meeting, occ, Scope.ALL, "2026-11-24", 1440)
        assertTrue(late, late.contains("DTEND;TZID=Australia/Sydney:20261125T000000\r\n"))
        assertEquals(d("2026-11-24"), only(late, "2026-11-24").lastDay)
    }

    @Test
    fun aDraggedEndIsWrittenInTheEventsZone() {
        // 09:00 to 10:00 in Hanoi, 13:00 to 14:00 on a phone in Sydney, dragged to 15:30 there.
        val call = ics(vevent("UID:h-1", "SUMMARY:Call", "DTSTART;TZID=Asia/Ho_Chi_Minh:20261124T090000", "DTEND;TZID=Asia/Ho_Chi_Minh:20261124T100000"))
        val text = end(call, only(call, "2026-11-24"), Scope.ALL, "2026-11-24", minute(15, 30))
        assertTrue(text, text.contains("DTSTART;TZID=Asia/Ho_Chi_Minh:20261124T090000\r\n"))
        assertTrue(text, text.contains("DTEND;TZID=Asia/Ho_Chi_Minh:20261124T113000\r\n"))
        // UTC stays UTC.
        val utc = ics(vevent("UID:z-1", "SUMMARY:Launch", "DTSTART:20261124T010000Z", "DTEND:20261124T020000Z"))
        val z = end(utc, only(utc, "2026-11-24"), Scope.ALL, "2026-11-24", minute(14))
        assertTrue(z, z.contains("DTEND:20261124T030000Z\r\n"))
    }

    @Test
    fun anOvernightEventsEndIsDraggedOnItsLastDay() {
        val late = ics(vevent("UID:l-1", "SUMMARY:Gig", "DTSTART;TZID=Australia/Sydney:20261124T220000", "DTEND;TZID=Australia/Sydney:20261125T020000"))
        val occ = expand(late, "2026-11-25", "2026-11-25", sydney).single()
        assertEquals(listOf("2026-11-24T22:00 330"), lasts(end(late, occ, Scope.ALL, "2026-11-25", minute(3, 30)), "2026-11-24"))
    }

    @Test
    fun aDraggedEndOnASummerTimeDayGoesByTheClock() {
        // Forward on 4 October 2026: 01:00 to 04:00 is two hours, and 02:30 is read as 03:30.
        val early = ics(vevent("UID:e-1", "SUMMARY:Market", "DTSTART;TZID=Australia/Sydney:20261004T010000", "DTEND;TZID=Australia/Sydney:20261004T013000"))
        val occ = only(early, "2026-10-04")
        assertEquals(listOf("2026-10-04T01:00 120"), lasts(end(early, occ, Scope.ALL, "2026-10-04", minute(4)), "2026-10-04"))
        assertEquals(listOf("2026-10-04T01:00 90"), lasts(end(early, occ, Scope.ALL, "2026-10-04", minute(2, 30)), "2026-10-04"))
        // Back on 5 April 2026: 02:00 to 03:00 comes twice. An event at the second 02:15 ends at
        // the second 02:45, not at the first, which is before it.
        val second = ics(vevent("UID:b-2", "SUMMARY:Baker", "DTSTART:20260404T161500Z", "DTEND:20260404T170000Z"))
        val o = only(second, "2026-04-05")
        assertEquals(minute(2, 15), ClockMinutes.ofDay(o.start.atZone(sydney), o.firstDay))
        val text = end(second, o, Scope.ALL, "2026-04-05", minute(2, 45))
        assertTrue(text, text.contains("DTEND:20260404T164500Z\r\n"))
        // One that starts at the first 02:45 and is dragged to 02:15: the later 02:15.
        val first = ics(vevent("UID:b-3", "SUMMARY:Baker", "DTSTART:20260404T154500Z", "DTEND:20260404T170000Z"))
        val back = end(first, only(first, "2026-04-05"), Scope.ALL, "2026-04-05", minute(2, 15))
        assertTrue(back, back.contains("DTEND:20260404T161500Z\r\n"))
    }

    @Test
    fun aDraggedEndOfASeriesIsOneDatesTheRestsOrAll() {
        val occ = only(mondays, "2026-11-16")
        assertEquals(
            listOf("2026-11-02T09:00 30", "2026-11-09T09:00 30", "2026-11-16T09:00 120", "2026-11-23T09:00 30", "2026-11-30T09:00 30"),
            lasts(end(mondays, occ, Scope.THIS, "2026-11-16", minute(11)), "2026-11-01", "2026-12-06"),
        )
        assertEquals(
            listOf("2026-11-02T09:00 120", "2026-11-09T09:00 120", "2026-11-16T09:00 120", "2026-11-23T09:00 120", "2026-11-30T09:00 120"),
            lasts(end(mondays, occ, Scope.ALL, "2026-11-16", minute(11)), "2026-11-01", "2026-12-06"),
        )
        val draft = Moves.end(Edits.draftOf(ParsedResource.parse(mondays, sydney), occ, sydney), occ, sydney, d("2026-11-16"), minute(11))
        val (before, after) = Edits.split(mondays, occ, draft, "s-2", now)!!
        assertEquals(listOf("2026-11-02T09:00 30", "2026-11-09T09:00 30"), lasts(before, "2026-11-01", "2026-12-06"))
        assertEquals(listOf("2026-11-16T09:00 120", "2026-11-23T09:00 120", "2026-11-30T09:00 120"), lasts(after, "2026-11-01", "2026-12-06"))
    }

    // ---- between the all-day strip and the hours ----

    private val defaults = Reminders.Defaults(timed = 10, allDay = 900)

    private fun alarms(text: String, day: String) = only(text, day).reminders?.map { it.minutesBefore }

    private fun alarm(before: String) = arrayOf("BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:Reminder", "TRIGGER:-$before", "END:VALARM")

    @Test
    fun anAllDayEventDroppedOnTheHoursTakesTheDefaultLength() {
        val trip = ics(vevent("UID:t-1", "SUMMARY:Trip", "DTSTART;VALUE=DATE:20261124", "DTEND;VALUE=DATE:20261127", *alarm("PT12H")))
        val occ = expand(trip, "2026-11-25", "2026-11-25", sydney).single()
        val text = drop(trip, occ, Scope.ALL) { Moves.toTimed(it, sydney, d("2026-11-26"), minute(14, 15), 45, defaults) }
        assertTrue(text, text.contains("DTSTART;TZID=Australia/Sydney:20261126T141500\r\n"))
        assertTrue(text, text.contains("DTEND;TZID=Australia/Sydney:20261126T150000\r\n"))
        assertEquals(listOf(10), alarms(text, "2026-11-26"))
        assertEquals(emptyList<Occurrence>(), expand(text, "2026-11-24", "2026-11-25", sydney))
        // At 23:45 it runs over midnight; at a time the clocks skip it starts after the change.
        assertEquals(listOf("2026-11-26T23:45 45"), lasts(drop(trip, occ, Scope.ALL) { Moves.toTimed(it, sydney, d("2026-11-26"), minute(23, 45), 45, defaults) }, "2026-11-26"))
        assertEquals(listOf("2026-10-04T03:30 45"), lasts(drop(trip, occ, Scope.ALL) { Moves.toTimed(it, sydney, d("2026-10-04"), minute(2, 30), 45, defaults) }, "2026-10-04"))
    }

    @Test
    fun aTimedEventDroppedOnTheStripTakesTheDayItIsDroppedOn() {
        val lunch = ics(vevent("UID:m-2", "SUMMARY:Lunch", "DTSTART;TZID=Australia/Sydney:20261124T120000", "DTEND;TZID=Australia/Sydney:20261124T130000", *alarm("PT15M")))
        val occ = only(lunch, "2026-11-24")
        val text = drop(lunch, occ, Scope.ALL) { Moves.toAllDay(it, occ, d("2026-11-24"), d("2026-11-26"), defaults) }
        assertTrue(text, text.contains("DTSTART;VALUE=DATE:20261126\r\n"))
        assertTrue(text, text.contains("DTEND;VALUE=DATE:20261127\r\n"))
        // 09:00 the day before, not 23:45.
        assertEquals(listOf(900), alarms(text, "2026-11-26"))
    }

    @Test
    fun aNightIsOneDayOfTheStripAndALongerEventAsManyAsItCovered() {
        val gig = ics(vevent("UID:l-1", "SUMMARY:Gig", "DTSTART;TZID=Australia/Sydney:20261124T220000", "DTEND;TZID=Australia/Sydney:20261125T020000"))
        val g = expand(gig, "2026-11-25", "2026-11-25", sydney).single()
        // By its second day's part, straight up.
        assertEquals(d("2026-11-25") to d("2026-11-25"), Moves.allDaySpan(g, d("2026-11-25"), d("2026-11-25")))
        val fair = ics(vevent("UID:f-1", "SUMMARY:Fair", "DTSTART;TZID=Australia/Sydney:20261124T180000", "DTEND;TZID=Australia/Sydney:20261126T120000"))
        val f = expand(fair, "2026-11-25", "2026-11-25", sydney).single()
        assertEquals(d("2026-11-25") to d("2026-11-27"), Moves.allDaySpan(f, d("2026-11-25"), d("2026-11-26")))
        val text = drop(fair, f, Scope.ALL) { Moves.toAllDay(it, f, d("2026-11-25"), d("2026-11-26"), defaults) }
        assertTrue(text, text.contains("DTSTART;VALUE=DATE:20261125\r\n") && text.contains("DTEND;VALUE=DATE:20261128\r\n"))
    }

    @Test
    fun anEventFromAnotherZoneTakesTheDayItShowsOn() {
        // 23:00 on Monday in Hanoi is 03:00 on Tuesday in Sydney: up from Tuesday, it is Tuesday's.
        val call = ics(vevent("UID:h-2", "SUMMARY:Call", "RRULE:FREQ=WEEKLY;BYDAY=MO;COUNT=3", "DTSTART;TZID=Asia/Ho_Chi_Minh:20261123T230000", "DTEND;TZID=Asia/Ho_Chi_Minh:20261123T233000"))
        val occ = expand(call, "2026-12-01", "2026-12-01", sydney).single()
        val text = drop(call, occ, Scope.ALL) { Moves.toAllDay(it, occ, d("2026-12-01"), d("2026-12-01"), defaults) }
        assertTrue(text, text.contains("BYDAY=TU"))
        assertEquals(listOf(d("2026-11-24"), d("2026-12-01"), d("2026-12-08")), expand(text, "2026-11-01", "2026-12-31", sydney).map { it.firstDay })
    }

    @Test
    fun oneDateOrAllOfASeriesChangesKind() {
        val bins = ics(vevent("UID:b-1", "SUMMARY:Bins", "RRULE:FREQ=WEEKLY;UNTIL=20261123", "EXDATE;VALUE=DATE:20261116", "DTSTART;VALUE=DATE:20261102", "DTEND;VALUE=DATE:20261103"))
        val occ = expand(bins, "2026-11-09", "2026-11-09", sydney).single()
        val one = drop(bins, occ, Scope.THIS) { Moves.toTimed(it, sydney, d("2026-11-09"), minute(19), 30, defaults) }
        assertEquals(listOf(true to "2026-11-02T00:00", false to "2026-11-09T19:00", true to "2026-11-23T00:00"), expand(one, "2026-11-01", "2026-12-31", sydney).map { it.allDay to it.start.atZone(sydney).toLocalDateTime().toString() })
        // All of them a day later: the same dates are out, and it still ends on its last one.
        val all = drop(bins, occ, Scope.ALL) { Moves.toTimed(it, sydney, d("2026-11-10"), minute(19), 30, defaults) }
        assertEquals(listOf("2026-11-03T19:00 30", "2026-11-10T19:00 30", "2026-11-24T19:00 30"), lasts(all, "2026-11-01", "2026-12-31"))
        // And back up to the strip.
        val t = only(all, "2026-11-10")
        val back = drop(all, t, Scope.ALL) { Moves.toAllDay(it, t, d("2026-11-10"), d("2026-11-09"), defaults) }
        assertEquals(listOf(d("2026-11-02"), d("2026-11-09"), d("2026-11-23")), expand(back, "2026-11-01", "2026-12-31", sydney).map { it.firstDay })
    }

    @Test
    fun remindersBecomeTheNewKinds() {
        fun kind(allDay: Boolean, vararg m: Int, with: Reminders.Defaults = defaults) = Reminders.forKind(m.map { EventReminder(it) }, allDay, with)!!.map { it.minutesBefore }
        // Up to a day ahead: the all-day default, once. Further ahead stays that many days ahead.
        assertEquals(listOf(900), kind(true, 0, 15, 1440))
        assertEquals(listOf(900, 900 + 1440, 900 + 6 * 1440), kind(true, 15, 2880, 10080))
        // Midnight, noon or 09:00 the day before: the timed default. Two days and a week before stay so.
        assertEquals(listOf(10), kind(false, 0, 720, 900))
        assertEquals(listOf(10, 2880, 10080), kind(false, 900, 2340, 9540))
        // An event that rings goes on ringing where new events don't: One Calendar's defaults.
        assertEquals(listOf(720), kind(true, 15, with = Reminders.Defaults(null, null)))
        assertEquals(listOf(15), kind(false, 720, with = Reminders.Defaults(null, null)))
        // None stays none.
        assertEquals(null, Reminders.forKind(null, true, defaults))
        assertEquals(emptyList<Int>(), kind(true))
    }

    // ---- to another day of the month ----

    @Test
    fun anEventDraggedInTheMonthKeepsItsTimeAndLength() {
        fun days(text: String, occ: Occurrence, scope: Scope, n: Long) = drop(text, occ, scope) { Moves.days(it, occ, sydney, n) }
        assertEquals(listOf("2026-11-20T09:00 90"), lasts(days(meeting, only(meeting, "2026-11-24"), Scope.ALL, -4), "2026-11-20"))
        // Over the summer-time change, the same time on the clock; off the quarter hours too.
        val odd = ics(vevent("UID:o-1", "SUMMARY:Train", "DTSTART;TZID=Australia/Sydney:20261001T220700", "DTEND;TZID=Australia/Sydney:20261002T010700"))
        val o = expand(odd, "2026-10-01", "2026-10-01", sydney).single()
        assertEquals(listOf("2026-10-06T22:07 180"), lasts(days(odd, o, Scope.ALL, 5), "2026-10-06"))
        // One from another zone lands on the day it was dropped on, in its own zone's time.
        val call = ics(vevent("UID:h-3", "SUMMARY:Call", "DTSTART;TZID=Asia/Ho_Chi_Minh:20260929T203000", "DTEND;TZID=Asia/Ho_Chi_Minh:20260929T210000"))
        val c = expand(call, "2026-09-29", "2026-09-29", sydney).single()
        val moved = days(call, c, Scope.ALL, 7)
        assertEquals(listOf("2026-10-06T23:30 30"), lasts(moved, "2026-10-06"))
        assertTrue(moved, moved.contains("DTSTART;TZID=Asia/Ho_Chi_Minh:20261006T193000\r\n"))
        // One date of a series, and an all-day event.
        assertEquals(
            listOf("2026-11-02T09:00", "2026-11-11T09:00", "2026-11-16T09:00", "2026-11-23T09:00", "2026-11-30T09:00"),
            starts(days(mondays, only(mondays, "2026-11-09"), Scope.THIS, 2), "2026-11-01", "2026-12-06"),
        )
        val trip = ics(vevent("UID:t-1", "SUMMARY:Trip", "DTSTART;VALUE=DATE:20261124", "DTEND;VALUE=DATE:20261126"))
        val t = expand(trip, "2026-11-24", "2026-11-24", sydney).single()
        assertEquals(listOf(d("2026-12-01") to d("2026-12-02")), expand(days(trip, t, Scope.ALL, 7), "2026-11-20", "2026-12-31", sydney).map { it.firstDay to it.lastDay })
    }

    @Test
    fun aStartSnapsToTheQuarterHourBetweenMidnightAndTheEnd() {
        assertEquals(minute(8, 30), Moves.snapStart(517f, minute(10)))
        assertEquals(minute(9, 45), Moves.snapStart(700f, minute(10)))
        assertEquals(0, Moves.snapStart(-40f, minute(10)))
        // An end off the grid: the quarter at least a quarter hour before it.
        assertEquals(minute(9, 30), Moves.snapStart(700f, minute(9, 50)))
        assertEquals(minute(23, 45), Moves.snapStart(1500f, 1440))
    }

    @Test
    fun pickedHoursRunFromTheEarlierEndToTheLaterAndHoldTheQuarterHeld() {
        assertEquals(minute(10) to minute(11, 30), Moves.pick(minute(10), 688f))
        assertEquals(minute(9) to minute(10, 15), Moves.pick(minute(10), 545f))
        assertEquals(minute(10) to minute(10, 15), Moves.pick(minute(10), 604f))
        assertEquals(minute(9, 45) to minute(10, 15), Moves.pick(minute(10), 590f))
        assertEquals(minute(23, 45) to 1440, Moves.pick(minute(23, 45), 2000f))
        assertEquals(0 to minute(0, 15), Moves.pick(0, -100f))
        assertEquals(minute(10, 15), Moves.quarter(616.5f))
        assertEquals(minute(23, 45), Moves.quarter(1500f))
    }

    @Test
    fun aDraggedStartChangesOnlyTheStart() {
        val occ = only(meeting, "2026-11-24")
        val draft = Edits.draftOf(ParsedResource(ICalParser.parse(meeting), sydney), occ, sydney)
        val moved = Moves.start(draft, occ, sydney, d("2026-11-24"), minute(7, 45))
        assertEquals(java.time.LocalTime.of(7, 45), moved.startTime)
        assertEquals(draft.endDate to draft.endTime, moved.endDate to moved.endTime)
    }

    @Test
    fun aBareCopyKeepsTheTitleAndALengthThatFitsTheDay() {
        val zone = sydney
        val full = EventDraft("Shift", false, d("2026-11-24"), java.time.LocalTime.of(22, 10), d("2026-11-25"), java.time.LocalTime.of(6, 0), zone, rrule = "FREQ=DAILY", reminders = listOf(EventReminder(30)), location = "Depot", notes = "Keys", color = 1)
        val copy = Moves.bareCopy(full, zone)
        assertEquals(EventDraft("Shift", false, d("2026-11-24"), java.time.LocalTime.of(22, 10), d("2026-11-24"), java.time.LocalTime.of(23, 55), zone), copy)
        // One that fits stays as long; one starting at 23:50 is a quarter hour, past midnight.
        val short = full.copy(endDate = d("2026-11-24"), endTime = java.time.LocalTime.of(23, 0))
        assertEquals(java.time.LocalTime.of(23, 0), Moves.bareCopy(short, zone).endTime)
        val late = Moves.bareCopy(full.copy(startTime = java.time.LocalTime.of(23, 50)), zone)
        assertEquals(d("2026-11-25") to java.time.LocalTime.of(0, 5), late.endDate to late.endTime)
    }
}
