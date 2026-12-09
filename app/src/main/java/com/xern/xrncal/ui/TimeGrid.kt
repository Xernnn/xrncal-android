package com.xern.xrncal.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xern.xrncal.domain.ClockMinutes
import com.xern.xrncal.domain.DayLayout
import com.xern.xrncal.domain.MonthLayout
import com.xern.xrncal.domain.Moves
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.WeekStart
import java.time.Instant
import java.time.LocalDate

// One Calendar's hour column: just wide enough for "08" (and the second zone's "04" under it),
// leaving the rest of the width to the events.
private val GUTTER = 30.dp
private val ALL_DAY_LANE = 22.dp
private val ALL_DAY_GAP = 2.dp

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

/**
 * A held and dragged event dropped where it lands (docs/spec.md, "Moving by dragging"): a timed
 * one from its part on [Timed.fromDay] drawn from [Timed.fromMinute] to [Timed.toDay] at
 * [Timed.toMinute] (snapped to a quarter hour), an all-day one by [AllDay.days].
 */
sealed interface Drop {
    val occurrence: Occurrence

    data class Timed(override val occurrence: Occurrence, val fromDay: LocalDate, val fromMinute: Int, val toDay: LocalDate, val toMinute: Int) : Drop

    data class AllDay(override val occurrence: Occurrence, val days: Long) : Drop
}

/**
 * A timed event lifted by a long press: its part on [day] (column [column], drawn from [top] for
 * [length] minutes), held [grabY] px below its top (the block's 1 dp gap included), and where the finger is:
 * [finger], across the days and down from the hours' visible top, in px.
 */
@Stable
class Lift(val occurrence: Occurrence, val column: Int, val day: LocalDate, val top: Int, val length: Int, val grabY: Float, finger: Offset) {
    var finger by mutableStateOf(finger)
}

/** An all-day bar lifted in the week's strip: held over day [grabColumn], the finger [fingerX] px across the days. */
@Stable
class AllDayLift(val occurrence: Occurrence, val bar: MonthLayout.Bar, val grabColumn: Int, fingerX: Float) {
    var fingerX by mutableFloatStateOf(fingerX)
}

/**
 * The hold-and-drag gesture on an event: a long press lifts it ([onLift], with the press's
 * position in the block, and a haptic tick), each move after it goes to [onMove], and the release
 * to [onEnd] (true: dropped; false: the gesture was taken away). Every change after the lift is
 * consumed, so the pager and the hours' scroll stay where they are and the tap doesn't open the
 * editor; a press let go before the long-press time is left to the block's tap.
 */
private suspend fun PointerInputScope.holdAndDrag(onLift: (Offset) -> Unit, onMove: (Offset) -> Unit, onEnd: (Boolean) -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val long = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        onLift(long.position)
        long.consume()
        var dropped = false
        try {
            while (true) {
                val event = awaitPointerEvent()
                val c = event.changes.firstOrNull { it.id == long.id } ?: break
                if (c.changedToUpIgnoreConsumed()) {
                    c.consume()
                    dropped = true
                    break
                }
                onMove(c.position)
                c.consume()
            }
        } finally {
            onEnd(dropped)
        }
    }
}

