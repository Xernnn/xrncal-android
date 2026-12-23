package com.xern.xrncal

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.ui.App
import com.xern.xrncal.ui.XrnTheme
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
        assert(!there(save))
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
