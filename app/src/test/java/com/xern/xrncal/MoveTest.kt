package com.xern.xrncal

import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.Settings
import com.xern.xrncal.domain.ClockMinutes
import com.xern.xrncal.domain.Edits
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.EventReminder
import com.xern.xrncal.domain.Moves
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.Reminders
import com.xern.xrncal.domain.Scope
import com.xern.xrncal.ui.Drop
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Holding and dragging an event: the drop saves through the editor's path, marks the resource to
 * be sent, and Undo puts it back; read-only calendars can't be moved.
 */
class MoveTest {
    private val zone = ZoneId.of("Australia/Sydney")
    private val now = Instant.parse("2026-11-20T00:00:00Z")
    private val store = MemoryCalendarStore()
    private var changes = 0
    private val events = EventRepository(store, { Settings() }, { zone }, { now }, changed = { changes++ })

    private fun draft(title: String, day: String, rule: String? = null) =
        EventDraft(title, false, LocalDate.parse(day), LocalTime.parse("09:00"), LocalDate.parse(day), LocalTime.parse("09:30"), zone, rrule = rule)

    // The calendar's own events (the holiday calendars shown by default left out).
    private fun day(d: String) = runBlocking { events.occurrences(LocalDate.parse(d), LocalDate.parse(d)).filter { it.calendarId == "cal" } }

    private fun times(from: String, to: String) = runBlocking {
        events.occurrences(LocalDate.parse(from), LocalDate.parse(to)).filter { it.calendarId == "cal" }.map { it.start.atZone(zone).toLocalDateTime().toString() }
    }

    private fun to(o: Occurrence, day: String, minute: Int): (EventDraft) -> EventDraft =
        { Moves.timed(it, o, zone, o.firstDay, ClockMinutes.ofDay(o.start.atZone(zone), o.firstDay), LocalDate.parse(day), minute) }

    private fun calendar(readOnly: Boolean = false) = runBlocking { store.putCalendar(CalendarEntity("cal", CalendarEntity.CALDAV, "Work", 0, readOnly = readOnly)) }

    @Test
    fun aDroppedDateOfASeriesIsSavedAsAChangedDateAndUndoPutsItBack() = runBlocking {
        calendar()
        events.create("cal", draft("Standup", "2026-11-02", "FREQ=WEEKLY;COUNT=4"))
        val before = store.everything().single().ics
        val o = day("2026-11-09").single()
        val undo = events.move(o, Scope.THIS, to(o, "2026-11-11", 14 * 60))!!
        assertEquals(listOf("2026-11-02T09:00", "2026-11-11T14:00", "2026-11-16T09:00", "2026-11-23T09:00"), times("2026-11-01", "2026-11-30"))
        val saved = store.everything().single()
        assertTrue(saved.dirty)
        assertTrue(saved.ics, saved.ics.contains("RECURRENCE-ID;TZID=Australia/Sydney:20261109T090000"))
        events.undo(undo)
        assertEquals(before, store.everything().single().ics)
        assertEquals(listOf("2026-11-02T09:00", "2026-11-09T09:00", "2026-11-16T09:00", "2026-11-23T09:00"), times("2026-11-01", "2026-11-30"))
    }

    @Test
    fun allEventsMovesTheSeries() = runBlocking {
        calendar()
        events.create("cal", draft("Standup", "2026-11-02", "FREQ=WEEKLY;COUNT=3"))
        val o = day("2026-11-09").single()
        events.move(o, Scope.ALL, to(o, "2026-11-09", 10 * 60 + 15))
        assertEquals(listOf("2026-11-02T10:15", "2026-11-09T10:15", "2026-11-16T10:15"), times("2026-11-01", "2026-11-30"))
    }

    @Test
    fun undoOfThisAndFollowingTakesTheSplitOffSeriesAway() = runBlocking {
        calendar()
        events.create("cal", draft("Standup", "2026-11-02", "FREQ=WEEKLY;COUNT=4"))
        val o = day("2026-11-16").single()
        val undo = events.move(o, Scope.FOLLOWING, to(o, "2026-11-16", 11 * 60))!!
        assertEquals(2, store.everything().size)
        assertEquals(listOf("2026-11-02T09:00", "2026-11-09T09:00", "2026-11-16T11:00", "2026-11-23T11:00"), times("2026-11-01", "2026-11-30"))
        events.undo(undo)
        assertEquals(1, store.everything().size)
        assertEquals(listOf("2026-11-02T09:00", "2026-11-09T09:00", "2026-11-16T09:00", "2026-11-23T09:00"), times("2026-11-01", "2026-11-30"))
    }

