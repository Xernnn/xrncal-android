package com.xern.xrncal

import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.data.Settings
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.HolidayCalendar
import com.xern.xrncal.domain.Scope
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** A page's events are kept for its next showing, and never outlive a change (EventRepository.ready). */
class KeptRangesTest {
    private var zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-12-23T01:00:00Z")
    private val store = MemoryCalendarStore()
    private val settings = MemorySettings(Settings(holidays = emptySet()))
    private val events = EventRepository(store, { settings.value }, { zone }, { now })
    private val from = LocalDate.parse("2026-12-21")
    private val to = LocalDate.parse("2026-12-27")

    private fun titles() = runBlocking { events.occurrences(from, to) }.map { it.title }

    private fun draft(title: String) = EventDraft(title, false, LocalDate.parse("2026-12-23"), LocalTime.parse("09:00"), LocalDate.parse("2026-12-23"), LocalTime.parse("10:00"), zone)

    @Test
    fun aRangeReadOnceIsReadyUntilSomethingChanges() = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        assertNull(events.ready(from, to))
        events.create("cal", draft("Dentist"))
        val read = events.occurrences(from, to)
        assertSame(read, events.ready(from, to))
        assertSame(read, events.occurrences(from, to))

        events.create("cal", draft("Piano"))
        assertNull(events.ready(from, to))
        assertEquals(setOf("Dentist", "Piano"), titles().toSet())

        events.delete(events.occurrences(from, to).first { it.title == "Piano" }, Scope.ALL)
        assertEquals(listOf("Dentist"), titles())
        events.setShown("cal", false, settings)
        assertEquals(emptyList<String>(), titles())
    }

    /** The reminders are set again after every sync, over five weeks of every calendar's dates. */
    @Test
    fun whatTheRemindersReadIsKeptToo() = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0, shown = false))
        events.create("cal", draft("Dentist"))
        val all = events.occurrences(from, to, onlyShown = false)
        assertEquals(1, all.count { it.title == "Dentist" })
        assertSame(all, events.occurrences(from, to, onlyShown = false))
        // The calendar is hidden: the views' answer is another one.
        assertEquals(emptyList<String>(), titles())
        events.create("cal", draft("Piano"))
        assertEquals(setOf("Dentist", "Piano"), events.occurrences(from, to, onlyShown = false).filter { it.calendarId == "cal" }.map { it.title }.toSet())
    }

    @Test
    fun theZoneAndTheHolidaysAreReadAgain() = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        events.create("cal", draft("Late").copy(startDate = to, endDate = to, startTime = LocalTime.parse("23:00"), endTime = LocalTime.parse("23:30")))
        assertEquals(listOf("Late"), titles())
        zone = ZoneId.of("Pacific/Auckland")
        assertEquals(emptyList<String>(), titles())
        settings.update { it.copy(holidays = HolidayCalendar.entries.map { h -> h.id }.toSet()) }
        assertNull(events.ready(from, to))
    }
}
