package com.xern.xrncal.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.xern.xrncal.SyncStatus
import com.xern.xrncal.data.CalendarInfo
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.Problem
import com.xern.xrncal.data.Settings
import com.xern.xrncal.data.View
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.EventReminder
import com.xern.xrncal.domain.HolidayCalendar
import com.xern.xrncal.domain.Holidays
import com.xern.xrncal.domain.MonthLayout
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.Reminders
import com.xern.xrncal.domain.ical.ICalTime
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

// Made-up calendars and events for drawing the screens without a phone:
//     android preview render "?:app" --fqn=com.xern.xrncal.ui.PreviewsKt.<Name> -o <folder>
// Nothing here is anyone's real calendar.

private val ZONE = ZoneId.of("Asia/Ho_Chi_Minh")
private val TODAY = LocalDate.of(2026, 11, 24)
private val NOW = LocalDateTime.of(2026, 11, 24, 10, 40).atZone(ZONE).toInstant()

private val CALENDARS = listOf(
    CalendarInfo("work", "Work", 0xFF33B679.toInt(), false, true, EventRepository.SERVER_GROUP),
    CalendarInfo("home", "Home", 0xFF4285F4.toInt(), false, true, EventRepository.SERVER_GROUP),
    CalendarInfo("family", "Family", 0xFFF4511E.toInt(), false, true, EventRepository.SERVER_GROUP),
    CalendarInfo("study", "Study", 0xFF8E24AA.toInt(), false, false, EventRepository.SERVER_GROUP),
    CalendarInfo("phone", "Phone", 0xFF308FFE.toInt(), false, true, EventRepository.LOCAL_GROUP),
    CalendarInfo(HolidayCalendar.VIETNAM.id, HolidayCalendar.VIETNAM.title, HolidayCalendar.VIETNAM.color, true, true, EventRepository.HOLIDAY_GROUP),
    CalendarInfo(HolidayCalendar.INTERNATIONAL.id, HolidayCalendar.INTERNATIONAL.title, HolidayCalendar.INTERNATIONAL.color, true, false, EventRepository.HOLIDAY_GROUP),
)

// The owner's phone is in Sydney and the second zone is Ho Chi Minh City's, as on the laptop.
private fun look(lunar: Boolean = true) = Look(CALENDARS.associate { it.id to it.color }, TODAY, h24 = true, lunar = lunar, weekNumbers = true, zone = ZONE, secondZone = ZoneId.of("Australia/Sydney"))

private var n = 0

private fun timed(title: String, cal: String, day: String, from: String, to: String, location: String = "", recurring: Boolean = false): Occurrence {
    val s = LocalDateTime.of(LocalDate.parse(day), LocalTime.parse(from)).atZone(ZONE)
    val e = LocalDateTime.of(LocalDate.parse(day), LocalTime.parse(to)).let { if (it.toLocalTime() <= s.toLocalTime()) it.plusDays(1) else it }.atZone(ZONE)
    return Occurrence("r${n++}", cal, "u$n", if (recurring) ICalTime.zoned(s.toInstant(), ZONE) else null, title, location, "", false, s.toInstant(), e.toInstant(), s.toLocalDate(), e.minusNanos(1).toLocalDate(), recurring, false, null)
}

private fun allDay(title: String, cal: String, first: String, last: String = first): Occurrence {
    val f = LocalDate.parse(first)
    val l = LocalDate.parse(last)
    return Occurrence("r${n++}", cal, "u$n", null, title, "", "", true, f.atStartOfDay(ZONE).toInstant(), l.plusDays(1).atStartOfDay(ZONE).toInstant(), f, l, false, false, null)
}

