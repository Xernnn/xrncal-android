package com.xern.xrncal.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the agenda and month widgets show. */
class WidgetDataTest {
    private val utc = ZoneOffset.UTC
    private val today = LocalDate.parse("2026-11-26") // a Thursday, lunar 18/10
    private val now = Instant.parse("2026-11-26T12:00:00Z")
    private val h24: (LocalTime) -> String = { "%02d:%02d".format(it.hour, it.minute) }

    private fun timed(title: String, day: String, from: String, to: String, cal: String = "work", place: String = "", toDay: String = day) =
        occurrence(Instant.parse("${day}T$from:00Z"), Instant.parse("${toDay}T$to:00Z"), LocalDate.parse(day), title, lastDay = LocalDate.parse(toDay))
            .copy(calendarId = cal, resourceId = title, location = place)

    private fun allDay(title: String, first: String, last: String = first, cal: String = "home") =
        occurrence(LocalDate.parse(first).atStartOfDay(utc).toInstant(), LocalDate.parse(last).plusDays(1).atStartOfDay(utc).toInstant(), LocalDate.parse(first), title, allDay = true, lastDay = LocalDate.parse(last)).copy(calendarId = cal, resourceId = title)

    private fun agenda(list: List<Occurrence>, at: Instant = now, hidden: Set<String> = emptySet(), maxRows: Int = WidgetData.AGENDA_ROWS) =
        WidgetData.agenda(list, at.atZone(utc).toLocalDate(), at, utc, hidden, h24, maxRows = maxRows)

    /** The days as `2026-11-26: Gym, Pay rent`. */
    private fun days(view: WidgetData.AgendaView) = view.days.map { d -> "${d.date}: " + d.chips.joinToString { it.title } }

    @Test
    fun theNextEventStaysOnItsDayWithTheRest() {
        val list = listOf(
            allDay("Pay rent", "2026-11-26"),
            timed("Team standup", "2026-11-26", "09:00", "09:30"), // over at noon
            timed("Gym", "2026-11-26", "17:30", "18:30"),
            timed("Design review", "2026-11-26", "14:00", "15:00", place = "Room 4"),
            timed("Movie night", "2026-11-28", "19:00", "22:00"),
        )
        val view = agenda(list)
        assertEquals(listOf("2026-11-26: Pay rent, Design review, Gym", "2026-11-28: Movie night"), days(view))
        assertEquals("14:00 – 15:00 · Room 4", view.days.first().chips[1].time)
    }

    @Test
    fun anEventOnNowStaysUntilItEnds() {
        val list = listOf(timed("Lunch with Sam", "2026-11-26", "11:30", "12:30"), timed("Design review", "2026-11-26", "12:15", "13:00"))
        val view = agenda(list)
        assertEquals(listOf("2026-11-26: Lunch with Sam, Design review"), days(view))
        // The lunch leaves the list when it ends.
        assertEquals(Instant.parse("2026-11-26T12:30:00Z"), WidgetData.nextRedraw(view, now))
        assertEquals(listOf("2026-11-26: Design review"), days(agenda(list, Instant.parse("2026-11-26T12:30:00Z"))))
    }

    @Test
    fun hiddenCalendarsAreLeftOut() {
        val list = listOf(allDay("Trip", "2026-11-26", "2026-11-28"), timed("Private", "2026-11-26", "13:00", "14:00", cal = "hidden"))
        val view = agenda(list, hidden = setOf("hidden"))
        assertEquals(listOf("2026-11-26: Trip", "2026-11-27: Trip", "2026-11-28: Trip"), days(view))
        assertNull(WidgetData.nextRedraw(view, now))
        assertEquals(emptyList<String>(), days(agenda(emptyList())))
    }

