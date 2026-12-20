package com.xern.xrncal.domain

import com.xern.xrncal.domain.ical.Component
import com.xern.xrncal.domain.ical.Param
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Where an event's alarm rings: the phone, the watch it has, or both. */
enum class AlarmPlace(val id: String, val label: String) {
    PHONE("phone", "Phone"), WATCH("watch", "Watch"), BOTH("both", "Phone and watch")
}

/**
 * An alarm for a timed event, which rings until it's stopped, in the owner's clock app; a reminder
 * ([EventReminder]) is only a notification.
 */
data class EventAlarm(val minutesBefore: Int = 60, val place: AlarmPlace = AlarmPlace.PHONE)

/**
 * An event's alarm as it's kept in its VEVENT. A property of this app's own rather than a VALARM:
 * every calendar program rings a VALARM as a reminder, so the laptop would show one more. The ones
 * that don't know it keep it.
 */
object EventAlarms {
    const val PROPERTY = "X-XRNCAL-ALARM"
    private const val RINGS = "X-RINGS"

    val CHOICES = listOf(0, 15, 30, 45, 60, 75, 90, 120, 150, 180, 240)

    fun choiceLabel(minutes: Int): String = if (minutes == 0) "At the start" else Reminders.choiceLabel(minutes) + " before"

    fun read(vevent: Component): EventAlarm? {
        val p = vevent.prop(PROPERTY) ?: return null
        val minutes = -(IcalDuration.parse(p.value)?.totalMinutes ?: return null)
        if (minutes !in 0..Reminders.MAX_MINUTES) return null
        return EventAlarm(minutes.toInt(), AlarmPlace.entries.firstOrNull { it.id.equals(p.param(RINGS), ignoreCase = true) } ?: AlarmPlace.PHONE)
    }

    /** An all-day event has no time to count back from, so it has no alarm. */
    fun write(vevent: Component, alarm: EventAlarm?, allDay: Boolean) {
        if (alarm == null || allDay) vevent.remove(PROPERTY)
        else vevent.set(PROPERTY, IcalDuration.before(alarm.minutesBefore), listOf(Param(RINGS, alarm.place.id.uppercase())))
    }
}

/** One alarm asked of the clock app: for which date of which event ([Occurrence.key], the same after a move), and when it rings. */
data class Wake(val key: String, val resourceId: String, val start: Long, val at: Long, val title: String, val place: AlarmPlace)

/** Which alarms the events ask for, and which one could be missing. */
object Wakes {
    /** The evening before, when there is still time to set one. */
    const val EVENING_HOUR = 20

    /** An alarm is suggested for a day's first event only when it begins before noon. */
    const val MORNING_ENDS = 12

    /** As many as the clock app takes. */
    const val MOST = 50

    private const val MINUTE = 60_000L

    /** What [o] asks for: its own alarm, or the one kept on the phone for it ([taken], by [Occurrence.key]). */
    private fun wakeOf(o: Occurrence, taken: Map<String, EventAlarm>): Wake? {
        if (o.allDay) return null
        val start = o.start.toEpochMilli()
        val alarm = o.alarm ?: taken[o.key] ?: return null
        return Wake(o.key, o.resourceId, start, start - alarm.minutesBefore * MINUTE, o.title.ifBlank { "(no title)" }, alarm.place)
    }

    /** The alarms to come, soonest first. */
    fun of(events: List<Occurrence>, taken: Map<String, EventAlarm>, now: Instant): List<Wake> =
        events.mapNotNull { wakeOf(it, taken) }.filter { it.at > now.toEpochMilli() }.distinctBy { it.key }.sortedBy { it.at }.take(MOST)

    /**
     * An alarm worth suggesting: for the first timed event of today, or from eight in the evening of
     * tomorrow, when it begins before noon, has none of its own, and nothing rings that day before
     * it ([rings]: the clock app's next ones). [usual] says how long before and where.
     */
    fun suggest(events: List<Occurrence>, taken: Map<String, EventAlarm>, rings: List<Long>, usual: EventAlarm, now: Instant, zone: ZoneId): Wake? {
        val local = now.atZone(zone)
        val today = local.toLocalDate()
        return listOfNotNull(today, today.plusDays(1).takeIf { local.hour >= EVENING_HOUR }).firstNotNullOfOrNull { suggestFor(it, events, taken, rings, usual, now, zone) }
    }

    private fun suggestFor(day: LocalDate, events: List<Occurrence>, taken: Map<String, EventAlarm>, rings: List<Long>, usual: EventAlarm, now: Instant, zone: ZoneId): Wake? {
        val from = day.atStartOfDay(zone).toInstant()
        val noon = day.atTime(MORNING_ENDS, 0).atZone(zone).toInstant()
        val first = events.filter { !it.allDay && !it.start.isBefore(from) && it.start.isBefore(noon) }.minByOrNull { it.start } ?: return null
        val start = first.start.toEpochMilli()
        // Any of those at the same moment may have one.
        if (events.any { !it.allDay && it.start == first.start && wakeOf(it, taken) != null }) return null
        if (rings.any { it in from.toEpochMilli() until start }) return null
        return wakeOf(first, mapOf(first.key to usual))?.takeIf { it.at > now.toEpochMilli() + MINUTE }
    }

    /** As the clock app reads them: a JSON list. */
    fun json(wakes: List<Wake>): String = wakes.joinToString(",", "[", "]") {
        """{"id":${quoted(it.resourceId)},"start":${it.start},"at":${it.at},"title":${quoted(it.title)},"place":"${it.place.id}"}"""
    }

    private fun quoted(s: String) = buildString {
        append('"')
        for (c in s) if (c == '"' || c == '\\') append('\\').append(c) else if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
        append('"')
    }

    /** The next eight in the evening. */
    fun evening(now: Instant, zone: ZoneId): Instant {
        val local = now.atZone(zone)
        val at = local.toLocalDate().atTime(EVENING_HOUR, 0).atZone(zone)
        return (if (at.isAfter(local)) at else local.toLocalDate().plusDays(1).atTime(EVENING_HOUR, 0).atZone(zone)).toInstant()
    }
}
