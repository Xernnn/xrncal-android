package com.xern.xrncal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CalendarViewDay
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.xern.xrncal.domain.Lunar
import com.xern.xrncal.domain.MonthLayout
import com.xern.xrncal.domain.Moves
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.WeekStart
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

// One Calendar's month: a line holds two lines of small text, so a long title wraps instead of
// being cut to a few letters, and a smaller day number leaves room for five lines in a cell.
private val LANE = 20.dp
private val LANE_GAP = 1.dp
private val DAY_ROW = 16.dp
private val WEEK_NUMBERS = 24.dp

/**
 * One month, One Calendar's way: the weekday row (Saturday and Sunday in the signal colour, as the
 * laptop's); week numbers on the left; six rows sharing the height; in each cell the day number at
 * the top-left (today's white on a circle of the signal colour, the cell tinted), the lunar date at
 * the top-right (mùng 1 and rằm with their moon), "+N" beside the number counting what doesn't fit, and
 * as many chips as the cell holds, in their colour, each title on up to two lines as One Calendar
 * wraps it (a timed one led by its start time when Options asks, as on the laptop); events over
 * several days as one bar. Holding an event lifts it, to drag it to another day on screen.
 */
@Composable
fun MonthPage(
    month: YearMonth,
    firstDay: DayOfWeek,
    occurrences: List<Occurrence>,
    look: Look,
    onDay: (LocalDate) -> Unit,
    onEvent: (Occurrence) -> Unit,
    modifier: Modifier = Modifier,
    onDrop: ((Drop) -> Unit)? = null,
    lifted: MonthLift? = null,
) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    val weeks = MonthLayout.weeks(month, firstDay)
    // The finger's gesture outlives recompositions, so it calls the newest of these.
    val drop by rememberUpdatedState(onDrop)
    // The event held and dragged, while it is ([lifted]: one drawn mid-drag, for the previews).
    var lift by remember { mutableStateOf(lifted) }
    Column(modifier.fillMaxSize().background(ink.page)) {
        Row(Modifier.fillMaxWidth().background(ink.bar).padding(bottom = 4.dp)) {
            if (look.weekNumbers) Spacer(Modifier.width(WEEK_NUMBERS))
            for (d in WeekStart.order(firstDay)) {
                Text(Format.weekdayShort(d), style = type(13, color = if (Format.weekend(d)) ink.today else ink.muted), modifier = Modifier.weight(1f).padding(start = 6.dp))
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val rowHeight = maxHeight / weeks.size
            val lanes = MonthLayout.lanes(rowHeight.value - 1f, DAY_ROW.value, LANE.value, LANE_GAP.value)
            val left = if (look.weekNumbers) WEEK_NUMBERS + 1.dp else 0.dp
            val cell = (maxWidth - left) / 7
            val density = LocalDensity.current
            // The day under the finger, read outside composition: the ghost redraws when it changes, not at every pixel.
            val on by remember(month, firstDay, cell, rowHeight) {
                derivedStateOf { with(density) { lift?.over(weeks, cell.toPx(), rowHeight.toPx()) } }
            }
            Column(Modifier.fillMaxSize()) {
                weeks.forEachIndexed { row, week ->
                    WeekRow(
                        week, month, occurrences, lanes, look, onDay, onEvent, Modifier.height(rowHeight), lift?.occurrence?.key,
                        onHold = if (onDrop == null) null else { o, x, y ->
                            Modifier.pointerInput(o, week, x, y, cell, rowHeight) {
                                fun at(pos: Offset) = Offset(x.toPx() + pos.x, (rowHeight * row + 1.dp + y).toPx() + pos.y)
                                holdAndDrag(
                                    onLift = { pos ->
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        lift = at(pos).let { MonthLift(o, week[Moves.column(it.x, cell.toPx(), 7)], it) }
                                    },
                                    onMove = { pos -> lift?.finger = at(pos) },
                                    onEnd = { dropped ->
                                        val l = lift
                                        lift = null
                                        if (dropped && l != null) l.drop(l.over(weeks, cell.toPx(), rowHeight.toPx()))?.let { drop?.invoke(it) }
                                    },
                                )
                            }
                        },
                    )
                }
            }
            val l = lift
            val day = on
            if (l != null && day != null) {
                // The day under the finger outlined, and the event on the days it would cover, on the line under the finger.
                val row = weeks.indexOfFirst { day in it }
                val lane by remember(l, rowHeight, lanes) {
                    derivedStateOf { with(density) { Moves.column(l.finger.y.mod(rowHeight.toPx()) - DAY_ROW.toPx(), (LANE + LANE_GAP).toPx(), lanes) } }
                }
                Box(Modifier.offset(x = left + cell * weeks[row].indexOf(day), y = rowHeight * row).width(cell).height(rowHeight).border(1.5.dp, ink.accent, RoundedCornerShape(3.dp)))
                val by = ChronoUnit.DAYS.between(l.day, day)
                val first = l.occurrence.firstDay.plusDays(by)
                val last = l.occurrence.lastDay.plusDays(by)
                weeks.forEachIndexed { i, week ->
                    val from = week.indexOfFirst { !it.isBefore(first) && !it.isAfter(last) }
                    val to = week.indexOfLast { !it.isBefore(first) && !it.isAfter(last) }
                    if (from >= 0) {
                        Ghost(l.occurrence, look, null, 0, Modifier.offset(x = left + cell * from + 1.dp, y = rowHeight * i + 1.dp + DAY_ROW + (LANE + LANE_GAP) * lane).width(cell * (to - from + 1) - 2.dp).height(LANE))
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekRow(
    days: List<LocalDate>,
    month: YearMonth,
    occurrences: List<Occurrence>,
    lanes: Int,
    look: Look,
    onDay: (LocalDate) -> Unit,
    onEvent: (Occurrence) -> Unit,
    modifier: Modifier,
    held: String?,
    onHold: ((Occurrence, Dp, Dp) -> Modifier)?,
) {
    val ink = LocalInk.current
    val layout = MonthLayout.week(days, occurrences, lanes)
    Column(modifier.fillMaxWidth()) {
        HorizontalDivider(color = ink.line, thickness = 1.dp)
        Row(Modifier.fillMaxSize()) {
            if (look.weekNumbers) {
                Box(Modifier.width(WEEK_NUMBERS).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Text("${WeekStart.isoWeekOfRow(days.first())}", style = type(12, color = ink.muted))
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(ink.line))
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val cell = maxWidth / 7
                Row(Modifier.fillMaxSize()) {
                    days.forEachIndexed { i, d ->
                        DayCell(d, d.month == month.month, d == look.today, layout.more[i], look, Modifier.weight(1f).fillMaxHeight().clickable { onDay(d) })
                    }
                }
                for (bar in layout.bars) {
                    val o = bar.occurrence
                    val bg = look.color(o)
                    val span = bar.to - bar.from + 1
                    val x = cell * bar.from + 1.dp
                    val y = DAY_ROW + (LANE + LANE_GAP) * bar.lane
                    Box(
                        Modifier
                            .offset(x = x, y = y)
                            .width(cell * span - 2.dp)
                            .height(LANE)
                            .alpha(if (held == o.key) 0.35f else 1f)
                            .clip(RoundedCornerShape(3.dp))
                            .background(bg)
                            .clickable { onEvent(o) }
                            // A long press lifts it, unless its calendar can't take changes (holidays, subscriptions).
                            .then(if (onHold == null || o.calendarId in look.readOnly) Modifier else onHold(o, x, y))
                            .padding(horizontal = 3.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        val time = look.chipTime(o, days[bar.from])
                        Text(
                            buildAnnotatedString {
                                if (time != null) withStyle(SpanStyle(fontSize = 8.5.sp, fontWeight = FontWeight.Normal)) { append(time + " ") }
                                append(o.title.ifBlank { "(no title)" })
                            },
                            style = type(10, FontWeight.Medium, onColor(bg), lineHeight = 10.sp).copy(fontSize = 9.5.sp),
                            maxLines = 2,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(d: LocalDate, inMonth: Boolean, today: Boolean, more: Int, look: Look, modifier: Modifier) {
    val ink = LocalInk.current
    Box(modifier.background(if (today) ink.todayCell else Color.Transparent)) {
        Row(Modifier.fillMaxWidth().height(DAY_ROW).padding(start = 4.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            // Today's number white on the today colour's circle, as the laptop's; the circle is a
            // little taller than the 16 dp row, so it doesn't cost the cell a line of chips.
            if (today) DayNumber(d.dayOfMonth, true, 12, 18.dp, ink.today, Modifier.offset(x = (-2).dp))
            else Text("${d.dayOfMonth}", style = type(13, color = if (inMonth) ink.text else ink.faint))
            // "+N" takes what the number and the lunar date leave, so that a moon's "15/10" is never cut to "15/1".
            Box(Modifier.weight(1f)) {
                if (more > 0) Text("+$more", style = type(11, FontWeight.Medium, if (inMonth) ink.text else ink.faint), maxLines = 1, softWrap = false, modifier = Modifier.semantics { contentDescription = "$more more" })
            }
            // Mùng 1 and rằm as the moon's glyph and coloured date: a chip doesn't fit a seventh of a phone.
            if (look.lunar) LunarMark(d, Lunar.label(Lunar.ofSolar(d)).label, type(9, color = ink.lunar), compact = true)
        }
    }
}

/**
 * One Calendar's day pop-up, opened by tapping a day in the month: the day as a title in the
 * signal colour ("TUESDAY 24", the lunar date beside it), Add appointment, Day view, then the
 * day's events as cards in their colours with their times.
 */
@Composable
fun DayPopup(day: LocalDate, events: List<Occurrence>, look: Look, onEvent: (Occurrence) -> Unit, onAdd: () -> Unit, onDayView: () -> Unit, onDismiss: () -> Unit) {
    val ink = LocalInk.current
    val context = androidx.compose.ui.platform.LocalContext.current
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(ink.sheet).padding(vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                Text(Format.popupDay(day), style = type(20, color = ink.today), modifier = Modifier.weight(1f))
                if (look.lunar) Text(Format.lunarLong(day), style = type(13, color = ink.muted))
            }
            PopupAction(Icons.Filled.Add, "Add appointment", onAdd)
            PopupAction(Icons.Outlined.CalendarViewDay, "Day view", onDayView)
            if (events.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp).padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(2.dp)), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(1.dp)) {
                    items(events, key = { it.key + it.calendarId }) { o -> EventCard(o, look, day, { onEvent(o) }, RoundedCornerShape(0.dp), onMap = { openMap(context, o.location) }) }
                }
            }
        }
    }
}

@Composable
private fun PopupAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = ink.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(30.dp))
        Text(label, style = type(16, color = ink.text))
    }
}
