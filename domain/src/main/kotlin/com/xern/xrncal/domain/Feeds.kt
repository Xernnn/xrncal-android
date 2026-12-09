package com.xern.xrncal.domain

import java.net.URI
import java.security.MessageDigest
import java.time.ZoneId
import java.util.UUID

/**
 * Calendars subscribed to by link (docs/spec.md, "Subscriptions"): a published .ics feed (a
 * school timetable, a team's fixtures, a calendar shared as a link), as the laptop has them since
 * its migration 017. A subscription is a read-only calendar on the phone, refreshed from its feed;
 * the feed is the whole calendar every time, so a refresh replaces its events, each kept under an
 * id made from its UID, so reminders already rung and an event open in the editor survive it.
 */
object Feeds {
    /** How often a feed is fetched again: the laptop's six hours. Publishers update these a few times a day at most. */
    const val REFRESH_MS = 6 * 60 * 60 * 1000L

    /** The largest feed taken, the laptop's cap. */
    const val MAX_BYTES = 5 * 1024 * 1024

    /** A subscription's colour when it is made: the laptop's (#9b6dd8). */
    const val COLOR = 0xFF9B6DD8.toInt()

    const val NOT_A_LINK = "Not a calendar link"
    const val HTTPS_ONLY = "The address must start with https://"

    /**
     * The address to fetch for what was typed or pasted: `webcal://` (how these links are usually
     * published; it only means "a calendar to subscribe to") is fetched over https, an address
     * with no scheme too. Plain http is refused, as Android refuses it to the app, and anything
     * else is not a calendar link. Throws IllegalArgumentException with the line to show.
     */
    fun normalise(raw: String): String {
        val t = raw.trim()
        require(t.isNotEmpty()) { NOT_A_LINK }
        val withScheme = when {
            Regex("^webcals?://", RegexOption.IGNORE_CASE).containsMatchIn(t) -> t.replaceFirst(Regex("^webcals?://", RegexOption.IGNORE_CASE), "https://")
            Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE).containsMatchIn(t) -> t
            // Another kind of link (mailto:, tel:), not a host and its port.
            Regex("^[a-z][a-z0-9+.-]*:(?![0-9])", RegexOption.IGNORE_CASE).containsMatchIn(t) -> throw IllegalArgumentException(NOT_A_LINK)
            else -> "https://$t"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull()
        require(uri != null && !uri.host.isNullOrEmpty() && !t.contains(' ')) { NOT_A_LINK }
        require(uri.scheme.equals("https", true)) { if (uri.scheme.equals("http", true)) HTTPS_ONLY else NOT_A_LINK }
        return uri.toString()
    }

    /** The host a subscription is listed with: the link's whole address is often its password (Google's "secret address"). */
    fun host(url: String): String = runCatching { URI(url).host }.getOrNull().orEmpty()

    /** X-WR-CALNAME, the name most publishers give their feed, unfolded and unescaped; null without one. */
    fun name(ics: String): String? {
        val m = Regex("^X-WR-CALNAME[^:\\r\\n]*:(.*(?:\\r?\\n[ \\t].*)*)", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).find(ics) ?: return null
        return m.groupValues[1]
            .replace(Regex("\\r?\\n[ \\t]"), "")
            .replace(Regex("\\\\([,;\\\\])"), "$1")
            .replace(Regex("\\\\n", RegexOption.IGNORE_CASE), " ")
            .trim()
            .ifEmpty { null }
    }

    /** What the last copy was, to tell an unchanged feed (the usual case) without a write. */
    fun hash(ics: String): String = MessageDigest.getInstance("SHA-1").digest(ics.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Whether a feed last fetched at [refreshedAt] is due again at [now]. */
    fun due(refreshedAt: Long, now: Long): Boolean = refreshedAt <= 0 || now - refreshedAt >= REFRESH_MS

    /** One event of a feed: its id on the phone, made from the calendar and the UID, and its text. */
    data class Entry(val id: String, val uid: String, val ics: String)

    /**
     * The events of [ics] for [calendarId], or null when it isn't a calendar: each UID's VEVENTs
     * (a series and its changed dates) as one entry, under an id that is the same at every
     * refresh. An event without a UID is known by its title and first day; two with one key keep
     * the first.
     */
    fun entries(ics: String, calendarId: String, zone: ZoneId): List<Entry>? {
        if (!ics.contains("BEGIN:VCALENDAR", ignoreCase = true)) return null
        val events = IcsFiles.events(ics, zone) ?: return null
        val seen = HashSet<String>()
        return events.mapNotNull { e ->
            val key = e.uid.ifEmpty { "${e.title}|${e.first}" }
            if (!seen.add(key)) null else Entry(id(calendarId, key), e.uid, e.ics)
        }
    }

    /** The id an event of a subscription is kept under. */
    fun id(calendarId: String, uid: String): String = "feed-" + UUID.nameUUIDFromBytes("$calendarId\n$uid".toByteArray(Charsets.UTF_8))
}
