package com.xern.xrncal.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xern.xrncal.domain.ClockMinutes
import com.xern.xrncal.domain.DayLayout
import com.xern.xrncal.domain.EventLength
import com.xern.xrncal.domain.Moves
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.WeekStart
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// One Calendar's hour column: just wide enough for "08" (and the second zone's "04" under it),
// leaving the rest of the width to the events.
private val GUTTER = 30.dp
private val ALL_DAY_LANE = 22.dp
private val ALL_DAY_GAP = 2.dp
private val STRIP_PAD = 3.dp

/**
 * The week and day views, as One Calendar and the laptop draw them: the days' headers (the
 * laptop's: "MO" over the date over the lunar date, today's date on a circle of the signal colour,
 * Saturday and Sunday named in it; day: the same beside the lunar date, and the week),
 * the all-day row, and the hour grid at the hour size Options sets, opened at the day's start
 * (08:00). The gutter writes each hour, and under it that hour in the second time zone when there
 * is one. Each event sits where its clock times put it, side by side where they overlap, with its
 * title and then its time range; a line marks the current time. Tapping an empty hour starts an
 * event there.
 */
/**
 * The day and week grids' scroll, opened at [targetPx] (the day's start, 08:00, as One Calendar).
 * Placed again each time the grid's range changes while the layout settles, until the owner
 * scrolls it (DayLayout.openAt).
 */
@Composable
fun rememberDayStartScroll(targetPx: Int): ScrollState {
    val scroll = rememberScrollState()
    LaunchedEffect(targetPx) {
        var placed: Int? = null
        snapshotFlow { scroll.maxValue }.collect { max ->
            com.xern.xrncal.domain.DayLayout.openAt(max, scroll.value, placed, targetPx)?.let {
                scroll.scrollTo(it)
                placed = scroll.value
            }
        }
    }
    return scroll
}

/** How near the hours' top or bottom edge a dragged event makes them scroll, and how fast at most (per frame). */
private val SCROLL_EDGE = 56.dp
private val SCROLL_STEP = 14.dp

/** The part of a block's height at its foot that a long press takes as its bottom edge, and the most it is. */
private const val EDGE_PART = 0.35f
private val EDGE_MOST = 16.dp

@Composable
fun TimeGridPage(
    days: List<LocalDate>,
    occurrences: List<Occurrence>,
    look: Look,
    now: Instant,
    onEvent: (Occurrence) -> Unit,
    onSlot: (LocalDate, Int) -> Unit,
    scroll: ScrollState = rememberScrollState(),
    hourHeight: Dp = 40.dp,
    dayStart: Int = 0,
    allDayOpen: Boolean = false,
    onAllDayOpen: (Boolean) -> Unit = {},
    onDrop: ((Drop) -> Unit)? = null,
    timedMinutes: Int = EventLength.DEFAULT,
    lifted: Lift? = null,
    onRange: ((LocalDate, Int, Int) -> Unit)? = null,
) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    // The finger's gesture outlives recompositions, so it calls the newest of these.
    val drop by rememberUpdatedState(onDrop)
    val slot by rememberUpdatedState(onSlot)
    val range by rememberUpdatedState(onRange)
    // The empty hours held and dragged over, while they are.
    var pick by remember { mutableStateOf<Pick?>(null) }
    // The event held and dragged, while it is ([lifted]: one drawn mid-drag, for the previews).
    var lift by remember { mutableStateOf(lifted) }
    val strip = DayLayout.allDayStrip(days, occurrences, allDayOpen)
    BoxWithConstraints(Modifier.fillMaxSize().background(ink.page)) {
        val width = with(density) { (maxWidth - GUTTER).toPx() } / days.size
        val hour = with(density) { hourHeight.toPx() }
        // Read outside composition: the ghost redraws when the landing changes, not at every pixel.
        val landing by remember(width, hour, days.size) { derivedStateOf { lift?.landing(scroll.value, width, days.size, hour) } }
        val hold = Hold(
            onLift = { l ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                lift = l
            },
            onMove = { at -> lift?.finger = at },
            onEnd = { dropped ->
                val l = lift
                lift = null
                if (dropped && l != null) l.drop(l.landing(scroll.value, width, days.size, hour), days)?.let { drop?.invoke(it) }
            },
        ).takeIf { onDrop != null }
        val picker = Picker(
            onStart = { p ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                pick = p
            },
            onMove = { y -> pick?.finger = y },
            onEnd = { dropped ->
                val p = pick
                pick = null
                if (dropped && p != null) {
                    val (from, to) = p.range(scroll.value, hour)
                    // Held and let go where it was: an event at that hour, as a tap makes.
                    if (to - from == Moves.SNAP && from == p.anchor) slot(p.day, from / 60) else range?.invoke(p.day, from, to)
                }
            },
        ).takeIf { onRange != null }
        Grid(days, occurrences, look, now, onEvent, onSlot, scroll, hourHeight, dayStart, strip, allDayOpen, onAllDayOpen, lift, { landing }, hold, timedMinutes, pick, picker)
    }
}

