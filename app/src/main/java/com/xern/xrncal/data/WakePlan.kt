package com.xern.xrncal.data

import com.xern.xrncal.domain.EventAlarm
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.HolidayCalendar
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.Scope
import com.xern.xrncal.domain.Wake
import com.xern.xrncal.domain.Wakes
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The owner's clock app, where the events' alarms ring (work/ClockApp.kt); a stand-in in the tests. */
interface ClockLink {
    /** Whether it's on the phone and takes alarms from this app. */
    val there: Boolean

    /** Sets just these alarms in place of those set before, and says when something rings in the next two days; null without an answer. */
    fun set(wakes: List<Wake>): List<Long>?
}

object NoClock : ClockLink {
    override val there = false
    override fun set(wakes: List<Wake>): List<Long>? = null
}

/**
 * What is kept on the phone, by [Occurrence.key] and only while the event is in the days ahead: the
 * alarms its event doesn't have itself (taken from a suggestion, or set on an event that can't be
 * changed), and the events one was suggested for.
 */
interface WakeLog {
    var taken: Map<String, EventAlarm>
    var shown: Set<String>

    /** Whether the clock app was last given any alarm. */
    var sent: Boolean
}

class MemoryWakeLog : WakeLog {
    override var taken: Map<String, EventAlarm> = emptyMap()
    override var shown: Set<String> = emptySet()
    override var sent = false
}

/**
 * Keeps the clock app's alarms as the events have them, and suggests one for a morning that has none
 * (docs/spec.md, "Alarms"). Nothing rings here, and no alarm is set that wasn't asked for.
 */
class WakePlanner(
    private val events: EventRepository,
    private val settings: () -> Settings,
    private val clock: ClockLink,
    private val log: WakeLog,
    /** Wakes the app at the next evening, when a suggestion can be due. */
    private val evening: AlarmScheduler,
    private val suggest: (Wake) -> Unit,
    private val withdraw: (key: String) -> Unit = {},
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val now: () -> Instant = Instant::now,
) {
    private val mutex = Mutex()

    val there: Boolean get() = clock.there

    private suspend fun coming(): List<Occurrence> {
        val today = now().atZone(zone()).toLocalDate()
        return events.occurrences(today, today.plusDays(DAYS), onlyShown = false).filter { HolidayCalendar.of(it.calendarId) == null && !it.allDay }
    }

    /** After every sync, change, start, reboot and change of the clock, and each evening. */
    suspend fun push() = mutex.withLock { plan() }

    private suspend fun plan() {
        if (!clock.there) return evening.cancel()
        val at = now()
        val all = coming()
        val keys = all.mapTo(HashSet()) { it.key }
        // A deleted event takes what was said about it along; a moved one keeps its alarm, as long before it as it was.
        if (log.taken.keys.any { it !in keys }) log.taken = log.taken.filterKeys { it in keys }
        if (log.shown.any { it !in keys }) log.shown = log.shown.filterTo(HashSet()) { it in keys }
        val wakes = Wakes.of(all, log.taken, at)
        val s = settings()
        fun missing(rings: List<Long>) = if (s.suggestAlarm) Wakes.suggest(all, log.taken, rings, EventAlarm(s.alarmMinutes, s.alarmPlace), at, zone()) else null
        evening.set(Wakes.evening(at, zone()).toEpochMilli())
        // With nothing to set, to take back or to suggest, the other app is left asleep.
        if (wakes.isEmpty() && !log.sent && missing(emptyList()) == null) return
        val rings = clock.set(wakes) ?: return
        log.sent = wakes.isNotEmpty()
        val wake = missing(rings) ?: return
        if (wake.key in log.shown) return
        log.shown = log.shown + wake.key
        suggest(wake)
    }

    /** "Set 08:00" on a suggestion. Whether the clock app has it. */
    suspend fun take(wake: Wake): Boolean = mutex.withLock {
        val before = log.taken
        log.taken = before + (wake.key to EventAlarm(((wake.start - wake.at) / 60_000).toInt(), wake.place))
        val wakes = Wakes.of(coming(), log.taken, now())
        // Not an event any more, or too late for it.
        val set = wakes.any { it.key == wake.key } && clock.set(wakes) != null
        if (set) log.sent = true else log.taken = before
        set
    }

    /** The alarm kept on the phone for this date, which its event itself doesn't have. */
    fun takenFor(o: Occurrence): EventAlarm? = log.taken[o.key]

    /** An alarm set on, or taken off, an event that can't be changed itself. */
    suspend fun keep(o: Occurrence, alarm: EventAlarm?) = mutex.withLock {
        log.taken = if (alarm == null) log.taken - o.key else log.taken + (o.key to alarm)
        withdraw(o.key)
        plan()
    }

    /**
     * What is saved of an edit of [o], before it is: the event says what rings from now on. But the
     * alarm taken from a suggestion was for one date, so saving its whole series leaves it at that.
     */
    suspend fun saving(o: Occurrence, draft: EventDraft, scope: Scope): EventDraft = mutex.withLock {
        withdraw(o.key)
        val kept = log.taken[o.key] ?: return draft
        if (o.recurring && scope != Scope.THIS && draft.alarm == kept) return draft.copy(alarm = null)
        log.taken = log.taken - o.key
        draft
    }

    companion object {
        /** How far ahead alarms are set: this runs at least once a day. */
        const val DAYS = 14L
    }
}
