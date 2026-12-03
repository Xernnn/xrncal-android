package com.xern.xrncal

import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.Settings
import com.xern.xrncal.domain.EventDraft
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the editor's suggestions learn from (EventRepository.history), read when the editor opens:
 * only the events of the look-back, once until something changes, and without pushing the events
 * the views have parsed out of their cache.
 */
class SuggestionHistoryTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-12-03T01:00:00Z")
    private val store = MemoryCalendarStore()
    private val events = EventRepository(store, { Settings() }, { zone }, { now })

    private fun ics(uid: String, title: String, start: LocalDate, rule: String? = null) =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Laptop//EN\r\nBEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20261101T000000Z\r\nSUMMARY:$title\r\n" +
            "DTSTART;TZID=Asia/Ho_Chi_Minh:${start.toString().replace("-", "")}T090000\r\nDTEND;TZID=Asia/Ho_Chi_Minh:${start.toString().replace("-", "")}T100000\r\n" +
            (rule?.let { "RRULE:$it\r\n" } ?: "") + "END:VEVENT\r\nEND:VCALENDAR\r\n"

    private suspend fun put(id: String, title: String, start: LocalDate, rule: String? = null) =
        store.putRaw(ResourceEntity.indexed(ResourceEntity(id, "cal", ics = ics(id, title, start, rule))))

    /** The resources the repository holds parsed, read from its private cache. */
    @Suppress("UNCHECKED_CAST")
    private fun parsedIds(): Set<String> =
        EventRepository::class.java.getDeclaredField("parsed").let { f ->
            f.isAccessible = true
            synchronized(f.get(events)) { (f.get(events) as Map<String, *>).keys.toSet() }
        }

    @Test
    fun openingTheEditorLeavesTheEventsTheViewsParsedInTheirCache() = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        put("this-week", "Physio", LocalDate.parse("2026-12-04"))
        // A year of events before it, more than the 4,000 the cache holds.
        val first = LocalDate.parse("2025-12-01")
        for (n in 0 until 4_100) put("old-$n", "Lecture ${n % 40}", first.plusDays((n % 360).toLong()))
        events.occurrences(LocalDate.parse("2026-11-30"), LocalDate.parse("2026-12-06"))
        assertTrue("this-week" in parsedIds())
        val h = events.history()
        assertTrue(h.titles.any { it.title == "Physio" })
        assertEquals(4_101, h.titles.size)
        // The week the views show is still parsed: reading the 4,100 others used to push it out.
        assertTrue("this-week" in parsedIds())
    }

    @Test
    fun theSuggestionsAreReadOnceUntilSomethingChanges() = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        put("a", "Dentist", LocalDate.parse("2026-11-20"))
        val first = events.history()
        assertSame(first, events.history())
        events.create("cal", EventDraft("Swim", false, LocalDate.parse("2026-12-05"), LocalTime.parse("07:00"), LocalDate.parse("2026-12-05"), LocalTime.parse("08:00"), zone))
        val after = events.history()
        assertNotSame(first, after)
        assertEquals(listOf("Dentist", "Swim"), after.titles.map { it.title }.sorted())
    }

    @Test
    fun onlyTheEventsOfTheLookBackAreRead() = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        // Over three years ago; a series begun then and still running; and one from last month.
        put("old", "Old class", LocalDate.parse("2023-09-04"))
        put("weekly", "Choir", LocalDate.parse("2023-09-05"), "FREQ=WEEKLY")
        put("recent", "Dentist", LocalDate.parse("2026-11-20"))
        assertEquals(listOf("Choir", "Dentist"), events.history().titles.map { it.title }.sorted())
    }
}
