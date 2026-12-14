package com.xern.xrncal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.MonthLayout
import com.xern.xrncal.domain.Moves
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.Reminders
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A held and dragged event dropped where it lands (docs/spec.md, "Moving by dragging"). */
sealed interface Drop {
    val occurrence: Occurrence

    /** A timed event from its part on [fromDay] drawn from [fromMinute] to [toDay] at [toMinute]. */
    data class Timed(override val occurrence: Occurrence, val fromDay: LocalDate, val fromMinute: Int, val toDay: LocalDate, val toMinute: Int) : Drop

    /** An all-day event in the strip, or any in the month, by [days]. */
    data class Days(override val occurrence: Occurrence, val days: Long) : Drop

    /** A timed event's bottom edge, on its last day [day], to [toMinute] (1440: midnight). */
    data class End(override val occurrence: Occurrence, val day: LocalDate, val toMinute: Int) : Drop

    /** A timed event's top edge, on its first day [day], to [toMinute]. */
    data class Start(override val occurrence: Occurrence, val day: LocalDate, val toMinute: Int) : Drop

    /** An all-day event from the strip to the hours. */
    data class ToTimed(override val occurrence: Occurrence, val toDay: LocalDate, val toMinute: Int) : Drop

    /** A timed event's part on [fromDay] from the hours to the strip over [toDay]. */
    data class ToAllDay(override val occurrence: Occurrence, val fromDay: LocalDate, val toDay: LocalDate) : Drop

    /**
     * Whether letting go asks Move here or Copy here, as the laptop's drop does: a timed event
     * dropped at another time, in the hours or on another day of the month. A drop between the
     * strip and the hours, an all-day event's and an edge's are what the gesture says.
     */
    val copyable: Boolean get() = this is Timed || this is Days && !occurrence.allDay

    /** Whether it changes the event's times by an edge ("Changed") rather than moving it ("Moved"). */
    val edge: Boolean get() = this is End || this is Start

    /** [draft], the editor's draft of the event, as the drop leaves it; an all-day event given a time is [minutes] long. */
    fun change(draft: EventDraft, view: ZoneId, minutes: Int, defaults: Reminders.Defaults): EventDraft = when (this) {
        is Timed -> Moves.timed(draft, occurrence, view, fromDay, fromMinute, toDay, toMinute)
        is Days -> Moves.days(draft, occurrence, view, days)
        is End -> Moves.end(draft, occurrence, view, day, toMinute)
        is Start -> Moves.start(draft, occurrence, view, day, toMinute)
        is ToTimed -> Moves.toTimed(draft, view, toDay, toMinute, minutes, defaults)
        is ToAllDay -> Moves.toAllDay(draft, occurrence, fromDay, toDay, defaults)
    }
}

/**
 * An event lifted by a long press in the week or day view, over day [column], its part there drawn
 * from [top] for [length] minutes. Held by its body or, [edge], by its bottom edge, or, [startEdge],
 * by its top edge; or [bar], an all-day bar of the strip ([length] is then what it would be on the
 * hours). [grabY] is how far the finger is, in px, below its top (the bottom edge: below its end).
 * [finger] is across the days and down from the hours' visible top, so above them, on the strip
 * and the days' names, it is negative.
 */
@Stable
class Lift(
    val occurrence: Occurrence,
    val column: Int,
    val day: LocalDate,
    val top: Int,
    val length: Int,
    val grabY: Float,
    finger: Offset,
    val edge: Boolean = false,
    val bar: MonthLayout.Bar? = null,
    val startEdge: Boolean = false,
) {
    /** Held by either edge: the times change, the day doesn't. */
    val anEdge: Boolean get() = edge || startEdge

    var finger by mutableStateOf(finger)

    /**
     * Whether the hours scroll near their edges: for a bar only once it has been between them,
     * or coming down from the strip it would send the hours to midnight.
     */
    var scrolls = bar == null

    /** Where it lands with the hours scrolled by [scroll], [columns] days each [width] px wide and [hour] px an hour. */
    fun landing(scroll: Int, width: Float, columns: Int, hour: Float): Landing {
        val y = finger.y + scroll
        return when {
            edge -> Landing.End(Moves.snapEnd((y - grabY) / hour * 60f, top))
            startEdge -> Landing.Start(Moves.snapStart((y - grabY) / hour * 60f, top + length))
            finger.y < 0f -> Landing.Strip(Moves.column(finger.x, width, columns))
            else -> Moves.slot(finger.x, y, grabY, width, columns, hour).let { Landing.Hours(it.column, it.minute) }
        }
    }

    /** What letting go there does: null for nothing, back where it was. */
    fun drop(at: Landing, days: List<LocalDate>): Drop? = when (at) {
        is Landing.End -> Drop.End(occurrence, day, at.minute).takeIf { at.minute != Moves.snapEnd((top + length).toFloat(), top) }
        is Landing.Start -> Drop.Start(occurrence, day, at.minute).takeIf { at.minute != Moves.snapStart(top.toFloat(), top + length) }
        is Landing.Hours -> when {
            bar != null -> Drop.ToTimed(occurrence, days[at.column], at.minute)
            at.column == column && at.minute == Moves.snap(top.toFloat()) -> null
            else -> Drop.Timed(occurrence, day, top, days[at.column], at.minute)
        }
        is Landing.Strip -> when {
            bar == null -> Drop.ToAllDay(occurrence, day, days[at.column])
            at.column == column -> null
            else -> Drop.Days(occurrence, (at.column - column).toLong())
        }
    }
}

/** Where a [Lift] would land: a time on a day, the all-day strip over a day, or, held by an edge, a new end or start. */
sealed interface Landing {
    data class Hours(val column: Int, val minute: Int) : Landing

