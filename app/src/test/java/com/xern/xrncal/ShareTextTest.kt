package com.xern.xrncal

import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.ui.Format
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Share as text: Zalo, Messenger and WhatsApp show an .ics file as an attachment nobody opens, so
 * the event also goes as "title, date, time, place", a line each.
 */
class ShareTextTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")

    private fun timed(title: String, from: String, to: String, place: String = ""): Occurrence {
        val s = LocalDateTime.parse(from).atZone(zone)
        val e = LocalDateTime.parse(to).atZone(zone)
        return Occurrence("r", "c", "u", null, title, place, "Bring the forms", false, s.toInstant(), e.toInstant(), s.toLocalDate(), e.minusNanos(1).toLocalDate(), false, false, null)
    }

    private fun allDay(title: String, first: String, last: String = first): Occurrence {
        val f = LocalDate.parse(first)
        val l = LocalDate.parse(last)
        return Occurrence("r", "c", "u", null, title, "", "", true, f.atStartOfDay(zone).toInstant(), l.plusDays(1).atStartOfDay(zone).toInstant(), f, l, false, false, null)
    }

    @Test
    fun aTimedEventIsItsTitleDateTimeAndPlace() {
        assertEquals(
            "Dentist\nSat, 5 Dec 2026, 09:00 – 10:00\n12 Made-up Street",
            Format.shareText(timed("Dentist", "2026-12-05T09:00", "2026-12-05T10:00", "12 Made-up Street"), h24 = true, zone),
        )
        // The clock as the app shows it, and no empty line without a place; the notes stay out.
        assertEquals("Dentist\nSat, 5 Dec 2026, 9:00a – 10:00a", Format.shareText(timed("Dentist", "2026-12-05T09:00", "2026-12-05T10:00"), h24 = false, zone))
    }

    @Test
    fun anEventEndingAtMidnightStaysOnItsDay() {
        assertEquals("Party\nThu, 31 Dec 2026, 20:00 – 00:00", Format.shareText(timed("Party", "2026-12-31T20:00", "2027-01-01T00:00"), true, zone))
    }

    @Test
    fun anOvernightEventWritesEachEndsDate() {
        assertEquals(
            "Night train to Đà Nẵng\nFri, 11 Dec 2026, 21:00 – Sat, 12 Dec 2026, 07:00",
            Format.shareText(timed("Night train to Đà Nẵng", "2026-12-11T21:00", "2026-12-12T07:00"), true, zone),
        )
    }

    @Test
    fun anAllDayEventHasItsDatesOnly() {
        assertEquals("Giỗ bà\nThu, 3 Dec 2026", Format.shareText(allDay("Giỗ bà", "2026-12-03"), true, zone))
        assertEquals("Trip to Huế\nSat, 28 Nov 2026 – Mon, 30 Nov 2026", Format.shareText(allDay("Trip to Huế", "2026-11-28", "2026-11-30"), true, zone))
        assertEquals("(no title)\nThu, 3 Dec 2026", Format.shareText(allDay(" ", "2026-12-03"), true, zone))
    }
}
