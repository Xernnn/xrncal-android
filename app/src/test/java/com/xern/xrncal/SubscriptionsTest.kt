package com.xern.xrncal

import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalDav
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.DavCalendar
import com.xern.xrncal.data.DavDelta
import com.xern.xrncal.data.DavItem
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.FeedClient
import com.xern.xrncal.data.FeedCopy
import com.xern.xrncal.data.FeedFailure
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.domain.Feeds
import com.xern.xrncal.ui.writableOf
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Calendars subscribed to by link (webcal / .ics), as the laptop has them: read-only calendars,
 * fetched when added and again every six hours with the sync, their events replaced by the feed.
 */
class SubscriptionsTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private var now = Instant.parse("2026-12-04T01:00:00Z")
    private val link = "https://fixtures.example.com/made-up-key/team.ics"

    /** The feeds' server: each address's answer, a [FeedFailure] for the rest. */
    private val served = HashMap<String, String>()
    private val asked = AtomicInteger()
    private var down = false
    /** What was asked of whom, in order: "feed" and "server" (its calendar listing). */
    private val order = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val client = FeedClient { url, _ ->
        asked.incrementAndGet()
        order += "feed"
        if (down) throw FeedFailure(0, "Not reachable")
        FeedCopy(served[url] ?: throw FeedFailure(404, "Answered 404"))
    }

    /** A store the app is killed in front of: no event is written while [killed]. */
    private class Killable : MemoryCalendarStore() {
        var killed = false
        override suspend fun replaceFeed(calendarId: String, rows: List<ResourceEntity>) =
            if (killed) throw kotlinx.coroutines.CancellationException("killed") else super.replaceFeed(calendarId, rows)
    }

    private val store = Killable()
    private val account = MemoryAccount()

    /** A server that counts its syncs, for the account's side. */
    private val listings = AtomicInteger()
    private val dav = object : CalDav {
        override fun findHome() = "https://dav.example/alex/"
        override fun calendars(home: String): List<DavCalendar> {
            listings.incrementAndGet()
            order += "server"
            return listOf(DavCalendar(home + "work/", "Work", null, "c1", false))
        }
        override fun syncCollection(calendar: String, token: String?) = DavDelta("t1", emptyList(), emptyList())
        override fun etags(calendar: String) = emptyList<DavItem>()
        override fun multiget(calendar: String, hrefs: List<String>) = emptyList<DavItem>()
        override fun get(href: String): DavItem? = null
        override fun put(href: String, ics: String, etag: String?, create: Boolean): Pair<Int, String?> = 201 to "\"e1\""
        override fun delete(href: String, etag: String?) = 204
        override fun setColor(calendar: String, color: String) = 200
    }

    private val graph = Graph(
        store = store,
        settings = MemorySettings(),
        account = account,
        alarms = object : AlarmScheduler {
            override fun set(at: Long) = Unit
            override fun cancel() = Unit
        },
        rungLog = MemoryRungLog(),
        zone = { zone },
        clock = { now },
        client = { dav },
        feedClient = client,
    )

    private fun feed(vararg events: String) = (
        listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Example//Made-up Fixtures//EN", "X-WR-CALNAME:Made-up FC") +
            events.toList() + "END:VCALENDAR"
        ).joinToString("\r\n") + "\r\n"

    private fun match(uid: String, title: String, day: String) = listOf(
        "BEGIN:VEVENT", "UID:$uid", "DTSTAMP:20261101T000000Z", "SUMMARY:$title",
        "DTSTART;TZID=Asia/Ho_Chi_Minh:${day.replace("-", "")}T190000", "DTEND;TZID=Asia/Ho_Chi_Minh:${day.replace("-", "")}T210000",
        "BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:Reminder", "TRIGGER:-PT1H", "END:VALARM", "END:VEVENT",
    ).joinToString("\r\n")

    private val december = LocalDate.parse("2026-12-01") to LocalDate.parse("2026-12-31")

    private suspend fun titles() = graph.events.occurrences(december.first, december.second).filter { it.calendarId.startsWith("feed:") }.map { it.title }

    private suspend fun theFeed() = store.calendars().single { it.feed }

    @Test
    fun aWebcalLinkBecomesAReadOnlyCalendarWithTheFeedsEvents() = runBlocking {
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"), match("m2@example.com", "Away game", "2026-12-13"))
        assertNull(graph.subscribe("webcal://fixtures.example.com/made-up-key/team.ics", ""))
        val cal = theFeed()
        assertEquals("Made-up FC", cal.name)
        assertEquals(link, cal.feedUrl)
        assertTrue(cal.readOnly)
        assertEquals(listOf("Home game", "Away game"), titles())
        // Shown under Subscriptions, never offered for a new event.
        val info = graph.events.calendars().single { it.id == cal.id }
        assertEquals(EventRepository.FEED_GROUP, info.group)
        assertTrue(writableOf(graph.events.calendars()).none { it.id == cal.id })
        // A name typed in wins over the feed's.
        served["https://fixtures.example.com/term.ics"] = feed()
        assertNull(graph.subscribe("fixtures.example.com/term.ics", "Term"))
        assertEquals(setOf("Made-up FC", "Term"), store.calendars().filter { it.feed }.map { it.name }.toSet())
    }

    @Test
    fun aWrongLinkIsRefusedWithItsReasonAndLeavesNothing() = runBlocking {
        assertEquals("Answered 404", graph.subscribe(link, ""))
        served[link] = "<html>Sign in</html>"
        assertEquals("Not a calendar", graph.subscribe(link, ""))
        assertEquals(Feeds.HTTPS_ONLY, graph.subscribe("http://fixtures.example.com/team.ics", ""))
        assertEquals(Feeds.NOT_A_LINK, graph.subscribe("mailto:alex@example.com", ""))
        assertTrue(store.calendars().none { it.feed })
    }

    @Test
    fun oneKilledBeforeItsEventsWereInGetsThemAtTheNextSync() = runBlocking {
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        store.killed = true
        runCatching { graph.feeds.add(link) }
        assertEquals(emptyList<String>(), titles())
        store.killed = false
        graph.syncNow()
        assertEquals(listOf("Home game"), titles())
    }

    @Test
    fun aRefreshReplacesTheEventsAndKeepsEachOnesId() = runBlocking {
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"), match("m2@example.com", "Away game", "2026-12-13"))
        graph.subscribe(link, "")
        val id = theFeed().id
        val before = store.inCalendar(id).associate { it.uid to it.id }
        // Moved, one gone, one new.
        served[link] = feed(match("m1@example.com", "Home game (moved)", "2026-12-07"), match("m3@example.com", "Cup final", "2026-12-20"))
        assertEquals(2, graph.feeds.refresh(id))
        assertEquals(listOf("Home game (moved)", "Cup final"), titles())
        assertEquals(before["m1@example.com"], store.inCalendar(id).single { it.uid == "m1@example.com" }.id)
        // The feed's events ring as their own reminders say.
        assertTrue(graph.events.occurrences(december.first, december.second).single { it.title == "Cup final" }.reminders!!.isNotEmpty())
    }

    @Test
    fun anUnchangedFeedChangesNoEvent() = runBlocking {
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        graph.subscribe(link, "")
        val id = theFeed().id
        val rows = store.inCalendar(id)
        now = now.plusSeconds(7 * 3600)
        assertEquals(0, graph.feeds.refresh(id))
        assertEquals(rows, store.inCalendar(id))
        assertEquals(now.toEpochMilli(), theFeed().refreshedAt)
    }

    @Test
    fun theSyncFetchesAFeedEverySixHoursAndSyncNowAtOnce() = runBlocking {
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        graph.subscribe(link, "")
        asked.set(0)
        // No account: the subscriptions still sync.
        now = now.plusSeconds(3600)
        graph.syncNow()
        assertEquals(0, asked.get())
        now = now.plusMillis(Feeds.REFRESH_MS)
        graph.syncNow()
        assertEquals(1, asked.get())
        // Sync now (the drawer's, Accounts') fetches every feed, due or not.
        graph.syncNow(everyFeed = true)
        assertEquals(2, asked.get())
        assertEquals(0, listings.get())
    }

    @Test
    fun aFeedThatFailsKeepsItsEventsAndSaysWhy() = runBlocking {
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        graph.subscribe(link, "")
        val id = theFeed().id
        // Not reached: tried again at the next sync.
        down = true
        now = now.plusMillis(Feeds.REFRESH_MS)
        graph.syncNow()
        assertEquals("Not reachable", theFeed().lastError)
        assertTrue(Feeds.due(theFeed().refreshedAt, now.toEpochMilli()))
        // An answer: not asked again until it is due.
        down = false
        served.remove(link)
        now = now.plusMillis(com.xern.xrncal.data.Subscriptions.RETRY_MS)
        graph.syncNow()
        assertEquals("Answered 404", theFeed().lastError)
        assertEquals(now.toEpochMilli(), theFeed().refreshedAt)
        assertEquals(listOf("Home game"), titles())
        assertEquals("Answered 404", graph.feeds.list().single().error)
        assertEquals("fixtures.example.com", graph.feeds.list().single().host)
        // Back: the error goes.
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        assertNull(graph.refreshFeed(id))
        assertNull(theFeed().lastError)
    }

    private fun connect() {
        account.address = "https://dav.example/alex/"
        account.user = "alex"
        account.password = "made-up-password-1"
        account.home = "https://dav.example/alex/"
    }

    @Test
    fun theServerIsSyncedBeforeTheFeedsAndARingingRemindersSyncLeavesThemOut() = runBlocking {
        connect()
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        graph.subscribe(link, "")
        now = now.plusMillis(Feeds.REFRESH_MS)
        order.clear()
        graph.syncNow()
        // A feed slow or down used to hold up the push of an edit for its 15-second connect.
        assertEquals(listOf("server", "feed"), order.toList())
        now = now.plusMillis(Feeds.REFRESH_MS)
        order.clear()
        graph.ring(5_000L) {}
        assertEquals(listOf("server"), order.toList())
    }

    @Test
    fun aFeedNotReachedRestsBeforeTheSyncTriesItAgain() = runBlocking {
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        graph.subscribe(link, "")
        down = true
        now = now.plusMillis(Feeds.REFRESH_MS)
        asked.set(0)
        graph.syncNow()
        assertEquals(1, asked.get())
        // Every edit's sync used to try it again.
        now = now.plusSeconds(2)
        graph.syncNow()
        assertEquals(1, asked.get())
        now = now.plusMillis(com.xern.xrncal.data.Subscriptions.RETRY_MS)
        graph.syncNow()
        assertEquals(2, asked.get())
        // Sync now asks it whatever.
        graph.syncNow(everyFeed = true)
        assertEquals(3, asked.get())
        // Reached again: due as usual from then on.
        down = false
        graph.syncNow(everyFeed = true)
        assertEquals(null, theFeed().lastError)
    }

    @Test
    fun aFeedRemovedWhileItWasFetchedLeavesNoEventsBehind() = runBlocking {
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        graph.subscribe(link, "")
        val id = theFeed().id
        val rows = store.inCalendar(id)
        graph.unsubscribe(id)
        // The refresh's write, landing after the remove.
        assertEquals(false, store.replaceFeed(id, rows))
        assertTrue(store.everything().none { it.calendarId == id })
    }

    @Test
    fun signingOutKeepsTheSubscriptionsAndRemoveTakesOne() = runBlocking {
        account.address = "https://dav.example/alex/"
        account.user = "alex"
        account.password = "made-up-password-1"
        account.home = "https://dav.example/alex/"
        served[link] = feed(match("m1@example.com", "Home game", "2026-12-06"))
        graph.subscribe(link, "")
        graph.syncNow()
        assertTrue(store.calendars().any { it.account == CalendarEntity.CALDAV })
        // The account's changes never count a subscription's events.
        assertEquals(0, graph.events.unsent())
        graph.signOut()
        assertTrue(store.calendars().none { it.account == CalendarEntity.CALDAV })
        assertEquals(listOf("Home game"), titles())
        assertTrue(graph.wantsSync())
        graph.unsubscribe(theFeed().id)
        assertTrue(store.calendars().none { it.feed })
        assertTrue(store.everything().none { it.calendarId.startsWith("feed:") })
        assertTrue(!graph.wantsSync())
    }
}
