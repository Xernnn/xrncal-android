package com.xern.xrncal

import com.xern.xrncal.data.TemplateStore
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.EventReminder
import com.xern.xrncal.domain.EventTemplate
import com.xern.xrncal.ui.EditorState
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Event templates in the editor: saved from an event, kept across starts, a new event started from one. */
class TemplatesTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun d(s: String) = LocalDate.parse(s)
    private fun t(s: String) = LocalTime.parse(s)

    @Test
    fun templatesAreKeptAcrossStarts() {
        val prefs = MapPrefs(emptyMap())
        val store = TemplateStore(prefs)
        val gym = EventTemplate("Gym", "fit", false, 75, location = "Made-up Gym")
        store.put(gym)
        store.put(EventTemplate("Dentist", "home", false, 30))
        assertEquals(listOf("Dentist", "Gym"), TemplateStore(prefs).value.map { it.title })
        store.remove(gym)
        assertEquals(listOf("Dentist"), TemplateStore(prefs).value.map { it.title })
    }

    @Test
    fun anEventSavedAsATemplateStartsANewOneWithItsFields() {
        val opened = EditorState(EventDraft("Gym", false, d("2026-12-07"), t("17:30"), d("2026-12-07"), t("18:45"), zone, "FREQ=WEEKLY", listOf(EventReminder(30)), "Made-up Gym", "", 0xFF795548.toInt()), "fit")
        val template = opened.template()
        // A new event on Friday at 07:00 in the default calendar.
        val fresh = EditorState(EventDraft("", false, d("2026-12-11"), t("07:00"), d("2026-12-11"), t("08:00"), zone, reminders = listOf(EventReminder(15))), "home")
        fresh.takeTemplate(template, listOf("home", "fit"))
        assertEquals("fit", fresh.calendarId)
        assertEquals(
            EventDraft("Gym", false, d("2026-12-11"), t("07:00"), d("2026-12-11"), t("08:15"), zone, null, listOf(EventReminder(30)), "Made-up Gym", "", 0xFF795548.toInt()),
            fresh.draft(),
        )
        // A template's calendar that can't take events (read-only now, or gone) leaves the default.
        val other = EditorState(EventDraft("", false, d("2026-12-11"), t("07:00"), d("2026-12-11"), t("08:00"), zone), "home")
        other.takeTemplate(template, listOf("home"))
        assertEquals("home", other.calendarId)
    }

    @Test
    fun withNoTimePickedATemplateStartsAtItsOwnAndTheNextOneAtIts() {
        fun fresh(picked: Boolean) = EditorState(EventDraft("", false, d("2026-12-11"), t("07:00"), d("2026-12-11"), t("08:00"), zone), "home", timePicked = picked)
        val gym = EventTemplate("Gym", "fit", false, 75, startTime = t("17:30"))
        val state = fresh(picked = false)
        state.takeTemplate(gym, emptyList())
        assertEquals(t("17:30") to t("18:45"), state.startTime to state.endTime)
        state.takeTemplate(gym.copy(title = "Run", startTime = t("06:00")), emptyList())
        assertEquals(t("06:00") to t("07:15"), state.startTime to state.endTime)
        // An hour tapped in the week, or a time set since, stands.
        val tapped = fresh(picked = true)
        tapped.takeTemplate(gym, emptyList())
        assertEquals(t("07:00"), tapped.startTime)
        val moved = fresh(picked = false)
        moved.moveStart(d("2026-12-11"), t("10:00"))
        moved.takeTemplate(gym, emptyList())
        assertEquals(t("10:00"), moved.startTime)
    }
}