private val EVENTS: List<Occurrence> by lazy {
    val weekly = (0L until 7L).flatMap { w ->
        val mon = LocalDate.of(2026, 10, 26).plusWeeks(w)
        listOf(
            timed("Status briefing", "work", mon.toString(), "09:00", "10:00", "Room 3.44", recurring = true),
            timed("Standup", "work", mon.plusDays(2).toString(), "09:30", "09:45", recurring = true),
            timed("Swimming", "home", mon.plusDays(3).toString(), "18:00", "19:00", "Made-up Pool", recurring = true),
        )
    }
    weekly + listOf(
        timed("Lunch with Sam", "home", "2026-11-25", "12:00", "13:00", "Cơm Tấm (made up)"),
        timed("Dentist", "home", "2026-11-26", "16:00", "17:00", "12 Made-up Street"),
        timed("Phở with Tuấn", "family", "2026-11-27", "18:30", "20:00"),
        timed("Design review", "work", "2026-11-24", "14:00", "15:30", "Room 3.44"),
        timed("Call the bank", "phone", "2026-11-24", "11:00", "11:20"),
        timed("Project sync", "work", "2026-11-24", "14:30", "15:00"),
        allDay("Trip to Huế", "family", "2026-11-28", "2026-11-30"),
        allDay("Giỗ bà (made up)", "family", "2026-12-03"),
        allDay("Conference", "work", "2026-12-08", "2026-12-10"),
        timed("Tennis", "home", "2026-12-05", "08:00", "09:30"),
        timed("Night train to Đà Nẵng", "family", "2026-12-11", "21:00", "07:00"),
        timed("Book club", "home", "2026-11-12", "19:00", "21:00"),
        timed("Haircut", "phone", "2026-11-14", "10:00", "10:30"),
        timed("Quarterly review", "work", "2026-11-18", "13:00", "15:00"),
        timed("Movie night", "family", "2026-11-21", "20:00", "22:00"),
        timed("Year-end dinner", "family", "2026-12-23", "18:30", "21:00"),
    ) + Holidays.between(HolidayCalendar.VIETNAM, LocalDate.of(2026, 10, 1), LocalDate.of(2027, 1, 31)).map { h ->
        Occurrence("h${h.date}", HolidayCalendar.VIETNAM.id, "h${h.date}", null, h.title, "", h.notes, true, h.date.atStartOfDay(ZONE).toInstant(), h.date.plusDays(1).atStartOfDay(ZONE).toInstant(), h.date, h.date, false, false, emptyList(), h.color)
    }
}

/** The app's theme over the default wallpaper (Cyber City, overlay 0.15, blur 2), as on the phone. */
@Composable
private fun Themed(dark: Boolean, wallpaper: Boolean = true, content: @Composable () -> Unit) =
    XrnTheme(dark = dark, wallpaper = wallpaper, signal = androidx.compose.ui.graphics.Color(Settings().signalFor(dark))) {
        val image = androidx.compose.ui.graphics.ImageBitmap.imageResource(com.xern.xrncal.R.drawable.wallpaper_cyber_city)
        androidx.compose.runtime.CompositionLocalProvider(LocalBackdrop provides { Backdrop(if (wallpaper) image else null, 0.15f, 2, dark) }) {
            Box(Modifier.fillMaxSize()) {
                LocalBackdrop.current()
                content()
            }
        }
    }

private fun between(from: LocalDate, to: LocalDate) = EVENTS.filter { !it.firstDay.isAfter(to) && !it.lastDay.isBefore(from) }

/** The calendar's top bar, as App draws it. */
@Composable
private fun Bar(title: String, subtitle: String? = null, pending: com.xern.xrncal.data.Pending = com.xern.xrncal.data.Pending.NONE) =
    TopBar(title, subtitle, TODAY.dayOfMonth, CALENDARS, "caldav.example.com", {}, {}, {}, {}, { _, _ -> }, pending = pending)

/** The dot by the title: a change waiting to be sent, then a failed sync, in both themes. */
@Preview(name = "Not sent", widthDp = 400, heightDp = 300)
@Composable
fun PendingPreview() = Column(Modifier.fillMaxSize()) {
    for (dark in listOf(true, false)) {
        Box(Modifier.weight(1f)) {
            Themed(dark = dark, wallpaper = false) {
                Column {
                    Bar("November", pending = com.xern.xrncal.data.Pending.WAITING)
                    Bar("September 2023", "week 36", pending = com.xern.xrncal.data.Pending.FAILED)
                }
            }
        }
    }
}

@Composable
private fun MonthScreen(dark: Boolean) = Themed(dark = dark) {
    val ym = YearMonth.of(2026, 11)
    val grid = MonthLayout.weeks(ym, DayOfWeek.MONDAY)
    Column(Modifier.fillMaxSize()) {
        Bar("November")
        MonthPage(ym, DayOfWeek.MONDAY, between(grid.first().first(), grid.last().last()), look(), {}, {})
    }
}

@Preview(name = "Month", widthDp = 400, heightDp = 860)
@Composable
fun MonthPreview() = MonthScreen(false)

@Preview(name = "Month, dark", widthDp = 400, heightDp = 860)
@Composable
fun MonthDarkPreview() = MonthScreen(true)

@Preview(name = "Day pop-up", widthDp = 400, heightDp = 860)
@Composable
fun DayPopupPreview() = Themed(dark = true) {
    Box(Modifier.fillMaxSize()) {
        MonthScreen(true)
        val day = LocalDate.of(2026, 11, 24)
        DayPopup(day, com.xern.xrncal.domain.Agenda.sortDay(between(day, day), day), look(), {}, {}, {}, {})
    }
}

