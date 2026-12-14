package com.xern.xrncal.domain

import com.xern.xrncal.domain.ical.Zones
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.floor

/**
 * Changing an event by holding and dragging it: where the finger puts it or its bottom edge,
 * snapped to a quarter hour, and the editor's draft changed to match, so that a drop saves
 * through the editor's own path (Edits.update, or Edits.split for "This and following") and keeps
 * what the editor keeps: the event's time zone, its length and everything else in it.
 */
object Moves {
    /** The step a dragged start or end snaps to, as the laptop's default; also the shortest a drag makes an event. */
    const val SNAP = 15

    /** Where a dragged timed event lands: [column] of the days shown, starting [minute] past midnight on that day's clock. */
    data class Slot(val column: Int, val minute: Int)

    /** [minutes] to the nearest [SNAP], held where a start stays on its day (00:00 to 23:45). */
    fun snap(minutes: Float): Int = (Math.round(minutes / SNAP) * SNAP).coerceIn(0, ClockMinutes.DAY - SNAP)

    /**
     * [minutes], a dragged end, to the nearest [SNAP]: at least [SNAP] after [top], where the event's
     * part on that day starts, and at most the next midnight (1440).
     */
    fun snapEnd(minutes: Float, top: Int): Int {
        val least = minOf(ClockMinutes.DAY, (top + 2 * SNAP - 1) / SNAP * SNAP)
        return (Math.round(minutes / SNAP) * SNAP).coerceIn(least, ClockMinutes.DAY)
    }

    /**
     * [minutes], a dragged start, to the nearest [SNAP]: from midnight to at least [SNAP] before
     * [bottom], where the event's part on that day ends (1440: the next midnight).
     */
    fun snapStart(minutes: Float, bottom: Int): Int {
        val most = maxOf(0, (bottom - SNAP) / SNAP * SNAP)
        return (Math.round(minutes / SNAP) * SNAP).coerceIn(0, most)
    }

    /**
     * The hours picked by holding an empty quarter hour, the one [anchor] minutes past midnight
     * starts, and dragging to [at] minutes (the laptop's drag over empty hours): from the earlier
     * to the later, each end on a quarter hour, from midnight to the next one; never less than the
     * quarter hour held.
     */
    fun pick(anchor: Int, at: Float): Pair<Int, Int> {
        val to = (Math.round(at / SNAP) * SNAP).coerceIn(0, ClockMinutes.DAY)
        return when {
            to >= anchor + SNAP -> anchor to to
            to < anchor -> to to anchor + SNAP
            else -> anchor to anchor + SNAP
        }
    }

    /** The quarter hour [minutes] past midnight falls in, by its start. */
    fun quarter(minutes: Float): Int = (floor(minutes / SNAP).toInt() * SNAP).coerceIn(0, ClockMinutes.DAY - SNAP)

    /** The day column under [x], of [columns] [width] wide; past either side, the one at that side. */
    fun column(x: Float, width: Float, columns: Int): Int = floor(x / width).toInt().coerceIn(0, columns - 1)

    /**
     * Where a timed event lands with the finger at ([x], [y]) on the hours (midnight at 0, [hour]
     * per hour, the days [width] wide each), having held it [grabY] below its top: the day under
     * the finger, and its top's time snapped to [SNAP].
     */
    fun slot(x: Float, y: Float, grabY: Float, width: Float, columns: Int, hour: Float): Slot =
        Slot(column(x, width, columns), snap((y - grabY) / hour * 60f))

    /**
     * How far the hours scroll in a frame while the finger is at [y] of a [viewport]: within [edge]
     * of its top (up) or its bottom (down), faster the nearer the edge, up to [max]; else 0.
     */
    fun autoScroll(y: Float, viewport: Float, edge: Float, max: Float): Float = when {
        y < edge -> -max * ((edge - y) / edge).coerceIn(0f, 1f)
        y > viewport - edge -> max * ((y - (viewport - edge)) / edge).coerceIn(0f, 1f)
        else -> 0f
    }

