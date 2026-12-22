package com.xern.xrncal.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Event templates: an event kept to start new ones from. */
class EventTemplatesTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun d(s: String) = LocalDate.parse(s)
    private fun t(s: String) = LocalTime.parse(s)

    private val gym = EventDraft("🏋️ Gym", false, d("2026-12-07"), t("17:30"), d("2026-12-07"), t("18:45"), zone, "FREQ=WEEKLY", listOf(EventReminder(30)), "Made-up Gym, District 1", "Legs", 0xFF795548.toInt())

    @Test
    fun aTemplateKeepsTitleCalendarLengthPlaceColourAndRemindersNotTheDateOrRepeat() {
        val k = EventTemplates.of(gym, "fit")
        assertEquals(EventTemplate("🏋️ Gym", "fit", false, minutes = 75, location = "Made-up Gym, District 1", color = 0xFF795548.toInt(), reminders = listOf(EventReminder(30)), startTime = t("17:30")), k)
        // Started on Friday at 07:00: the template's length from there, no repeat, no notes.
        val fresh = EventDraft("", false, d("2026-12-11"), t("07:00"), d("2026-12-11"), t("08:00"), zone, reminders = listOf(EventReminder(15)))
        val made = EventTemplates.apply(k, fresh)
        assertEquals(EventDraft("🏋️ Gym", false, d("2026-12-11"), t("07:00"), d("2026-12-11"), t("08:15"), zone, null, listOf(EventReminder(30)), "Made-up Gym, District 1", "", 0xFF795548.toInt()), made)
        // With no time picked for the new event, the template's own.
        assertEquals(t("17:30") to t("18:45"), EventTemplates.apply(k, fresh, atItsTime = true).let { it.startTime to it.endTime })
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
            KeptTemplate("a", 300, EventTemplate("Tab\there, new\nline, back\\slash", "cal:1", false, 75, 1, "Room 4\nLevel 2", 0xFFF44336.toInt(), listOf(EventReminder(30), EventReminder(1440, email = true)), t("18:00"))),
            KeptTemplate("trip", 200, EventTemplate("Trip", "family", true, 60, 3, "", null, null)),
            KeptTemplate("gone", 150, null),
            KeptTemplate("quiet", 100, EventTemplate("Quiet", "home", false, 45, 1, "", null, emptyList())),
        )
        val text = EventTemplates.encode(list)
        assertEquals(list, EventTemplates.decode(text))
        assertEquals(emptyList<KeptTemplate>(), EventTemplates.decode(null))
        assertEquals(emptyList<KeptTemplate>(), EventTemplates.decode(EventTemplates.encode(emptyList())))
        // Another version's text, or a damaged line, is left out rather than misread.
        assertEquals(emptyList<KeptTemplate>(), EventTemplates.decode("3\nGym\tfit"))
        assertEquals(list.drop(1), EventTemplates.decode(text.replaceFirst("\t75\t", "\tx\t")))
    }

    @Test
    fun thoseKeptBefore1120AreReadInTheirOrder() {
        val old = "1\n🏋️ Gym\tfit\t0\t75\t1\tMade-up Gym\tff795548\t30\nTrip\tfamily\t1\t60\t3\t\t\t-"
        assertEquals(
            listOf(
                KeptTemplate("gym", 2, EventTemplate("🏋️ Gym", "fit", false, 75, 1, "Made-up Gym", 0xFF795548.toInt(), listOf(EventReminder(30)))),
                KeptTemplate("trip", 1, EventTemplate("Trip", "family", true, 60, 3)),
            ),
            EventTemplates.decode(old),
        )
    }
}