@Preview(name = "Jump to a date", widthDp = 400, heightDp = 860)
@Composable
fun JumpPreview() = Themed(dark = true) {
    Box(Modifier.fillMaxSize()) {
        MonthScreen(true)
        JumpDialog(YearMonth.of(2026, 9), TODAY, {}, {})
    }
}

@Preview(name = "Jump to a date, light", widthDp = 400, heightDp = 860)
@Composable
fun JumpLightPreview() = Themed(dark = false) {
    Box(Modifier.fillMaxSize()) {
        MonthScreen(false)
        JumpDialog(YearMonth.of(2023, 9), TODAY, {}, {})
    }
}

@Composable
private fun ListScreen(dark: Boolean) = Themed(dark = dark) {
    val ym = YearMonth.of(2026, 11)
    val grid = MonthLayout.weeks(ym, DayOfWeek.MONDAY, rows = null)
    Column(Modifier.fillMaxSize()) {
        Bar("November")
        ListPage(ym, DayOfWeek.MONDAY, between(grid.first().first(), grid.last().last()), between(TODAY, TODAY.plusMonths(2)), TODAY, TODAY.plusMonths(2), look(), {}, {})
    }
}

@Preview(name = "List", widthDp = 400, heightDp = 860)
@Composable
fun ListPreview() = ListScreen(false)

@Preview(name = "List, dark", widthDp = 400, heightDp = 860)
@Composable
fun ListDarkPreview() = ListScreen(true)

@Preview(name = "Week", widthDp = 400, heightDp = 860)
@Composable
fun WeekPreview() = Themed(dark = true) {
    val week = (0L until 7L).map { LocalDate.of(2026, 11, 23).plusDays(it) }
    Column(Modifier.fillMaxSize()) {
        Bar("November", "week 48")
        TimeGridPage(week, between(week.first(), week.last()), look(), NOW, {}, { _, _ -> }, androidx.compose.foundation.rememberScrollState(840), 40.dp)
    }
}

// The lunar days people keep, in view: mùng 1 of the 11th month is Wednesday 9 December 2026,
// rằm of the 10th Monday 23 November (the Week above), rằm of the 11th Wednesday 23 December.

/**
 * Lunch held and dragged from Wednesday 12:00 to Thursday: the ghost at 10:00, where a release
 * would drop it, the block faded where it was. The hours from midnight, so the finger's place
 * doesn't hang on how far the preview's grid can scroll.
 */
@Preview(name = "Week, dragging", widthDp = 400, heightDp = 860)
@Composable
fun WeekDragPreview() = Themed(dark = true) {
    val week = (0L until 7L).map { LocalDate.of(2026, 11, 23).plusDays(it) }
    val lunch = EVENTS.first { it.title == "Lunch with Sam" }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val col = (400f - 30f) / 7f
    // Held 10 dp below its top, the finger over Thursday at 10:10.
    val lift = Lift(lunch, 2, lunch.firstDay, 12 * 60, 60, 11f * density, androidx.compose.ui.geometry.Offset(3.5f * col * density, (10 * 40f + 11f) * density))
    Column(Modifier.fillMaxSize()) {
        Bar("November", "week 48")
        TimeGridPage(week, between(week.first(), week.last()), look(), NOW, {}, { _, _ -> }, androidx.compose.foundation.rememberScrollState(0), 40.dp, onDrop = {}, lifted = lift)
    }
}

/** A week or a day mid-drag, the hours from midnight: [lift] as a long press makes it, [x] and [y] dp into the hours' frame. */
@Composable
private fun Held(days: List<LocalDate>, events: List<Occurrence>, scroll: Int = 0, lift: (at: (Float, Float) -> androidx.compose.ui.geometry.Offset, dp: Float) -> Lift) = Themed(dark = true) {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    Column(Modifier.fillMaxSize()) {
        if (days.size == 1) Bar("Wednesday 25", "November") else Bar("November", "week 48")
        TimeGridPage(days, events, look(), NOW, {}, { _, _ -> }, androidx.compose.foundation.rememberScrollState(scroll), 40.dp, onDrop = {}, lifted = lift({ x, y -> androidx.compose.ui.geometry.Offset(x * density, y * density) }, density))
    }
}

private val WEEK_48 = (0L until 7L).map { LocalDate.of(2026, 11, 23).plusDays(it) }
private const val WEEK_COL = (400f - 30f) / 7f

private fun event(title: String) = EVENTS.first { it.title == title }

/** Lunch held by its bottom edge, its end dragged from 13:00 to 14:30. */
@Preview(name = "Week, an end dragged", widthDp = 400, heightDp = 860)
@Composable
fun WeekResizePreview() = Held(WEEK_48, between(WEEK_48.first(), WEEK_48.last())) { at, dp ->
    val lunch = event("Lunch with Sam")
    Lift(lunch, 2, lunch.firstDay, 12 * 60, 60, -4f * dp, at(2.5f * WEEK_COL, 14.5f * 40f - 4f), edge = true)
}

