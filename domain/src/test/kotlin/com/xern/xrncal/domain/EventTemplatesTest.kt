package com.xern.xrncal.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Event templates: an event kept to start new ones from, on the phone. */
class EventTemplatesTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun d(s: String) = LocalDate.parse(s)
    private fun t(s: String) = LocalTime.parse(s)

    private val gym = EventDraft("🏋️ Gym", false, d("2026-12-07"), t("17:30"), d("2026-12-07"), t("18:45"), zone, "FREQ=WEEKLY", listOf(EventReminder(30)), "Made-up Gym, District 1", "Legs", 0xFF795548.toInt())

    @Test
    fun aTemplateKeepsTitleCalendarLengthPlaceColourAndRemindersNotTheDateOrRepeat() {
        val k = EventTemplates.of(gym, "fit")
        assertEquals(EventTemplate("🏋️ Gym", "fit", false, minutes = 75, location = "Made-up Gym, District 1", color = 0xFF795548.toInt(), reminders = listOf(EventReminder(30))), k)
        // Started on Friday at 07:00: the template's length from there, no repeat, no notes.
        val fresh = EventDraft("", false, d("2026-12-11"), t("07:00"), d("2026-12-11"), t("08:00"), zone, reminders = listOf(EventReminder(15)))
        val made = EventTemplates.apply(k, fresh)
        assertEquals(EventDraft("🏋️ Gym", false, d("2026-12-11"), t("07:00"), d("2026-12-11"), t("08:15"), zone, null, listOf(EventReminder(30)), "Made-up Gym, District 1", "", 0xFF795548.toInt()), made)
        // Late in the evening, it runs past midnight.
        val late = EventTemplates.apply(k, fresh.copy(startTime = t("23:30"), endTime = t("23:59")))
        assertEquals(d("2026-12-12") to t("00:45"), late.endDate to late.endTime)
    }

    @Test
    fun anAllDayTemplateKeepsItsDaysAndOneWithoutRemindersTakesTheDefaults() {
        val trip = EventDraft("Trip to Đà Lạt", true, d("2026-12-24"), t("00:00"), d("2026-12-26"), t("00:00"), zone)
        val k = EventTemplates.of(trip, "family")
        assertEquals(3, k.days)
        val fresh = EventDraft("", false, d("2027-01-15"), t("09:00"), d("2027-01-15"), t("10:00"), zone, reminders = listOf(EventReminder(15)))
        val made = EventTemplates.apply(k, fresh)
        assertEquals(true, made.allDay)
        assertEquals(d("2027-01-15") to d("2027-01-17"), made.startDate to made.endDate)
        assertEquals(listOf(EventReminder(15)), made.reminders)
        // An empty list stays empty: none.
        assertEquals(emptyList<EventReminder>(), EventTemplates.apply(k.copy(reminders = emptyList()), fresh).reminders)
    }

    @Test
    fun oneTemplateATitleNewestFirstAndAtMostTwelve() {
        var list = emptyList<EventTemplate>()
        list = EventTemplates.put(list, EventTemplate("Gym", "fit", false, 60))
        list = EventTemplates.put(list, EventTemplate("Dentist", "home", false, 30))
        list = EventTemplates.put(list, EventTemplate("gym", "fit", false, 90))
        assertEquals(listOf("gym" to 90, "Dentist" to 30), list.map { it.title to it.minutes })
        repeat(20) { list = EventTemplates.put(list, EventTemplate("T$it", "home", false)) }
        assertEquals(EventTemplates.MAX, list.size)
        assertEquals("T19", list.first().title)
    }

    @Test
    fun theTemplatesATitleStartsWithAreFound() {
        val list = listOf(EventTemplate("🏋️ Gym", "fit", false), EventTemplate("Giỗ ông nội", "family", true), EventTemplate("Dentist", "home", false))
        assertEquals(listOf("🏋️ Gym", "Giỗ ông nội"), EventTemplates.matching(list, "g").map { it.title })
        assertEquals(listOf("Giỗ ông nội"), EventTemplates.matching(list, "gio").map { it.title })
        assertEquals(listOf("🏋️ Gym"), EventTemplates.matching(list, "🏋️ gy").map { it.title })
        assertEquals(emptyList<EventTemplate>(), EventTemplates.matching(list, ""))
    }

    @Test
    fun theyAreKeptAsTextAndReadBack() {
        val list = listOf(
            EventTemplate("Tab\there, new\nline, back\\slash", "cal:1", false, 75, 1, "Room 4\nLevel 2", 0xFFF44336.toInt(), listOf(EventReminder(30), EventReminder(1440, email = true))),
            EventTemplate("Trip", "family", true, 60, 3, "", null, null),
            EventTemplate("Quiet", "home", false, 45, 1, "", null, emptyList()),
        )
        val text = EventTemplates.encode(list)
        assertEquals(list, EventTemplates.decode(text))
        assertEquals(emptyList<EventTemplate>(), EventTemplates.decode(null))
        assertEquals(emptyList<EventTemplate>(), EventTemplates.decode(EventTemplates.encode(emptyList())))
        // Another version's text, or a damaged line, is left out rather than misread.
        assertEquals(emptyList<EventTemplate>(), EventTemplates.decode("2\nGym\tfit"))
        assertEquals(list.drop(1), EventTemplates.decode(text.replaceFirst("\t75\t", "\tx\t")))
    }
}
