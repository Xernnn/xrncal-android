package com.xern.xrncal.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * `content://com.android.calendar/time/<millis>`: "open the calendar at this time", as clock widgets send it.
 * xrnhub's search adds an event's UID beside it (an extra, not part of the address).
 */
object TimeLink {
    private val PATTERN = Regex("""^content://com\.android\.calendar/time/(-?\d{1,18})/?(?:[?#].*)?$""")
    private val UID = Regex("""[^\x00-\x1f\x7f]{1,255}""")

    /** The moment the link names, or null for any other address. */
    fun at(uri: String): Instant? = PATTERN.matchEntire(uri.trim())?.groupValues?.get(1)?.toLongOrNull()?.let(Instant::ofEpochMilli)

    /** The day the link names in [zone], or null for any other address, or a day in no year a calendar has. */
    fun day(uri: String, zone: ZoneId): LocalDate? = at(uri)?.let { runCatching { it.atZone(zone).toLocalDate() }.getOrNull() }?.takeIf { it.year in 1..9999 }

    /** [text] as an event's UID, or null when it can't be one. */
    fun uid(text: String?): String? = text?.takeIf(UID::matches)
}