/** The same in the day view, down to midnight. */
@Preview(name = "Day, an end dragged to midnight", widthDp = 400, heightDp = 1120)
@Composable
fun DayResizePreview() = LocalDate.of(2026, 11, 25).let { day ->
    Held(listOf(day), between(day, day)) { at, dp ->
        Lift(event("Lunch with Sam"), 0, day, 12 * 60, 60, -4f * dp, at(120f, 24 * 40f + 3f), edge = true)
    }
}

/** Lunch dragged up to Thursday of a strip that has events. */
@Preview(name = "Week, to the strip", widthDp = 400, heightDp = 860)
@Composable
fun WeekToStripPreview() = Held(WEEK_48, between(WEEK_48.first(), WEEK_48.last()) + BUSY_DAY.take(2)) { at, dp ->
    val lunch = event("Lunch with Sam")
    Lift(lunch, 2, lunch.firstDay, 12 * 60, 60, 11f * dp, at(3.5f * WEEK_COL, -12f))
}

/** The same in a week with no all-day events: a line for it, over the first hour. */
@Preview(name = "Week, to an empty strip", widthDp = 400, heightDp = 860)
@Composable
fun WeekToEmptyStripPreview() = Held(WEEK_48, between(WEEK_48.first(), WEEK_48.last()).filter { !it.allDay }) { at, dp ->
    val lunch = event("Lunch with Sam")
    Lift(lunch, 2, lunch.firstDay, 12 * 60, 60, 11f * dp, at(3.5f * WEEK_COL, -12f))
}

/** An all-day event dragged from the strip to Thursday at 10:00, an hour long. */
@Preview(name = "Week, from the strip", widthDp = 400, heightDp = 860)
@Composable
fun WeekFromStripPreview() = (between(WEEK_48.first(), WEEK_48.last()) + BUSY_DAY.take(2)).let { events ->
    Held(WEEK_48, events) { at, dp ->
        val o = BUSY_DAY.first()
        val bar = com.xern.xrncal.domain.DayLayout.allDayStrip(WEEK_48, events, false).bars.first { it.occurrence == o }
        Lift(o, 2, LocalDate.of(2026, 11, 25), 0, 60, 11f * dp, at(3.5f * WEEK_COL, 10 * 40f + 11f), bar = bar)
    }
}

/** The same in the day view. */
@Preview(name = "Day, from the strip", widthDp = 400, heightDp = 860)
@Composable
fun DayFromStripPreview() = LocalDate.of(2026, 11, 25).let { day ->
    val events = between(day, day) + BUSY_DAY.take(2)
    Held(listOf(day), events) { at, dp ->
        val bar = com.xern.xrncal.domain.DayLayout.allDayStrip(listOf(day), events, false).bars.first()
        Lift(bar.occurrence, 0, day, 0, 60, 11f * dp, at(120f, 10 * 40f + 11f), bar = bar)
    }
}

/** The month with an event held: [title] lifted by [day], the finger [x] and [y] dp from the first day's corner. */
@Composable
private fun MonthHeld(title: String, day: String, x: Float, y: Float, dark: Boolean) = Themed(dark = dark) {
    val ym = YearMonth.of(2026, 11)
    val grid = MonthLayout.weeks(ym, DayOfWeek.MONDAY)
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    Column(Modifier.fillMaxSize()) {
        Bar("November")
        MonthPage(ym, DayOfWeek.MONDAY, between(grid.first().first(), grid.last().last()), look(), {}, {}, onDrop = {}, lifted = MonthLift(event(title), LocalDate.parse(day), androidx.compose.ui.geometry.Offset(x * density, y * density)))
    }
}

/** Quarterly review (Wednesday 18) dragged to Friday 13. */
@Preview(name = "Month, an event dragged", widthDp = 400, heightDp = 860)
@Composable
fun MonthDragPreview() = MonthHeld("Quarterly review", "2026-11-18", 4.5f * 375f / 7f, 320f, dark = true)

/** The trip to Huế (Saturday 28 to Monday 30) dragged a week back by its Sunday, over two weeks' rows. */
@Preview(name = "Month, a trip dragged", widthDp = 400, heightDp = 860)
@Composable
fun MonthTripDragPreview() = MonthHeld("Trip to Huế", "2026-11-29", 6.5f * 375f / 7f, 440f, dark = false)

