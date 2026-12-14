package com.xern.xrncal

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.ui.Drop
import com.xern.xrncal.ui.Look
import com.xern.xrncal.ui.MonthPage
import com.xern.xrncal.ui.TimeGridPage
import com.xern.xrncal.ui.XrnTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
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
 * A finger on the day, week and month views: what holding an event and dragging it drops, by its
 * body, by its bottom edge, between the all-day strip and the hours and across the month, and that
 * taps, scrolling and turning the page still do what they did.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class DragGestureTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("Australia/Sydney")
    private val monday = LocalDate.parse("2026-11-23")
    private val week = (0L until 7L).map { monday.plusDays(it) }
    private val look = Look(mapOf("work" to 0xFF33B679.toInt(), "feed" to 0xFF8E24AA.toInt()), monday, h24 = true, lunar = false, weekNumbers = false, zone = zone, readOnly = setOf("feed"))

    private fun d(s: String) = LocalDate.parse(s)

    private fun timed(title: String, from: String, to: String, cal: String = "work"): Occurrence {
        val s = LocalDateTime.parse(from).atZone(zone)
        val e = LocalDateTime.parse(to).atZone(zone)
        return Occurrence("r-$title", cal, "u-$title", null, title, "", "", false, s.toInstant(), e.toInstant(), s.toLocalDate(), e.minusNanos(1).toLocalDate(), false, false, null)
    }

    private fun allDay(title: String, first: String, last: String = first, cal: String = "work") =
        Occurrence("r-$title", cal, "u-$title", null, title, "", "", true, d(first).atStartOfDay(zone).toInstant(), d(last).plusDays(1).atStartOfDay(zone).toInstant(), d(first), d(last), false, false, null)

    private val lunch = timed("Lunch", "2026-11-25T08:00", "2026-11-25T09:00")
    private val trip = allDay("Trip", "2026-11-25", "2026-11-26")

    private val drops = mutableListOf<Drop>()
    private val opened = mutableListOf<String>()
    private val slots = mutableListOf<Pair<LocalDate, Int>>()
    private val ranges = mutableListOf<Triple<LocalDate, Int, Int>>()
    private val scroll = ScrollState(0)
    private val pager = PagerState(currentPage = 1) { 3 }

    /** 40 dp an hour from midnight, one px a dp; the page is the middle one of three, as the app's pager holds it. */
    private fun grid(events: List<Occurrence>, days: List<LocalDate> = week) = compose.setContent {
        XrnTheme(dark = true) {
            Box(Modifier.size(400.dp, 700.dp).testTag("page")) {
                HorizontalPager(pager) { page ->
                    TimeGridPage(days.map { it.plusWeeks(page - 1L) }, events, look, lunch.start, { opened += it.title }, { day, h -> slots += day to h }, scroll, 40.dp, onDrop = { drops += it }, timedMinutes = 45, onRange = { day, from, to -> ranges += Triple(day, from, to) })
                }
            }
        }
    }

    private fun month(events: List<Occurrence>) = compose.setContent {
        XrnTheme(dark = true) {
            Box(Modifier.size(400.dp, 700.dp).testTag("page")) {
                HorizontalPager(pager) { page ->
                    MonthPage(YearMonth.of(2026, 11).plusMonths(page - 1L), DayOfWeek.MONDAY, events, look, { day -> slots += day to -1 }, { opened += it.title }, onDrop = { drops += it })
                }
            }
        }
    }

    private fun bounds(title: String): Rect = compose.onNodeWithText(title, substring = true, useUnmergedTree = false).fetchSemanticsNode().boundsInRoot

    private fun touch(block: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("page").performTouchInput(block)
        compose.waitForIdle()
    }

    /** Holds at [from] past the long press, then goes by [by] in steps, and lets go. */
    private fun drag(from: Offset, by: Offset) = touch {
        down(from)
        advanceEventTime(700)
        for (i in 1..10) moveTo(from + by * (i / 10f), delayMillis = 8)
        up()
    }

    private val col = 370f / 7
    private val row = 112f

    @Test
    fun anEventHeldByItsMiddleMoves() {
        grid(listOf(lunch))
        // A day later and an hour and a half down.
        drag(bounds("Lunch").center, Offset(col, 60f))
        assertEquals(listOf<Drop>(Drop.Timed(lunch, d("2026-11-25"), 8 * 60, d("2026-11-26"), 9 * 60 + 30)), drops)
        assertEquals(emptyList<String>(), opened)
        assertEquals(1, pager.currentPage)
        assertEquals(0, scroll.value)
    }

    @Test
    fun anEventHeldByItsBottomEdgeEndsLaterOrSooner() {
        grid(listOf(lunch))
        val b = bounds("Lunch")
        drag(Offset(b.center.x, b.bottom - 4f), Offset(0f, 62f))
        // Across the days it stays on its own.
        drag(Offset(b.center.x, b.bottom - 4f), Offset(2 * col, -20f))
        // Never shorter than a quarter hour.
        drag(Offset(b.center.x, b.bottom - 4f), Offset(0f, -200f))
        assertEquals(listOf(10 * 60 + 30, 8 * 60 + 30, 8 * 60 + 15).map { Drop.End(lunch, d("2026-11-25"), it) }, drops)
    }

    @Test
    fun anEventHeldByItsTopEdgeStartsEarlierOrLater() {
        grid(listOf(lunch))
        val b = bounds("Lunch")
        drag(Offset(b.center.x, b.top + 4f), Offset(0f, -62f))
        // Across the days it stays on its own.
        drag(Offset(b.center.x, b.top + 4f), Offset(-2 * col, 20f))
        // Never shorter than a quarter hour.
        drag(Offset(b.center.x, b.top + 4f), Offset(0f, 200f))
        assertEquals(listOf(6 * 60 + 30, 8 * 60 + 30, 8 * 60 + 45).map { Drop.Start(lunch, d("2026-11-25"), it) }, drops)
    }

    @Test
    fun onlyTheDayAnEventStartsOnHasItsTopEdge() {
        val night = timed("Night", "2026-11-24T21:00", "2026-11-25T03:00")
        grid(listOf(night))
        // Wednesday's part, from midnight: held at its top, it moves.
        val b = compose.onAllNodesWithTextBounds("Night").maxBy { it.left }
        drag(Offset(b.center.x, b.top + 4f), Offset(0f, 40f))
        assertEquals(listOf<Drop>(Drop.Timed(night, d("2026-11-25"), 0, d("2026-11-25"), 60)), drops)
    }

    @Test
    fun emptyHoursHeldAndDraggedPickANewEventsTimes() {
        grid(listOf(lunch))
        val b = bounds("Lunch")
        // Held in the quarter hour from 10:15 on the Wednesday: down to 11:45, then up to 09:00.
        val at = Offset(b.center.x, b.top + 90f)
        drag(at, Offset(0f, 60f))
        drag(at, Offset(0f, -50f))
        assertEquals(listOf(Triple(d("2026-11-25"), 10 * 60 + 15, 11 * 60 + 45), Triple(d("2026-11-25"), 9 * 60, 10 * 60 + 30)), ranges)
        assertEquals(emptyList<Pair<LocalDate, Int>>(), slots)
        assertEquals(0, scroll.value)
        assertEquals(1, pager.currentPage)
    }

    @Test
    fun onlyTheDayAnEventEndsOnHasItsEdge() {
        val night = timed("Night", "2026-11-24T21:00", "2026-11-25T03:00")
        grid(listOf(night))
        // Wednesday's part, from midnight to three.
        val b = compose.onAllNodesWithTextBounds("Night").maxBy { it.left }
        drag(Offset(b.center.x, b.bottom - 4f), Offset(0f, 40f))
        assertEquals(listOf<Drop>(Drop.End(night, d("2026-11-25"), 4 * 60)), drops)
    }

    @Test
    fun anEventDraggedAboveTheHoursBecomesAllDay() {
        grid(listOf(lunch, trip))
        val b = bounds("Lunch")
        drag(b.center, Offset(-col, bounds("Trip").center.y - b.center.y))
        assertEquals(listOf<Drop>(Drop.ToAllDay(lunch, d("2026-11-25"), d("2026-11-24"))), drops)
    }

    @Test
    fun aWeekWithoutAllDayEventsTakesOneToo() {
        grid(listOf(lunch))
        // Up to the days' names.
        drag(bounds("Lunch").center, Offset(0f, 20f - bounds("Lunch").center.y))
        assertEquals(listOf<Drop>(Drop.ToAllDay(lunch, d("2026-11-25"), d("2026-11-25"))), drops)
        assertEquals(0, scroll.value)
    }

    @Test
    fun theHoursStayWhileAnEventIsHeldOverTheStrip() {
        grid(listOf(lunch, trip))
        compose.runOnIdle { kotlinx.coroutines.runBlocking { scroll.scrollTo(200) } }
        val from = bounds("Lunch").center
        touch {
            down(from)
            advanceEventTime(700)
            moveTo(Offset(from.x, bounds("Trip").center.y), delayMillis = 8)
            advanceEventTime(500)
            up()
        }
        assertEquals(200, scroll.value)
        assertEquals(listOf<Drop>(Drop.ToAllDay(lunch, d("2026-11-25"), d("2026-11-25"))), drops)
    }

    @Test
    fun anAllDayEventDraggedToTheHoursGetsATime() {
        grid(listOf(lunch, trip))
        val t = bounds("Trip")
        // Held on its first day, in its middle; to Friday, its top at 08:00 as lunch's is.
        val from = Offset(t.left + 10f, t.center.y)
        drag(from, Offset(2 * col, bounds("Lunch").top - t.top))
        assertEquals(listOf<Drop>(Drop.ToTimed(trip, d("2026-11-27"), 8 * 60)), drops)
        // Coming down from the strip didn't scroll the hours.
        assertEquals(0, scroll.value)
    }

    @Test
    fun comingDownFromTheStripLeavesTheHoursWhereTheyWere() {
        grid(listOf(trip))
        compose.runOnIdle { kotlinx.coroutines.runBlocking { scroll.scrollTo(200) } }
        val t = bounds("Trip")
        val from = Offset(t.left + 10f, t.center.y)
        // Slowly through the first 56 dp, where a held event scrolls them.
        touch {
            down(from)
            advanceEventTime(700)
            for (i in 1..50) moveTo(from + Offset(0f, i * 1f), delayMillis = 16)
            up()
        }
        assertEquals(200, scroll.value)
        assertEquals(1, drops.size)
        // Back to the top after being down among them, they scroll.
        touch {
            down(from)
            advanceEventTime(700)
            moveTo(from + Offset(0f, 200f), delayMillis = 50)
            moveTo(from + Offset(0f, 30f), delayMillis = 50)
            advanceEventTime(500)
            up()
        }
        assertEquals(0, scroll.value)
    }

    @Test
    fun anAllDayEventInTheStripMovesByDays() {
        grid(listOf(trip))
        val t = bounds("Trip")
        // Held by its second day.
        drag(Offset(t.right - 10f, t.center.y), Offset(-2 * col, 0f))
        assertEquals(listOf<Drop>(Drop.Days(trip, -2)), drops)
    }

    @Test
    fun theDayViewTakesTheEdgeAndTheStrip() {
        grid(listOf(lunch, trip), listOf(d("2026-11-25")))
        val b = bounds("Lunch")
        val t = bounds("Trip")
        drag(Offset(b.center.x, b.bottom - 4f), Offset(0f, 40f))
        drag(b.center, Offset(0f, t.center.y - b.center.y))
        drag(t.center, Offset(0f, b.top - t.top + 40f))
        // Along the strip there is nowhere to go.
        drag(t.center, Offset(100f, 0f))
        assertEquals(
            listOf(Drop.End(lunch, d("2026-11-25"), 10 * 60), Drop.ToAllDay(lunch, d("2026-11-25"), d("2026-11-25")), Drop.ToTimed(trip, d("2026-11-25"), 9 * 60)),
            drops,
        )
    }

    @Test
    fun anEventInTheMonthMovesToTheDayUnderTheFinger() {
        month(listOf(lunch, trip))
        val cell = 400f / 7
        val l = bounds("Lunch")
        // Two weeks up and a day on; then the trip by its second day, down a week (six rows in 700 dp less the names').
        drag(l.center, Offset(cell, -2 * row))
        val t = bounds("Trip")
        drag(Offset(t.right - 10f, t.center.y), Offset(0f, row))
        assertEquals(listOf<Drop>(Drop.Days(lunch, -13), Drop.Days(trip, 7)), drops)
        assertEquals(emptyList<String>(), opened)
        assertEquals(1, pager.currentPage)
    }

    @Test
    fun heldAndLetGoWhereItWasNothingHappens() {
        grid(listOf(lunch, trip))
        drag(bounds("Lunch").center, Offset(3f, 2f))
        drag(Offset(bounds("Lunch").center.x, bounds("Lunch").bottom - 4f), Offset(0f, 3f))
        drag(bounds("Trip").center, Offset(2f, 1f))
        assertEquals(emptyList<Drop>(), drops)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun aReadOnlyCalendarsEventsDontLift() {
        grid(listOf(lunch.copy(calendarId = "feed"), trip.copy(calendarId = "feed")))
        drag(bounds("Lunch").center, Offset(0f, 60f))
        drag(Offset(bounds("Lunch").center.x, bounds("Lunch").bottom - 4f), Offset(0f, 60f))
        drag(bounds("Trip").center, Offset(0f, 100f))
        assertEquals(emptyList<Drop>(), drops)
    }

    @Test
    fun aReadOnlyCalendarsEventsDontLiftInTheMonth() {
        month(listOf(lunch.copy(calendarId = "feed")))
        drag(bounds("Lunch").center, Offset(120f, 0f))
        assertEquals(emptyList<Drop>(), drops)
    }

    @Test
    fun tapsAndSwipesStillDoWhatTheyDid() {
        grid(listOf(lunch, trip))
        touch { click(bounds("Lunch").center) }
        touch { click(Offset(bounds("Lunch").center.x, bounds("Lunch").bottom - 4f)) }
        touch { click(bounds("Trip").center) }
        assertEquals(listOf("Lunch", "Lunch", "Trip"), opened)
        // An empty hour, 10:00 on the Wednesday, tapped and held.
        val b = bounds("Lunch")
        touch { click(Offset(b.center.x, b.top + 90f)) }
        touch { longClick(Offset(b.center.x, b.top + 90f), 700) }
        assertEquals(listOf(d("2026-11-25") to 10, d("2026-11-25") to 10), slots)
        // A swipe up from the event scrolls the hours, one across turns the page.
        touch { swipe(b.center, b.center - Offset(0f, 150f), 100) }
        assertTrue("${scroll.value}", scroll.value > 50)
        touch { swipe(Offset(350f, 500f), Offset(50f, 500f), 100) }
        assertEquals(2, pager.currentPage)
        assertEquals(emptyList<Drop>(), drops)
    }

    @Test
    fun theMonthStillOpensAndTurns() {
        month(listOf(lunch))
        val l = bounds("Lunch")
        touch { click(l.center) }
        assertEquals(listOf("Lunch"), opened)
        touch { click(Offset(l.center.x, l.bottom + 30f)) }
        assertEquals(listOf(d("2026-11-25") to -1), slots)
        touch { swipe(l.center, l.center - Offset(200f, 0f), 100) }
        assertEquals(2, pager.currentPage)
        assertEquals(emptyList<Drop>(), drops)
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextBounds(text: String): List<Rect> =
    onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().map { it.boundsInRoot }
