package com.xern.xrncal

import android.content.Intent
import android.net.Uri
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.DismissalStore
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.data.ResourceEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the calendar's screen does for whoever starts it: any app by its name, this one by a door of its own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class EntryTest {
    private val context = RuntimeEnvironment.getApplication()
    private val nine = Instant.parse("2026-12-11T02:00:00Z").toEpochMilli()
    private val store = MemoryCalendarStore()
    private val dismissals = DismissalStore()
    private val graph = Graph(
        store = store,
        settings = MemorySettings(),
        account = MemoryAccount(),
        alarms = object : AlarmScheduler {
            override fun set(at: Long) = Unit
            override fun cancel() = Unit
        },
        rungLog = MemoryRungLog(),
        dismissals = dismissals,
        zone = { ZoneId.of("Asia/Ho_Chi_Minh") },
        clock = { Instant.parse("2026-12-11T01:55:00Z") },
    )

    private fun <T : Any> asked(flow: Flow<T>): T? = runBlocking { withTimeoutOrNull(300) { flow.first() } }

    /** As another app starts it: by the screen's own name. */
    private fun outside() = Intent(context, MainActivity::class.java)

    private fun reminder(i: Intent) = i.putExtra(MainActivity.OPEN, "gym").putExtra(MainActivity.START, nine).putExtra(MainActivity.REMINDER, true)

    @Test
    fun onlyTheAppsOwnNotificationDealsWithAReminder() = runBlocking {
        val ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//made up//EN\r\nBEGIN:VEVENT\r\nUID:gym\r\nSUMMARY:Gym\r\nDTSTART:20261211T020000Z\r\nDTEND:20261211T030000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        store.putCalendar(CalendarEntity("home", CalendarEntity.CALDAV, "Home", 0))
        store.putRaw(ResourceEntity.indexed(ResourceEntity("gym", "home", ics = ics)))
        val start = nine.toString()
        MainActivity.opened(graph, reminder(outside()))
        // The event opens all the same: xrntool sends one there by its alarm.
        assertEquals("gym" to nine, asked(graph.open))
        Thread.sleep(300)
        assertNull(dismissals.at("gym", start))
        MainActivity.opened(graph, reminder(MainActivity.fromHere(context)))
        assertEquals("gym" to nine, asked(graph.open))
        val until = System.currentTimeMillis() + 5_000
        while (dismissals.at("gym", start) == null && System.currentTimeMillis() < until) Thread.sleep(20)
        assertNotNull(dismissals.at("gym", start))
    }

    @Test
    fun aWeekOrANewEventIsForTheWidgetsAndTheIconToAsk() {
        val day = LocalDate.of(2026, 12, 17)
        MainActivity.opened(graph, outside().putExtra(MainActivity.WEEK, day.toEpochDay()))
        MainActivity.opened(graph, outside().putExtra(MainActivity.ASK, "new"))
        assertNull(asked(graph.weekAsked))
        assertNull(asked(graph.asked))
        MainActivity.opened(graph, MainActivity.fromHere(context).putExtra(MainActivity.WEEK, day.toEpochDay()))
        assertEquals(day, asked(graph.weekAsked))
        MainActivity.opened(graph, MainActivity.asking(context, "new"))
        assertEquals(Graph.Ask.NEW, asked(graph.asked)?.first)
    }

    /** One past the last day java.time has stopped the app. */
    @Test
    fun aWeekNoCalendarHasIsThisWeek() {
        for (never in listOf(Long.MAX_VALUE, LocalDate.MAX.toEpochDay() + 1)) for (i in listOf(outside(), MainActivity.fromHere(context))) {
            MainActivity.opened(graph, i.putExtra(MainActivity.WEEK, never))
        }
        assertEquals(LocalDate.of(2026, 12, 11), asked(graph.weekAsked))
    }

    @Test
    fun aTimeLinkOpensItsDayForAnyone() {
        MainActivity.opened(graph, outside().setAction(Intent.ACTION_VIEW).setData(Uri.parse("content://com.android.calendar/time/$nine")).putExtra(MainActivity.UID, "gym"))
        val day = asked(graph.dayAsked)
        assertNotNull(day)
        assertEquals(LocalDate.of(2026, 12, 11) to "gym", day!!.day to day.uid)
    }
}