@Preview(name = "Week, mùng 1", widthDp = 400, heightDp = 860)
@Composable
fun WeekMoonPreview() = Themed(dark = true) {
    val week = (0L until 7L).map { LocalDate.of(2026, 12, 7).plusDays(it) }
    Column(Modifier.fillMaxSize()) {
        Bar("December", "week 50")
        TimeGridPage(week, between(week.first(), week.last()), look(), NOW, {}, { _, _ -> }, androidx.compose.foundation.rememberScrollState(840), 40.dp)
    }
}

@Preview(name = "Day, rằm", widthDp = 400, heightDp = 860)
@Composable
fun DayMoonPreview() = Themed(dark = true) {
    val day = LocalDate.of(2026, 11, 23)
    Column(Modifier.fillMaxSize()) {
        Bar("Monday 23", "November")
        TimeGridPage(listOf(day), between(day, day), look(), NOW, {}, { _, _ -> }, androidx.compose.foundation.rememberScrollState(840), 40.dp)
    }
}

@Preview(name = "List, December", widthDp = 400, heightDp = 1400)
@Composable
fun ListMoonPreview() = Themed(dark = false) {
    val ym = YearMonth.of(2026, 12)
    val grid = MonthLayout.weeks(ym, DayOfWeek.MONDAY, rows = null)
    val from = LocalDate.of(2026, 12, 8)
    Column(Modifier.fillMaxSize()) {
        Bar("December")
        ListPage(ym, DayOfWeek.MONDAY, between(grid.first().first(), grid.last().last()), between(from, from.plusMonths(1)), from, from.plusMonths(1), look(), {}, {})
    }
}

@Preview(name = "Day", widthDp = 400, heightDp = 860)
@Composable
fun DayPreview() = Themed(dark = true) {
    Column(Modifier.fillMaxSize()) {
        Bar("Tuesday 24", "November")
        TimeGridPage(listOf(TODAY), between(TODAY, TODAY), look(), NOW, {}, { _, _ -> }, androidx.compose.foundation.rememberScrollState(840), 40.dp)
    }
}

// ---- a busy all-day row: every event in full, ten rows, then a scroll ----

private val BUSY_DAY: List<Occurrence> by lazy {
    val cals = listOf("work", "home", "family", "phone")
    listOf(
        "Sports day", "Book fair", "Bin night", "Pay day", "Library returns", "School photos",
        "Plumber window", "Office closed", "Rent due", "Recital", "Market", "Swap meet",
    ).mapIndexed { i, t -> allDay(t, cals[i % cals.size], "2026-11-25") }
}

@Composable
private fun AllDayWeek(extra: List<Occurrence>, open: Boolean = false) = Themed(dark = true) {
    val week = (0L until 7L).map { LocalDate.of(2026, 11, 23).plusDays(it) }
    Column(Modifier.fillMaxSize()) {
        Bar("November", "week 48")
        TimeGridPage(week, between(week.first(), week.last()) + extra, look(), NOW, {}, { _, _ -> }, androidx.compose.foundation.rememberScrollState(840), 40.dp, allDayOpen = open)
    }
}

@Preview(name = "Week, twelve all-day", widthDp = 400, heightDp = 860)
@Composable
fun WeekBusyAllDayPreview() = AllDayWeek(BUSY_DAY + allDay("Hội chợ (made up)", "family", "2026-11-24", "2026-11-26"))

@Preview(name = "Week, twelve all-day, opened", widthDp = 400, heightDp = 860)
@Composable
fun WeekBusyAllDayOpenPreview() = AllDayWeek(BUSY_DAY + allDay("Hội chợ (made up)", "family", "2026-11-24", "2026-11-26"), open = true)

@Preview(name = "Week, three all-day", widthDp = 400, heightDp = 860)
@Composable
fun WeekThreeAllDayPreview() = AllDayWeek(BUSY_DAY.take(3))

@Composable
private fun AllDayDay(open: Boolean) = Themed(dark = true) {
    val day = LocalDate.of(2026, 11, 25)
    Column(Modifier.fillMaxSize()) {
        Bar("Wednesday 25", "November")
        TimeGridPage(listOf(day), between(day, day) + BUSY_DAY, look(), NOW, {}, { _, _ -> }, androidx.compose.foundation.rememberScrollState(840), 40.dp, allDayOpen = open)
    }
}

@Preview(name = "Day, twelve all-day", widthDp = 400, heightDp = 860)
@Composable
fun DayBusyAllDayPreview() = AllDayDay(open = false)

@Preview(name = "Day, twelve all-day, opened", widthDp = 400, heightDp = 860)
@Composable
fun DayBusyAllDayOpenPreview() = AllDayDay(open = true)

