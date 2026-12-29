package com.xern.xrncal

import com.xern.xrncal.data.CalDav
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.DavCalendar
import com.xern.xrncal.data.DavDelta
import com.xern.xrncal.data.DavItem
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first sync of a calendar of thousands of events: the screens read the store again whenever
 * it moves on, so the events are taken a batch at a time (one multiget's worth), not one by one.
 */
class FirstSyncTest {
    private val home = "https://dav.example/alex/"
    private val work = home + "work/"

    private fun ics(uid: String, title: String, day: Int) =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Laptop//EN\r\nBEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20261101T000000Z\r\n" +
            "SUMMARY:$title\r\nDTSTART:202611%02dT090000Z\r\nDTEND:202611%02dT100000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n".format(day, day)

    /** A server holding [items] (href to ETag and text), listing them all as changed since any token. */
    private class Server(val items: MutableMap<String, Pair<String, String>>) : CalDav {
        val multigets = mutableListOf<Int>()
        override fun findHome() = error("not asked")
        override fun calendars(home: String) = listOf(DavCalendar(home + "work/", "Work", null, "ctag-2", false))
        override fun syncCollection(calendar: String, token: String?) = DavDelta("t2", items.map { DavItem(it.key, it.value.first) }, emptyList())
        override fun etags(calendar: String) = items.map { DavItem(it.key, it.value.first) }
        override fun multiget(calendar: String, hrefs: List<String>): List<DavItem> {
            multigets += hrefs.size
            return hrefs.mapNotNull { h -> items[h]?.let { DavItem(h, it.first, it.second) } }
        }
        override fun get(href: String) = items[href]?.let { DavItem(href, it.first, it.second) }
        override fun put(href: String, ics: String, etag: String?, create: Boolean): Pair<Int, String?> = 412 to null
        override fun delete(href: String, etag: String?) = 412
        override fun setColor(calendar: String, color: String) = 200
    }

    private val account = MemoryAccount().also {
        it.address = home
        it.user = "alex"
        it.password = "made-up-password-1"
        it.home = home
    }

    @Test
    fun theFirstSyncMovesTheStoreOnOncePerBatchNotOncePerEvent() = runBlocking {
        val items = (1..250).associate { n -> "${work}event-$n.ics" to ("\"e$n\"" to ics("event-$n", "Event $n", 1 + n % 28)) }.toMutableMap()
        val server = Server(items)
        val store = MemoryCalendarStore()
        val engine = SyncEngine(store, account, client = { server })
        val before = store.revision.value
        assertEquals(250, engine.sync().pulled)
        assertEquals(250, store.everything().size)
        assertTrue(server.multigets.all { it <= 100 })
        val moves = store.revision.value - before
        // The calendar listed and saved (2), and three batches of up to 100: it was 252, one per event.
        assertTrue("the store moved on $moves times", moves <= 6)
    }

    /** Every half hour and each time the app is opened: the views, widgets and reminders read again only for news. */
    @Test
    fun aSyncThatFindsNothingNewLeavesTheStoreAsItWas() = runBlocking {
        val server = Server((1..3).associate { n -> "${work}event-$n.ics" to ("\"e$n\"" to ics("event-$n", "Event $n", n)) }.toMutableMap())
        val store = MemoryCalendarStore()
        val engine = SyncEngine(store, account, client = { server })
        assertEquals(3, engine.sync().pulled)
        val before = store.revision.value
        assertEquals(0, engine.sync().pulled)
        assertEquals(before, store.revision.value)
    }

    @Test
    fun aChangeHereStillWinsOverTheServersCopyInItsBatch() = runBlocking {
        val items = (1..3).associate { n -> "${work}event-$n.ics" to ("\"e$n\"" to ics("event-$n", "Event $n", n)) }.toMutableMap()
        val store = MemoryCalendarStore()
        store.putCalendar(CalendarEntity(work, CalendarEntity.CALDAV, "Work", 0, ctag = "ctag-1", syncToken = "t1"))
        for ((href, v) in items) store.putRaw(ResourceEntity.indexed(ResourceEntity("row-" + href.substringAfterLast('/'), work, href, ResourceEntity.keyOf(href), v.first, v.second)))
        // The second is changed here, and the server refuses it (someone else changed it first).
        val second = store.resource("row-event-2.ics")!!
        store.saveLocal(second.copy(ics = second.ics.replace("SUMMARY:Event 2", "SUMMARY:Event 2 (mine)")))
        // Meanwhile all three changed on the server.
        for (n in 1..3) items["${work}event-$n.ics"] = "\"f$n\"" to ics("event-$n", "Event $n (theirs)", n)
        val report = SyncEngine(store, account, client = { Server(items) }).sync()
        assertEquals(1, report.problems)
        assertEquals(2, report.pulled)
        val titles = store.everything().associate { it.id to it.title }
        assertEquals("Event 1 (theirs)", titles["row-event-1.ics"])
        assertEquals("Event 2 (mine)", titles["row-event-2.ics"])
        assertEquals("Event 3 (theirs)", titles["row-event-3.ics"])
    }
}
