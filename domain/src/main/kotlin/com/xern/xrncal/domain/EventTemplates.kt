package com.xern.xrncal.domain

import java.time.Duration
import java.time.LocalDateTime

/**
 * An event kept to start new ones from, on the phone only: its title, calendar, whether it is all
 * day, how long it is ([minutes] for a timed one, [days] for an all-day one), its place, colour
 * and reminders. Not its date, time or repeat: those are the new event's.
 */
data class EventTemplate(
    val title: String,
    val calendarId: String,
    val allDay: Boolean,
    val minutes: Int = 60,
    val days: Int = 1,
    val location: String = "",
    val color: Int? = null,
    /** Null: no reminder list of its own (the defaults apply); empty: none. */
    val reminders: List<EventReminder>? = null,
)

object EventTemplates {
    /** The most kept: a row of chips, not a library. */
    const val MAX = 12

    /** [draft] in [calendarId] as a template: its length from its start and end. */
    fun of(draft: EventDraft, calendarId: String): EventTemplate {
        val days = java.time.temporal.ChronoUnit.DAYS.between(draft.startDate, draft.endDate).toInt() + 1
        val minutes = Duration.between(draft.start, draft.end).toMinutes().toInt()
        return EventTemplate(
            title = draft.title.trim(), calendarId = calendarId, allDay = draft.allDay,
            minutes = if (draft.allDay) 60 else maxOf(0, minutes), days = if (draft.allDay) maxOf(1, days) else 1,
            location = draft.location, color = draft.color, reminders = draft.reminders,
        )
    }

    /**
     * A new event's [draft] (its date and time already set) started from [t]: the template's
     * title, kind, length, place, colour and reminders, at the draft's start. A template from an
     * event with no reminder list of its own keeps the new event's defaults, as Copy does.
     */
    fun apply(t: EventTemplate, draft: EventDraft): EventDraft {
        val start = LocalDateTime.of(draft.startDate, draft.startTime)
        val end = if (t.allDay) start.toLocalDate().plusDays(maxOf(1, t.days) - 1L).atTime(draft.startTime) else start.plusMinutes(maxOf(0, t.minutes).toLong())
        return draft.copy(
            title = t.title, allDay = t.allDay,
            endDate = end.toLocalDate(), endTime = if (t.allDay) draft.endTime else end.toLocalTime(),
            location = t.location, color = t.color, reminders = t.reminders ?: draft.reminders,
        )
    }

    /** [t] added to [list]: in place of one with the same title, first, at most [MAX]. */
    fun put(list: List<EventTemplate>, t: EventTemplate): List<EventTemplate> =
        (listOf(t) + list.filter { !it.title.equals(t.title, ignoreCase = true) }).take(MAX)

    /** The templates whose title starts with what is typed (emoji and case aside), for the title's suggestions. */
    fun matching(list: List<EventTemplate>, typed: String): List<EventTemplate> {
        val q = TextFold.forMatch(TitleEmoji.withoutLeading(typed)).trim()
        if (q.isEmpty()) return emptyList()
        return list.filter { TextFold.forMatch(TitleEmoji.withoutLeading(it.title)).trim().startsWith(q) }
    }

    // ---- kept as text: one template a line, its fields split by tabs, version first ----

    private const val VERSION = "1"

    fun encode(list: List<EventTemplate>): String = buildString {
        append(VERSION)
        for (t in list) {
            append('\n')
            append(listOf(
                t.title, t.calendarId, if (t.allDay) "1" else "0", t.minutes.toString(), t.days.toString(), t.location,
                t.color?.let { (it.toLong() and 0xFFFFFFFFL).toString(16) }.orEmpty(),
                t.reminders?.joinToString(",") { r -> r.minutesBefore.toString() + if (r.email) "e" else "" } ?: "-",
            ).joinToString("\t") { escape(it) })
        }
    }

    /** What [encode] wrote; a line it can't read is left out, and text from a later version is read as none. */
    fun decode(text: String?): List<EventTemplate> {
        val lines = text?.split('\n') ?: return emptyList()
        if (lines.firstOrNull() != VERSION) return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val f = line.split('\t').map { unescape(it) }
            if (f.size < 8 || f[0].isBlank()) return@mapNotNull null
            EventTemplate(
                title = f[0], calendarId = f[1], allDay = f[2] == "1",
                minutes = f[3].toIntOrNull() ?: return@mapNotNull null, days = f[4].toIntOrNull() ?: return@mapNotNull null,
                location = f[5], color = f[6].takeIf { it.isNotEmpty() }?.let { it.toLongOrNull(16)?.toInt() ?: return@mapNotNull null },
                reminders = if (f[7] == "-") null else f[7].split(',').filter { it.isNotEmpty() }.map { r ->
                    EventReminder(r.removeSuffix("e").toIntOrNull() ?: return@mapNotNull null, r.endsWith("e"))
                },
            )
        }
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unescape(s: String): String {
        if ('\\' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                out.append(when (s[i + 1]) {
                    't' -> '\t'
                    'n' -> '\n'
                    'r' -> '\r'
                    else -> s[i + 1]
                })
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}