@Preview(name = "Editor, conflict", widthDp = 400, heightDp = 860)
@Composable
fun ConflictPreview() = Themed(dark = true) {
    val state = EditorState(EventDraft("Dentist", false, LocalDate.of(2026, 11, 26), LocalTime.of(16, 0), LocalDate.of(2026, 11, 26), LocalTime.of(17, 0), ZONE, reminders = listOf(EventReminder(30)), location = "12 Made-up Street"), "home")
    EditorScreen(state, false, CALENDARS.filter { !it.readOnly }, look(), {}, {}, syncProblem = "conflict", onDelete = {}, onCopy = {}, onShare = {}, onShareText = {})
}

@Preview(name = "Holiday", widthDp = 400, heightDp = 860)
@Composable
fun LockedPreview() = Themed(dark = true) {
    val h = EVENTS.first { it.calendarId == HolidayCalendar.VIETNAM.id }
    val state = EditorState(EventDraft(h.title, true, h.firstDay, LocalTime.MIDNIGHT, h.lastDay, LocalTime.MIDNIGHT, ZONE, notes = h.notes, color = h.color), h.calendarId)
    EditorScreen(state, false, CALENDARS.filter { it.id == h.calendarId }, look(), {}, {}, locked = true, onCopy = {}, onShare = {}, onShareText = {})
}

@Preview(name = "Editor", widthDp = 400, heightDp = 1200)
@Composable
fun EditorPreview() = Themed(dark = false) {
    val state = EditorState(
        EventDraft("Phở with Tuấn", false, LocalDate.of(2026, 11, 27), LocalTime.of(18, 30), LocalDate.of(2026, 11, 27), LocalTime.of(20, 0), ZONE, "FREQ=WEEKLY;INTERVAL=2;BYDAY=FR", listOf(EventReminder(30)), "Phở Made-up, District 3", "Menu: https://example.com/menu/phở?table=4 or call tel:+84-28-5550-1234"),
        "family",
    )
    EditorScreen(state, false, CALENDARS.filter { !it.readOnly }, look(), {}, {}, onDelete = {}, onCopy = {}, onShare = {}, onShareText = {}, aids = EditorAids(emoji = true), link = "https://meet.example.com/abc-defg-hij?pwd=made-up-1234567890")
}

@Preview(name = "Editor, the last Friday", widthDp = 400, heightDp = 1000)
@Composable
fun LastFridayPreview() = Themed(dark = true) {
    // Friday 25 December 2026, the fourth Friday and the last: the form offers both.
    val state = EditorState(
        EventDraft("Team lunch", false, LocalDate.of(2026, 12, 25), LocalTime.of(12, 0), LocalDate.of(2026, 12, 25), LocalTime.of(13, 0), ZONE, "FREQ=MONTHLY;BYDAY=-1FR", listOf(EventReminder(15)), "", ""),
        "work",
    )
    EditorScreen(state, false, CALENDARS.filter { !it.readOnly }, look(), {}, {}, onDelete = {}, onCopy = {}, onShare = {}, onShareText = {})
}

@Preview(name = "Add", widthDp = 400, heightDp = 860)
@Composable
fun AddPreview() = Themed(dark = true) {
    EditorScreen(EditorState(newDraft(TODAY, null, NOW, ZONE, 60, Reminders.ONE_CALENDAR_DEFAULTS.forNew(false)), "home"), true, CALENDARS.filter { !it.readOnly }, look(), {}, {}, onCopy = {})
}

/** Made-up templates: what the add screen offers under its subject. */
private val TEMPLATES = listOf(
    com.xern.xrncal.domain.EventTemplate("🏋️ Gym", "family", false, 75, location = "Made-up Gym"),
    com.xern.xrncal.domain.EventTemplate("Team lunch", "work", false, 60, color = 0xFFF09300.toInt()),
    com.xern.xrncal.domain.EventTemplate("Giỗ (made up)", "family", true, days = 1),
    com.xern.xrncal.domain.EventTemplate("Dentist", "home", false, 30),
)

@Preview(name = "Add, templates", widthDp = 400, heightDp = 860)
@Composable
fun AddTemplatesPreview() = Themed(dark = true) {
    EditorScreen(EditorState(newDraft(TODAY, null, NOW, ZONE, 60, Reminders.ONE_CALENDAR_DEFAULTS.forNew(false)), "home"), true, CALENDARS.filter { !it.readOnly }, look(), {}, {}, onCopy = {}, templates = TEMPLATES, onSaveTemplate = {})
}

@Preview(name = "Add, from a template", widthDp = 400, heightDp = 860)
@Composable
fun FromTemplatePreview() = Themed(dark = true) {
    val state = EditorState(newDraft(TODAY, null, NOW, ZONE, 60, Reminders.ONE_CALENDAR_DEFAULTS.forNew(false)), "home")
    state.takeTemplate(TEMPLATES[1], CALENDARS.map { it.id })
    EditorScreen(state, true, CALENDARS.filter { !it.readOnly }, look(), {}, {}, onCopy = {}, templates = TEMPLATES, onSaveTemplate = {})
}

