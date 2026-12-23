package com.xern.xrncal

import android.content.Intent
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.ui.App
import com.xern.xrncal.ui.XrnTheme
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** New event, Search and Today asked for from the home screen (docs/spec.md, "The app's icon, held down"). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class HomeScreenAskTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val store = MemoryCalendarStore()
    private var now = Instant.parse("2026-12-11T01:00:00Z")
    private val graph = Graph(
        store = store,
        settings = MemorySettings(),
        account = MemoryAccount(),
        alarms = object : AlarmScheduler {
            override fun set(at: Long) = Unit
            override fun cancel() = Unit
        },
        rungLog = MemoryRungLog(),
        clock = { now },
    )

    private fun show() = compose.setContent { XrnTheme(dark = true) { App(graph) } }

    private fun calendar() = runBlocking { store.putCalendar(CalendarEntity("home", CalendarEntity.LOCAL, "Home", 0)) }

    private fun there(matcher: androidx.compose.ui.test.SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private val save = hasContentDescription("Save")

    @Test
    fun aNewEventAskedAsTheAppStartsWaitsForTheCalendars() {
        graph.ask("new")
        show()
        compose.waitForIdle()
        assertTrue(!there(save))
        calendar()
        compose.waitUntil(10_000) { there(save) }
        // On the day it was asked for, whatever this screen's own clock says.
        compose.waitUntil(5_000) { there(hasText("Fri 11 Dec", substring = true)) }
    }

    @Test
    fun aNewEventBeingWrittenIsNotThrownAwayForAnother() {
        calendar()
        graph.ask("new")
        show()
        compose.waitUntil(10_000) { there(save) }
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Dentist")
        graph.ask("new")
        compose.waitForIdle()
        compose.waitUntil(5_000) { there(hasSetTextAction() and hasText("Dentist")) }
    }

    /** "Dentist" at nine that day, open with "Dentist" typed over to "Doctor". */
    private fun changedEvent() {
        calendar()
        val ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//made up//EN\r\nBEGIN:VEVENT\r\nUID:d\r\nSUMMARY:Dentist\r\nDTSTART:20261211T020000Z\r\nDTEND:20261211T030000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        runBlocking { store.putRaw(ResourceEntity.indexed(ResourceEntity("r1", "home", ics = ics))) }
        graph.open("r1", Instant.parse("2026-12-11T02:00:00Z").toEpochMilli())
        show()
        compose.waitUntil(10_000) { there(hasSetTextAction() and hasText("Dentist")) }
        compose.onNode(hasSetTextAction() and hasText("Dentist")).performTextReplacement("Doctor")
        compose.waitForIdle()
    }

    private val doctor = hasSetTextAction() and hasText("Doctor")

    @Test
    fun aNewEventLeavesAnotherWithUnsavedChangesOpen() {
        changedEvent()
        graph.ask("new")
        compose.waitForIdle()
        assertTrue(there(doctor) && !there(hasText("Discard changes?")))
    }

    @Test
    fun searchAndTodayAskBeforeUnsavedChangesGo() {
        changedEvent()
        for (ask in listOf("search", "today")) {
            graph.ask(ask)
            compose.waitUntil(5_000) { there(hasText("Discard changes?")) }
            compose.onNode(hasText("Cancel") and hasClickAction()).performClick()
            compose.waitUntil(5_000) { !there(hasText("Discard changes?")) }
            assertTrue(there(doctor))
        }
        graph.ask("search")
        compose.waitUntil(5_000) { there(hasText("Discard changes?")) }
        compose.onNodeWithText("Discard").performClick()
        compose.waitUntil(10_000) { there(hasText("FUTURE")) && !there(doctor) }
    }

    @Test
    fun theShortcutsPassWhatIsAskedOnToTheCalendar() {
        val way = Robolectric.buildActivity(ShortcutActivity::class.java, Intent().putExtra(MainActivity.ASK, "search")).create().get()
        val next = Shadows.shadowOf(way).nextStartedActivity
        assertEquals(MainActivity::class.java.name to "search", next.component?.className to next.getStringExtra(MainActivity.ASK))
        // Not CLEAR_TASK: the calendar comes back with what it has open.
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, next.flags)
        assertTrue(way.isFinishing)
    }

    @Test
    fun searchAndTodayOpenOverWhateverIsOpen() {
        calendar()
        graph.ask("search")
        show()
        compose.waitUntil(10_000) { there(hasText("FUTURE")) && there(hasText("PAST")) }
        graph.ask("today")
        compose.waitUntil(10_000) { !there(hasText("PAST")) }
        compose.onNodeWithContentDescription("Today").assertExists()
    }

    @Test
    fun anythingElseAsksForNothing() = runBlocking {
        graph.ask("delete")
        graph.ask(null)
        assertNull(withTimeoutOrNull(300) { graph.asked.first() })
    }
}
