package com.xern.xrncal.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun d(s: String) = LocalDate.parse(s)

/** The month grid, the list and the time grid: where each event goes on screen. */
class LayoutsTest {
    private val utc = ZoneOffset.UTC

    private fun allDay(title: String, first: String, last: String = first, id: String = title) =
        occurrence(d(first).atStartOfDay(utc).toInstant(), d(last).plusDays(1).atStartOfDay(utc).toInstant(), d(first), title, allDay = true, lastDay = d(last), id = id)

    private fun timed(title: String, day: String, from: String, to: String, id: String = title) =
        occurrence(Instant.parse("${day}T${from}:00Z"), Instant.parse("${day}T${to}:00Z"), d(day), title, id = id)

    @Test
    fun aMonthStartsInTheWeekOfItsFirstDayWhicheverDayStartsTheWeek() {
        val mon = MonthLayout.weeks(YearMonth.of(2026, 11), DayOfWeek.MONDAY)
        assertEquals(6, mon.size)
        assertEquals(d("2026-10-26"), mon.first().first())
        assertEquals(d("2026-12-06"), mon.last().last())
        val sun = MonthLayout.weeks(YearMonth.of(2026, 11), DayOfWeek.SUNDAY)
        assertEquals(d("2026-11-01"), sun.first().first())
        // Only the rows the month needs, when asked.
        assertEquals(5, MonthLayout.weeks(YearMonth.of(2026, 11), DayOfWeek.SUNDAY, rows = null).size)
        assertEquals(4, MonthLayout.weeks(YearMonth.of(2026, 2), DayOfWeek.SUNDAY, rows = null).size)
    }

    private val week = (23..29).map { d("2026-11-$it") }

    @Test
    fun aSpanIsOneBarAcrossItsDaysOnTheTopLine() {
        val trip = allDay("Trip", "2026-11-25", "2026-11-28")
        val lunch = timed("Lunch", "2026-11-25", "05:00", "06:00")
        val w = MonthLayout.week(week, listOf(lunch, trip), lanes = 3)
        val bar = w.bars.single { it.occurrence.title == "Trip" }
        assertEquals(Triple(2, 5, 0), Triple(bar.from, bar.to, bar.lane))
        assertEquals(1, w.bars.single { it.occurrence.title == "Lunch" }.lane)
    }

    @Test
    fun aSpanOverTheWeekEndContinuesOnTheNextRow() {
        val trip = allDay("Trip", "2026-11-28", "2026-12-02")
        val first = MonthLayout.week(week, listOf(trip), 3).bars.single()
        assertEquals(5 to 6, first.from to first.to)
        assertTrue(first.continuesAfter)
        val next = MonthLayout.week((30..36).map { d("2026-11-01").plusDays(it - 1L) }, listOf(trip), 3).bars.single()
        assertEquals(0 to 2, next.from to next.to)
        assertTrue(next.continuesBefore)
    }

    @Test
    fun aMonthCellFillsWithOneLineChipsAsOneCalendarDoes() {
        // The owner's phone: a 126 dp row under a 22 dp day number, 18 dp chips 2 dp apart.
        assertEquals(5, MonthLayout.lanes(126f, 22f, 18f, 2f))
        assertEquals(4, MonthLayout.lanes(100f, 22f, 18f, 2f))
        assertEquals(1, MonthLayout.lanes(20f, 22f, 18f, 2f))
        // Seven events on a day of five lines: five chips, and "+2" beside the number.
        val seven = (1..7).map { timed("E$it", "2026-11-24", "0$it:00", "0$it:30") }
        val w = MonthLayout.week(week, seven, lanes = 5)
        assertEquals(5, w.bars.size)
        assertEquals(listOf(0, 2, 0, 0, 0, 0, 0), w.more)
        assertEquals((1..5).map { "E$it" }, w.bars.sortedBy { it.lane }.map { it.occurrence.title })
    }

    @Test
    fun aFullDayCanKeepItsLastLineForTheCountOfTheRest() {
        val many = (1..5).map { timed("E$it", "2026-11-24", "0$it:00", "0$it:30") }
        val w = MonthLayout.week(week, many, lanes = 3, keepLineForMore = true)
        assertEquals(2, w.bars.size)
        assertEquals(listOf(0, 3, 0, 0, 0, 0, 0), w.more)
        assertEquals(listOf(0, 2, 0, 0, 0, 0, 0), MonthLayout.week(week, many, lanes = 3).more)
        // A day with as many as fit shows them all.
        val three = MonthLayout.week(week, many.take(3), lanes = 3)
        assertEquals(3, three.bars.size)
        assertEquals(List(7) { 0 }, three.more)
    }