    /**
     * [draft], the editor's draft of the timed [occ] (Edits.draftOf), moved so that its part drawn
     * on [fromDay] from [fromMinute] (the clock of [view], the zone the views draw in) starts on
     * [toDay] at [toMinute]. An event that starts on [fromDay] starts at exactly that time; one
     * running over from the day before (its part on [fromDay] drawn from midnight) moves by as
     * much as that part did. A time the clocks skip on a summer-time day is read as after the
     * change (02:30 is 03:30), as the editor reads it. The length stays as it was, in hours
     * elapsed; the start and end are written in the event's own zone ([EventDraft.zone]), so an
     * event made in Hanoi stays in Hanoi's time when moved on a phone set to Sydney.
     */
    fun timed(draft: EventDraft, occ: Occurrence, view: ZoneId, fromDay: LocalDate, fromMinute: Int, toDay: LocalDate, toMinute: Int): EventDraft {
        val was = occ.start.atZone(view)
        val start = if (was.toLocalDate() == fromDay) {
            ClockMinutes.at(toDay, toMinute, view).toInstant()
        } else {
            val by = java.time.temporal.ChronoUnit.DAYS.between(fromDay, toDay)
            ZonedDateTime.ofLocal(was.toLocalDateTime().plusDays(by).plusMinutes((toMinute - fromMinute).toLong()), view, null).toInstant()
        }
        val end = start.plus(Duration.between(occ.start, occ.end))
        val s = LocalDateTime.ofInstant(start, draft.zone)
        val e = LocalDateTime.ofInstant(end, draft.zone)
        return draft.copy(startDate = s.toLocalDate(), startTime = s.toLocalTime(), endDate = e.toLocalDate(), endTime = e.toLocalTime())
    }

    /** [draft], the editor's draft of an all-day event, [days] later (earlier when negative), as many days long. */
    fun allDay(draft: EventDraft, days: Long): EventDraft =
        draft.copy(startDate = draft.startDate.plusDays(days), endDate = draft.endDate.plusDays(days))

    /** [draft] of [occ] (all-day, or timed at the same time on the clock of [view]), [days] later, as many days or hours long. */
    fun days(draft: EventDraft, occ: Occurrence, view: ZoneId, days: Long): EventDraft {
        if (occ.allDay) return allDay(draft, days)
        val minute = ClockMinutes.ofDay(occ.start.atZone(view), occ.firstDay)
        return timed(draft, occ, view, occ.firstDay, minute, occ.firstDay.plusDays(days), minute)
    }

    /**
     * [draft] of the timed [occ] with its end dragged to [toMinute] on [day], its last day, by the
     * clock of [view] (1440: the next midnight). Its start stays, and the end is written in the
     * event's own zone. Where the clocks go back, a time that comes twice is the later one when the
     * first is before the start; an end the clocks put before the start leaves it [SNAP] long.
     */
    fun end(draft: EventDraft, occ: Occurrence, view: ZoneId, day: LocalDate, toMinute: Int): EventDraft {
        val at = ClockMinutes.at(day, toMinute, view)
        val end = listOf(at, at.withLaterOffsetAtOverlap()).map { it.toInstant() }.firstOrNull { it.isAfter(occ.start) }
            ?: occ.start.plus(Duration.ofMinutes(SNAP.toLong()))
        val e = LocalDateTime.ofInstant(end, draft.zone)
        return draft.copy(endDate = e.toLocalDate(), endTime = e.toLocalTime())
    }

    /**
     * [draft] of the timed [occ] with its start dragged to [toMinute] on [day], its first day, by
     * the clock of [view] (the laptop's top edge). Its end stays, and the start is written in the
     * event's own zone; a start the clocks put at or after the end leaves it [SNAP] long.
     */
    fun start(draft: EventDraft, occ: Occurrence, view: ZoneId, day: LocalDate, toMinute: Int): EventDraft {
        val at = ClockMinutes.at(day, toMinute, view)
        val start = listOf(at.withLaterOffsetAtOverlap(), at).map { it.toInstant() }.firstOrNull { it.isBefore(occ.end) }
            ?: occ.end.minus(Duration.ofMinutes(SNAP.toLong()))
        val s = LocalDateTime.ofInstant(start, draft.zone)
        return draft.copy(startDate = s.toLocalDate(), startTime = s.toLocalTime())
    }

