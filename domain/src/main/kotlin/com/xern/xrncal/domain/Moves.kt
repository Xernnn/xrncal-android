package com.xern.xrncal.domain

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.floor

/**
 * Moving an event by holding and dragging it in the day and week views: where the finger puts it,
 * its start snapped to a quarter hour, and the editor's draft moved there, so that a drop saves
 * through the editor's own path (Edits.update, or Edits.split for "This and following") and keeps
 * what the editor keeps: the event's time zone, its length and everything else in it.
 */
object Moves {
    /** The step a timed event's start snaps to while it is dragged, as the laptop's default. */
    const val SNAP = 15

    /** Where a dragged timed event lands: [column] of the days shown, starting [minute] past midnight on that day's clock. */
    data class Slot(val column: Int, val minute: Int)

    /** [minutes] to the nearest [SNAP], held where a start stays on its day (00:00 to 23:45). */
    fun snap(minutes: Float): Int = (Math.round(minutes / SNAP) * SNAP).coerceIn(0, ClockMinutes.DAY - SNAP)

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
}
