package com.xern.xrncal.domain

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An event's URL as the link to open; the escapes are the laptop's meeting-link-escapes.test.ts. */
class MeetingLinkTest {
    private val map = "https://maps.example.com/place/@10.7769,106.7009,17z;layer=transit"

    private val once = """https://maps.example.com/place/@10.7769\,106.7009\,17z\;layer=transit"""
    private val twice = """https://maps.example.com/place/@10.7769\\\,106.7009\\\,17z\\\;layer=transit"""

    @Test
    fun aLinkAnOldLaptopEscapedAsTextIsReadAsItWas() {
        for (raw in listOf(map, once, twice, " $map ")) assertEquals(raw, map, MeetingLink.read(raw))
        val plain = "https://meet.example.com/abc-defg-hij?pwd=a%5Cb#x"
        assertEquals(plain, MeetingLink.read(plain))
        // Android knows schemes in lower case only.
        assertEquals("https://Meet.example.com/Abc", MeetingLink.read("HTTPS://Meet.example.com/Abc"))
        assertEquals("http://meet.example.com", MeetingLink.read("http://meet.example.com"))
    }

    @Test
    fun nothingButAWebAddressIsALink() {
        for (raw in listOf(
            null, "", "meet.example.com/abc", "file:///sdcard/a.html", "javascript:alert(1)", "intent://scan/#Intent;scheme=zxing;end", "tel:12345", "mailto:alex@example.com",
            "content://com.example/1", "xhttps://meet.example.com", "https:", "https://", "https:///path", "https:meet.example.com", """https:\\meet.example.com""",
            """https://meet.example.com\@evil.example""", "https://meet.example.com/a b", "https://meet.example.com/\u202Egpj", "https://meet.example.com/\u0000", "https://meet.example.com/" + "a".repeat(4000),
        )) assertNull(raw, MeetingLink.read(raw))
    }

    private val at = arrayOf("DTSTART:20260803T090000Z", "DTEND:20260803T093000Z")

    /** The laptop writes the link on the series' VEVENT alone, not on its changed dates. */
    @Test
    fun aChangedDateHasItsSeriesLinkUnlessItHasOneOfItsOwn() {
        val moved = arrayOf("UID:s", "RECURRENCE-ID:20260804T090000Z", "SUMMARY:Standup", "DTSTART:20260804T110000Z", "DTEND:20260804T113000Z")
        val own = arrayOf("UID:s", "RECURRENCE-ID:20260805T090000Z", "SUMMARY:Standup", "DTSTART:20260805T110000Z", "DTEND:20260805T113000Z", "URL:https://meet.example.com/other")
        val text = ics(vevent("UID:s", "SUMMARY:Standup", *at, "RRULE:FREQ=DAILY;COUNT=3", "URL:https://meet.example.com/standup"), vevent(*moved), vevent(*own))
        assertEquals(listOf("standup", "standup", "other"), expand(text, "2026-08-01", "2026-08-09").map { it.link?.substringAfterLast('/') })
        assertNull(expand(ics(vevent("UID:a", *at, "URL:file:///etc/hosts")), "2026-08-03", "2026-08-03").single().link)
        assertNull(expand(ics(vevent("UID:a", *at)), "2026-08-03", "2026-08-03").single().link)
    }

    /** The phone only opens the link: whatever the property was, saving something else leaves it. */
    @Test
    fun savingAnotherChangeKeepsTheUrlAsItWas() {
        for (url in listOf("URL:$map", "URL;VALUE=URI;X-A=1:$once", "URL:tel:12345")) {
            val text = ics(vevent("UID:s", "SUMMARY:Standup", *at, "RRULE:FREQ=DAILY;COUNT=5", url))
            val res = ParsedResource.parse(text, ZoneOffset.UTC)
            val o = expand(text, "2026-08-05", "2026-08-05").single()
            val now = Instant.parse("2026-08-01T00:00:00Z")
            fun lines(ics: String) = ics.replace("\r\n ", "").lines().filter { it.startsWith("URL") }
            val draft = Edits.draftOf(res, o, ZoneOffset.UTC).copy(title = "Standup, room 2")
            assertEquals(listOf(url), lines(Edits.update(text, o, draft, Scope.ALL, now)))
            assertEquals("the date's own copy too", listOf(url, url), lines(Edits.update(text, o, draft, Scope.THIS, now)))
            val (before, after) = Edits.split(text, o, draft, "new", now)!!
            assertEquals(listOf(url) to listOf(url), lines(before) to lines(after))
            assertTrue(after.contains("SUMMARY:Standup\\, room 2"))
        }
    }
}