    @Test
    fun aSpanKeepsItsTopLineOnABusyDay() {
        val trip = allDay("Trip", "2026-11-23", "2026-11-25")
        val busy = (1..4).map { timed("E$it", "2026-11-24", "0$it:00", "0$it:30") }
        val w = MonthLayout.week(week, busy + trip, lanes = 3)
        val trips = w.bars.filter { it.occurrence.title == "Trip" }.map { it.from to it.to }
        assertEquals(listOf(0 to 2), trips)
        assertEquals(2, w.more[1])
    }

    // The day and week grids' all-day area, as the phone draws it: 22 dp rows 2 dp apart.
    private val lane = 22f
    private val gap = 2f

    @Test
    fun aCrowdedWeekStripShutsAtThreeLinesWithPlusNOnTheDaysThatHaveMore() {
        // Twelve all-day events on the Tuesday and one on the Thursday: up to 1.4.0 the strip
        // stood ten lines tall over the hours.
        val twelve = (1..12).map { allDay("Holiday %02d".format(it), "2026-11-24") }
        val thursday = allDay("Off", "2026-11-26")
        val shut = DayLayout.allDayStrip(week, twelve + thursday, open = false)
        assertTrue(shut.folds)
        assertEquals(DayLayout.AllDayArea(rows = 3, shown = 3, scrolls = false), shut.area)
        assertEquals(3 * lane + 2 * gap, shut.area.height(lane, gap), 0f)
        // The Tuesday: its first two, and "+10" on the third line; the Thursday has room for its one.
        assertEquals(listOf("Holiday 01", "Holiday 02"), shut.bars.filter { it.from == 1 }.sortedBy { it.lane }.map { it.occurrence.title })
        assertEquals(listOf(0, 10, 0, 0, 0, 0, 0), shut.more)
        assertEquals(2, shut.moreLane)
        assertEquals(listOf("Off"), shut.bars.filter { it.from == 3 }.map { it.occurrence.title })
    }

    @Test
    fun anOpenedStripShowsEveryLineUpToEightAndScrollsTheRest() {
        val twelve = (1..12).map { allDay("Holiday %02d".format(it), "2026-11-24") }
        val open = DayLayout.allDayStrip(week, twelve, open = true)
        assertTrue(open.folds)
        assertEquals(12, open.bars.size)
        assertEquals(List(7) { 0 }, open.more)
        assertEquals((0 until 12).toList(), open.bars.map { it.lane }.sorted())
        assertEquals(DayLayout.AllDayArea(rows = 12, shown = 8, scrolls = true), open.area)
        // Eight lines on screen, the ninth cut through so that it shows there's more.
        assertEquals(8 * lane + 7 * gap + gap + lane / 2, open.area.height(lane, gap), 0f)
        // All twelve are there to scroll to.
        assertEquals(12 * lane + 11 * gap, open.area.contentHeight(lane, gap), 0f)
        // Five lines open fit without a scroll.
        assertEquals(DayLayout.AllDayArea(rows = 5, shown = 5, scrolls = false), DayLayout.allDayStrip(week, twelve.take(5), open = true).area)
    }

    @Test
    fun aStripOfThreeLinesOrFewerNeitherFoldsNorCounts() {
        val three = (1..3).map { allDay("Holiday $it", "2026-11-24") }
        for (open in listOf(false, true)) {
            val strip = DayLayout.allDayStrip(week, three, open)
            assertFalse(strip.folds)
            assertEquals(3, strip.bars.size)
            assertEquals(List(7) { 0 }, strip.more)
            assertEquals(DayLayout.AllDayArea(rows = 3, shown = 3, scrolls = false), strip.area)
        }
        assertEquals(DayLayout.AllDayArea(rows = 0, shown = 0, scrolls = false), DayLayout.allDayStrip(week, emptyList(), open = false).area)
        assertEquals(0f, DayLayout.allDayStrip(week, emptyList(), open = false).area.height(lane, gap), 0f)
    }

