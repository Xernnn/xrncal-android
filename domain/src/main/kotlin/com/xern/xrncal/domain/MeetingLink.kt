package com.xern.xrncal.domain

/** An event's meeting link: its iCalendar URL, as the laptop writes and reads it. */
object MeetingLink {
    private const val MAX_LENGTH = 4000

    /** A text escape in a URI: a backslash before a backslash, comma or semicolon. */
    private val TEXT_ESCAPE = Regex("""\\([\\,;])""")

    /** http or https with a host, and nothing in it that isn't seen. */
    private val WEB = Regex("""(https?)://([^\s\p{C}\\/?#][^\s\p{C}\\]*)""", RegexOption.IGNORE_CASE)

    /**
     * The link a URL property's value [raw] is, or null for one that isn't a web address: events come
     * from other people, and Android opens whatever takes a scheme. Older laptops wrote it escaped as
     * text, a layer more at each push; a backslash is never part of a URI, so every layer comes off
     * (the laptop's unescapeTextEscapes).
     */
    fun read(raw: String?): String? {
        if (raw == null || raw.length > MAX_LENGTH) return null
        var link = raw.trim()
        while (true) {
            val next = TEXT_ESCAPE.replace(link, "$1")
            if (next == link) break
            link = next
        }
        // Android matches schemes in lower case only.
        val (scheme, rest) = WEB.matchEntire(link)?.destructured ?: return null
        return scheme.lowercase() + "://" + rest
    }
}