/** What a held event's finger does: lifts it, moves it (a place in the [Lift]'s frame), lets it go (true: dropped). */
private class Hold(val onLift: (Lift) -> Unit, val onMove: (Offset) -> Unit, val onEnd: (Boolean) -> Unit)

/**
 * Empty hours held on [day] (column [column]) at the quarter hour starting [anchor] minutes past
 * midnight, and dragged: the finger [finger] px down from the hours' visible top.
 */
@androidx.compose.runtime.Stable
class Pick(val column: Int, val day: LocalDate, val anchor: Int, finger: Float) {
    var finger by mutableStateOf(finger)

    /** The minutes picked, with the hours scrolled by [scroll] and [hour] px an hour (Moves.pick). */
    fun range(scroll: Int, hour: Float): Pair<Int, Int> = Moves.pick(anchor, (finger + scroll) / hour * 60f)
}

/** What a finger on empty hours does after a long press: starts a [Pick], moves it (down from the hours' visible top), lets it go. */
private class Picker(val onStart: (Pick) -> Unit, val onMove: (Float) -> Unit, val onEnd: (Boolean) -> Unit)

/** The page itself: the days' headers, the all-day strip and the hours, with the event held ([lift]) where it would land. */
@Composable
private fun Grid(
    days: List<LocalDate>,
    occurrences: List<Occurrence>,
    look: Look,
    now: Instant,
    onEvent: (Occurrence) -> Unit,
    onSlot: (LocalDate, Int) -> Unit,
    scroll: ScrollState,
    hourHeight: Dp,
    dayStart: Int,
    strip: DayLayout.AllDayStrip,
    allDayOpen: Boolean,
    onAllDayOpen: (Boolean) -> Unit,
    lift: Lift?,
    landing: () -> Landing?,
    hold: Hold?,
    timedMinutes: Int,
    pick: Pick?,
    picker: Picker?,
) {
    val ink = LocalInk.current
    val density = LocalDensity.current
    Column(Modifier.fillMaxSize()) {
        // Headers: the laptop's, each day's weekday over its date over its lunar date.
        if (days.size == 1) {
            val d = days.single()
            Row(Modifier.fillMaxWidth().background(ink.bar).padding(end = 12.dp, top = 3.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
                DayHead(d, look, Modifier.width(GUTTER))
                // Level with the date's circle.
                Row(Modifier.weight(1f).height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (look.lunar) DayLunar(d, type(12, color = ink.muted))
                    Spacer(Modifier.weight(1f))
                    if (look.weekNumbers) Text("week ${WeekStart.isoWeekOfRow(WeekStart.startOfWeek(d, java.time.DayOfWeek.MONDAY))}", style = type(13, color = ink.muted))
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().background(ink.bar).padding(top = 3.dp, bottom = 4.dp)) {
                Spacer(Modifier.width(GUTTER))
                for (d in days) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        DayHead(d, look)
                        if (look.lunar) LunarMark(d, Format.lunar(d), type(10, color = ink.lunar), Modifier.padding(top = 1.dp))
                    }
                }
            }
        }
        AllDayRow(days, strip, look, allDayOpen, onAllDayOpen, onEvent, lift, landing, hold, timedMinutes)
        HorizontalDivider(color = ink.line)
        // The hours. One Calendar leaves blank below the last hour when the day's start to midnight
        // is shorter than the screen, so that the grid can open at the start (08:00) on any phone.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val room = com.xern.xrncal.domain.DayLayout.roomBelow(maxHeight.value, hourHeight.value, dayStart).dp
            val viewport = with(density) { maxHeight.toPx() }
            val edge = with(density) { SCROLL_EDGE.toPx() }
            val step = with(density) { SCROLL_STEP.toPx() }
            // Near the top or the bottom, a dragged event scrolls the hours under it, faster the nearer.
            if (lift != null) {
                val l = lift
                LaunchedEffect(l) {
                    while (true) {
                        withFrameNanos { }
                        val y = l.finger.y
                        if (y >= edge) l.scrolls = true
                        // Over the strip it lands there, and the hours stay; an edge has no business up there.
                        if (!l.scrolls || y < 0f && !l.anEdge) continue
                        val dy = Moves.autoScroll(y, viewport, edge, step)
                        if (dy != 0f) scroll.scrollBy(dy)
                    }
                }
            }
            // So do picked hours.
            if (pick != null) {
                LaunchedEffect(pick) {
                    while (true) {
                        withFrameNanos { }
                        val dy = Moves.autoScroll(pick.finger, viewport, edge, step)
                        if (dy != 0f) scroll.scrollBy(dy)
                    }
                }
            }
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                // The 24 hours, and room below midnight so that the day's start can reach the top.
                Spacer(Modifier.fillMaxWidth().height(hourHeight * 24 + room))
                Row(Modifier.fillMaxWidth().height(hourHeight * 24)) {
                    Column(Modifier.width(GUTTER)) {
                        for (h in 0 until 24) {
                            Column(Modifier.height(hourHeight).fillMaxWidth().padding(top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(Format.hourLabel(h, look.h24), style = type(11, color = ink.muted), maxLines = 1)
                                look.secondZone?.let { z ->
                                    val there = look.today.atTime(h, 0).atZone(look.zone).withZoneSameInstant(z).toLocalTime()
                                    Text(Format.hourLabel(there.hour, look.h24, there.minute), style = type(9, color = ink.lunar), maxLines = 1)
                                }
                            }
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val col = maxWidth / days.size
                        // Lines and empty hours.
                        Column(Modifier.fillMaxSize()) {
                            for (h in 0 until 24) {
                                Box(Modifier.fillMaxWidth().height(hourHeight)) {
                                    HorizontalDivider(color = ink.line)
                                }
                            }
                        }
                        Row(Modifier.fillMaxSize()) {
                            days.forEachIndexed { i, d ->
                                Box(
                                    Modifier.weight(1f).fillMaxHeight()
                                        .background(if (d == look.today && days.size > 1) ink.todayCell else androidx.compose.ui.graphics.Color.Transparent)
                                        .pointerInput(d) { detectTapGestures { p -> onSlot(d, (p.y / (hourHeight.toPx())).toInt().coerceIn(0, 23)) } }
                                        .then(
                                            // Held and dragged, the hours between become a new event's, as the laptop's drag over them.
                                            if (picker == null) Modifier
                                            else Modifier.pointerInput(d, i, hourHeight) {
                                                holdAndDrag(
                                                    onLift = { pos -> picker.onStart(Pick(i, d, Moves.quarter(pos.y / hourHeight.toPx() * 60f), pos.y - scroll.value)) },
                                                    onMove = { pos -> picker.onMove(pos.y - scroll.value) },
                                                    onEnd = picker.onEnd,
                                                )
                                            },
                                        ),
                                ) {
                                    if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(ink.line))
                                }
                            }
                        }
                        // Events.
                        days.forEachIndexed { i, d ->
                            for (p in DayLayout.day(d, occurrences, look.zone)) {
                                val w = col / p.columns
                                val bg = look.color(p.occurrence)
                                val height = hourHeight * ((p.endMin - p.startMin) / 60f) - 2.dp
                                val x = col * i + w * p.column + 1.dp
                                val y = hourHeight * (p.startMin / 60f) + 1.dp
                                // A long press lifts it, unless its calendar can't take changes (holidays, subscriptions).
                                val movable = hold != null && p.occurrence.calendarId !in look.readOnly
                                Box(
                                    Modifier
                                        .offset(x = x, y = y)
                                        .width(w - 2.dp)
                                        .height(height)
                                        .alpha(if (lift?.occurrence?.key == p.occurrence.key) 0.35f else 1f)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(bg)
                                        .clickable { onEvent(p.occurrence) }
                                        .then(
                                            if (!movable) Modifier
                                            else Modifier.pointerInput(p, d, x, y, col, hourHeight) {
                                                // The finger in the hours' frame: across the days, down from their visible top.
                                                fun at(pos: Offset) = Offset(x.toPx() + pos.x, y.toPx() + pos.y - scroll.value)
                                                holdAndDrag(
                                                    onLift = { pos ->
                                                        val part = minOf(size.height * EDGE_PART, EDGE_MOST.toPx())
                                                        // By its foot, on its last day: the edge that its end is dragged by; by its head, on its first day, its start's.
                                                        val edged = d == p.occurrence.lastDay && pos.y > size.height - part
                                                        val headed = !edged && d == p.occurrence.firstDay && pos.y < part
                                                        if (headed) {
                                                            val end = ClockMinutes.ofDay(p.occurrence.end.atZone(look.zone), d)
                                                            hold.onLift(Lift(p.occurrence, i, d, p.startMin, end - p.startMin, pos.y + 1.dp.toPx(), at(pos), startEdge = true))
                                                        } else if (edged) {
                                                            val end = ClockMinutes.ofDay(p.occurrence.end.atZone(look.zone), d)
                                                            hold.onLift(Lift(p.occurrence, i, d, p.startMin, end - p.startMin, y.toPx() + pos.y - hourHeight.toPx() * (end / 60f), at(pos), edge = true))
                                                        } else {
                                                            hold.onLift(Lift(p.occurrence, i, d, p.startMin, p.endMin - p.startMin, pos.y + 1.dp.toPx(), at(pos)))
                                                        }
                                                    },
                                                    onMove = { pos -> hold.onMove(at(pos)) },
                                                    onEnd = hold.onEnd,
                                                )
                                            },
                                        )
                                        .padding(horizontal = 3.dp, vertical = 1.dp),
                                ) {
                                    val single = days.size == 1
                                    // The week's columns are a seventh of the screen: One Calendar's small text keeps
                                    // ordinary words whole on a line (about 9 letters at 10 sp on the owner's phone).
                                    val size = if (single) 13 else 10
                                    Column {
                                        Text(p.occurrence.title.ifBlank { "(no title)" }, style = chip(size, onColor(bg), lineHeight = (size + 2).sp), maxLines = if (single) 2 else 4, overflow = TextOverflow.Ellipsis)
                                        // The time range under the title, as the laptop's blocks, when there's room.
                                        if (height >= (if (single) 34.dp else 40.dp)) {
                                            val time = listOf(segmentLabel(p.occurrence, d, look), if (single) p.occurrence.location else "").filter { it.isNotBlank() }.joinToString("  ")
                                            Text(time, style = type(if (single) 12 else 9, color = onColor(bg).copy(alpha = 0.9f), lineHeight = (if (single) 14 else 11).sp), maxLines = if (single) 1 else 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        // The lifted event where it would land, its start (or end) snapped to a quarter hour.
                        lift?.let { l ->
                            val at = landing()
                            if (at is Landing.Hours) {
                                Ghost(l.occurrence, look, at.minute, l.length, Modifier.offset(x = col * at.column + 1.dp, y = hourHeight * (at.minute / 60f) + 1.dp).width(col - 2.dp).height(hourHeight * (l.length / 60f) - 2.dp))
                            }
                            if (at is Landing.End) {
                                val length = at.minute - l.top
                                Ghost(l.occurrence, look, l.top, length, Modifier.offset(x = col * l.column + 1.dp, y = hourHeight * (l.top / 60f) + 1.dp).width(col - 2.dp).height(hourHeight * (maxOf(length, DayLayout.MIN_MINUTES) / 60f) - 2.dp), end = at.minute)
                            }
                            if (at is Landing.Start) {
                                val end = l.top + l.length
                                val length = end - at.minute
                                Ghost(l.occurrence, look, at.minute, length, Modifier.offset(x = col * l.column + 1.dp, y = hourHeight * (at.minute / 60f) + 1.dp).width(col - 2.dp).height(hourHeight * (maxOf(length, DayLayout.MIN_MINUTES) / 60f) - 2.dp), end = end, top = true)
                            }
                        }
                        // The hours picked for a new event, with their times.
                        pick?.let { p ->
                            val (from, to) = p.range(scroll.value, with(density) { hourHeight.toPx() })
                            Box(
                                Modifier.offset(x = col * p.column + 1.dp, y = hourHeight * (from / 60f) + 1.dp).width(col - 2.dp).height(hourHeight * ((to - from) / 60f) - 2.dp)
                                    .clip(RoundedCornerShape(3.dp)).background(ink.accent.copy(alpha = 0.25f))
                                    .border(1.5.dp, ink.accent, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp, vertical = 1.dp),
                            ) {
                                Text("${Format.clockMinutes(from, look.h24)} – ${Format.clockMinutes(to, look.h24)}", style = type(10, FontWeight.Medium, ink.text, lineHeight = 12.sp), maxLines = 2)
                            }
                        }
                        // The current time.
                        val todayAt = days.indexOf(look.today)
                        if (todayAt >= 0) {
                            val minutes = ClockMinutes.ofDay(now.atZone(look.zone), look.today)
                            val y = hourHeight * (minutes / 60f)
                            val x = if (days.size == 1) 0.dp else col * todayAt
                            val width = if (days.size == 1) maxWidth else col
                            Box(Modifier.offset(x = x, y = y - 1.dp).width(width).height(2.dp).background(ink.today))
                            Box(Modifier.offset(x = x - 4.dp, y = y - 5.dp).size(10.dp).clip(CircleShape).background(ink.today))
                        }
                    }
                }
            }
            // A week without all-day events has no strip: while an event is held over where it would
            // be, a line of one, over the first hour so that nothing moves under the finger.
            val over = landing() as? Landing.Strip
            if (lift != null && over != null && strip.area.rows == 0) {
                val col = (maxWidth - GUTTER) / days.size
                Column(Modifier.fillMaxWidth().background(ink.sheet)) {
                    Box(Modifier.padding(start = GUTTER, top = STRIP_PAD, bottom = STRIP_PAD).fillMaxWidth().height(ALL_DAY_LANE)) { StripGhost(lift, over, days, look, col, 0.dp) }
                    HorizontalDivider(color = ink.line)
                }
            }
        }
    }
}

/**
 * A day's weekday in small capitals ("MO"; today's in the today colour, Saturday's and Sunday's
 * in it a little faded, as the laptop's) over its date, today's white on the today colour's circle.
 */
@Composable
private fun DayHead(d: LocalDate, look: Look, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    val today = d == look.today
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            Format.weekdayCaps(d.dayOfWeek),
            style = type(10, FontWeight.Medium, when {
                today -> ink.today
                Format.weekend(d.dayOfWeek) -> ink.today.copy(alpha = 0.8f)
                else -> ink.muted
            }, lineHeight = 12.sp).copy(letterSpacing = 0.6.sp),
            maxLines = 1,
        )
        DayNumber(d.dayOfMonth, today, 17, 28.dp, ink.text, weight = FontWeight.SemiBold)
    }
}

/** The day view's lunar date: `16/10 Bính Ngọ`, or on mùng 1 and rằm the moon's chip before the year. */
@Composable
private fun DayLunar(d: LocalDate, style: androidx.compose.ui.text.TextStyle) {
    val lunar = com.xern.xrncal.domain.Lunar.ofSolar(d)
    val mark = com.xern.xrncal.domain.Lunar.moon(lunar)
    if (mark == null) {
        Text(Format.lunarLong(d), style = style, maxLines = 1)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        MoonChip(mark, style)
        Text(" " + lunar.canChiYear, style = style, maxLines = 1)
    }
}

/**
 * All-day events and spans: bars across the days they cover (the week), or one under another (a
 * day). Shut, the strip is three lines at most, a crowded day's third saying "+N"; a tap on the
 * strip, or on its arrow in the hours' column, opens it to every line, eight on screen and the rest
 * scrolled within it, and shuts it again (DayLayout.allDayStrip).
 */
@Composable
private fun AllDayRow(
    days: List<LocalDate>,
    strip: DayLayout.AllDayStrip,
    look: Look,
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    onEvent: (Occurrence) -> Unit,
    lift: Lift?,
    landing: () -> Landing?,
    hold: Hold?,
    timedMinutes: Int,
) {
    val ink = LocalInk.current
    val scroll = rememberScrollState()
    if (strip.area.rows == 0) return
    val single = days.size == 1
    val pad = if (single) STRIP_PAD + 1.dp else STRIP_PAD
    val height = strip.area.height(ALL_DAY_LANE.value, ALL_DAY_GAP.value).dp
    Row(
        Modifier.fillMaxWidth()
            .then(if (strip.folds) Modifier.clickable(onClickLabel = if (open) "Fewer" else "More") { onOpen(!open) } else Modifier)
            .padding(top = pad, bottom = pad, end = if (single) 8.dp else 0.dp),
    ) {
        Box(Modifier.width(GUTTER).height(height), contentAlignment = Alignment.BottomCenter) {
            if (strip.folds) {
                Icon(
                    if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (open) "Fewer all-day events" else "More all-day events",
                    tint = ink.muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        BoxWithConstraints(Modifier.weight(1f).height(height)) {
            val col = maxWidth / days.size
            // From the top of the hours up to the top of this box: the padding and the line between.
            val above = height + pad + 1.dp
            Box(Modifier.fillMaxWidth().verticalScroll(scroll).height(strip.area.contentHeight(ALL_DAY_LANE.value, ALL_DAY_GAP.value).dp)) {
                for (b in strip.bars) {
                    val x = col * b.from + 1.dp
                    val y = (ALL_DAY_LANE + ALL_DAY_GAP) * b.lane
                    val movable = hold != null && b.occurrence.calendarId !in look.readOnly
                    AllDayChip(
                        b.occurrence, look, onEvent,
                        Modifier.offset(x = x, y = y).width(col * (b.to - b.from + 1) - 2.dp)
                            .alpha(if (lift?.occurrence?.key == b.occurrence.key) 0.35f else 1f),
                        drag = if (!movable) Modifier else Modifier.pointerInput(b, x, col, above, days.size, timedMinutes) {
                            fun at(pos: Offset) = Offset(x.toPx() + pos.x, (y - above).toPx() - scroll.value + pos.y)
                            holdAndDrag(
                                onLift = { pos ->
                                    val column = Moves.column(x.toPx() + pos.x, col.toPx(), days.size)
                                    hold.onLift(Lift(b.occurrence, column, days[column], 0, timedMinutes, pos.y, at(pos), bar = b))
                                },
                                onMove = { pos -> hold.onMove(at(pos)) },
                                onEnd = hold.onEnd,
                            )
                        },
                    )
                }
                // The lifted event on the days it would cover: a bar on its own line, one from the hours on the line under the finger.
                val over = landing() as? Landing.Strip
                if (lift != null && over != null) {
                    val density = LocalDensity.current
                    val lane by remember(lift, above) {
                        derivedStateOf {
                            lift.bar?.lane ?: with(density) { Moves.column(lift.finger.y + above.toPx() + scroll.value, (ALL_DAY_LANE + ALL_DAY_GAP).toPx(), strip.area.rows) }
                        }
                    }
                    StripGhost(lift, over, days, look, col, (ALL_DAY_LANE + ALL_DAY_GAP) * lane)
                }
                strip.more.forEachIndexed { c, n ->
                    if (n > 0) {
                        Box(
                            Modifier.offset(x = col * c + 1.dp, y = (ALL_DAY_LANE + ALL_DAY_GAP) * strip.moreLane).width(col - 2.dp).height(ALL_DAY_LANE)
                                .clip(RoundedCornerShape(3.dp)).clickable(onClickLabel = "More") { onOpen(true) }.padding(horizontal = 4.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text("+$n", style = type(11, FontWeight.SemiBold, ink.muted), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** The lifted event as the all-day bar it would be [over] a day of the strip, its columns [col] wide. */
@Composable
private fun StripGhost(lift: Lift, over: Landing.Strip, days: List<LocalDate>, look: Look, col: Dp, y: Dp) {
    val o = lift.occurrence
    val (first, last) = if (lift.bar != null) o.firstDay to o.lastDay else Moves.allDaySpan(o, lift.day, lift.day)
    val from = (ChronoUnit.DAYS.between(lift.day, first).toInt() + over.column).coerceIn(0, days.size - 1)
    val to = (ChronoUnit.DAYS.between(lift.day, last).toInt() + over.column).coerceIn(0, days.size - 1)
    Ghost(o, look, null, 0, Modifier.offset(x = col * from + 1.dp, y = y).width(col * (to - from + 1) - 2.dp).height(ALL_DAY_LANE))
}

@Composable
private fun AllDayChip(o: Occurrence, look: Look, onEvent: (Occurrence) -> Unit, modifier: Modifier, drag: Modifier = Modifier) {
    val bg = look.color(o)
    Box(modifier.height(ALL_DAY_LANE).clip(RoundedCornerShape(3.dp)).background(bg).clickable { onEvent(o) }.then(drag).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
        Text(o.title.ifBlank { "(no title)" }, style = type(11, FontWeight.Medium, onColor(bg)), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
