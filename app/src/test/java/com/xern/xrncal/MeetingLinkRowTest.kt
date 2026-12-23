package com.xern.xrncal

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.Ring
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.ui.App
import com.xern.xrncal.ui.XrnTheme
import com.xern.xrncal.work.ReminderNotes
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** An event's meeting link: a row of the editor, and Join on its reminder; nothing for an event without one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class MeetingLinkRowTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val store = MemoryCalendarStore()
    private val graph = Graph(
        store = store,
        settings = MemorySettings(),
        account = MemoryAccount(),
        alarms = object : AlarmScheduler {
            override fun set(at: Long) = Unit
            override fun cancel() = Unit
        },
        rungLog = MemoryRungLog(),
    )
    private val start = Instant.parse("2026-11-26T02:00:00Z")

    private fun opened(url: String?, readOnly: Boolean = false) {
        val ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Laptop//EN\r\nBEGIN:VEVENT\r\nUID:standup\r\nSUMMARY:Standup\r\n" +
            "DTSTART:20261126T020000Z\r\nDTEND:20261126T030000Z\r\n" + (url?.let { "URL:$it\r\n" } ?: "") + "END:VEVENT\r\nEND:VCALENDAR\r\n"
        runBlocking {
            store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0xFF308FFE.toInt(), readOnly = readOnly))
            store.putRaw(ResourceEntity.indexed(ResourceEntity("r1", "cal", ics = ics)))
        }
        compose.setContent { XrnTheme(dark = true, wallpaper = true) { App(graph) } }
        graph.open("r1", start.toEpochMilli())
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Description")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tapOpens() {
        compose.onNodeWithText("Meeting link").performScrollTo().performClick()
        val sent = Shadows.shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW to "https://meet.example.com/a,b", sent.action to sent.dataString)
    }

    @Test
    fun theRowOpensTheLink() {
        opened("""https://meet.example.com/a\,b""")
        compose.onNodeWithText("meet.example.com/a,b").assertExists()
        tapOpens()
    }

    @Test
    fun anEventThatCannotBeChangedOpensItsLinkToo() {
        opened("https://meet.example.com/a,b", readOnly = true)
        tapOpens()
    }

    @Test
    fun thereIsNoRowWithoutALinkOrForOneThatIsNotAWebAddress() {
        opened("file:///sdcard/a.html")
        compose.onAllNodes(hasText("Meeting link")).assertCountEquals(0)
    }

    @Test
    fun aReminderHasJoinForALinkAndUntilItStartsBeforeTheStart() {
        val context = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notes = context.getSystemService(NotificationManager::class.java)
        val day = LocalDate.parse("2026-11-26")
        val o = Occurrence("r1", "cal", "standup", null, "Standup", "", "", false, start, start.plusSeconds(3600), day, day, false, false, null)
        val before = start.minusSeconds(600)
        fun shown(o: Occurrence, now: Instant = before): List<android.app.Notification.Action> {
            ReminderNotes.show(context, Ring(o, 10, before.toEpochMilli()), h24 = true, now = now)
            return notes.activeNotifications.single().notification.actions.toList()
        }
        fun titles(o: Occurrence, now: Instant = before) = shown(o, now).map { it.title.toString() }
        assertEquals(listOf("Open", "Snooze 10 minutes", "Until it starts"), titles(o))
        // Three fit: Open makes room, a tap on the notification being the same.
        val linked = o.copy(link = "https://meet.example.com/abc")
        val actions = shown(linked)
        assertEquals(listOf("Join", "Snooze 10 minutes", "Until it starts"), actions.map { it.title.toString() })
        val join = Shadows.shadowOf(actions[0].actionIntent)
        assertEquals(Intent.ACTION_VIEW to "https://meet.example.com/abc", join.savedIntent.action to join.savedIntent.dataString)
        // The two snoozes are told apart, both for this date of the event.
        val snoozes = actions.drop(1).map { Shadows.shadowOf(it.actionIntent).savedIntent }
        assertEquals(listOf(ReminderNotes.SNOOZE, ReminderNotes.SNOOZE_START), snoozes.map { it.action })
        assertEquals(listOf(start.toEpochMilli(), start.toEpochMilli()), snoozes.map { it.getLongExtra("start", 0) })
        // Once it has started, on an all-day event, or on one with no length there is no start to wait for.
        assertEquals(listOf("Join", "Open", "Snooze 10 minutes"), titles(linked, now = start))
        assertEquals(listOf("Open", "Snooze 10 minutes"), titles(o.copy(allDay = true)))
        assertEquals(listOf("Open", "Snooze 10 minutes"), titles(o.copy(end = start)))
    }
}
