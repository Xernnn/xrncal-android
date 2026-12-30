package com.xern.xrncal

import com.sun.net.httpserver.HttpServer
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.Subscriptions
import com.xern.xrncal.domain.Feeds
import java.net.InetSocketAddress
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A subscription's host is asked only for a newer copy than the last (docs/spec.md, "Subscriptions"):
 * an unchanged feed was downloaded whole every six hours, up to 5 MB each time. The host is a
 * stand-in on a free port.
 */
class FeedUnchangedTest {
    private lateinit var server: HttpServer

    /** The feed the host has, what it calls it, and whether it answers a question about it as it should. */
    @Volatile private var feed = ""
    @Volatile private var etag: String? = null
    @Volatile private var modified: String? = null
    @Volatile private var stuck = false
    /** Each request's If-None-Match and If-Modified-Since, and the answer's status and length. */
    private val asked = java.util.Collections.synchronizedList(mutableListOf<Pair<String?, String?>>())
    private val answered = java.util.Collections.synchronizedList(mutableListOf<Pair<Int, Int>>())

    private val store = MemoryCalendarStore()
    private var now = Instant.parse("2026-12-04T01:00:00Z")
    private val feeds = Subscriptions(store, { ZoneId.of("Asia/Ho_Chi_Minh") }, { now })
    private val id = "feed:1"

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val match = ex.requestHeaders.getFirst("If-None-Match")
            val since = ex.requestHeaders.getFirst("If-Modified-Since")
            asked += match to since
            etag?.let { ex.responseHeaders.add("ETag", it) }
            modified?.let { ex.responseHeaders.add("Last-Modified", it) }
            val same = stuck && (match ?: since) != null || if (match != null) match == etag else since != null && since == modified
            val body = if (same) ByteArray(0) else feed.toByteArray()
            answered += (if (same) 304 else 200) to body.size
            ex.sendResponseHeaders(if (same) 304 else 200, if (same) -1 else body.size.toLong())
            if (!same) ex.responseBody.use { it.write(body) }
            ex.close()
        }
        server.start()
        runBlocking { store.putCalendar(CalendarEntity(id, CalendarEntity.FEED, "Made-up FC", 0, readOnly = true, feedUrl = "http://127.0.0.1:${server.address.port}/team.ics")) }
    }

    @After
    fun stop() = server.stop(0)

    private fun match(title: String) =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Made-up Fixtures//EN\r\nBEGIN:VEVENT\r\nUID:m1@example.com\r\nDTSTAMP:20261101T000000Z\r\n" +
            "SUMMARY:$title\r\nDTSTART:20261206T120000Z\r\nDTEND:20261206T140000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"

    private fun title() = runBlocking { store.inCalendar(id).single().title }

    /** The sync, once the feed is due again. */
    private fun sync(): Boolean {
        now = now.plusMillis(Feeds.REFRESH_MS)
        return runBlocking { feeds.refreshDue() }
    }

    @Test
    fun aFeedItsHostSaysIsUnchangedIsNotDownloadedAgain() {
        feed = match("Home game")
        etag = "\"v1\""
        modified = "Thu, 03 Dec 2026 10:00:00 GMT"
        assertTrue(sync())
        val rows = runBlocking { store.inCalendar(id) }
        assertEquals(false, sync())
        assertEquals(listOf(null to null, "\"v1\"" to "Thu, 03 Dec 2026 10:00:00 GMT"), asked.toList())
        assertEquals(304 to 0, answered.last())
        // Counted as fetched, and nothing of it touched.
        runBlocking {
            assertEquals(rows, store.inCalendar(id))
            assertEquals(now.toEpochMilli(), store.calendar(id)!!.refreshedAt)
            assertNull(store.calendar(id)!!.lastError)
        }
        // Changed: downloaded, and asked about by its new name from then on.
        feed = match("Home game (moved)")
        etag = "W/\"v2\""
        assertTrue(sync())
        assertEquals("Home game (moved)", title())
        assertEquals(false, sync())
        assertEquals("W/\"v2\"", asked.last().first)
        assertEquals(304, answered.last().first)
    }

    @Test
    fun aHostThatGivesOnlyADateIsAskedByIt() {
        feed = match("Home game")
        modified = "Thu, 03 Dec 2026 10:00:00 GMT"
        assertTrue(sync())
        assertEquals(false, sync())
        assertEquals(null to "Thu, 03 Dec 2026 10:00:00 GMT", asked.last())
        assertEquals(304, answered.last().first)
    }

    @Test
    fun aHostThatSaysNothingIsAskedAsBefore() {
        feed = match("Home game")
        assertTrue(sync())
        assertEquals(false, sync())
        // One whose name can't be sent back is a host that says nothing.
        etag = "\"v\u00e9\""
        assertEquals(false, sync())
        assertEquals(false, sync())
        assertEquals(List(4) { null to null }, asked.toList())
        feed = match("Home game (moved)")
        assertTrue(sync())
        assertEquals("Home game (moved)", title())
    }

    @Test
    fun aRowsRefreshDownloadsTheFeedWhateverItsHostSays() {
        feed = match("Home game")
        etag = "\"v1\""
        assertTrue(sync())
        // A host that says "unchanged" to every question.
        stuck = true
        feed = match("Home game (moved)")
        assertEquals(false, sync())
        assertEquals("Home game", title())
        assertEquals(1, runBlocking { feeds.refresh(id, whole = true) })
        assertEquals("Home game (moved)", title())
    }
}
