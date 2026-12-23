package com.xern.xrncal.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** One date of one event with its reminders dismissed [at] a moment (ms), here or on another device. */
data class Dismissal(val uid: String, val start: String, val at: Long) {
    /** One name for a date of an event. A start holds no `|`, so no two share one. */
    val key: String get() = DismissalSync.key(uid, start)
}

/**
 * The reminders dismissed on the phone and on the laptop, as the two share them: one text, kept by
 * the CalDAV server as a property of the calendar home beside the event templates ([TemplateSync]),
 * in the same writing. The laptop's `dismissal-sync.ts` reads and writes the same text;
 * DismissalSyncTest and its test hold the same samples.
 *
 * The first line is the version. Every other line is one date of one event, its fields each followed
 * by `|`: the event's UID, when that date starts now ([start]), and when it was dismissed (ms).
 *
 * A dismissal settles every reminder of its date that was due by then, and none due later: "1 day
 * before" dismissed here leaves "10 minutes before" to ring on the laptop. An event moved has
 * another start, so it rings again.
 *
 * As with the templates, every device merges what the server holds into its own list and keeps the
 * result, so a write lost to another device's is put right by the next sync.
 */
object DismissalSync {
    private const val VERSION = "1"

    /** Forgotten once its start and its dismissal are both this long past: no reminder of it can still ring. */
    private const val KEPT_MS = 3 * 86_400_000L

    /** No more than these, the latest dismissed. */
    private const val MAX_KEPT = 300

    private val TIME_MS = Regex("[0-9]{1,15}")
    private val DAY = Regex("[0-9]{4}(0[1-9]|1[0-2])(0[1-9]|[12][0-9]|3[01])")
    private val ORDER = compareByDescending<Dismissal> { it.at }.thenBy { it.uid }.thenBy { it.start }

    fun key(uid: String, start: String) = "$start|$uid"

    /**
     * A date's start as the devices name it: a timed one's moment in ms, an all-day one's day
     * (`YYYYMMDD`), which is no single moment - the devices can be in different zones.
     */
    fun start(start: Instant, allDay: Boolean, day: LocalDate): String =
        if (allDay) "%04d%02d%02d".format(java.util.Locale.ROOT, day.year, day.monthValue, day.dayOfMonth) else start.toEpochMilli().toString()

    private fun isStart(s: String) = if (s.length == 8) DAY.matches(s) else TIME_MS.matches(s)

    // A day no month has (the 31st of a short one) runs on into the next, as the laptop's does.
    private fun startMs(s: String): Long =
        if (s.length != 8) s.toLong()
        else LocalDate.of(s.take(4).toInt(), s.substring(4, 6).toInt(), 1).plusDays(s.drop(6).toLong() - 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun write(list: List<Dismissal>): String = (listOf(VERSION) + list.map { "${TemplateSync.escape(it.uid)}|${it.start}|${it.at}|" }).joinToString("\n")

    /**
     * What a server's text holds; a line that can't be read is left out. Null when a later version
     * wrote it: that is neither read nor written over.
     */
    fun read(text: String?): List<Dismissal>? {
        if (text.isNullOrBlank()) return emptyList()
        val lines = text.trim().lines()
        if (lines.first().trim() != VERSION) return null
        return lines.drop(1).mapNotNull { line ->
            val f = line.split('|').map(TemplateSync::unescape)
            if (f.size < 3 || f[0].isEmpty() || !isStart(f[1]) || !TIME_MS.matches(f[2])) null else Dismissal(f[0], f[1], f[2].toLong())
        }
    }

    /** Each date once, dismissed when it last was, the latest first: the same order on every device. */
    fun merge(vararg lists: List<Dismissal>): List<Dismissal> {
        val byKey = LinkedHashMap<String, Dismissal>()
        for (list in lists) for (d in list) if (d.at > (byKey[d.key]?.at ?: -1)) byKey[d.key] = d
        return byKey.values.sortedWith(ORDER)
    }

    private fun worthKeeping(list: List<Dismissal>, now: Long) = list.filter { maxOf(startMs(it.start), it.at) >= now - KEPT_MS }

    /** [list] with [d] dismissed. */
    fun add(list: List<Dismissal>, d: Dismissal, max: Int = MAX_KEPT): List<Dismissal> = worthKeeping(merge(list, listOf(d)), d.at).take(max)

    /** What to keep here, and what the server should hold instead of what it has, or null. */
    data class Exchange(val kept: List<Dismissal>, val wanted: String?)

    /**
     * This device's list ([here]) and the server's ([there]) brought together.
     *
     * The server's is written only when it lacks something of this device's that is still worth
     * keeping, never merely to be rid of old ones: two devices whose clocks differ don't agree on
     * what is old, and would take out and put back the same ones without end. For the same reason
     * what is lacking is judged beside everything the server holds, old ones too: one that a full
     * list has no room for is not lacking.
     */
    fun exchange(here: List<Dismissal>, there: List<Dismissal>, now: Long, max: Int = MAX_KEPT): Exchange {
        val own = worthKeeping(here, now)
        val held = merge(there, own).take(max)
        val onServer = merge(there).associate { it.key to it.at }
        val lacking = held.any { (onServer[it.key] ?: -1) < it.at }
        return Exchange(worthKeeping(merge(there, own), now).take(max), if (lacking) write(worthKeeping(held, now)) else null)
    }
}
