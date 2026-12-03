package com.xern.xrncal.domain

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Calendars subscribed to by link: the link, the feed's name, and its events as the phone keeps them. */
class FeedsTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")

    private fun ics(vararg body: String) = (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Example//Made-up Fixtures//EN", "X-WR-CALNAME:Made-up FC\\, fixtures") + body + "END:VCALENDAR").joinToString("\r\n") + "\r\n"

    private val sydney = arrayOf(
        "BEGIN:VTIMEZONE", "TZID:Australia/Sydney",
        "BEGIN:STANDARD", "DTSTART:20260405T030000", "TZOFFSETFROM:+1100", "TZOFFSETTO:+1000", "RRULE:FREQ=YEARLY;BYMONTH=4;BYDAY=1SU", "END:STANDARD",
        "BEGIN:DAYLIGHT", "DTSTART:20261004T020000", "TZOFFSETFROM:+1000", "TZOFFSETTO:+1100", "RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=1SU", "END:DAYLIGHT",
        "END:VTIMEZONE",
    )

    private fun refused(raw: String): String = try {
        Feeds.normalise(raw)
        fail("$raw was taken")
        ""
    } catch (e: IllegalArgumentException) {
        e.message!!
    }

    @Test
    fun aWebcalLinkIsFetchedOverHttps() {
        assertEquals("https://calendar.example.com/fixtures.ics", Feeds.normalise("webcal://calendar.example.com/fixtures.ics"))
        assertEquals("https://calendar.example.com/fixtures.ics", Feeds.normalise("  WEBCALS://calendar.example.com/fixtures.ics "))
        assertEquals("https://calendar.example.com/a/b.ics?key=made-up", Feeds.normalise("https://calendar.example.com/a/b.ics?key=made-up"))
        assertEquals("https://calendar.example.com/term.ics", Feeds.normalise("calendar.example.com/term.ics"))
    }

    @Test
    fun anythingButHttpsIsRefusedWithItsReason() {
        assertEquals(Feeds.HTTPS_ONLY, refused("http://calendar.example.com/fixtures.ics"))
        assertEquals(Feeds.NOT_A_LINK, refused("ftp://calendar.example.com/fixtures.ics"))
        assertEquals(Feeds.NOT_A_LINK, refused("file:///sdcard/fixtures.ics"))
        assertEquals(Feeds.NOT_A_LINK, refused(""))
        assertEquals(Feeds.NOT_A_LINK, refused("not a link"))
        assertEquals(Feeds.NOT_A_LINK, refused("mailto:alex@example.com"))
        assertEquals("https://calendar.example.com:8443/term.ics", Feeds.normalise("calendar.example.com:8443/term.ics"))
    }

    @Test
    fun theFeedsOwnNameUnfoldedAndUnescaped() {
        assertEquals("Made-up FC, fixtures", Feeds.name(ics()))
        assertEquals("Term dates 2027", Feeds.name("BEGIN:VCALENDAR\r\nX-WR-CALNAME;VALUE=TEXT:Term dates\r\n  2027\r\nEND:VCALENDAR\r\n"))
        assertNull(Feeds.name("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n"))
        assertEquals("calendar.example.com", Feeds.host("https://calendar.example.com/private-made-up-key/basic.ics"))
    }

    @Test
    fun eachEventIsOneEntryWithItsChangedDatesAndZones() {
        val text = ics(
            *sydney,
            "BEGIN:VEVENT", "UID:training@example.com", "DTSTAMP:20261101T000000Z", "SUMMARY:Training",
            "DTSTART;TZID=Australia/Sydney:20261203T180000", "DTEND;TZID=Australia/Sydney:20261203T193000", "RRULE:FREQ=WEEKLY", "END:VEVENT",
            "BEGIN:VEVENT", "UID:training@example.com", "DTSTAMP:20261101T000000Z", "SUMMARY:Training (moved)", "RECURRENCE-ID;TZID=Australia/Sydney:20261210T180000",
            "DTSTART;TZID=Australia/Sydney:20261211T180000", "DTEND;TZID=Australia/Sydney:20261211T193000", "END:VEVENT",
            "BEGIN:VEVENT", "UID:final@example.com", "DTSTAMP:20261101T000000Z", "SUMMARY:Grand final", "DTSTART;VALUE=DATE:20261219", "END:VEVENT",
        )
        val entries = Feeds.entries(text, "feed:1", zone)!!
        assertEquals(listOf("training@example.com", "final@example.com"), entries.map { it.uid })
        val training = ParsedResource.parseOrNull(entries[0].ics, zone)!!
        assertEquals(1, training.masters.size)
        assertEquals(2, training.events.size)
        // The zone it names goes with it, so its times read the same on the phone.
        assertTrue(entries[0].ics.contains("TZID:Australia/Sydney"))
        assertTrue(!entries[1].ics.contains("VTIMEZONE"))
    }

    @Test
    fun anEventKeepsItsIdAtEveryRefreshAndInItsCalendarOnly() {
        val first = ics("BEGIN:VEVENT", "UID:final@example.com", "DTSTAMP:20261101T000000Z", "SUMMARY:Grand final", "DTSTART;VALUE=DATE:20261219", "END:VEVENT")
        val later = first.replace("SUMMARY:Grand final", "SUMMARY:Grand final (sold out)")
        assertEquals(Feeds.entries(first, "feed:1", zone)!!.single().id, Feeds.entries(later, "feed:1", zone)!!.single().id)
        assertNotEquals(Feeds.entries(first, "feed:1", zone)!!.single().id, Feeds.entries(first, "feed:2", zone)!!.single().id)
        assertNotEquals(Feeds.hash(first), Feeds.hash(later))
    }

    @Test
    fun eventsWithoutAUidAreKnownByTitleAndDay() {
        val text = ics(
            "BEGIN:VEVENT", "DTSTAMP:20261101T000000Z", "SUMMARY:Open day", "DTSTART;VALUE=DATE:20261205", "END:VEVENT",
            "BEGIN:VEVENT", "DTSTAMP:20261101T000000Z", "SUMMARY:Open day", "DTSTART;VALUE=DATE:20261212", "END:VEVENT",
            "BEGIN:VEVENT", "DTSTAMP:20261101T000000Z", "SUMMARY:Open day", "DTSTART;VALUE=DATE:20261205", "END:VEVENT",
            // No start: not an event the views can place.
            "BEGIN:VEVENT", "UID:nostart@example.com", "SUMMARY:Somewhen", "END:VEVENT",
        )
        val entries = Feeds.entries(text, "feed:1", zone)!!
        assertEquals(2, entries.size)
        assertEquals(entries.map { it.id }.toSet().size, 2)
    }

    @Test
    fun somethingElseIsNotAFeed() {
        assertNull(Feeds.entries("<html><body>Sign in</body></html>", "feed:1", zone))
        assertNull(Feeds.entries("BEGIN:VCARD\r\nFN:Alex\r\nEND:VCARD\r\n", "feed:1", zone))
        assertEquals(emptyList<Feeds.Entry>(), Feeds.entries(ics(), "feed:1", zone))
    }

    @Test
    fun aFeedIsDueSixHoursAfterItsLastFetch() {
        val at = 1_000_000_000_000L
        assertTrue(Feeds.due(0, at))
        assertTrue(!Feeds.due(at, at + Feeds.REFRESH_MS - 1))
        assertTrue(Feeds.due(at, at + Feeds.REFRESH_MS))
    }
}
