package com.xern.xrncal

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A time link with an event's UID (xrnhub's search): the event over its day (docs/spec.md, "Other apps"). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class TimeLinkEventTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val zone = ZoneId.systemDefault()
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
        clock = { Instant.parse("2026-12-11T01:00:00Z") },
    )

    private fun at(day: String, time: String = "09:00") = java.time.LocalDateTime.parse("${day}T$time").atZone(zone).toInstant()

    private fun link(at: Instant) = "content://com.android.calendar/time/${at.toEpochMilli()}"

    private suspend fun event(calendar: String, uid: String, title: String, start: String, rule: String = "") {
        val ics = listOf(
            "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//made up//EN", "BEGIN:VEVENT", "UID:$uid", "DTSTAMP:20261201T000000Z", start,
            rule, "SUMMARY:$title", "END:VEVENT", "END:VCALENDAR",
        ).filter { it.isNotEmpty() }.joinToString("\r\n", postfix = "\r\n")
        store.saveLocal(ResourceEntity(ResourceEntity.newId(), calendar, ics = ics))
    }

    private fun made() = runBlocking {
        store.putCalendar(CalendarEntity("home", CalendarEntity.LOCAL, "Home", 0))
        store.putCalendar(CalendarEntity("hidden", CalendarEntity.LOCAL, "Other", 0, shown = false))
        store.putCalendar(CalendarEntity("feed", CalendarEntity.FEED, "Matches", 0, readOnly = true))
        event("home", "dentist@made.up", "Dentist", "DTSTART:20261216T090000")
        event("home", "swim@made.up", "Swim", "DTSTART:20261201T070000", "RRULE:FREQ=WEEKLY")
        event("hidden", "holiday@made.up", "Beach", "DTSTART;VALUE=DATE:20261220")
        event("feed", "match@made.up", "Reds v Blues", "DTSTART:20261218T190000")
    }

    @Test
    fun theUidFindsTheEventAtTheLinksDate() = runBlocking {
        made()
        suspend fun found(uid: String, at: Instant) = graph.events.findUid(uid, at)?.let { it.title to it.firstDay.toString() }
        assertEquals("Dentist" to "2026-12-16", found("dentist@made.up", at("2026-12-16")))
        // The date of a series the link names, whatever the hour it says.
        assertEquals("Swim" to "2026-12-22", found("swim@made.up", at("2026-12-22", "07:00")))
        assertEquals("Swim" to "2026-12-22", found("swim@made.up", at("2026-12-22", "12:00")))
        // Not on that day any more: its nearest, not the one nearest today.
        assertEquals("Swim" to "2027-03-02", found("swim@made.up", at("2027-02-28")))
        // An all-day event, in a calendar the drawer hides, as the app's own search finds it.
        assertEquals("Beach" to "2026-12-20", found("holiday@made.up", at("2026-12-20", "00:00")))
        assertNull(found("gone@made.up", at("2026-12-16")))
    }

    @Test
    fun anEventDeletedHereIsNotFound() = runBlocking {
        made()
        val r = store.withUid("dentist@made.up").single()
        store.putRaw(r.copy(href = "/alex/home/dentist.ics"))
        store.deleteLocal(r.id)
        assertNull(graph.events.findUid("dentist@made.up", at("2026-12-16")))
    }

    @Test
    fun onlyATimeLinkAsksForADay() = runBlocking {
        graph.openTimeLink("content://com.android.calendar/events/12", "dentist@made.up")
        assertNull(withTimeoutOrNull(300) { graph.dayAsked.first() })
        graph.openTimeLink(link(at("2026-12-16")), "two\nlines")
        assertEquals(Graph.DayAsked(at("2026-12-16").atZone(zone).toLocalDate(), null, at("2026-12-16")), graph.dayAsked.first())
    }

    private fun open(uid: String?, day: String) {
        made()
        // Asked before the calendar's first frame, as a link that starts the app does.
        graph.openTimeLink(link(at(day)), uid)
        compose.setContent { XrnTheme(dark = true) { App(graph) } }
    }

    private fun editors(title: String) = compose.onAllNodes(hasSetTextAction() and hasText(title)).fetchSemanticsNodes(atLeastOneRootRequired = false).size

    @Test
    fun theEventOpensOverItsDayAndBackLeadsToTheDay() {
        open("dentist@made.up", "2026-12-16")
        compose.waitUntil(10_000) { editors("Dentist") == 1 }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(10_000) { editors("Dentist") == 0 }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Dentist", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun anEventThatIsNotHereLeavesTheDay() {
        open("gone@made.up", "2026-12-16")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Dentist", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }

    @Test
    fun anEventOfAReadOnlyCalendarOpensLockedEvenFromALinkThatStartsTheApp() {
        open("match@made.up", "2026-12-18")
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Cancel")).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        compose.onAllNodes(hasContentDescription("Save")).assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("Delete")).assertCountEquals(0)
    }
}