    @Test
    fun aSpanOnTheThirdLineIsCutOnlyOnTheCrowdedDay() {
        // Longest first: Monday to Friday on the top line, Monday to Wednesday under it, Tuesday to
        // Thursday on the third, and two days off on the Wednesday on lines four and five.
        val term = allDay("Term", "2026-11-23", "2026-11-27")
        val trip = allDay("Trip", "2026-11-23", "2026-11-25")
        val visit = allDay("Visit", "2026-11-24", "2026-11-26")
        val off = listOf(allDay("Off", "2026-11-25"), allDay("Off too", "2026-11-25"))
        val shut = DayLayout.allDayStrip(week, listOf(term, trip, visit) + off, open = false)
        val visits = shut.bars.filter { it.occurrence.title == "Visit" }
        assertEquals(listOf(1 to 1, 3 to 3), visits.map { it.from to it.to })
        assertTrue(visits[0].continuesAfter)
        assertTrue(visits[1].continuesBefore)
        // The Wednesday: Term and Trip, then "+3" (Visit and the two days off).
        assertEquals(listOf(0, 0, 3, 0, 0, 0, 0), shut.more)
        assertEquals(listOf("Term", "Trip"), shut.bars.filter { 2 in it.from..it.to }.sortedBy { it.lane }.map { it.occurrence.title })
    }

    @Test
    fun aWeeksAllDayRowsCountItsLinesNotItsEvents() {
        // A trip across Monday to Wednesday and two days off on Thursday and Friday share the top
        // line; three more on the Tuesday stack under the trip.
        val trip = allDay("Trip", "2026-11-23", "2026-11-25")
        val off = listOf(allDay("Off", "2026-11-26"), allDay("Off too", "2026-11-27"))
        val tuesday = (1..3).map { allDay("T$it", "2026-11-24") }
        val w = DayLayout.allDayWeek(week, listOf(trip) + off + tuesday)
        assertEquals(6, w.bars.size)
        assertEquals(4, DayLayout.rows(w))
        assertEquals(listOf(0 to 2), w.bars.filter { it.occurrence.title == "Trip" }.map { it.from to it.to })
        // Timed events stay on the hours.
        assertEquals(0, DayLayout.rows(DayLayout.allDayWeek(week, listOf(timed("Lunch", "2026-11-24", "05:00", "06:00")))))
    }

    @Test
    fun theDayViewsStripShutsAtThreeLinesToo() {
        val day = listOf(d("2026-11-24"))
        val five = (1..5).map { allDay("Holiday $it", "2026-11-24") }
        val trip = allDay("Trip", "2026-11-20", "2026-11-30")
        val shut = DayLayout.allDayStrip(day, five + trip, open = false)
        // The trip that runs through the day first, then the first of the day's own; "+4" under them.
        assertEquals(listOf("Trip", "Holiday 1"), shut.bars.sortedBy { it.lane }.map { it.occurrence.title })
        assertTrue(shut.bars.all { it.from == 0 && it.to == 0 })
        assertEquals(listOf(4), shut.more)
        assertEquals(DayLayout.AllDayArea(rows = 6, shown = 6, scrolls = false), DayLayout.allDayStrip(day, five + trip, open = true).area)
        assertEquals(DayLayout.AllDayArea(rows = 3, shown = 3, scrolls = false), shut.area)
    }

    @Test
    fun theListGroupsEachEventUnderEveryDayItCoversLeavingOutEmptyDays() {
        val trip = allDay("Trip", "2026-11-25", "2026-11-26")
        val lunch = timed("Lunch", "2026-11-25", "05:00", "06:00")
        val call = timed("Call", "2026-11-28", "09:00", "09:30")
        val days = Agenda.group(listOf(call, lunch, trip), d("2026-11-23"), d("2026-12-06"))
        assertEquals(listOf(d("2026-11-25"), d("2026-11-26"), d("2026-11-28")), days.map { it.date })
        assertEquals(listOf("Trip", "Lunch"), days[0].items.map { it.title })
        assertEquals(listOf("Trip"), days[1].items.map { it.title })
    }

    @Test
    fun overlappingEventsSitSideBySide() {
        val a = timed("A", "2026-11-24", "09:00", "10:00")
        val b = timed("B", "2026-11-24", "09:30", "11:00")
        val c = timed("C", "2026-11-24", "10:00", "10:30")
        val e = timed("E", "2026-11-24", "12:00", "12:10")
        val placed = DayLayout.day(d("2026-11-24"), listOf(a, b, c, e), utc).associateBy { it.occurrence.title }
        assertEquals(0 to 2, placed.getValue("A").column to placed.getValue("A").columns)
        assertEquals(1 to 2, placed.getValue("B").column to placed.getValue("B").columns)
        assertEquals(0 to 2, placed.getValue("C").column to placed.getValue("C").columns)
        assertEquals(0 to 1, placed.getValue("E").column to placed.getValue("E").columns)
        // Ten minutes is drawn as half an hour, to be tapped.
        assertEquals(12 * 60 + DayLayout.MIN_MINUTES, placed.getValue("E").endMin)
    }

