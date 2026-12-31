package com.xern.xrncal.data

import com.xern.xrncal.domain.DismissalSync
import com.xern.xrncal.domain.EventReminder
import com.xern.xrncal.domain.HolidayCalendar
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.Reminders
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One reminder to show: which date of which event, and how long before it. A dismissal from [since]
 * on settles it: when it was due, or when it was snoozed. [shared]: the laptop shows it too.
 */
data class Ring(val occurrence: Occurrence, val minutesBefore: Int, val fireAt: Long, val since: Long = fireAt, val shared: Boolean = false) {
    val key: String get() = ringKey(occurrence, minutesBefore)

    companion object {
        fun ringKey(o: Occurrence, minutesBefore: Int) = "${o.resourceId}|${o.start.toEpochMilli()}|$minutesBefore"
    }
}

/** The phone's alarm: one, for the soonest reminder. AlarmManager on the phone, a field in tests. */
interface AlarmScheduler {
    fun set(at: Long)
    fun cancel()
}

/** Which reminders have rung (key -> when), so none rings twice. */
interface RungLog {
    var rung: Map<String, Long>
}

class MemoryRungLog : RungLog {
    override var rung: Map<String, Long> = emptyMap()
}

/** A reminder snoozed: which date of which event, how long before it, when it rings again, and when it was snoozed. */
data class Snooze(val resourceId: String, val start: Long, val minutesBefore: Int, val at: Long, val setAt: Long = 0)

/** The snoozed reminders (key -> snooze), kept across a reboot. */
interface SnoozeLog {
    var snoozed: Map<String, Snooze>
}

class MemorySnoozeLog : SnoozeLog {
    override var snoozed: Map<String, Snooze> = emptyMap()
}

/**
 * Keeps the phone's one alarm on the soonest reminder to come (docs/spec.md, "Reminders"), and says
 * what to show when it goes off. Reminders are an event's own VALARMs: one without any never rings,
 * as in One Calendar, and holidays never ring.
 */
