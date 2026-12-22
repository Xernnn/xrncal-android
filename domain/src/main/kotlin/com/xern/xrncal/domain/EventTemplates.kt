package com.xern.xrncal.domain

import java.time.Duration
import java.time.LocalDateTime

/**
 * An event kept to start new ones from, here and on the laptop ([TemplateSync]): its title, calendar,
 * whether it is all day, how long it is ([minutes] for a timed one, [days] for an all-day one), its
 * place, colour, reminders and the time it starts. Not its date or repeat: those are the new event's.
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
    /** When a timed one starts, for a new event no time was picked for. */
    val startTime: java.time.LocalTime? = null,
)

object EventTemplates {
    /** The most kept, as on the laptop: the two hold the same list. */
    const val MAX = 30

    /** What makes two templates the same one: the title whatever its accents, capitals or emoji (all of it, when that is an emoji alone). */
    fun key(title: String): String = TextFold.forMatch(TitleEmoji.withoutLeading(title)).ifEmpty { title.trim() }

    /** [draft] in [calendarId] as a template: its length from its start and end. */
    fun of(draft: EventDraft, calendarId: String): EventTemplate {
        val days = java.time.temporal.ChronoUnit.DAYS.between(draft.startDate, draft.endDate).toInt() + 1
        val minutes = Duration.between(draft.start, draft.end).toMinutes().toInt()
        return EventTemplate(
            title = draft.title.trim(), calendarId = calendarId, allDay = draft.allDay,
            minutes = if (draft.allDay) 60 else maxOf(0, minutes), days = if (draft.allDay) maxOf(1, days) else 1,
            location = draft.location.trim(), color = draft.color, reminders = draft.reminders,
            startTime = draft.startTime.takeIf { !draft.allDay }?.truncatedTo(java.time.temporal.ChronoUnit.MINUTES),
        )
    }

    /**
     * A new event's [draft] (its date and time already set) started from [t]: the template's
     * title, kind, length, place, colour and reminders, at the draft's start, or at the template's own time
     * with [atItsTime]. A template from an
     * event with no reminder list of its own keeps the new event's defaults, as Copy does.
     */
    fun apply(t: EventTemplate, draft: EventDraft, atItsTime: Boolean = false): EventDraft {
        val start = LocalDateTime.of(draft.startDate, t.startTime?.takeIf { atItsTime && !t.allDay } ?: draft.startTime)
        val end = if (t.allDay) start.toLocalDate().plusDays(maxOf(1, t.days) - 1L).atTime(draft.startTime) else start.plusMinutes(maxOf(0, t.minutes).toLong())
        return draft.copy(
            title = t.title, allDay = t.allDay, startTime = start.toLocalTime(),
            endDate = end.toLocalDate(), endTime = if (t.allDay) draft.endTime else end.toLocalTime(),
            location = t.location, color = t.color, reminders = t.reminders ?: draft.reminders,
        )
    }

    /** The templates whose title starts with what is typed (emoji and case aside), for the title's suggestions. */
    fun matching(list: List<EventTemplate>, typed: String): List<EventTemplate> {
        val q = TextFold.forMatch(TitleEmoji.withoutLeading(typed)).trim()
        if (q.isEmpty()) return emptyList()
        return list.filter { TextFold.forMatch(TitleEmoji.withoutLeading(it.title)).trim().startsWith(q) }
    }

    // ---- kept as text: one template a line, its fields split by tabs, version first ----

    // Version 1, from before they were shared, has no key or time: those count as the oldest, in their order.
    private const val VERSION = "2"

    fun encode(list: List<KeptTemplate>): String = buildString {
        append(VERSION)
        for (k in list) {
            append('\n')
            val t = k.template
            append((listOf(k.key, k.at.toString()) + if (t == null) emptyList() else listOf(
                t.title, t.calendarId, if (t.allDay) "1" else "0", t.minutes.toString(), t.days.toString(), t.location,
                t.color?.let { (it.toLong() and 0xFFFFFFFFL).toString(16) }.orEmpty(),
                t.reminders?.joinToString(",") { r -> r.minutesBefore.toString() + if (r.email) "e" else "" } ?: "-",
                t.startTime?.let(TemplateSync::clock).orEmpty(),
            )).joinToString("\t") { escape(it) })
        }
    }

    /** What [encode] wrote, now or before 1.12.0; a line it can't read is left out, and text from a later version is read as none. */
    fun decode(text: String?): List<KeptTemplate> {
        val lines = text?.split('\n') ?: return emptyList()
        val fields = lines.drop(1).map { line -> line.split('\t').map { unescape(it) } }
        return when (lines.first()) {
            "1" -> fields.mapIndexedNotNull { i, f -> template(f)?.let { KeptTemplate(key(it.title), (fields.size - i).toLong(), it) } }.distinctBy { it.key }
            VERSION -> fields.mapNotNull { f ->
                val at = f.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
                if (f.size == 2) KeptTemplate(f[0], at, null) else template(f.drop(2))?.let { KeptTemplate(f[0], at, it) }
            }
            else -> emptyList()
        }
    }

    private fun template(f: List<String>): EventTemplate? {
        if (f.size < 8 || f[0].isBlank()) return null
        return EventTemplate(
            title = f[0], calendarId = f[1], allDay = f[2] == "1",
            minutes = f[3].toIntOrNull() ?: return null, days = f[4].toIntOrNull() ?: return null,
            location = f[5], color = f[6].takeIf { it.isNotEmpty() }?.let { it.toLongOrNull(16)?.toInt() ?: return null },
            reminders = if (f[7] == "-") null else f[7].split(',').filter { it.isNotEmpty() }.map { r ->
                EventReminder(r.removeSuffix("e").toIntOrNull() ?: return null, r.endsWith("e"))
            },
            startTime = f.getOrNull(8)?.takeIf { it.isNotEmpty() }?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() },
        )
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
