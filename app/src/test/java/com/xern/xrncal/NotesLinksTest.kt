package com.xern.xrncal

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
import com.xern.xrncal.ui.App
import com.xern.xrncal.ui.XrnTheme
import com.xern.xrncal.ui.notesLinkIntent
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** The addresses in an event's description: rows under it in the editor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class NotesLinksTest {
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

    private fun opened(notes: String, url: String? = null, readOnly: Boolean = false) {
        val ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Laptop//EN\r\nBEGIN:VEVENT\r\nUID:plan\r\nSUMMARY:Plan\r\nDESCRIPTION:$notes\r\n" +
            "DTSTART:20261126T020000Z\r\nDTEND:20261126T030000Z\r\n" + (url?.let { "URL:$it\r\n" } ?: "") + "END:VEVENT\r\nEND:VCALENDAR\r\n"
        runBlocking {
            store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0xFF308FFE.toInt(), readOnly = readOnly))
            store.putRaw(ResourceEntity.indexed(ResourceEntity("r1", "cal", ics = ics)))
        }
        compose.setContent { XrnTheme(dark = true, wallpaper = true) { App(graph) } }
        graph.open("r1", Instant.parse("2026-11-26T02:00:00Z").toEpochMilli())
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Description")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tap(text: String): Pair<String?, String?> {
        compose.onNodeWithText(text).performScrollTo().performClick()
        return Shadows.shadowOf(compose.activity).nextStartedActivity.let { it.action to it.dataString }
    }

    @Test
    fun eachAddressOpensInItsOwnApp() {
        opened("Plan (https://example.com/plan?v=2)\\, call tel:+61-2-5550-1234 or mailto:alex@example.com\\, not file:///etc/hostname")
        assertEquals(Intent.ACTION_VIEW to "https://example.com/plan?v=2", tap("https://example.com/plan?v=2"))
        // The dialler with the number in it: nothing is called.
        assertEquals(Intent.ACTION_DIAL to "tel:+61-2-5550-1234", tap("tel:+61-2-5550-1234"))
        assertEquals(Intent.ACTION_SENDTO to "mailto:alex@example.com", tap("mailto:alex@example.com"))
        compose.onAllNodes(hasText("file:///etc/hostname")).assertCountEquals(0)
    }

    @Test
    fun anEventThatCannotBeChangedOpensThemToo() {
        opened("See https://example.com/a", readOnly = true)
        assertEquals(Intent.ACTION_VIEW to "https://example.com/a", tap("https://example.com/a"))
    }

    @Test
    fun manyAreThreeRowsAndACountAndTheMeetingLinkIsNotRepeated() {
        opened((0..5).joinToString(" ") { "https://example.com/$it" }, url = "https://example.com/0")
        fun rows() = (0..5).filter { compose.onAllNodes(hasText("https://example.com/$it")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(1, 2, 3), rows())
        compose.onNodeWithText("+2").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(1, 2, 3, 4, 5), rows())
    }

    @Test
    fun nothingElseIsEverOpened() {
        for (link in listOf("file:///etc/hostname", "content://a/1", "intent://x#Intent;end", "javascript:alert(1)", "smsto:123")) assertNull(link, notesLinkIntent(link))
    }
}