    data class Strip(val column: Int) : Landing

    data class End(val minute: Int) : Landing

    data class Start(val minute: Int) : Landing
}

/**
 * An event lifted in the month by its day [day]: the finger over the weeks at [finger], in px from
 * the first day's corner.
 */
@Stable
class MonthLift(val occurrence: Occurrence, val day: LocalDate, finger: Offset) {
    var finger by mutableStateOf(finger)

    /** The day under the finger, of [weeks], each day [width] by [height] px; past a side, the one there. */
    fun over(weeks: List<List<LocalDate>>, width: Float, height: Float): LocalDate =
        weeks[Moves.column(finger.y, height, weeks.size)][Moves.column(finger.x, width, 7)]

    fun drop(on: LocalDate): Drop? = ChronoUnit.DAYS.between(day, on).takeIf { it != 0L }?.let { Drop.Days(occurrence, it) }
}

/**
 * The hold-and-drag gesture on an event: a long press lifts it ([onLift], with the press's
 * position in the block, and a haptic tick), each move after it goes to [onMove], and the release
 * to [onEnd] (true: dropped; false: the gesture was taken away). Every change after the lift is
 * consumed, so the pager and the hours' scroll stay where they are and the tap doesn't open the
 * editor; a press let go before the long-press time is left to the block's tap.
 */
internal suspend fun PointerInputScope.holdAndDrag(onLift: (Offset) -> Unit, onMove: (Offset) -> Unit, onEnd: (Boolean) -> Unit) {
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

/**
 * The lifted event where it would land: its colour a little see-through, outlined and raised, its
 * title and new start, as Google Calendar's phone app draws a dragged event. Held by an edge
 * ([end], its end), it shows its times and how long it is, as the laptop's resize label does, and
 * a grip on that edge ([top]: the top one).
 */
@Composable
internal fun Ghost(o: Occurrence, look: Look, minute: Int?, length: Int, modifier: Modifier, end: Int? = null, top: Boolean = false) {
    val ink = LocalInk.current
    val bg = look.color(o)
    Box(
        modifier.shadow(6.dp, RoundedCornerShape(3.dp)).clip(RoundedCornerShape(3.dp)).background(bg.copy(alpha = 0.9f))
            .border(1.5.dp, ink.text, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp, vertical = 1.dp),
        contentAlignment = if (minute == null) Alignment.CenterStart else Alignment.TopStart,
    ) {
        Column {
            Text(o.title.ifBlank { "(no title)" }, style = chip(11, onColor(bg), lineHeight = 13.sp), maxLines = if (minute == null || length < 90) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (minute != null) {
                val times = listOfNotNull(minute, end).joinToString(" – ") { clock(it, look) }
                Text(if (end == null) times else "$times · ${Format.length(end - minute)}", style = type(10, FontWeight.Medium, onColor(bg), lineHeight = 12.sp), maxLines = if (length < 90) 1 else 2)
            }
        }
        if (end != null) Box(Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter).padding(vertical = 1.dp).width(18.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(onColor(bg)))
    }
}

/** [minutes] past midnight on the clock; 1440 as the next midnight. */
private fun clock(minutes: Int, look: Look): String = Format.clockMinutes(minutes, look.h24)

/**
 * Where a [Drop.copyable] drop puts its event, as the laptop's drop menu writes it under the
 * title: "Wed 26 Nov, 14:00 – 15:00", the end's day too when it is another.
 */
fun Drop.where(look: Look): String {
    val o = occurrence
    val s = o.start.atZone(look.zone).toLocalDateTime()
    val e = o.end.atZone(look.zone).toLocalDateTime()
    val draft = EventDraft(o.title, o.allDay, s.toLocalDate(), s.toLocalTime(), e.toLocalDate(), e.toLocalTime(), look.zone)
    val to = when (this) {
        is Drop.Timed -> Moves.timed(draft, o, look.zone, fromDay, fromMinute, toDay, toMinute)
        is Drop.Days -> Moves.days(draft, o, look.zone, days)
        else -> draft
    }
    if (to.allDay) return Format.dates(to.startDate, to.endDate)
    val end = if (to.endDate == to.startDate) Format.time(to.endTime, look.h24) else "${Format.dayShort(to.endDate)}, ${Format.time(to.endTime, look.h24)}"
    return "${Format.dayShort(to.startDate)}, ${Format.time(to.startTime, look.h24)} – $end"
}

/**
 * What letting go of a timed event at another time asks, as the laptop's drop menu: Move here, or
 * Copy here; for a repeating event, a copy of that date alone or of the whole series. Dismissed,
 * the event stays where it was.
 */
@Composable
fun DropDialog(drop: Drop, look: Look, onMove: () -> Unit, onCopy: (series: Boolean) -> Unit, onDismiss: () -> Unit) {
    val ink = LocalInk.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(drop.occurrence.title.ifBlank { "(no title)" }, style = type(18, FontWeight.SemiBold, ink.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(drop.where(look), style = type(13, color = ink.muted), modifier = Modifier.padding(top = 2.dp))
            }
        },
        text = {
            Column {
                @Composable
                fun choice(label: String, onClick: () -> Unit) =
                    Text(label, style = type(16, color = ink.text), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp))
                choice("Move here", onMove)
                if (drop.occurrence.recurring) {
                    choice("Copy this occurrence only") { onCopy(false) }
                    choice("Copy the whole series") { onCopy(true) }
                } else {
                    choice("Copy here") { onCopy(false) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel", style = type(14, FontWeight.Medium, ink.accent)) } },
    )
}