@Preview(name = "Add, typed date", widthDp = 400, heightDp = 860)
@Composable
fun TypedPreview() = Themed(dark = true) {
    val state = EditorState(newDraft(TODAY, null, NOW, ZONE, 60, Reminders.ONE_CALENDAR_DEFAULTS.forNew(false)), "home")
    state.typeTitle("🍜 Phở with Sam tomorrow 6:30pm every week", com.xern.xrncal.domain.EntryContext(TODAY), 60)
    EditorScreen(state, true, CALENDARS.filter { !it.readOnly }, look(), {}, {}, onCopy = {}, aids = EditorAids(emoji = true, entry = com.xern.xrncal.domain.EntryContext(TODAY)))
}

@Preview(name = "Emoji", widthDp = 400, heightDp = 860)
@Composable
fun EmojiPreview() = Themed(dark = true) {
    EmojiPanel("🍜", listOf("🍜", "☕", "🏊", "🎂"), {}, {}, {})
}

@Preview(name = "Year", widthDp = 400, heightDp = 860)
@Composable
fun YearPreview() = Themed(dark = true) {
    Column(Modifier.fillMaxSize()) {
        Bar("2026")
        YearPage(2026, DayOfWeek.MONDAY, between(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)), look()) {}
    }
}

@Preview(name = "Filter", widthDp = 400, heightDp = 860)
@Composable
fun FilterPreview() = Themed(dark = true) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.padding(start = 150.dp, top = 60.dp).background(LocalInk.current.sheet)) { FilterList(CALENDARS + CalendarInfo("feed:1", "Made-up FC", 0xFF9B6DD8.toInt(), true, true, EventRepository.FEED_GROUP), "caldav.example.com") { _, _ -> } }
    }
}

@Preview(name = "Drawer", widthDp = 400, heightDp = 860)
@Composable
fun DrawerPreview() = Themed(dark = true) {
    DrawerContent(View.WEEK, false, {}, {}, {}, {}, {})
}

@Preview(name = "Search", widthDp = 400, heightDp = 860)
@Composable
fun SearchPreview() = Themed(dark = true) {
    SearchScreen("swim", {}, false, {}, EVENTS.filter { it.title.startsWith("Swim") && it.firstDay >= TODAY }, look(), {}, {})
}

@Preview(name = "Theme", widthDp = 400, heightDp = 860)
@Composable
fun ThemePreview() = Themed(dark = true) {
    Column(Modifier.fillMaxSize().background(LocalInk.current.screen)) { ThemeOptions(Settings()) {} }
}

@Preview(name = "Month, no wallpaper", widthDp = 400, heightDp = 860)
@Composable
fun MonthPlainPreview() = Themed(dark = false, wallpaper = false) {
    val ym = YearMonth.of(2026, 11)
    val grid = MonthLayout.weeks(ym, DayOfWeek.MONDAY)
    Column(Modifier.fillMaxSize()) {
        Bar("November")
        MonthPage(ym, DayOfWeek.MONDAY, between(grid.first().first(), grid.last().last()), look(), {}, {})
    }
}

@Preview(name = "Options", widthDp = 400, heightDp = 860)
@Composable
fun OptionsPreview() = Themed(dark = true) { OptionsList({}, {}) }

@Composable
private fun Page(page: OptionPage) = Themed(dark = true) { OptionPageScreen(page, Settings(), CALENDARS, {}, { _, _ -> }, {}) }

@Preview(name = "Options, Views", widthDp = 400, heightDp = 1100)
@Composable
fun ViewOptionsPreview() = Page(OptionPage.VIEWS)

@Preview(name = "Options, Calendar colors", widthDp = 400, heightDp = 860)
@Composable
fun ColorOptionsPreview() = Page(OptionPage.COLORS)

@Preview(name = "Options, Reminders", widthDp = 400, heightDp = 860)
@Composable
fun ReminderOptionsPreview() = Page(OptionPage.REMINDERS)

@Preview(name = "Options, Widget", widthDp = 400, heightDp = 1100)
@Composable
fun WidgetOptionsPreview() = Page(OptionPage.WIDGET)

@Preview(name = "Options, About", widthDp = 400, heightDp = 860)
@Composable
fun AboutPreview() = Page(OptionPage.ABOUT)

@Preview(name = "Accounts", widthDp = 400, heightDp = 860)
@Composable
fun AccountsPreview() = Themed(dark = true) {
    AccountsScreen(
        AccountView("https://caldav.example.com/", "alex", true, SyncStatus(lastSync = NOW.toEpochMilli()), 4),
        listOf(Problem("p1", "Dentist", "Home", "conflict")), look(), false, null, {}, { _, _, _ -> }, {}, {}, {}, {},
    )
}

