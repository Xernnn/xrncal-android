package com.xern.xrncal

import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.Pending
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

/**
 * The dot by the title while changes wait to be sent or the last sync failed, so the owner knows
 * the laptop doesn't have an edit made on the phone yet.
 */
class PendingMarkTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-12-04T01:00:00Z")
    private val store = MemoryCalendarStore()
    private val events = EventRepository(store, { Settings() }, { zone }, { now })
    private val work = "https://cal.example/alex/work/"
    private val day = LocalDate.parse("2026-12-04")

    private fun draft(title: String) = EventDraft(title, false, day, LocalTime.parse("09:00"), day, LocalTime.parse("10:00"), zone)

    private suspend fun setUp() {
        store.putCalendar(CalendarEntity(work, CalendarEntity.CALDAV, "Work", 0))
        store.putCalendar(CalendarEntity("local:1", CalendarEntity.LOCAL, "Phone", 0))
        val href = work + "standup.ics"
        store.putRaw(ResourceEntity.indexed(ResourceEntity("standup", work, href, ResourceEntity.keyOf(href), "\"1\"", Edits.create(draft("Standup"), "standup", now))))
    }

    @Test
    fun anEditWaitsUntilTheServerHasIt() = runBlocking {
        setUp()
        assertEquals(Pending.NONE, events.pending(true, ""))
        val id = events.create(work, draft("Dentist"))
        assertEquals(Pending.WAITING, events.pending(true, ""))
        // The push marks it sent: the dot goes.
        store.pushed(store.resource(id)!!, work + "dentist.ics", "\"2\"")
        assertEquals(Pending.NONE, events.pending(true, ""))
    }

    @Test
    fun theLastSyncFailing() = runBlocking {
        setUp()
        assertEquals(Pending.FAILED, events.pending(true, "Server not reachable"))
        // One calendar the server wouldn't sync.
        store.putCalendar(store.calendar(work)!!.copy(lastError = "Server error 500"))
        assertEquals(Pending.FAILED, events.pending(true, ""))
    }

    @Test
    fun aConflictOrARefusalNeedsTheOwner() = runBlocking {
        setUp()
        val o = events.occurrences(day, day).single { it.title == "Standup" }
        events.update(o, draft("Standup, room 2"), Scope.ALL)
        assertEquals(Pending.WAITING, events.pending(true, ""))
        store.flag("standup", ResourceEntity.CONFLICT, null, "\"3\"")
        assertEquals(Pending.FAILED, events.pending(true, ""))
    }

    @Test
    fun thePhonesOwnCalendarAndNoAccountShowNothing() = runBlocking {
        setUp()
        // The phone's calendar never goes to the server: its events stay marked changed for good.
        events.create("local:1", draft("Mine"))
        assertEquals(Pending.NONE, events.pending(true, ""))
        events.create(work, draft("Dentist"))
        assertEquals(Pending.NONE, events.pending(false, "Server not reachable"))
    }
}
