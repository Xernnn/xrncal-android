package com.xern.xrncal

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.ui.App
import com.xern.xrncal.ui.XrnTheme
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A page over the calendar takes the taps and the reading, whatever part of it is bare. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class CoverTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val graph = Graph(
        store = MemoryCalendarStore(),
        settings = MemorySettings(),
        account = MemoryAccount(),
        alarms = object : AlarmScheduler {
            override fun set(at: Long) = Unit
            override fun cancel() = Unit
        },
        rungLog = MemoryRungLog(),
        clock = { Instant.parse("2026-12-11T01:00:00Z") },
    )

    /** The title of Accounts lies over the month's name: a tap there opened the month picker. */
    @Test
    fun aTapOnAPagesTitleDoesNotReachTheCalendarBehind() {
        compose.setContent { XrnTheme(dark = true) { App(graph) } }
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Accounts").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("CalDAV").assertExists()
        // Nothing of the calendar is read out either.
        compose.onAllNodes(hasContentDescription("Menu")).assertCountEquals(0)
        for (x in listOf(0.2f, 0.4f, 0.6f, 0.8f, 0.95f)) {
            compose.onRoot().performTouchInput { click(Offset(x * width, 28f)) }
            compose.waitForIdle()
        }
        compose.onAllNodes(hasContentDescription("Previous year")).assertCountEquals(0)
        compose.onAllNodes(hasText("Add appointment") and hasClickAction()).assertCountEquals(0)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Menu").assertExists()
    }

    @Test
    fun searchOpensReadyToTypeIn() {
        compose.setContent { XrnTheme(dark = true) { App(graph) } }
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Search").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }
}
