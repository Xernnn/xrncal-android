package com.xern.xrncal.ui

import android.content.Context
import com.xern.xrncal.data.Clock
import com.xern.xrncal.domain.Lunar
import com.xern.xrncal.domain.Occurrence
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Dates and times as the screens write them: short, in English, the clock as Settings say. */
object Format {
    /** [minutes] past midnight on the clock; 1440 as the next midnight. */
    fun clockMinutes(minutes: Int, h24: Boolean): String = (minutes % (24 * 60)).let { time(java.time.LocalTime.of(it / 60, it % 60), h24) }

    /** [minutes] as the laptop's resize label writes a length: "45m", "1h", "1h 30m". */
    fun length(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    private val L = Locale.ENGLISH

    fun is24(context: Context, clock: Clock): Boolean = when (clock) {
        Clock.H24 -> true
        Clock.H12 -> false
        Clock.SYSTEM -> android.text.format.DateFormat.is24HourFormat(context)
    }

    /** `16:00`, or One Calendar's compact `4:00p`. */
    fun time(t: LocalTime, h24: Boolean): String =
        if (h24) "%02d:%02d".format(t.hour, t.minute)
        else "%d:%02d%s".format(if (t.hour % 12 == 0) 12 else t.hour % 12, t.minute, if (t.hour < 12) "a" else "p")

    /** An hour label on the grid: `09`, or `9a`. */
    fun hour(h: Int, h24: Boolean): String = if (h24) "%02d".format(h) else "%d%s".format(if (h % 12 == 0) 12 else h % 12, if (h < 12) "a" else "p")

    /**
     * The gutter's hour, the number only: `08`, or One Calendar's `8a` on the 12-hour clock. A
     * second zone off the whole hour keeps its minutes: `14:30`, `2:30p`.
     */
    fun hourLabel(h: Int, h24: Boolean, minute: Int = 0): String =
        if (minute == 0) hour(h, h24) else time(LocalTime.of(h, minute), h24)

    /** One Calendar's week header: `Mo`, `Tu`. */
    fun weekdayTwo(d: java.time.DayOfWeek): String = d.getDisplayName(TextStyle.SHORT, L).take(2)

    /** The laptop's week header, the weekday in small capitals over the date: `MO`, `TU`. */
    fun weekdayCaps(d: java.time.DayOfWeek): String = weekdayTwo(d).uppercase(L)

    /** Saturday and Sunday, whose names the week header and the month's weekday row write in red, as the laptop does. */
    fun weekend(d: java.time.DayOfWeek): Boolean = d == java.time.DayOfWeek.SATURDAY || d == java.time.DayOfWeek.SUNDAY

    /** `16:00 – 17:00`; across days, each end with its day. */
    fun span(o: Occurrence, h24: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
        if (o.allDay) return if (o.multiDay) "${dayShort(o.firstDay)} – ${dayShort(o.lastDay)}" else "All day"
        val s = o.start.atZone(zone)
        val e = o.end.atZone(zone)
        return if (o.multiDay) "${dayShort(s.toLocalDate())} ${time(s.toLocalTime(), h24)} – ${dayShort(e.toLocalDate())} ${time(e.toLocalTime(), h24)}"
        else "${time(s.toLocalTime(), h24)} – ${time(e.toLocalTime(), h24)}"
    }

    /** `Mon 24 Nov`. */
    fun dayShort(d: LocalDate): String = "${d.dayOfWeek.getDisplayName(TextStyle.SHORT, L)} ${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, L)}"

    /** The editor's date, and a search result's: `Tue 24 Nov`, with the year when it isn't this year's. */
    fun editorDay(d: LocalDate, today: LocalDate): String = dayShort(d) + if (d.year == today.year) "" else " ${d.year}"

    /** A zone by its place: `Ho Chi Minh`, `Indiana/Knox`; `UTC` as it is. */
    fun zonePlace(z: java.time.ZoneId): String = z.id.substringAfter('/').replace('_', ' ')

    /** `Monday 24 November 2026`. */
    fun dayLong(d: LocalDate): String = "${d.dayOfWeek.getDisplayName(TextStyle.FULL, L)} ${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.FULL, L)} ${d.year}"

    /** `24 Nov 2026`. */
    fun date(d: LocalDate): String = "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, L)} ${d.year}"

    /** `3 Dec 2026 – 20 Dec 2026`, or the one date. */
    fun dates(first: LocalDate, last: LocalDate): String = if (first == last) date(first) else "${date(first)} – ${date(last)}"

    /** `Mon, 24 Nov 2026`, for the editor's date buttons. */
    fun dateButton(d: LocalDate): String = "${d.dayOfWeek.getDisplayName(TextStyle.SHORT, L)}, ${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, L)} ${d.year}"

    /** The top bar's period name: `September`, with the year when it isn't this year's. */
    fun month(ym: YearMonth, today: LocalDate): String {
        val name = ym.month.getDisplayName(TextStyle.FULL, L)
        return if (ym.year == today.year) name else "$name ${ym.year}"
    }

    /** The day view's title, as One Calendar's: `Tuesday 24`, with the year when it isn't this year's. */
    fun dayTitle(d: LocalDate, today: LocalDate): String =
        "${d.dayOfWeek.getDisplayName(TextStyle.FULL, L)} ${d.dayOfMonth}" + if (d.year != today.year) " ${d.year}" else ""

    /** The day pop-up's title, as One Calendar's: `TUESDAY 24`. */
    fun popupDay(d: LocalDate): String = "${d.dayOfWeek.getDisplayName(TextStyle.FULL, L).uppercase(L)} ${d.dayOfMonth}"

    /** `24 FRIDAY`, the list's day header. */
    fun listDay(d: LocalDate): String = "${d.dayOfMonth} ${d.dayOfWeek.getDisplayName(TextStyle.FULL, L).uppercase(L)}"

    fun monthUpper(d: LocalDate, today: LocalDate): String =
        d.month.getDisplayName(TextStyle.FULL, L).uppercase(L) + if (d.year != today.year) " ${d.year}" else ""

    fun weekdayShort(d: java.time.DayOfWeek): String = d.getDisplayName(TextStyle.SHORT, L)

    fun weekdayLetter(d: java.time.DayOfWeek): String = d.getDisplayName(TextStyle.NARROW, L)

    /**
     * An event as plain text to send in a chat (Zalo, Messenger, WhatsApp show an .ics file as an
     * attachment nobody opens): the title, the date and time, and the place, a line each.
     * `Dentist` / `Sat, 5 Dec 2026, 09:00 – 10:00` / `12 Made-up Street`. An all-day event has its
     * dates only; one across days has each end's date.
     */
    fun shareText(o: Occurrence, h24: Boolean, zone: ZoneId): String {
        val s = o.start.atZone(zone)
        val e = o.end.atZone(zone)
        val `when` = when {
            o.allDay && o.firstDay == o.lastDay -> dateButton(o.firstDay)
            o.allDay -> "${dateButton(o.firstDay)} – ${dateButton(o.lastDay)}"
            s.toLocalDate() == e.toLocalDate() || e.toLocalTime() == LocalTime.MIDNIGHT && e.toLocalDate() == s.toLocalDate().plusDays(1) ->
                "${dateButton(s.toLocalDate())}, ${time(s.toLocalTime(), h24)} – ${time(e.toLocalTime(), h24)}"
            else -> "${dateButton(s.toLocalDate())}, ${time(s.toLocalTime(), h24)} – ${dateButton(e.toLocalDate())}, ${time(e.toLocalTime(), h24)}"
        }
        return listOf(o.title.ifBlank { "(no title)" }, `when`, o.location.trim()).filter { it.isNotEmpty() }.joinToString("\n")
    }

    /** The lunar date a header or the detail carries: `Âm 6/7`. */
    fun lunar(d: LocalDate): String = Lunar.ofSolar(d).let { "${it.day}/${it.month}${if (it.leap) "*" else ""}" }

    fun lunarLong(d: LocalDate): String = Lunar.longLabel(Lunar.ofSolar(d))
}
