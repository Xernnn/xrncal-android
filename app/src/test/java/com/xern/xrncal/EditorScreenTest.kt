package com.xern.xrncal

import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.data.CalendarInfo
import com.xern.xrncal.data.Settings
import com.xern.xrncal.domain.EventReminder
import com.xern.xrncal.domain.EventTemplate
import com.xern.xrncal.domain.Reminders
import com.xern.xrncal.ui.App
import com.xern.xrncal.ui.EditorState
import com.xern.xrncal.ui.OptionPage
import com.xern.xrncal.ui.OptionPageScreen
import com.xern.xrncal.ui.XrnTheme
import com.xern.xrncal.ui.newDraft
import com.xern.xrncal.ui.reminderLine
import com.xern.xrncal.ui.templateLength
import com.xern.xrncal.ui.toggled
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The editor used as a finger uses it, over the whole app (docs/spec.md, phase 2 items 8 and 9, and "Motion"). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class EditorScreenTest {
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

    private fun open() {
        runBlocking { store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0xFF308FFE.toInt())) }
        compose.setContent { XrnTheme(dark = true, wallpaper = true) { App(graph) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Add")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun stored() = runBlocking { store.everything() }

    private fun add() {
        compose.onNodeWithContentDescription("Add").performClick()
        compose.onNodeWithText("Add appointment").performClick()
        compose.waitForIdle()
    }

    /** The page is on screen until the event is saved and it has moved away, and each tap in that time saved it again. */
    @Test
    fun saveTappedTwiceMakesOneEvent() {
        open()
        add()
        compose.onNodeWithContentDescription("Title").performTextInput("Dentist")
        val save = compose.onNodeWithContentDescription("Save").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread {
            save()
            save()
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Save")).fetchSemanticsNodes().isEmpty() }
        Thread.sleep(200)
        assertEquals(listOf("Dentist"), stored().map { it.title })
    }

    /** A second tap on ✕ while the editor moves away found nothing open, and would have closed the app. */
    @Test
    fun cancelTappedTwiceLeavesTheCalendar() {
        open()
        add()
        val cancel = compose.onNodeWithContentDescription("Cancel").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread {
            cancel()
            cancel()
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Menu").assertExists()
    }

    /** A back swipe draws the page away under the finger: given up, the page is back and works; let go, it has gone. */
    @Test
    fun aBackSwipeMovesThePageAndCanBeGivenUp() {
        open()
        add()
        val dispatcher = compose.activity.onBackPressedDispatcher
        fun event(progress: Float) = BackEventCompat(0f, 400f, progress, BackEventCompat.EDGE_LEFT)
        fun top() = compose.onNodeWithContentDescription("Title").fetchSemanticsNode().positionInRoot.y
        fun swipe() {
            compose.runOnUiThread { dispatcher.dispatchOnBackStarted(event(0f)) }
            for (p in listOf(0.2f, 0.5f, 0.8f)) {
                compose.runOnUiThread { dispatcher.dispatchOnBackProgressed(event(p)) }
                compose.waitForIdle()
            }
        }
        val resting = top()
        swipe()
        assertTrue("the page follows the finger", top() > resting + 10)
        compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertEquals(resting, top(), 0.5f)
        compose.onNodeWithContentDescription("Title").performTextInput("Dentist")
        compose.onNodeWithContentDescription("Title").assertTextContains("Dentist")
        swipe()
        compose.runOnUiThread { dispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription("Title")).assertCountEquals(0)
        assertEquals(emptyList<Any>(), stored())
    }

    /** With none kept nothing said that there are templates at all. */
    @Test
    fun aNewEventSaysWhereTheTemplatesAreAndKeepsOne() {
        open()
        add()
        compose.onNodeWithText("Template").performClick()
        compose.onNodeWithText("None yet").assertExists()
        compose.onAllNodes(hasText("Save this one")).assertCountEquals(0)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Title").performTextInput("Gym")
        compose.onNodeWithText("Template").performClick()
        compose.onNodeWithText("Save this one").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Gym"), graph.templates.value.map { it.title })
        // And a new one starts from it.
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.waitForIdle()
        add()
        compose.onNodeWithText("Template").performClick()
        compose.onNodeWithText("Gym").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Title").assertTextContains("Gym")
    }

    @Test
    fun remindersAndRepeatAreSetFromTheirRows() {
        open()
        add()
        compose.onNodeWithContentDescription("Title").performTextInput("Piano")
        compose.onNodeWithText("Repeat").performScrollTo().performClick()
        compose.onNodeWithText("Every day").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reminder").performScrollTo().performClick()
        compose.onNodeWithText("5 minutes").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithContentDescription("Save").performClick()
        compose.waitUntil(5_000) { stored().isNotEmpty() }
        val ics = stored().single().ics
        assertTrue(ics, "RRULE:FREQ=DAILY" in ics)
        assertTrue(ics, "TRIGGER:-PT5M" in ics)
    }

    /** What was searched for is still there after a look at one of the events found. */
    @Test
    fun aSearchIsKeptWhileOneOfItsEventsIsOpen() {
        val today = LocalDate.now()
        open()
        runBlocking { graph.events.create("cal", newDraft(today.plusDays(1), 9, Instant.now(), ZoneId.systemDefault(), 60).copy(title = "Dentist")) }
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Search").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("denti")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Dentist")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Dentist").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Cancel")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertTextContains("denti")
    }

    /** Options named the phone's calendar as the default while new events went to the server's. */
    @Test
    fun optionsNamesTheCalendarNewEventsGoIn() {
        val calendars = listOf(
            CalendarInfo("phone", "Phone", 0, false, true, EventRepository.LOCAL_GROUP),
            CalendarInfo("home", "Home", 0, false, true, EventRepository.SERVER_GROUP),
        )
        compose.setContent { XrnTheme { OptionPageScreen(OptionPage.APPOINTMENTS, Settings(), calendars, {}, { _, _ -> }, {}) } }
        compose.onNodeWithText("Home").assertExists()
    }

    @Test
    fun aReminderIsTickedAndUnticked() {
        val quarter = EventReminder(15)
        val mail = EventReminder(60, email = true)
        assertEquals("None", reminderLine(emptyList()))
        assertEquals("15 minutes, 1 hour (email)", reminderLine(toggled(listOf(mail), quarter).sortedBy { it.minutesBefore }))
        assertEquals(listOf(mail), toggled(listOf(quarter, mail), quarter))
    }

    @Test
    fun allDaySwapsTheUntouchedReminderAndMendsTheEnd() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val defaults = Reminders.Defaults(15, 720)
        val state = EditorState(newDraft(LocalDate.parse("2026-12-23"), 9, Instant.parse("2026-12-23T01:00:00Z"), zone, 60, defaults.forNew(false)), "cal")
        state.switchAllDay(true, defaults)
        assertEquals(defaults.forNew(true), state.reminders)
        state.startTime = LocalTime.parse("10:00")
        state.switchAllDay(false, defaults)
        assertEquals(defaults.forNew(false), state.reminders)
        assertEquals(LocalTime.parse("11:00"), state.endTime)
    }

    @Test
    fun aTemplateSaysHowLongItIs() {
        assertEquals(
            listOf("45 min", "2 h", "1 h 15 min", "All day", "3 days"),
            listOf(
                EventTemplate("a", "", false, 45), EventTemplate("a", "", false, 120), EventTemplate("a", "", false, 75),
                EventTemplate("a", "", true), EventTemplate("a", "", true, days = 3),
            ).map(::templateLength),
        )
    }
}
