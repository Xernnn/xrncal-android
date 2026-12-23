package com.xern.xrncal.domain

import java.time.LocalTime

/**
 * A template as it is kept: what it is found by, and when it was saved or deleted, here or on
 * another device (ms). [template] null: deleted.
 */
data class KeptTemplate(val key: String, val at: Long, val template: EventTemplate?)

/**
 * The event templates as the phone and the laptop share them: one text, kept by the CalDAV server as
 * a property of the calendar home. The laptop's `template-sync.ts` reads and writes the same text;
 * TemplateSyncTest and its test hold the same samples.
 *
 * The first line is the version. Every other line is one template, its fields each followed by `|`:
 * key, when it was saved (ms), title, all-day (1 or 0), minutes, days, start time, calendar (its path
 * on the server), colour, place, reminders ("30,10e", an `e` for an email one; "-" when it saved
 * none). A deleted template leaves its key and the time it went, so the other device deletes it too
 * instead of bringing it back. All of it is plain ASCII: any other character, and those XML or this
 * format give a meaning, is \uXXXX.
 *
 * Every device merges what the server holds into its own list and keeps the result, so nothing
 * depends on the server's copy surviving: a write lost to another device's, or a server that forgot
 * it, is put right by the next sync.
 */
object TemplateSync {
    private const val VERSION = "1"

    /** Deleted templates remembered, the latest ones: enough for any device to hear of them. */
    private const val MAX_DELETED = 100

    private val SPECIAL = Regex("""[^\x20-\x7e]|[\\|<>&]""")
    private val ESCAPED = Regex("""\\u([0-9a-f]{4})""")
    private val COLOR = Regex("#[0-9a-f]{6}")
    private val COUNT = Regex("[0-9]{1,7}")
    private val TIME_MS = Regex("[0-9]{1,15}")
    private val CLOCK = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
    private val REMINDER = Regex("(-?[0-9]{1,7})(e?)")

    // Each UTF-16 unit by itself, as the laptop does: an emoji is two.
    internal fun escape(text: String) = buildString {
        for (c in text) {
            if (c.code in 0x20..0x7e && !SPECIAL.matches(c.toString())) append(c) else append("\\u").append(c.code.toString(16).padStart(4, '0'))
        }
    }

    internal fun unescape(text: String) = ESCAPED.replace(text) { it.groupValues[1].toInt(16).toChar().toString() }

    /** The scheme and host of the account's server, as its calendars' ids begin. */
    fun origin(home: String): String = home.substringBefore("://") + "://" + home.substringAfter("://").substringBefore('/')

    /** One template as its line. A calendar that is not on this server stays out: it means nothing elsewhere. */
    private fun line(k: KeptTemplate, origin: String): String {
        val t = k.template ?: return "${escape(k.key)}|${k.at}|"
        return listOf(
            k.key, k.at.toString(), t.title, if (t.allDay) "1" else "0", t.minutes.toString(), t.days.toString(),
            t.startTime?.let(::clock).orEmpty(),
            if (t.calendarId.startsWith("$origin/")) t.calendarId.removePrefix(origin) else "",
            t.color?.let { "#" + (it and 0xFFFFFF).toString(16).padStart(6, '0') }.orEmpty(),
            t.location,
            t.reminders?.joinToString(",") { "${it.minutesBefore}${if (it.email) "e" else ""}" } ?: "-",
        ).joinToString("") { escape(it) + "|" }
    }

    fun clock(t: LocalTime) = "%02d:%02d".format(java.util.Locale.ROOT, t.hour, t.minute)

    private fun readLine(line: String, origin: String): KeptTemplate? {
        val f = line.split('|').map(::unescape)
        if (f[0].isEmpty() || f.size < 3 || !TIME_MS.matches(f[1])) return null
        val at = f[1].toLong()
        // The last `|` leaves an empty piece after it.
        if (f.size == 3) return KeptTemplate(f[0], at, null)
        if (f.size < 12 || f[2].isBlank() || !COUNT.matches(f[4]) || !COUNT.matches(f[5]) || f[5].toInt() < 1) return null
        val reminders = if (f[10] == "-") null else f[10].split(',').filter { it.isNotEmpty() }.map {
            val m = REMINDER.matchEntire(it) ?: return null
            EventReminder(m.groupValues[1].toInt(), m.groupValues[2].isNotEmpty())
        }
        return KeptTemplate(f[0], at, EventTemplate(
            title = f[2].trim(), calendarId = if (f[7].startsWith("/")) origin + f[7] else "", allDay = f[3] == "1",
            minutes = f[4].toInt(), days = f[5].toInt(), location = f[9].trim(),
            color = if (COLOR.matches(f[8])) (f[8].drop(1).toInt(16) or 0xFF000000.toInt()) else null,
            reminders = reminders, startTime = if (CLOCK.matches(f[6])) LocalTime.parse(f[6]) else null,
        ))
    }

    /** Newest first, no more than are kept: the same list in the same order on every device. */
    fun tidy(list: List<KeptTemplate>): List<KeptTemplate> {
        var live = 0
        var deleted = 0
        return list.sortedWith(compareByDescending<KeptTemplate> { it.at }.thenBy { it.key })
            .filter { if (it.template != null) ++live <= EventTemplates.MAX else ++deleted <= MAX_DELETED }
    }

    fun write(list: List<KeptTemplate>, origin: String): String = (listOf(VERSION) + tidy(list).map { line(it, origin) }).joinToString("\n")

    /**
     * What a server's text holds; a line that can't be read is left out. Null when a later version
     * wrote it: that is neither read nor written over.
     */
    fun read(text: String?, origin: String): List<KeptTemplate>? = when {
        text.isNullOrBlank() -> emptyList()
        text.trim().lineSequence().first().trim() != VERSION -> null
        else -> text.trim().lines().drop(1).mapNotNull { readLine(it.trim(), origin) }
    }

    /** Each template as whoever saved or deleted it last left it. Two at one time: the same one everywhere. */
    fun merge(here: List<KeptTemplate>, there: List<KeptTemplate>, origin: String): List<KeptTemplate> {
        val byKey = here.associateByTo(LinkedHashMap()) { it.key }
        for (k in there) {
            val mine = byKey[k.key]
            if (mine == null || k.at > mine.at || (k.at == mine.at && line(k, origin) > line(mine, origin))) byKey[k.key] = k
        }
        return tidy(byKey.values.toList())
    }

    /** [t] saved [now], in place of one with its title. Later than that one whatever this clock says. */
    fun keep(list: List<KeptTemplate>, t: EventTemplate, now: Long): List<KeptTemplate> {
        val key = EventTemplates.key(t.title)
        val before = list.firstOrNull { it.key == key }?.at ?: 0
        return tidy(listOf(KeptTemplate(key, maxOf(now, before + 1), t)) + list.filter { it.key != key })
    }

    /** [t] deleted [now]. */
    fun drop(list: List<KeptTemplate>, t: EventTemplate, now: Long): List<KeptTemplate> =
        tidy(list.map { if (it.template?.title == t.title) KeptTemplate(it.key, maxOf(now, it.at + 1), null) else it })
}
