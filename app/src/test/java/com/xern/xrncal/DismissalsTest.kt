package com.xern.xrncal

import android.app.NotificationManager
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalDav
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.DavCalendar
import com.xern.xrncal.data.DavDelta
import com.xern.xrncal.data.DavFailure
import com.xern.xrncal.data.DavHome
import com.xern.xrncal.data.DavItem
import com.xern.xrncal.data.DismissalStore
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.data.MemorySnoozeLog
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.Ring
import com.xern.xrncal.data.Shade
import com.xern.xrncal.data.Showing
import com.xern.xrncal.data.Snooze
import com.xern.xrncal.domain.Dismissal
import com.xern.xrncal.domain.DismissalSync
import com.xern.xrncal.work.PrefsSnoozeLog
import com.xern.xrncal.work.ReminderNotes
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** A reminder dismissed on the laptop is gone from the phone, and one dismissed here is told to the laptop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DismissalsTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val nine = Instant.parse("2026-11-26T02:00:00Z")
    private var now = nine
    private val home = "https://dav.example/alex/"
    private val work = home + "work/"

    private val server = object : CalDav {
        var text: String? = null
        var down = false
        var refuses = false
        val asked = mutableListOf<String>()

        private fun <T> answer(what: String, value: () -> T): T {
            asked += what
            if (down) throw DavFailure(0, "unreachable")
            return value()
        }

        override fun findHome() = home
        override fun calendars(home: String) = listing(home).calendars
        override fun listing(home: String) = answer("list") { DavHome(listOf(DavCalendar(work, "Work", null, "c1", false)), null, text) }
        override fun dismissals(home: String) = answer("read") { text }
        override fun setDismissals(home: String, text: String) = answer("write") {
            if (refuses) 403 else 200.also { this.text = text }
        }
        override fun syncCollection(calendar: String, token: String?) = DavDelta("t2", emptyList(), emptyList())
        override fun etags(calendar: String) = emptyList<DavItem>()
        override fun multiget(calendar: String, hrefs: List<String>) = emptyList<DavItem>()
        override fun get(href: String): DavItem? = null
        override fun put(href: String, ics: String, etag: String?, create: Boolean) = 201 to "\"e2\""
        override fun delete(href: String, etag: String?) = 204
        override fun setColor(calendar: String, color: String) = 200
    }

    private class Alarm : AlarmScheduler {
        var at: Long? = null
        override fun set(at: Long) {
            this.at = at
        }
        override fun cancel() {
            at = null
        }
    }

    private val shade = object : Shade {
        val shown = mutableListOf<Showing>()
        override fun showing() = shown.toList()
        override fun withdraw(tag: String) {
            shown.removeAll { it.tag == tag }
        }
    }

    private val store = MemoryCalendarStore()
    private val alarm = Alarm()
    private val checks = Alarm()
    private val snoozes = MemorySnoozeLog()
    private val rung = mutableListOf<Pair<String, Int>>()
    private val graph = Graph(
        store = store,
        settings = MemorySettings(),
        account = MemoryAccount().also {
            it.address = home
            it.user = "alex"
            it.password = "made-up-password-1"
            it.home = home
        },
        alarms = alarm,
        rungLog = MemoryRungLog(),
        snoozes = snoozes,
        zone = { zone },
        clock = { now },
        client = { server },
        shade = shade,
        checks = checks,
    )

    /** An hour from nine o'clock on the 26th, with reminders [minutes] before. */
    private suspend fun event(uid: String, vararg minutes: Int, calendar: String = work, start: String = "090000", end: String = "100000") {
        store.putCalendar(CalendarEntity(calendar, if (calendar == work) CalendarEntity.CALDAV else CalendarEntity.LOCAL, "Work", 0, ctag = "c1", syncToken = "t1"))
        val ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Laptop//EN\r\nBEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20261101T000000Z\r\nSUMMARY:$uid\r\n" +
            "DTSTART;TZID=Asia/Ho_Chi_Minh:20261126T$start\r\nDTEND;TZID=Asia/Ho_Chi_Minh:20261126T$end\r\n" +
            minutes.joinToString("") { "BEGIN:VALARM\r\nACTION:DISPLAY\r\nDESCRIPTION:Reminder\r\nTRIGGER:-PT${it}M\r\nEND:VALARM\r\n" } + "END:VEVENT\r\nEND:VCALENDAR\r\n"
        val href = "$calendar$uid.ics"
        store.putRaw(ResourceEntity.indexed(ResourceEntity(uid, calendar, href, ResourceEntity.keyOf(href), "\"e1\"", ics)))
    }

    private fun before(minutes: Double) = nine.toEpochMilli() - (minutes * 60_000).toLong()
    private fun at(minutes: Double) {
        now = Instant.ofEpochMilli(before(minutes))
    }

    /** The laptop dismissed [uid] so many [minutes] before nine. */
    private fun laptop(uid: String, minutes: Double) {
        server.text = DismissalSync.write(DismissalSync.read(server.text)!! + Dismissal(uid, nine.toEpochMilli().toString(), before(minutes)))
    }

    /** The alarm goes off [minutes] before nine; each one shown is put in the shade as Android's is. */
    private suspend fun ring(minutes: Double) {
        at(minutes)
        graph.ring { r: Ring ->
            rung += r.occurrence.title to r.minutesBefore
            if (r.shared) shade.shown += Showing(ReminderNotes.tag(r.occurrence), r.occurrence.uid, r.occurrence.start.toEpochMilli().toString(), r.since, now.toEpochMilli())
        }
    }

    @Test
    fun oneDismissedOnTheLaptopDoesNotRingAndOneDueLaterDoes() = runBlocking {
        event("Trip", 30, 10)
        laptop("Trip", 29.9)
        ring(29.8) // the phone was off for a moment
        assertEquals(emptyList<Any>(), rung)
        assertEquals(before(10.0), alarm.at)
        ring(10.0)
        assertEquals(listOf("Trip" to 10), rung)
    }

    @Test
    fun aReminderDismissedWhileThePhoneWasOffSetsNoAlarm() = runBlocking {
        event("Trip", 30)
        laptop("Trip", 25.0)
        at(20.0)
        assertEquals(SyncEnd.DONE, graph.syncNow())
        assertNull(alarm.at)
    }

    @Test
    fun anySyncTakesDownWhatTheLaptopDismissed() = runBlocking {
        event("Gym", 10)
        event("Dentist", 10)
        ring(10.0)
        assertEquals(2, shade.shown.size)
        laptop("Gym", 9.0)
        at(8.0)
        graph.syncNow()
        assertEquals(listOf("Dentist"), shade.shown.map { it.uid })
    }

    @Test
    fun itIsAskedAFewTimesWhileOneShowsAndThenNoMore() = runBlocking {
        event("Gym", 30)
        event("Dentist", 30)
        ring(30.0)
        assertEquals(before(28.0), checks.at)
        server.asked.clear()
        at(28.0)
        graph.checkBack()
        // The one property, not the calendars.
        assertEquals(listOf("read"), server.asked)
        assertEquals(before(25.0), checks.at)
        laptop("Gym", 27.0)
        at(25.0)
        graph.checkBack()
        assertEquals(listOf("Dentist"), shade.shown.map { it.uid })
        assertEquals(before(15.0), checks.at)
        at(15.0)
        graph.checkBack()
        assertNull(checks.at)

        // Dealt with before the check: nothing asked.
        shade.shown.clear()
        server.asked.clear()
        graph.checkBack()
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun oneDismissedHereIsSentAtOnceWithoutASync() = runBlocking {
        event("Gym", 10)
        laptop("Swim", 25.0)
        ring(10.0)
        server.asked.clear()
        at(9.0)
        assertTrue(graph.dismissed("Gym", nine.toEpochMilli()))
        assertEquals(listOf("read", "write"), server.asked)
        assertEquals(
            setOf(Dismissal("Swim", nine.toEpochMilli().toString(), before(25.0)), Dismissal("Gym", nine.toEpochMilli().toString(), before(9.0))),
            DismissalSync.read(server.text)!!.toSet(),
        )
        // Opened from the notification too: another button's tap leaves it there, and this takes it down.
        assertEquals(emptyList<Showing>(), shade.shown)
    }

    @Test
    fun oneDismissedOutOfReachSaysSoAndGoesWithTheNextSync() = runBlocking {
        event("Gym", 10)
        server.down = true
        at(9.0)
        assertFalse(graph.dismissed("Gym", nine.toEpochMilli()))
        server.down = false
        graph.syncNow()
        assertEquals(listOf("Gym"), DismissalSync.read(server.text)!!.map { it.uid })
        server.asked.clear()
        graph.syncNow()
        assertFalse("write" in server.asked)
    }

    @Test
    fun aSnoozeSetBeforeItIsDismissedEndsAndOneSetAfterStands() = runBlocking {
        event("Early", 10)
        event("Late", 10)
        ring(10.0)
        shade.shown.clear()
        at(9.0)
        graph.reminders.snooze("Early", nine.toEpochMilli(), 10, 5)
        graph.reminders.snooze("Late", nine.toEpochMilli(), 10, 5)
        laptop("Early", 8.5)
        laptop("Late", 9.5)
        at(8.0)
        graph.syncNow()
        assertEquals(listOf("Late"), snoozes.snoozed.values.map { it.resourceId })
        rung.clear()
        ring(4.0)
        assertEquals(listOf("Late" to 10), rung)
        // It is the snooze's: the dismissal from before it doesn't take it down, one from after does.
        assertEquals(listOf("Late"), shade.shown.map { it.uid })
        laptop("Late", 3.0)
        at(2.0)
        graph.checkBack()
        assertEquals(emptyList<Showing>(), shade.shown)
    }

    @Test
    fun anEventMovedRingsAgain() = runBlocking {
        event("Gym", 10)
        laptop("Gym", 9.0)
        event("Gym", 10, start = "091500", end = "101500")
        ring(-5.0)
        assertEquals(listOf("Gym" to 10), rung)
        // The old time's notification swiped away now says nothing about the new one.
        assertTrue(graph.dismissed("Gym", nine.toEpochMilli()))
        assertEquals(before(9.0), DismissalSync.read(server.text)!!.single().at)
    }

    @Test
    fun thePhonesOwnEventsStayOutOfIt() = runBlocking {
        event("Private", 10, calendar = "local:1")
        laptop("Private", 10.0)
        ring(10.0)
        assertEquals(listOf("Private" to 10), rung)
        assertEquals(emptyList<Showing>(), shade.shown)
        assertNull(checks.at)
        server.asked.clear()
        assertTrue(graph.dismissed("Private", nine.toEpochMilli()))
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun aServerThatWillNotKeepThemIsAskedOnceAndALaterVersionsAreLeftAlone() = runBlocking {
        event("Gym", 10)
        event("Call", 10)
        server.refuses = true
        assertTrue(graph.dismissed("Gym", nine.toEpochMilli()))
        assertTrue(graph.dismissed("Call", nine.toEpochMilli()))
        assertEquals(SyncEnd.DONE, graph.syncNow())
        assertEquals(1, server.asked.count { it == "write" })

        val kept = DismissalStore(clock = { now.toEpochMilli() })
        kept.add("Gym", nine.toEpochMilli().toString())
        assertNull(kept.merge("2\nwhatever"))
        assertNotNull(kept.merge(null))
    }

    @Test
    fun theyAreKeptAcrossStarts() {
        val prefs = MapPrefs(emptyMap())
        DismissalStore(prefs, { now.toEpochMilli() }).add("họp | A&B", "20261126")
        assertEquals(now.toEpochMilli(), DismissalStore(prefs).at("họp | A&B", "20261126"))
        val snooze = Snooze("Gym", 5, 10, 7, 6)
        PrefsSnoozeLog(prefs).snoozed = mapOf("k" to snooze)
        assertEquals(mapOf("k" to snooze), PrefsSnoozeLog(prefs).snoozed)
        // One set before this was kept has no such time: any dismissal is later.
        val old = MapPrefs(mapOf("snoozed" to """{"k":{"id":"Gym","start":5,"before":10,"at":7}}"""))
        assertEquals(mapOf("k" to snooze.copy(setAt = 0)), PrefsSnoozeLog(old).snoozed)
    }

    /** What Android is handed: a swipe is heard of, and the notification says what it is for. */
    @Test
    fun theNotificationSaysWhenItIsSwipedAwayAndWhatItIsFor() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val notes = context.getSystemService(NotificationManager::class.java)
        event("Gym", 10)
        event("Private", 10, calendar = "local:1")
        at(10.0)
        graph.ring { ReminderNotes.show(context, it, h24 = true) }
        val shown = notes.activeNotifications.associateBy { it.notification.extras.getString("android.title") }
        assertNull(shown.getValue("Private").notification.deleteIntent)
        val swiped = Shadows.shadowOf(shown.getValue("Gym").notification.deleteIntent).savedIntent
        assertEquals(ReminderNotes.DISMISS, swiped.action)
        assertEquals("Gym" to nine.toEpochMilli(), swiped.getStringExtra("id") to swiped.getLongExtra("start", 0))
        val opened = Shadows.shadowOf(shown.getValue("Gym").notification.contentIntent).savedIntent
        assertTrue(opened.getBooleanExtra(MainActivity.REMINDER, false))
        assertEquals(MainActivity.FROM_HERE, opened.component?.className)

        val android = ReminderNotes.AndroidShade(context)
        val gym = android.showing().single()
        assertEquals(listOf("Gym", nine.toEpochMilli().toString(), before(10.0)), listOf(gym.uid, gym.start, gym.since))
        android.withdraw(gym.tag)
        assertEquals(listOf("Private"), notes.activeNotifications.map { it.notification.extras.getString("android.title") })
    }
}
