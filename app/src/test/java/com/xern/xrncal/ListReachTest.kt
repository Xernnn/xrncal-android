package com.xern.xrncal

import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.Settings
import com.xern.xrncal.domain.AgendaWindow
import com.xern.xrncal.domain.EventDraft
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where the List view reads on to past an empty half-year: the nearest day with events either way. */
class ListReachTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-12-09T01:00:00Z")
    // No holiday calendars: their days would fill every half-year.
    private var settings = Settings(holidays = emptySet())
    private val store = MemoryCalendarStore()
    private val events = EventRepository(store, { settings }, { zone }, { now })
    private fun d(s: String) = LocalDate.parse(s)

    private suspend fun event(title: String, day: String, rule: String? = null, cal: String = "cal") =
        events.create(cal, EventDraft(title, false, d(day), LocalTime.parse("09:00"), d(day), LocalTime.parse("10:00"), zone, rrule = rule))

    @Test
    fun theNearestDayWithEventsIsFoundYearsOffEitherWay() = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        event("Lease renewal", "2030-03-14")
        event("Passport photo", "2025-03-03", "FREQ=YEARLY;INTERVAL=4")
        event("First day at work", "2019-08-05")
        val w = AgendaWindow(d("2026-12-09"))
        // Ahead: the passport photo's 2029 date, then the lease, then nothing up to the hundred years.
        assertEquals(d("2029-03-03"), events.dayWithEvents(d("2027-06-09"), back = false, limit = w.newest))
        assertEquals(d("2030-03-14"), events.dayWithEvents(d("2029-03-03"), back = false, limit = w.newest))
        // Back: the series' first date, then the first day at work, then nothing.
        assertEquals(d("2025-03-03"), events.dayWithEvents(d("2026-06-09"), back = true, limit = w.oldest))
        assertEquals(d("2019-08-05"), events.dayWithEvents(d("2025-03-03"), back = true, limit = w.oldest))
        assertNull(events.dayWithEvents(d("2019-08-05"), back = true, limit = w.oldest))
        // Within the limit only.
        assertNull(events.dayWithEvents(d("2027-06-09"), back = false, limit = d("2029-01-01")))
    }

    @Test
    fun aHiddenCalendarAndTheHistoryLimitCountAsTheViewsDo() = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        store.putCalendar(CalendarEntity("off", CalendarEntity.LOCAL, "Hidden", 0, shown = false))
        event("Hidden trip", "2028-05-01", cal = "off")
        event("Old trip", "2021-05-01")
        assertNull(events.dayWithEvents(d("2027-06-09"), back = false, limit = d("2126-12-09")))
        assertEquals(d("2021-05-01"), events.dayWithEvents(d("2026-06-09"), back = true, limit = d("1926-12-09")))
        // Three years of history: the 2021 trip is not shown, so not reached.
        settings = settings.copy(historyYears = 3)
        assertNull(events.dayWithEvents(d("2026-06-09"), back = true, limit = d("1926-12-09")))
    }
}