@Preview(name = "Accounts, subscriptions", widthDp = 400, heightDp = 1100)
@Composable
fun SubscriptionsPreview() = Themed(dark = true) {
    val at = NOW.minusSeconds(2 * 3600).toEpochMilli()
    AccountsScreen(
        AccountView("https://caldav.example.com/", "alex", true, SyncStatus(lastSync = NOW.toEpochMilli()), 4),
        emptyList(), look(), false, null, {}, { _, _, _ -> }, {}, {}, {}, {},
        feeds = listOf(
            com.xern.xrncal.data.Subscription("feed:1", "Made-up FC", 0xFF9B6DD8.toInt(), "fixtures.example.com", at, null),
            com.xern.xrncal.data.Subscription("feed:2", "Term dates", 0xFF009688.toInt(), "school.example.edu", at, "Answered 404"),
        ),
        feedError = "Not a calendar",
    )
}

@Preview(name = "Sign out", widthDp = 400, heightDp = 860)
@Composable
fun SignOutPreview() = Themed(dark = true) {
    AccountsScreen(
        AccountView("https://caldav.example.com/", "alex", true, SyncStatus(lastSync = NOW.toEpochMilli()), 4),
        emptyList(), look(), false, null, {}, { _, _, _ -> }, {}, {}, {}, {},
    )
    SignOutDialog(3, {}, {})
}

// ---- what other apps hand over: an .ics file with several events ----

@Preview(name = "Import", widthDp = 400, heightDp = 860)
@Composable
fun ImportPreview() = Themed(dark = true) {
    ImportScreen(12, LocalDate.of(2026, 12, 3), LocalDate.of(2027, 1, 20), CALENDARS.filter { !it.readOnly && it.group != EventRepository.HOLIDAY_GROUP }, "home", {}, false, null, {}, {})
}

@Preview(name = "Imported", widthDp = 400, heightDp = 860)
@Composable
fun ImportedPreview() = Themed(dark = true) {
    ImportScreen(12, LocalDate.of(2026, 12, 3), LocalDate.of(2027, 1, 20), CALENDARS.filter { !it.readOnly && it.group != EventRepository.HOLIDAY_GROUP }, "home", {}, false, EventRepository.ImportResult(added = 11, alreadyThere = 1), {}, {})
}

// ---- widgets, at the sizes a Redmi Note 14's home screen gives four by two and one by one ----

private fun widgetInput(s: Settings = Settings()) = com.xern.xrncal.work.WidgetInput(
    s, TODAY, NOW, true, CALENDARS.associate { it.id to it.color },
    agenda = between(TODAY, TODAY.plusDays(13)), month = between(LocalDate.of(2026, 10, 26), LocalDate.of(2026, 12, 6)), zone = ZONE,
)

@Composable
private fun OnHomeScreen(content: @Composable () -> Unit) = Themed(dark = true) {
    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.TopCenter) { content() }
}

@Preview(name = "Agenda widget", widthDp = 400, heightDp = 420)
@Composable
fun AgendaWidgetPreview() = OnHomeScreen {
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(Modifier.size(376.dp, 390.dp)) {
        androidx.compose.ui.viewinterop.AndroidView(factory = { ctx -> com.xern.xrncal.work.Widgets.agenda(context, widgetInput(), clicks = false).apply(ctx, android.widget.FrameLayout(ctx)) }, modifier = Modifier.fillMaxSize())
    }
}

@Preview(name = "Month widget", widthDp = 400, heightDp = 320)
@Composable
fun MonthWidgetPreview() = OnHomeScreen {
    val input = widgetInput()
    val s = input.settings
    val picture = com.xern.xrncal.work.Widgets.monthPicture(input, 376, 280, androidx.compose.ui.platform.LocalDensity.current.density)
    Box(Modifier.size(376.dp, 280.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).background(androidx.compose.ui.graphics.Color(s.widgetBackground).copy(alpha = s.widgetOpacity))) {
        androidx.compose.foundation.Image(picture.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

@Preview(name = "Date widget", widthDp = 120, heightDp = 120)
@Composable
fun DateWidgetPreview() = OnHomeScreen {
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(Modifier.size(90.dp)) {
        androidx.compose.ui.viewinterop.AndroidView(factory = { ctx -> com.xern.xrncal.work.Widgets.date(context, widgetInput(), clicks = false).apply(ctx, android.widget.FrameLayout(ctx)) }, modifier = Modifier.fillMaxSize())
    }
}

@Suppress("unused")
private val keepInstant: Instant = NOW