    @Test
    fun anEventRunningPastMidnightIsOnBothDaysGrids() {
        val night = occurrence(Instant.parse("2026-11-24T22:00:00Z"), Instant.parse("2026-11-25T02:00:00Z"), d("2026-11-24"), "Night", lastDay = d("2026-11-25"))
        assertEquals(22 * 60 to 24 * 60, DayLayout.day(d("2026-11-24"), listOf(night), utc).single().let { it.startMin to it.endMin })
        assertEquals(0 to 2 * 60, DayLayout.day(d("2026-11-25"), listOf(night), utc).single().let { it.startMin to it.endMin })
    }

    @Test
    fun theDayAndWeekGridsOpenAtTheDaysStartEvenWhenTheFirstLayoutIsShort() {
        val eight = 8 * 112 // 08:00 at a Medium hour of 112 px
        // The first layout's range was short: the grid can only go as far as it allows...
        assertEquals(450, DayLayout.openAt(max = 450, value = 0, placed = null, target = eight))
        // ...and when the real range comes, it goes on to 08:00, nothing having moved it.
        assertEquals(eight, DayLayout.openAt(max = 1_900, value = 450, placed = 450, target = eight))
        // Once the owner has scrolled, a later change of range leaves it where they put it.
        assertNull(DayLayout.openAt(max = 2_000, value = 300, placed = eight, target = eight))
        // No range yet: nothing to do.
        assertNull(DayLayout.openAt(max = 0, value = 0, placed = null, target = eight))
    }

    @Test
    fun theGridHasRoomBelowMidnightSoTheDaysStartCanReachTheTop() {
        // The owner's phone: a grid about 750 dp tall, Medium hours, the day starting at 08:00.
        val viewport = 750f
        // Before: 40 dp hours and nothing below midnight. The grid could scroll 210 dp, which put
        // about 05:15 at the top with midnight at the bottom, not 08:00.
        assertTrue(24 * 40f - viewport < 8 * 40f)
        // Now: room below midnight lets 08:00 reach the top whatever the screen's height.
        for (hour in listOf(30f, 45f, 56f)) {
            val max = 24 * hour + DayLayout.roomBelow(viewport, hour, 8) - viewport
            assertTrue("hour $hour", max >= 8 * hour)
        }
        // A grid shorter than the rest of the day needs no room.
        assertEquals(0f, DayLayout.roomBelow(500f, 45f, 8), 0f)
    }
}

/** clock-minutes.test.ts: an event on the grid of a day the clocks change. */
class GridOnClockChangeDaysTest {
    private val sydney = ZoneId.of("Australia/Sydney")
    private val spring = d("2026-10-04")
    private val fall = d("2027-04-04")

    private fun at(date: LocalDate, h: Int, m: Int = 0) = ZonedDateTime.of(date.atTime(h, m), sydney)

    @Test
    fun anEventIsDrawnAt1700OnBothChangeDays() {
        for (day in listOf(spring, fall)) {
            val o = occurrence(at(day, 17).toInstant(), at(day, 21, 30).toInstant(), day)
            val placed = DayLayout.day(day, listOf(o), sydney).single()
            assertEquals(17 * 60 to 21 * 60 + 30, placed.startMin to placed.endMin)
        }
    }

    @Test
    fun anEventEndingAtMidnightRunsToTheBottom() {
        val o = occurrence(at(spring, 22).toInstant(), spring.plusDays(1).atStartOfDay(sydney).toInstant(), spring)
        val placed = DayLayout.day(spring, listOf(o), sydney).single()
        assertEquals(22 * 60 to 24 * 60, placed.startMin to placed.endMin)
    }
}

internal fun occurrence(
    start: java.time.Instant,
    end: java.time.Instant,
    day: LocalDate,
    title: String = "Pizza",
    allDay: Boolean = false,
    lastDay: LocalDate = day,
    id: String = "r1",
) = Occurrence(id, "c1", "u-$id", null, title, "", "", allDay, start, end, day, lastDay, false, false, null)