    @Test
    fun anAllDayEventMovesToAnotherDay() = runBlocking {
        calendar()
        events.create("cal", EventDraft("Trip", true, LocalDate.parse("2026-11-24"), LocalTime.MIDNIGHT, LocalDate.parse("2026-11-25"), LocalTime.MIDNIGHT, zone))
        val o = day("2026-11-24").single()
        events.move(o, Scope.ALL) { Moves.allDay(it, 2) }
        val moved = day("2026-11-26").single()
        assertEquals(LocalDate.parse("2026-11-26") to LocalDate.parse("2026-11-27"), moved.firstDay to moved.lastDay)
        assertEquals(emptyList<Occurrence>(), day("2026-11-24"))
    }

    /** [d] saved as the app saves a drop: an all-day event given a time is 45 minutes long. */
    private fun drop(d: Drop, scope: Scope = Scope.ALL) =
        runBlocking { events.move(d.occurrence, scope) { d.change(it, zone, 45, Reminders.Defaults(timed = 10, allDay = 900)) } }

    private fun all(from: String, to: String) = runBlocking {
        events.occurrences(LocalDate.parse(from), LocalDate.parse(to)).filter { it.calendarId == "cal" }
            .map { o -> Triple(o.start.atZone(zone).toLocalDateTime().toString(), o.end.atZone(zone).toLocalDateTime().toString(), o.reminders?.map { it.minutesBefore }) }
    }

    @Test
    fun aDraggedEndIsSavedAndUndone() = runBlocking {
        calendar()
        events.create("cal", draft("Standup", "2026-11-02", "FREQ=WEEKLY;COUNT=2"))
        val before = store.everything().single().ics
        val undo = drop(Drop.End(day("2026-11-09").single(), LocalDate.parse("2026-11-09"), 11 * 60), Scope.THIS)!!
        assertEquals(listOf("2026-11-02T09:30", "2026-11-09T11:00"), all("2026-11-01", "2026-11-30").map { it.second })
        events.undo(undo)
        assertEquals(before, store.everything().single().ics)
    }

    @Test
    fun anEventGoesUpToTheStripAndUndoBringsItsTimeAndReminderBack() = runBlocking {
        calendar()
        events.create("cal", draft("Dentist", "2026-11-24").copy(reminders = listOf(EventReminder(30))))
        val before = all("2026-11-01", "2026-11-30")
        assertEquals(listOf(Triple("2026-11-24T09:00", "2026-11-24T09:30", listOf(30))), before)
        val undo = drop(Drop.ToAllDay(day("2026-11-24").single(), LocalDate.parse("2026-11-24"), LocalDate.parse("2026-11-25")))!!
        assertEquals(listOf(Triple("2026-11-25T00:00", "2026-11-26T00:00", listOf(900))), all("2026-11-01", "2026-11-30"))
        assertTrue(day("2026-11-25").single().allDay)
        // Down again at 16:15, as long as a new event.
        drop(Drop.ToTimed(day("2026-11-25").single(), LocalDate.parse("2026-11-25"), 16 * 60 + 15))
        assertEquals(listOf(Triple("2026-11-25T16:15", "2026-11-25T17:00", listOf(10))), all("2026-11-01", "2026-11-30"))
        events.undo(undo)
        assertEquals(before, all("2026-11-01", "2026-11-30"))
    }

    @Test
    fun anEventDraggedInTheMonthKeepsItsTime() = runBlocking {
        calendar()
        events.create("cal", draft("Dentist", "2026-11-24"))
        drop(Drop.Days(day("2026-11-24").single(), -13))
        assertEquals(listOf("2026-11-11T09:00"), times("2026-11-01", "2026-11-30"))
    }

    @Test
    fun anEventOfAReadOnlyCalendarIsNotMoved() = runBlocking {
        calendar(readOnly = true)
        val href = "https://cal.example/alex/holidays/new-year.ics"
        val ics = Edits.create(draft("Office closed", "2026-11-24"), "closed-1", now)
        store.putRaw(ResourceEntity.indexed(ResourceEntity("r1", "cal", href, ResourceEntity.keyOf(href), "\"1\"", ics)))
        val o = day("2026-11-24").single()
        changes = 0
        assertNull(events.move(o, Scope.ALL, to(o, "2026-11-25", 9 * 60)))
        assertNull(drop(Drop.End(o, o.firstDay, 12 * 60)))
        assertNull(drop(Drop.ToAllDay(o, o.firstDay, o.firstDay)))
        assertNull(drop(Drop.Days(o, 1)))
        assertEquals(ics, store.everything().single().ics)
        assertEquals(0, changes)
    }

