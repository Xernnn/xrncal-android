package com.xern.xrncal

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalDav
import com.xern.xrncal.data.CalendarDatabase
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.DavCalendar
import com.xern.xrncal.data.DavDelta
import com.xern.xrncal.data.DavItem
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.RoomCalendarStore
import com.xern.xrncal.ui.App
import com.xern.xrncal.ui.XrnTheme
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Accounts says how many events are left out for their size: nothing else in the app does (docs/spec.md, "Data model"). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h1600dp-mdpi")
class TooLargeTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val home = "https://dav.example/alex/"
    private val photo = "ATTACH;ENCODING=BASE64;VALUE=BINARY:" + "QUJD".repeat(600_000) + "\r\n"

    private fun ics(uid: String, more: String = "") =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Laptop//EN\r\nBEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20261101T000000Z\r\n" +
            "SUMMARY:$uid\r\nDTSTART:20261203T090000Z\r\nDTEND:20261203T100000Z\r\n${more}END:VEVENT\r\nEND:VCALENDAR\r\n"

    /** The server's events: href to ETag and text. */
    private val held = LinkedHashMap<String, Pair<String, String>>()
    private val gone = mutableListOf<String>()
    private val server = object : CalDav {
        override fun findHome() = home
        override fun calendars(home: String) = listOf("work/", "trips/").map { DavCalendar(home + it, it.trim('/'), null, "c${held.hashCode()}", false) }
        override fun syncCollection(calendar: String, token: String?) =
            DavDelta("t${held.hashCode()}", held.filterKeys { it.startsWith(calendar) }.map { DavItem(it.key, it.value.first) }, gone.filter { it.startsWith(calendar) })
        override fun etags(calendar: String) = held.filterKeys { it.startsWith(calendar) }.map { DavItem(it.key, it.value.first) }
        override fun multiget(calendar: String, hrefs: List<String>) = hrefs.mapNotNull { h -> held[h]?.let { DavItem(h, it.first, it.second) } }
        override fun get(href: String): DavItem? = null
        override fun put(href: String, ics: String, etag: String?, create: Boolean): Pair<Int, String?> = 412 to null
        override fun delete(href: String, etag: String?) = 412
        override fun setColor(calendar: String, color: String) = 200
    }

    private var db = open()

    /** The phone's database, on disk. */
    private fun open() = CalendarDatabase.open(RuntimeEnvironment.getApplication())

    @After
    fun close() = db.close()

    private fun graph() = Graph(
        store = RoomCalendarStore(db),
        settings = MemorySettings(),
        account = MemoryAccount().also {
            it.address = home
            it.user = "alex"
            it.password = "made-up-password-1"
            it.home = home
        },
        alarms = object : AlarmScheduler {
            override fun set(at: Long) = Unit
            override fun cancel() = Unit
        },
        rungLog = MemoryRungLog(),
        clock = { Instant.parse("2026-12-11T01:00:00Z") },
        client = { server },
    )

    private fun lines(text: String) = compose.onAllNodes(hasText(text, substring = true))

    /** Until [text] is on the page [count] times: the store is read off the main thread. */
    private fun wait(text: String, count: Int = 1) {
        compose.waitUntil(20_000) { lines(text).fetchSemanticsNodes().size == count }
        lines(text).assertCountEquals(count)
    }

    @Test
    fun accountsCountsTheEventsLeftOutForTheirSize() {
        held["${home}work/a.ics"] = "\"1\"" to ics("a")
        held["${home}work/b.ics"] = "\"1\"" to ics("b", photo)
        held["${home}trips/c.ics"] = "\"1\"" to ics("c", photo)
        runBlocking {
            graph().syncNow()
            val store = RoomCalendarStore(db)
            store.putCalendar(CalendarEntity("feed:1", CalendarEntity.FEED, "Made-up FC", 0, readOnly = true, ctag = "x", feedUrl = "https://fixtures.example.com/team.ics", refreshedAt = Instant.parse("2026-12-11T00:00:00Z").toEpochMilli()))
            store.replaceFeed("feed:1", listOf(ResourceEntity.indexed(ResourceEntity("feed-a", "feed:1", ics = ics("m1"))), ResourceEntity.indexed(ResourceEntity("feed-b", "feed:1", ics = ics("m2", photo)))))
            store.putCalendar(CalendarEntity("feed:2", CalendarEntity.FEED, "Term dates", 0, readOnly = true, ctag = "x", feedUrl = "https://school.example.edu/term.ics", refreshedAt = Instant.parse("2026-12-11T00:00:00Z").toEpochMilli()))
        }
        // The app started again: counted from what is kept.
        db.close()
        db = open()
        val graph = graph()
        runBlocking { graph.syncNow() }
        compose.setContent { XrnTheme(dark = true) { App(graph) } }
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Accounts").performClick()
        wait("2 calendars · 2 too large")
        wait("fixtures.example.com")
        wait("· 1 too large")
        wait("too large", 2)

        // One shrinks on the server and another goes; the feed's photo is taken out.
        held["${home}work/b.ics"] = "\"2\"" to ics("b")
        held.remove("${home}trips/c.ics")
        gone += "${home}trips/c.ics"
        runBlocking {
            graph.syncNow()
            graph.store.replaceFeed("feed:1", listOf(ResourceEntity.indexed(ResourceEntity("feed-a", "feed:1", ics = ics("m1")))))
        }
        wait("too large", 0)
        wait("2 calendars")
    }
}