/** How near the hours' top or bottom edge a dragged event makes them scroll, and how fast at most (per frame). */
private val SCROLL_EDGE = 56.dp
private val SCROLL_STEP = 14.dp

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
    lifted: Lift? = null,
) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    // The event held and dragged, while it is ([lifted]: one drawn mid-drag, for the previews).
    var lift by remember { mutableStateOf(lifted) }
    Column(Modifier.fillMaxSize().background(ink.page)) {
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
        AllDayRow(days, occurrences, look, allDayOpen, onAllDayOpen, onEvent, onDrop)
        HorizontalDivider(color = ink.line)
        // The hours. One Calendar leaves blank below the last hour when the day's start to midnight
        // is shorter than the screen, so that the grid can open at the start (08:00) on any phone.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val room = com.xern.xrncal.domain.DayLayout.roomBelow(maxHeight.value, hourHeight.value, dayStart).dp
            val viewport = with(density) { maxHeight.toPx() }
            val edge = with(density) { SCROLL_EDGE.toPx() }
            val step = with(density) { SCROLL_STEP.toPx() }
            // Near the top or the bottom, a dragged event scrolls the hours under it, faster the nearer.
            lift?.let { l ->
                LaunchedEffect(l) {
                    while (true) {
                        withFrameNanos { }
                        val dy = Moves.autoScroll(l.finger.y, viewport, edge, step)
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
                                        .pointerInput(d) { detectTapGestures { p -> onSlot(d, (p.y / (hourHeight.toPx())).toInt().coerceIn(0, 23)) } },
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
                                val movable = onDrop != null && p.occurrence.calendarId !in look.readOnly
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
                                            else Modifier.pointerInput(p.occurrence.key, d, p.startMin, x, y, col, hourHeight) {
                                                // The finger in the hours' frame: across the days, down from their visible top.
                                                fun at(pos: Offset) = Offset(x.toPx() + pos.x, y.toPx() + pos.y - scroll.value)
                                                holdAndDrag(
                                                    onLift = { pos ->
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        lift = Lift(p.occurrence, i, d, p.startMin, p.endMin - p.startMin, pos.y + 1.dp.toPx(), at(pos))
                                                    },
                                                    onMove = { pos -> lift?.finger = at(pos) },
                                                    onEnd = { dropped ->
                                                        val l = lift
                                                        lift = null
                                                        if (dropped && l != null) {
                                                            val slot = Moves.slot(l.finger.x, l.finger.y + scroll.value, l.grabY, col.toPx(), days.size, hourHeight.toPx())
                                                            if (slot != Moves.Slot(l.column, Moves.snap(l.top.toFloat()))) onDrop(Drop.Timed(l.occurrence, l.day, l.top, days[slot.column], slot.minute))
                                                        }
                                                    },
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
                        // The lifted event where it would land, its start snapped to a quarter hour.
                        lift?.let { l ->
                            // Read outside composition: the ghost redraws when the slot changes, not at every pixel.
                            val slot by remember(l, col, hourHeight, days.size) {
                                derivedStateOf { with(density) { Moves.slot(l.finger.x, l.finger.y + scroll.value, l.grabY, col.toPx(), days.size, hourHeight.toPx()) } }
                            }
                            Ghost(l.occurrence, look, slot.minute, l.length, Modifier.offset { IntOffset((col * slot.column + 1.dp).roundToPx(), (hourHeight * (slot.minute / 60f) + 1.dp).roundToPx()) }.width(col - 2.dp).height(hourHeight * (l.length / 60f) - 2.dp))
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
private fun AllDayRow(days: List<LocalDate>, occurrences: List<Occurrence>, look: Look, open: Boolean, onOpen: (Boolean) -> Unit, onEvent: (Occurrence) -> Unit, onDrop: ((Drop) -> Unit)?) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    // A bar held and dragged to another day of the week (the day view's one day has nowhere to go).
    var lift by remember { mutableStateOf<AllDayLift?>(null) }
    val scroll = rememberScrollState()
    val allDay = occurrences.filter { it.allDay }
        .filter { o -> days.any { !o.firstDay.isAfter(it) && !o.lastDay.isBefore(it) } }
    if (allDay.isEmpty()) return
    val strip = DayLayout.allDayStrip(days, allDay, open)
    val single = days.size == 1
    val height = strip.area.height(ALL_DAY_LANE.value, ALL_DAY_GAP.value).dp
    Row(
        Modifier.fillMaxWidth()
            .then(if (strip.folds) Modifier.clickable(onClickLabel = if (open) "Fewer" else "More") { onOpen(!open) } else Modifier)
            .padding(top = if (single) 4.dp else 3.dp, bottom = if (single) 4.dp else 3.dp, end = if (single) 8.dp else 0.dp),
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
            Box(Modifier.fillMaxWidth().verticalScroll(scroll).height(strip.area.contentHeight(ALL_DAY_LANE.value, ALL_DAY_GAP.value).dp)) {
                for (b in strip.bars) {
                    val x = col * b.from + 1.dp
                    val movable = onDrop != null && !single && b.occurrence.calendarId !in look.readOnly
                    AllDayChip(
                        b.occurrence, look, onEvent,
                        Modifier.offset(x = x, y = (ALL_DAY_LANE + ALL_DAY_GAP) * b.lane).width(col * (b.to - b.from + 1) - 2.dp)
                            .alpha(if (lift?.occurrence?.key == b.occurrence.key) 0.35f else 1f),
                        drag = if (!movable) Modifier else Modifier.pointerInput(b, x, col) {
                            holdAndDrag(
                                onLift = { pos ->
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    lift = AllDayLift(b.occurrence, b, Moves.column(x.toPx() + pos.x, col.toPx(), days.size), x.toPx() + pos.x)
                                },
                                onMove = { pos -> lift?.fingerX = x.toPx() + pos.x },
                                onEnd = { dropped ->
                                    val l = lift
                                    lift = null
                                    if (dropped && l != null) {
                                        val by = Moves.column(l.fingerX, col.toPx(), days.size) - l.grabColumn
                                        if (by != 0) onDrop(Drop.AllDay(l.occurrence, by.toLong()))
                                    }
                                },
                            )
                        },
                    )
                }
                // The lifted bar on the days it would cover.
                lift?.let { l ->
                    val by = with(LocalDensity.current) { Moves.column(l.fingerX, col.toPx(), days.size) } - l.grabColumn
                    val from = (l.bar.from + by).coerceIn(0, days.size - 1)
                    val to = (l.bar.to + by).coerceIn(0, days.size - 1)
                    Ghost(l.occurrence, look, null, 0, Modifier.offset(x = col * from + 1.dp, y = (ALL_DAY_LANE + ALL_DAY_GAP) * l.bar.lane).width(col * (to - from + 1) - 2.dp).height(ALL_DAY_LANE))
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

/**
 * The lifted event where it would land: its colour a little see-through, outlined and raised, its
 * title and new start, as Google Calendar's phone app draws a dragged event.
 */
@Composable
private fun Ghost(o: Occurrence, look: Look, minute: Int?, length: Int, modifier: Modifier) {
    val ink = LocalInk.current
    val bg = look.color(o)
    Box(
        modifier.shadow(6.dp, RoundedCornerShape(3.dp)).clip(RoundedCornerShape(3.dp)).background(bg.copy(alpha = 0.9f))
            .border(1.5.dp, ink.text, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp, vertical = 1.dp),
        contentAlignment = if (minute == null) Alignment.CenterStart else Alignment.TopStart,
    ) {
        Column {
            Text(o.title.ifBlank { "(no title)" }, style = chip(11, onColor(bg), lineHeight = 13.sp), maxLines = if (minute == null || length < 90) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (minute != null) Text(Format.time(java.time.LocalTime.of(minute / 60, minute % 60), look.h24), style = type(10, FontWeight.Medium, onColor(bg), lineHeight = 12.sp), maxLines = 1)
        }
    }
}

@Composable
private fun AllDayChip(o: Occurrence, look: Look, onEvent: (Occurrence) -> Unit, modifier: Modifier, drag: Modifier = Modifier) {
    val bg = look.color(o)
    Box(modifier.height(ALL_DAY_LANE).clip(RoundedCornerShape(3.dp)).background(bg).clickable { onEvent(o) }.then(drag).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
        Text(o.title.ifBlank { "(no title)" }, style = type(11, FontWeight.Medium, onColor(bg)), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