    /**
     * [draft], a timed event dragged somewhere, as a copy dropped there makes it (the laptop's
     * "bare" copy): a new event that shares its title, and nothing else of the old one's: no
     * repeat, place, notes, colour or reminders of its own (the defaults ring). Its length stays
     * where it fits on the day it starts on, by the clock of [view]; past midnight it ends on the
     * last quarter hour before it, and one that starts in the last quarter hour is a quarter hour.
     */
    fun bareCopy(draft: EventDraft, view: ZoneId): EventDraft {
        val bare = draft.copy(rrule = null, location = "", notes = "", color = null, reminders = null)
        if (bare.allDay) return bare.copy(endDate = bare.startDate)
        val start = Zones.instantOf(bare.start, bare.zone.rules)
        val end = Zones.instantOf(bare.end, bare.zone.rules)
        val midnight = start.atZone(view).toLocalDate().plusDays(1).atStartOfDay(view).toInstant()
        if (!end.isAfter(midnight)) return bare
        val room = Duration.between(start, midnight).toMinutes()
        val e = LocalDateTime.ofInstant(start.plus(Duration.ofMinutes(maxOf(SNAP.toLong(), room / SNAP * SNAP))), bare.zone)
        return bare.copy(endDate = e.toLocalDate(), endTime = e.toLocalTime())
    }

    /**
     * [draft], the editor's draft of an all-day event, made a timed one on [day] from [minute] on the
     * clock of [view], [length] minutes long however many days it had (as the laptop: the drag gives
     * it a time). Its reminders become a timed event's ([Reminders.forKind]).
     */
    fun toTimed(draft: EventDraft, view: ZoneId, day: LocalDate, minute: Int, length: Int, defaults: Reminders.Defaults): EventDraft {
        val start = ClockMinutes.at(day, minute, view).toInstant()
        val s = LocalDateTime.ofInstant(start, draft.zone)
        val e = LocalDateTime.ofInstant(start.plus(Duration.ofMinutes(length.toLong())), draft.zone)
        return draft.copy(
            allDay = false, startDate = s.toLocalDate(), startTime = s.toLocalTime(), endDate = e.toLocalDate(), endTime = e.toLocalTime(),
            reminders = Reminders.forKind(draft.reminders, allDay = false, defaults),
        )
    }

    /**
     * The days the timed [occ] takes as an all-day event, its part on [fromDay] dropped on [toDay].
     * One shorter than a day takes that day alone, also when it runs past midnight; a longer one as
     * many days as it covered.
     */
    fun allDaySpan(occ: Occurrence, fromDay: LocalDate, toDay: LocalDate): Pair<LocalDate, LocalDate> {
        if (Duration.between(occ.start, occ.end) < Duration.ofDays(1)) return toDay to toDay
        val by = java.time.temporal.ChronoUnit.DAYS.between(fromDay, toDay)
        return occ.firstDay.plusDays(by) to occ.lastDay.plusDays(by)
    }

    /**
     * [draft], the editor's draft of the timed [occ], made an all-day one over [allDaySpan]. Its
     * reminders become an all-day event's ([Reminders.forKind]).
     */
    fun toAllDay(draft: EventDraft, occ: Occurrence, fromDay: LocalDate, toDay: LocalDate, defaults: Reminders.Defaults): EventDraft {
        val (first, last) = allDaySpan(occ, fromDay, toDay)
        return draft.copy(allDay = true, startDate = first, endDate = last, reminders = Reminders.forKind(draft.reminders, allDay = true, defaults))
    }
}
