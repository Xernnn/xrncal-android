package com.xern.xrncal

import androidx.room.Room
import com.xern.xrncal.data.CalendarDatabase
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.DavItem
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.RoomCalendarStore
import com.xern.xrncal.data.Settings
import com.xern.xrncal.domain.Edits
import com.xern.xrncal.domain.IcsFiles
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The store over the phone's own database, where the other tests keep theirs in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RoomStoreTest {
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), CalendarDatabase::class.java).build()
    private val store = RoomCalendarStore(db)
    private val work = "https://dav.example/alex/work/"
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val events = EventRepository(store, { Settings(holidays = emptySet()) }, { zone }, { Instant.parse("2026-12-03T01:00:00Z") })

    @After
    fun close() = db.close()

    private fun ics(uid: String, title: String, more: String = "") =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:${Edits.PRODID}\r\nBEGIN:VEVENT\r\nUID:$uid\r\nSUMMARY:$title\r\nDTSTART:20261203T090000Z\r\nDTEND:20261203T100000Z\r\n${more}END:VEVENT\r\nEND:VCALENDAR\r\n"

    private fun item(name: String, etag: String, ics: String) = DavItem("$work$name.ics", etag, ics)

    private suspend fun titles() = events.occurrences(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)).map { it.title }.sorted()

    @Test
    fun aBatchFromTheServerFindsTheRowsItReplaces() = runBlocking {
        store.putCalendar(CalendarEntity(work, CalendarEntity.CALDAV, "Work", 0))
        // Made here and never sent; and one the server has, changed here since.
        store.saveLocal(ResourceEntity("mine", work, ics = ics("mine", "Mine")))
        assertEquals(2, store.applyServer(work, listOf(item("a", "1", ics("a", "A")), item("b", "1", ics("b", "B")))))
        val b = store.stored(work).single { it.hrefKey.endsWith("/b.ics") }
        assertEquals("1", b.etag)
        val changed = store.inCalendar(work).single { it.uid == "b" }
        store.saveLocal(changed.copy(ics = ics("b", "B, changed here")))
        // The server's next word on them, an address given twice, and a second event of a UID it has.
        val taken = store.applyServer(
            work,
            listOf(
                item("a", "2", ics("a", "A2")), item("b", "2", ics("b", "B2")), item("mine", "1", ics("mine", "Mine (theirs)")),
                item("c", "1", ics("c", "C")), item("c", "2", ics("c", "C2")), item("a-copy", "1", ics("a", "A copy")),
            ),
        )
        assertEquals(4, taken)
        assertEquals(listOf("A copy", "A2", "B, changed here", "C2", "Mine"), titles())
        assertEquals(setOf("/alex/work/a.ics" to "2", "/alex/work/b.ics" to "1", "/alex/work/c.ics" to "2", "/alex/work/a-copy.ics" to "1"), store.stored(work).map { it.hrefKey to it.etag }.toSet())
        store.removeGone(work, listOf("${work}a.ics", "${work}c.ics"))
        assertEquals(listOf("A copy", "B, changed here", "Mine"), titles())
        assertEquals(listOf("a", "b", "mine"), store.uids().map { it.uid }.sorted())
    }

    /** Android hands a row over in a window of two megabytes; one that didn't fit stopped the app at every start. */
    @Test
    fun anEventTooLargeForARowDoesNotStopTheRest() = runBlocking {
        store.putCalendar(CalendarEntity(work, CalendarEntity.CALDAV, "Work", 0))
        val photo = "ATTACH;ENCODING=BASE64;VALUE=BINARY:" + "QUJD".repeat(600_000) + "\r\n"
        store.applyServer(work, listOf(item("a", "1", ics("a", "Small")), item("b", "1", ics("b", "Photo", photo))))
        assertTrue("Small" in titles())
        // Not asked for again at every sync.
        assertEquals(2, store.stored(work).size)
        assertEquals(mapOf(work to 1), store.tooLarge())
        // Its owner takes the photo out.
        store.applyServer(work, listOf(item("b", "2", ics("b", "No photo"))))
        assertEquals(listOf("No photo", "Small"), titles())
        assertEquals(emptyMap<String, Int>(), store.tooLarge())
    }

    /** Only what is left out for its size is counted, not an event that ends before it starts, or can't be read. */
    @Test
    fun anEventAnotherProgramGotWrongIsNotCountedAsTooLarge() = runBlocking {
        store.putCalendar(CalendarEntity(work, CalendarEntity.CALDAV, "Work", 0))
        store.applyServer(
            work,
            listOf(
                item("a", "1", ics("a", "Backwards").replace("DTEND:20261203T100000Z", "DTEND:20261201T100000Z")),
                item("b", "1", ics("b", "Ended before it began", "RRULE:FREQ=DAILY;UNTIL=20200101T000000Z\r\n")),
                item("c", "1", ""), item("d", "1", "not a calendar"),
                item("e", "1", ics("e", "No start").replace("DTSTART:20261203T090000Z\r\n", "")),
            ),
        )
        assertEquals(5, store.stored(work).size)
        assertEquals(emptyMap<String, Int>(), store.tooLarge())
    }

    /** The same from a file another app handed over: the rest of it is imported. */
    @Test
    fun anImportLeavesOutAnEventTooLargeForARow() = runBlocking {
        val here = events.localCalendar()
        val photo = "ATTACH;ENCODING=BASE64;VALUE=BINARY:" + "QUJD".repeat(600_000) + "\r\n"
        val day = LocalDate.of(2026, 12, 3)
        val file = listOf(
            IcsFiles.FileEvent("a", "Small", day, day, ics("a", "Small")),
            IcsFiles.FileEvent("b", "Photo", day, day, ics("b", "Photo", photo)),
        )
        assertEquals(EventRepository.ImportResult(1, 0), events.import(here.id, file))
        assertEquals(listOf("Small"), titles())
    }
}
