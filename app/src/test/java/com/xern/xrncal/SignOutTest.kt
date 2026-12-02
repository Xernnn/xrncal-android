package com.xern.xrncal

import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.Settings
import com.xern.xrncal.domain.Edits
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.Scope
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Sign out asks first, counting the changes it would throw away with the server's calendars. */
class SignOutTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-11-24T01:00:00Z")
    private val store = MemoryCalendarStore()
    private val events = EventRepository(store, { Settings() }, { zone }, { now })
    private val work = "https://cal.example/alex/work/"

    private fun draft(title: String) =
        EventDraft(title, false, LocalDate.parse("2026-11-24"), LocalTime.parse("09:00"), LocalDate.parse("2026-11-24"), LocalTime.parse("10:00"), zone)

    private suspend fun synced(id: String, title: String) {
        val href = "$work$id.ics"
        store.putRaw(ResourceEntity.indexed(ResourceEntity(id, work, href, ResourceEntity.keyOf(href), "\"1\"", Edits.create(draft(title), id, now))))
    }

    @Test
    fun theChangesNotYetOnTheServerAreCounted() = runBlocking {
        store.putCalendar(CalendarEntity(work, CalendarEntity.CALDAV, "Work", 0))
        store.putCalendar(CalendarEntity("local:1", CalendarEntity.LOCAL, "Phone", 0))
        synced("standup", "Standup")
        synced("review", "Review")
        synced("lunch", "Lunch")
        assertEquals(0, events.unsent())
        // An edit and a delete made here, and a new event, none sent yet.
        val day = events.occurrences(LocalDate.parse("2026-11-24"), LocalDate.parse("2026-11-24"))
        events.update(day.first { it.title == "Review" }, draft("Review, room 2"), Scope.ALL)
        events.delete(day.first { it.title == "Lunch" }, Scope.ALL)
        events.create(work, draft("Dentist"))
        // The phone's own calendar stays when signing out, so its events don't count.
        events.create("local:1", draft("Mine"))
        assertEquals(3, events.unsent())
    }
}