    @Test
    fun theAgendaLeavesOutWhatIsOverAndWhatIsPastItsDays() {
        val list = listOf(
            timed("Team standup", "2026-11-26", "09:00", "09:15"),
            allDay("Trip", "2026-11-27", "2026-11-28"),
            timed("Far off", "2026-12-20", "09:00", "10:00"),
        )
        assertEquals(listOf("2026-11-27: Trip", "2026-11-28: Trip"), days(agenda(list)))
    }

    @Test
    fun theAgendaStopsAtItsRowsCountingEachDayAndEachEvent() {
        val list = listOf(timed("First", "2026-11-26", "13:00", "13:30")) +
            (0 until 10).map { timed("E$it", "2026-11-27", "0$it:00", "0$it:30") } +
            timed("Later", "2026-11-28", "09:00", "10:00")
        assertEquals(listOf("2026-11-26: First", "2026-11-27: E0, E1"), days(agenda(list, maxRows = 5)))
    }

    @Test
    fun aChipCarriesItsTimeAndPlace() {
        fun chip(o: Occurrence, day: String = o.firstDay.toString(), time: (LocalTime) -> String = h24) = WidgetData.chipTime(o, LocalDate.parse(day), utc, time)
        assertEquals("09:00 – 09:30 · Room 4", chip(timed("Team standup", "2026-11-26", "09:00", "09:30", place = "Room 4")))
        assertEquals("All day", chip(allDay("Pay rent", "2026-11-27")))
        assertEquals("23:59", chip(timed("Assignment due", "2026-12-09", "23:59", "23:59")))
        assertEquals("09:00 – 09:30 · 1 Example St, Springfield", chip(timed("Visit", "2026-11-26", "09:00", "09:30", place = " 1 Example St\nSpringfield ")))
        val night = timed("Night shift", "2026-11-26", "22:00", "02:00", toDay = "2026-11-28")
        assertEquals("22:00 – Sat 02:00", chip(night))
        assertEquals("All day", chip(night, "2026-11-27"))
        assertEquals("until 02:00", chip(night, "2026-11-28"))
        // The 12-hour clock, as the app writes it.
        val h12: (LocalTime) -> String = { "%d:%02d%s".format(if (it.hour % 12 == 0) 12 else it.hour % 12, it.minute, if (it.hour < 12) "a" else "p") }
        assertEquals("9:00a – 9:30a", chip(timed("Team standup", "2026-11-26", "09:00", "09:30"), time = h12))
    }

    @Test
    fun nothingIsRedrawnWhenNothingIsComing() {
        assertNull(WidgetData.nextRedraw(agenda(listOf(allDay("Pay rent", "2026-11-27"))), now))
        // The first event on the list to end, not the first to start.
        val list = listOf(timed("Workshop", "2026-11-26", "11:00", "17:00"), timed("Call", "2026-11-26", "12:30", "12:40"))
        assertEquals(Instant.parse("2026-11-26T12:40:00Z"), WidgetData.nextRedraw(agenda(list), now))
    }

    @Test
    fun anAlarmIsSetSoThatEvenItsLatestIsOnTime() {
        assertEquals(now.plusSeconds(8), WidgetData.alarmFor(now.plusSeconds(8), now))
        assertEquals(now.minusSeconds(5), WidgetData.alarmFor(now.minusSeconds(5), now))
        // An hour before, on a wait long enough for the hour to be the limit.
        assertEquals(now.plusSeconds(23 * 3_600), WidgetData.alarmFor(now.plusSeconds(24 * 3_600), now))
        for (wait in listOf(11L, 60L, 3_600L, 8_400L, 8_500L, 86_400L)) {
            val due = now.plusSeconds(wait)
            val at = WidgetData.alarmFor(due, now)
            // Android's latest for an inexact alarm: 3/4 of its wait after it, an hour at most.
            val latest = at.plusMillis(minOf(Duration.between(now, at).toMillis() * 3 / 4, 3_600_000))
            assertTrue("$wait", at.isAfter(now) && !latest.isAfter(due))
        }
        // Going off early and set again each time, it gets there in a few steps however early.
        var t = now
        var steps = 0
        val due = now.plusSeconds(86_400)
        while (t.isBefore(due)) {
            t = WidgetData.alarmFor(due, t)
            steps++
        }
        assertTrue("$steps", steps <= 10)
    }