class ReminderPlanner(
    private val events: EventRepository,
    private val settings: () -> Settings,
    val log: RungLog,
    private val scheduler: AlarmScheduler,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Instant = Instant::now,
    private val snoozes: SnoozeLog = MemorySnoozeLog(),
    private val dismissals: DismissalStore = DismissalStore(),
    /** The calendars the laptop rings for too: the server's. */
    private val sharedCalendars: suspend () -> Set<String> = { emptySet() },
) {
    private val mutex = Mutex()

    /** An event's own alarms: one with none never rings (the defaults only fill in new events). */
    private fun effective(o: Occurrence): List<EventReminder> = Reminders.effective(o.reminders)

    private fun anchor(o: Occurrence): Long = Reminders.anchor(o.start, o.allDay, o.firstDay, zone()).toEpochMilli()

    /**
     * The dates the reminders come from: every calendar's, shown in the views or hidden by the
     * filter, as One Calendar keeps ringing for a hidden calendar (up to 1.4.0 hiding one silenced
     * it); the holiday calendars have no alarms.
     */
    private suspend fun upcoming(now: Instant): List<Occurrence> {
        val today = now.atZone(zone()).toLocalDate()
        return events.occurrences(today.minusDays(1), today.plusDays(LOOK_AHEAD_DAYS), onlyShown = false).filter { HolidayCalendar.of(it.calendarId) == null }
    }

    /** Whether [o], in a [shared] calendar, was dismissed at [since] or later, here or on the laptop: that settles what was due by then. */
    private fun settled(o: Occurrence, shared: Set<String>, since: Long): Boolean =
        o.calendarId in shared && (dismissals.at(o.uid, DismissalSync.start(o.start, o.allDay, o.firstDay)) ?: return false) >= since

    /** The snoozes still standing: one set before its date was dismissed ends with it. */
    private suspend fun standing(shared: Set<String>): Map<String, Snooze> = snoozes.snoozed.filterValues { z ->
        val o = events.find(z.resourceId, z.start)
        o == null || o.start.toEpochMilli() != z.start || !settled(o, shared, z.setAt)
    }

    /** Sets the alarm for the soonest reminder not yet rung; returns its time, or null for none. */
    suspend fun rearm(): Long? = mutex.withLock {
        val now = clock().toEpochMilli()
        val rung = log.rung
        val shared = sharedCalendars()
        var next: Long? = null
        for (o in upcoming(clock())) {
            val anchor = anchor(o)
            for (r in effective(o)) {
                if (r.email) continue
                val at = anchor - r.minutesBefore * 60_000L
                if (Ring.ringKey(o, r.minutesBefore) in rung || settled(o, shared, at)) continue
                // Due already (the phone was off, or it was just made): ring now, while it is still worth it.
                val due = if (at <= now) Reminders.due(anchor, listOf(r), now, GRACE_MS).ring?.let { now } else at
                if (due != null && (next == null || due < next)) next = due
            }
        }
        // A snoozed reminder rings again at its time (or now, if the phone slept through it).
        val snoozed = standing(shared)
        if (snoozed.size < snoozes.snoozed.size) snoozes.snoozed = snoozed
        for (z in snoozed.values) {
            val due = maxOf(z.at, now)
            if (next == null || due < next) next = due
        }
        log.rung = rung.filterValues { it > now - KEEP_MS }
        if (next == null) scheduler.cancel() else scheduler.set(next)
        next
    }

    /**
     * A reminder's Snooze (the laptop's 5, 10, 15, 30 minutes or an hour): it rings again
     * [minutes] from now, or as the event starts with none, then the alarm is set for whatever comes first.
     */
    suspend fun snooze(resourceId: String, start: Long, minutesBefore: Int, minutes: Int?): Long? {
        mutex.withLock {
            val now = clock().toEpochMilli()
            val at = if (minutes == null) maxOf(start, now) else now + minutes * 60_000L
            snoozes.snoozed = snoozes.snoozed + ("$resourceId|$start|$minutesBefore" to Snooze(resourceId, start, minutesBefore, at, now))
        }
        return rearm()
    }

    /**
     * The alarm went off: the reminders due now, one per event (of several overdue only the latest),
     * each marked rung with every other due one of its event. One dismissed on the laptop since it was
     * due is marked, and not shown.
     */
    suspend fun ringing(): List<Ring> = mutex.withLock {
        val now = clock().toEpochMilli()
        val rung = log.rung.toMutableMap()
        val shared = sharedCalendars()
        val out = mutableListOf<Ring>()
        for (o in upcoming(clock())) {
            val list = effective(o).filter { Ring.ringKey(o, it.minutesBefore) !in rung }
            val anchor = anchor(o)
            val due = Reminders.due(anchor, list, now, GRACE_MS)
            // Kept by the event's start, not the reminder's time: a reminder stays due until the
            // start, so one weeks ahead, dropped [KEEP_MS] after its own time, rang again.
            for (h in due.handled) rung[Ring.ringKey(o, h.minutesBefore)] = maxOf(h.fireAt, anchor)
            due.ring?.let { if (!settled(o, shared, it.fireAt)) out += Ring(o, it.minutesBefore, it.fireAt, shared = o.calendarId in shared) }
        }
        log.rung = rung
        // Snoozed ones now due, for an event still there.
        val (due, later) = standing(shared).entries.partition { it.value.at <= now }
        snoozes.snoozed = later.associate { it.key to it.value }
        for ((_, z) in due) {
            val o = events.find(z.resourceId, z.start) ?: continue
            if (o.start.toEpochMilli() != z.start) continue
            // The phone was off when it was due, and the event is over: nothing left to remind of.
            val end = if (o.allDay) o.lastDay.plusDays(1).atStartOfDay(zone()).toInstant() else o.end
            if (now > z.at + GRACE_MS && end.toEpochMilli() <= now) continue
            // One snoozed until the start, with a reminder at the start too: a date rings once.
            if (out.any { it.occurrence.resourceId == o.resourceId && it.occurrence.start == o.start }) continue
            out += Ring(o, z.minutesBefore, z.at, z.setAt, o.calendarId in shared)
        }
        out
    }

    companion object {
        /**
         * Whether a reminder of [o] can be snoozed until it starts, as on the laptop: not for an all-day
         * event, which starts at midnight, one that has started, or one with no length, over as it starts.
         */
        fun startsLater(o: Occurrence, now: Instant): Boolean = !o.allDay && o.start > now && o.end > o.start

        /**
         * How far ahead reminders are worked out: the longest reminder an event can carry (four
         * weeks, [Reminders.MAX_MINUTES]) and a week more, so one weeks ahead has its alarm set on
         * time even when nothing sets the alarm again for a week. Eight days rang a two-week
         * reminder (another program's) six days late.
         */
        const val LOOK_AHEAD_DAYS = Reminders.MAX_MINUTES / 1440L + 7
        /** A reminder at the start itself still shows this long after. */
        const val GRACE_MS = 2 * 60_000L
        /** A rung reminder is remembered this long after its event's start. */
        const val KEEP_MS = 10 * 86_400_000L
    }
}