    /** [d] copied as the app copies a drop: a date alone, or ([series]) the whole series. */
    private fun copy(d: Drop, series: Boolean = false) =
        runBlocking { events.copy(d.occurrence, series) { d.change(it, zone, 45, Reminders.Defaults(timed = 10, allDay = 900)) } }

    @Test
    fun aCopyIsANewEventThatSharesOnlyItsTitleAndUndoTakesItAway() = runBlocking {
        calendar()
        events.create("cal", draft("Dentist", "2026-11-24").copy(location = "Main St", notes = "Bring the card", color = 0xFF33B679.toInt(), reminders = listOf(EventReminder(30))))
        val before = store.everything().single()
        val o = day("2026-11-24").single()
        val undo = copy(Drop.Timed(o, o.firstDay, 9 * 60, LocalDate.parse("2026-11-26"), 14 * 60))!!
        assertEquals(listOf("2026-11-24T09:00", "2026-11-26T14:00"), times("2026-11-01", "2026-11-30"))
        val made = day("2026-11-26").single()
        assertEquals(listOf("Dentist", "", "", null), listOf(made.title, made.location, made.notes, made.color))
        assertNull(made.reminders)
        assertTrue(made.uid != o.uid)
        // The old one wasn't touched, not even marked to be sent.
        assertEquals(before, store.everything().first { it.id == before.id })
        events.undo(undo)
        assertEquals(listOf(before), store.everything())
    }

    @Test
    fun aCopyOfALongEventStaysOnTheDayItStartsOn() = runBlocking {
        calendar()
        events.create("cal", draft("Shift", "2026-11-24").copy(endDate = LocalDate.parse("2026-11-25"), endTime = LocalTime.parse("05:00")))
        val o = day("2026-11-24").first()
        copy(Drop.Timed(o, o.firstDay, 9 * 60, LocalDate.parse("2026-11-26"), 22 * 60 + 10))
        val made = all("2026-11-26", "2026-11-26")
        assertEquals(listOf(Triple("2026-11-26T22:10", "2026-11-26T23:55", null)), made)
    }

    @Test
    fun aCopyOfOneDateOfASeriesDoesntRepeatAndTheSeriesStays() = runBlocking {
        calendar()
        events.create("cal", draft("Standup", "2026-11-02", "FREQ=WEEKLY;COUNT=3"))
        val before = store.everything().single()
        val o = day("2026-11-09").single()
        copy(Drop.Timed(o, o.firstDay, 9 * 60, LocalDate.parse("2026-11-10"), 15 * 60))
        assertEquals(listOf("2026-11-02T09:00", "2026-11-09T09:00", "2026-11-10T15:00", "2026-11-16T09:00"), times("2026-11-01", "2026-11-30"))
        assertEquals(before, store.everything().first { it.id == before.id })
    }

    @Test
    fun aCopyOfTheWholeSeriesRepeatsFromWhereItWasDroppedUnderItsOwnUid() = runBlocking {
        calendar()
        events.create("cal", draft("Standup", "2026-11-02", "FREQ=WEEKLY;COUNT=3"))
        val o = day("2026-11-09").single()
        val undo = copy(Drop.Timed(o, o.firstDay, 9 * 60, LocalDate.parse("2026-11-10"), 15 * 60), series = true)!!
        assertEquals(
            listOf("2026-11-02T09:00", "2026-11-03T15:00", "2026-11-09T09:00", "2026-11-10T15:00", "2026-11-16T09:00", "2026-11-17T15:00"),
            times("2026-11-01", "2026-11-30").sorted(),
        )
        assertEquals(2, store.everything().map { it.ics.lines().first { l -> l.startsWith("UID:") } }.toSet().size)
        events.undo(undo)
        assertEquals(listOf("2026-11-02T09:00", "2026-11-09T09:00", "2026-11-16T09:00"), times("2026-11-01", "2026-11-30"))
    }

    @Test
    fun aDroppedDateOfASeriesMovesThatDateAloneAsTheAppDropsIt() = runBlocking {
        calendar()
        events.create("cal", draft("Standup", "2026-11-02", "FREQ=WEEKLY;COUNT=3"))
        val o = day("2026-11-09").single()
        drop(Drop.Start(o, o.firstDay, 8 * 60 + 15), Scope.THIS)
        assertEquals(
            listOf(Triple("2026-11-02T09:00", "2026-11-02T09:30", null), Triple("2026-11-09T08:15", "2026-11-09T09:30", null), Triple("2026-11-16T09:00", "2026-11-16T09:30", null)),
            all("2026-11-01", "2026-11-30"),
        )
    }
}