    @Test
    fun theAgendaShowsTheDaysWidgetOptionsSet() {
        // One event a day from today for five weeks.
        val list = (0L until 35L).map { allDay("Day $it", today.plusDays(it).toString()) }
        fun shown(days: Int) = WidgetData.agenda(list, today, now, utc, emptySet(), h24, days.toLong(), WidgetData.agendaRows(days)).days.map { it.date }
        assertEquals((0L until 7L).map { today.plusDays(it) }, shown(7))
        assertEquals(today.plusDays(13), shown(14).last())
        assertEquals(today.plusDays(29), shown(30).last())
        assertEquals(30, shown(30).size)
    }

    @Test
    fun aLongerAgendaHoldsMoreRowsAndAnOddLengthIsTheDefault() {
        assertEquals(listOf(7, 14, 30), WidgetData.AGENDA_CHOICES)
        assertEquals(80, WidgetData.agendaRows(7))
        assertEquals(80, WidgetData.agendaRows(14))
        assertEquals(171, WidgetData.agendaRows(30))
        // Three timed events a day: a month of them fits 30 days' rows, where 14 days' stopped on day 20.
        val busy = (0L until 30L).flatMap { d ->
            val day = today.plusDays(d + 1).toString()
            listOf(timed("A$d", day, "09:00", "10:00"), timed("B$d", day, "11:00", "12:00"), timed("C$d", day, "13:00", "14:00"))
        }
        assertEquals(20, WidgetData.agenda(busy, today, now, utc, emptySet(), h24, 30, WidgetData.AGENDA_ROWS).days.size)
        assertEquals(30, WidgetData.agenda(busy, today, now, utc, emptySet(), h24, 31, WidgetData.agendaRows(30)).days.size)
        assertEquals(14, WidgetData.agendaDays(14))
        assertEquals(30, WidgetData.agendaDays(30))
        assertEquals(14, WidgetData.agendaDays(9))
        assertEquals(14, WidgetData.agendaDays(0))
    }

    @Test
    fun theLunarDateMarksTheNewAndTheFullMoon() {
        assertEquals(WidgetData.LunarText("18/10", null), WidgetData.lunar(today))
        assertEquals(WidgetData.LunarText("1/11", Moon.NEW), WidgetData.lunar(LocalDate.parse("2026-12-09")))
        assertEquals(WidgetData.LunarText("15", Moon.FULL), WidgetData.lunar(LocalDate.parse("2026-11-23")))
        assertEquals(WidgetData.LunarText("Tết", Moon.NEW), WidgetData.lunar(LocalDate.parse("2027-02-06")))
    }

    @Test
    fun aDayKnowsItsWeekdayAndWhetherItIsAWeekend() {
        assertEquals("THU", WidgetData.ChipDay(today, emptyList()).weekday)
        assertFalse(WidgetData.ChipDay(today, emptyList()).weekend)
        assertTrue(WidgetData.ChipDay(LocalDate.parse("2026-11-29"), emptyList()).weekend)
    }

    @Test
    fun theMonthWidgetHasTheMonthsWeeksWithItsBars() {
        val list = listOf(allDay("Trip", "2026-11-28", "2026-11-30"), timed("Dentist", "2026-11-26", "16:00", "17:00", cal = "hidden"))
        val weeks = WidgetData.month(list, YearMonth.of(2026, 11), DayOfWeek.MONDAY, hidden = setOf("hidden"), lanes = 2)
        assertEquals(6, weeks.size)
        assertEquals(listOf("Trip", "Trip"), weeks.flatMap { w -> w.bars.map { it.occurrence.title } })
        assertTrue(weeks.all { w -> w.bars.none { it.occurrence.title == "Dentist" } })
    }
}
