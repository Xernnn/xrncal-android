package com.xern.xrncal

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.ui.Anchor
import com.xern.xrncal.ui.Drop
import com.xern.xrncal.ui.ListScreen
import com.xern.xrncal.ui.Look
import com.xern.xrncal.ui.XrnTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The List view with a made-up calendar, an event every other day: the small month and the title
 * follow the list as it is scrolled, a date tapped in the small month brings the list to it every
 * time, and an event held in the list moves to a date of the small month it is dropped on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class ListViewTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("Australia/Sydney")
    private val wednesday = LocalDate.parse("2026-11-25")
    private val look = Look(mapOf("work" to 0xFF33B679.toInt(), "feed" to 0xFF8E24AA.toInt()), wednesday, h24 = true, lunar = false, weekNumbers = false, zone = zone, readOnly = setOf("feed"))

    private fun event(day: LocalDate, cal: String = "work"): Occurrence {
        val s = day.atTime(9, 0).atZone(zone)
        return Occurrence("r-$day", cal, "u-$day", null, "Visit $day", "", "", false, s.toInstant(), s.plusHours(1).toInstant(), day, day, false, false, null)
    }

    // Every other day from August to March.
    private val all = generateSequence(LocalDate.parse("2026-08-01")) { it.plusDays(2) }.takeWhile { it.isBefore(LocalDate.parse("2027-03-01")) }.map { event(it) }.toList()

    private val months = mutableListOf<YearMonth>()
    private val drops = mutableListOf<Drop>()
    private val opened = mutableListOf<String>()

    private fun between(events: List<Occurrence>, from: LocalDate, to: LocalDate) = events.filter { !it.firstDay.isAfter(to) && !it.lastDay.isBefore(from) }

    private fun list(events: List<Occurrence> = all) = compose.setContent {
        XrnTheme(dark = true) {
            Box(Modifier.size(400.dp, 700.dp).testTag("page")) {
                ListScreen(
                    YearMonth.from(wednesday), Anchor(wednesday), DayOfWeek.MONDAY, look, null,
                    read = { from, to -> between(events, from, to) },
                    dayWithEvents = { _, _, _ -> null },
                    monthEvents = { from, to -> between(events, from, to) },
                    onEvent = { opened += it.title },
                    onMonth = { if (months.lastOrNull() != it) months += it },
                    onDrop = { drops += it },
                )
            }
        }
    }

    private fun touch(block: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("page").performTouchInput(block)
        compose.waitForIdle()
    }

    /** The list moved up [by] px (down, when negative), slowly so that it doesn't fling, [times] over. A day with its event is about 100 px. */
    private fun scrollDown(times: Int, by: Float = 300f) = repeat(times) { touch { swipe(Offset(200f, 500f + by / 2), Offset(200f, 500f - by / 2), 1500) } }

    /** Where [text] is drawn on screen (the small month's neighbours are off it), the last of them: this month's day, not the month before's. */
    private fun shown(text: String): Rect =
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.left >= 0f && it.right <= 400f && it.width > 0f }.maxBy { it.top }

    @Test
    fun itOpensAtItsDateAndTheMonthFollowsTheList() {
        list()
        compose.onNodeWithText("25 WEDNESDAY").assertIsDisplayed()
        assertEquals(listOf(YearMonth.of(2026, 11)), months)
        // Down past the end of November, three days with events at a time.
        scrollDown(4)
        compose.onNodeWithText("25 WEDNESDAY").assertIsNotDisplayed()
        compose.onNodeWithText("DECEMBER").assertIsNotDisplayed()
        assertEquals(listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 12)), months)
        // And back up into it.
        scrollDown(4, by = -300f)
        assertEquals(YearMonth.of(2026, 11), months.last())
    }

    @Test
    fun aBusyCalendarStaysOnItsDateWhileMonthsAreReadInAboveIt() {
        // Two events a day for three years: half a year read in above is hundreds of rows.
        val busy = generateSequence(LocalDate.parse("2025-01-01")) { it.plusDays(1) }.takeWhile { it.isBefore(LocalDate.parse("2028-01-01")) }
            .flatMap { day -> listOf(event(day), event(day).copy(resourceId = "r2-$day", title = "Call $day", start = event(day).start.plusSeconds(7200), end = event(day).end.plusSeconds(7200))) }.toList()
        var reads = 0
        compose.setContent {
            XrnTheme(dark = true) {
                Box(Modifier.size(400.dp, 700.dp).testTag("page")) {
                    ListScreen(
                        YearMonth.from(wednesday), Anchor(wednesday), DayOfWeek.MONDAY, look, null,
                        read = { from, to -> reads++; between(busy, from, to) },
                        dayWithEvents = { _, _, _ -> null },
                        monthEvents = { from, to -> between(busy, from, to) },
                        onEvent = {}, onMonth = { if (months.lastOrNull() != it) months += it },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        compose.onNodeWithText("25 WEDNESDAY").assertIsDisplayed()
        compose.onNodeWithText("Visit 2026-11-25").assertIsDisplayed()
        assertEquals(listOf(YearMonth.of(2026, 11)), months)
        // The first half-year, then one more above it: no more until the owner scrolls near an end.
        assertTrue("$reads reads", reads <= 2)
    }

    @Test
    fun aDateTappedInTheSmallMonthBringsTheListThereEveryTime() {
        list()
        scrollDown(1, by = 250f)
        compose.onNodeWithText("25 WEDNESDAY").assertIsNotDisplayed()
        assertEquals(YearMonth.of(2026, 11), months.last())
        // The date it opened at, tapped: it used to do nothing, as nothing had changed.
        touch { click(shown("25").center) }
        compose.onNodeWithText("25 WEDNESDAY").assertIsDisplayed()
        assertEquals(YearMonth.of(2026, 11), months.last())
        // Again after scrolling, and a date further on.
        scrollDown(1, by = 250f)
        touch { click(shown("25").center) }
        compose.onNodeWithText("25 WEDNESDAY").assertIsDisplayed()
        touch { click(shown("13").center) }
        compose.onNodeWithText("13 FRIDAY").assertIsDisplayed()
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun aSwipeOfTheSmallMonthBringsTheListToThatMonth() {
        list()
        touch { swipe(Offset(350f, 100f), Offset(50f, 100f), 150) }
        assertEquals(YearMonth.of(2026, 12), months.last())
        // December's first day with an event, the 1st.
        compose.onNodeWithText("1 TUESDAY").assertIsDisplayed()
    }

    @Test
    fun anEventHeldInTheListMovesToTheDateItIsDroppedOn() {
        list()
        val from = compose.onNodeWithText("Visit 2026-11-25").fetchSemanticsNode().boundsInRoot.center
        val to = shown("27").center
        touch {
            down(from)
            advanceEventTime(700)
            for (i in 1..10) moveTo(from + (to - from) * (i / 10f), delayMillis = 8)
            up()
        }
        assertEquals(listOf<Drop>(Drop.Days(all.first { it.firstDay == wednesday }, 2)), drops)
        assertEquals(emptyList<String>(), opened)
        // A tap still opens it.
        touch { click(from) }
        assertEquals(listOf("Visit 2026-11-25"), opened)
    }

    @Test
    fun anEventLetGoOffTheSmallMonthOrOfAReadOnlyCalendarStays() {
        list(all.map { if (it.firstDay == wednesday) it.copy(calendarId = "feed") else it })
        val held = compose.onNodeWithText("Visit 2026-11-25").fetchSemanticsNode().boundsInRoot.center
        val to = shown("27").center
        touch {
            down(held)
            advanceEventTime(700)
            moveTo(to, delayMillis = 50)
            up()
        }
        val other = compose.onNodeWithText("Visit 2026-11-27").fetchSemanticsNode().boundsInRoot.center
        touch {
            down(other)
            advanceEventTime(700)
            moveTo(other + Offset(0f, 60f), delayMillis = 50)
            up()
        }
        assertEquals(emptyList<Drop>(), drops)
        assertTrue(opened.isEmpty())
    }
}
