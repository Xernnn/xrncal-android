package com.xern.xrncal.domain

import java.net.IDN

/**
 * The addresses in an event's notes, to open from the editor. The laptop app finds the same ones
 * (text-links.ts, held to the same samples), so change both together.
 *
 * Notes come from whoever sent the invitation. Only http, https, mailto and tel addresses count, and
 * what is shown is what opens: a host in its ASCII form, so a lookalike letter shows, and no name
 * before an @, which makes one site read as another. An address with anything unseen in it ends there.
 */
object TextLinks {
    /** An address longer than this is no link anyone typed. */
    private const val MAX_LENGTH = 4000

    private val CANDIDATE = Regex("""(?<![\p{L}\p{N}@./])(?:https?://|www\.|mailto:|tel:)[^\s\p{Z}\p{C}<>"“”«»\\\^`\{|\}\[\]]+""", RegexOption.IGNORE_CASE)
    private val WEB = Regex("""([A-Za-z]+)://([^/?#]*)(.*)""")
    private val PORT = Regex(""":\d{1,5}$""")
    private val HOST = Regex("""[a-z0-9_-]+(\.[a-z0-9_-]+)*\.?""")
    private val MAIL = Regex("""[A-Za-z0-9._+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+""")
    private val PHONE = Regex("""\+?[0-9().-]+""")
    private val DOTTED = Regex("""(\d{1,3})(\.\d{1,3}){3}""")

    /** Every address in [text], each once, in the order they come. */
    fun of(text: String): List<String> =
        CANDIDATE.findAll(text).mapNotNull { linkOf(trimEnd(it.value.replace("&amp;", "&", ignoreCase = true))) }.distinct().toList()

    /** Without the punctuation of the sentence it stands in. */
    private fun trimEnd(match: String): String {
        var end = match.length
        // Counted once: again for each bracket taken off, a long row of them in an invitation's
        // notes held the editor up for minutes.
        var unopened = match.count { it == ')' } - match.count { it == '(' }
        while (end > 0) {
            val last = match[end - 1]
            if (last == ')' && unopened > 0) unopened-- else if (last !in ".,;:!?'’‘*") break
            end--
        }
        return match.substring(0, end)
    }

    private fun linkOf(text: String): String? {
        if (text.length > MAX_LENGTH) return null
        if (text.startsWith("mailto:", ignoreCase = true)) {
            // The address alone: a subject, a text or a file to attach is not the sender's to choose.
            return text.drop(7).substringBefore('?').takeIf(MAIL::matches)?.let { "mailto:$it" }
        }
        if (text.startsWith("tel:", ignoreCase = true)) {
            return text.drop(4).takeIf { n -> PHONE.matches(n) && n.count { it in '0'..'9' } >= 3 }?.let { "tel:$it" }
        }
        val short = text.startsWith("www.", ignoreCase = true)
        val (scheme, authority, rest) = WEB.matchEntire(if (short) "https://$text" else text)?.destructured ?: return null
        val web = when (scheme.lowercase()) {
            "http" -> "http"
            "https" -> "https"
            else -> return null
        }
        if ('@' in authority || '%' in authority) return null
        val port = PORT.find(authority)?.value.orEmpty()
        val host = ascii(authority.removeSuffix(port)) ?: return null
        if (!HOST.matches(host) || (short && host.split('.').size < 3)) return null
        return "$web://$host$port$rest"
    }

    /** [host] as it is looked up, or null for one a browser would read as another. */
    private fun ascii(host: String): String? {
        // Letters the two versions of the rule for foreign names turn into different sites.
        if (host.any { it in "ßẞς" }) return null
        val name = runCatching { IDN.toASCII(host) }.getOrNull()?.lowercase() ?: return null
        // A last part in digits makes it an address: only the plain a.b.c.d reads as what it is.
        val last = name.removeSuffix(".").substringAfterLast('.')
        val number = last.isNotEmpty() && (last.all { it in '0'..'9' } || last.startsWith("0x"))
        return name.takeIf { !number || DOTTED.matches(it) }
    }

    /** A link as a row shows it: all of its host, which says where it goes, and as much of the rest as fits. */
    fun shown(link: String, room: Int = 60): String {
        if (!link.startsWith("http")) return link
        val head = link.indexOfAny(charArrayOf('/', '?', '#'), startIndex = link.indexOf("://") + 3).let { if (it < 0) link.length else it }
        return if (link.length - head > room) link.take(head + room) + "…" else link
    }
}
