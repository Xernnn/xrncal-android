package com.xern.xrncal

import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalDav
import com.xern.xrncal.data.DavCalendar
import com.xern.xrncal.data.DavDelta
import com.xern.xrncal.data.DavItem
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryRungLog
import com.xern.xrncal.data.MemorySettings
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Test

/** Opening the app (MainActivity: onCreate starts the graph, onResume asks for a sync) syncs once. */
class ColdStartTest {
    private val home = "https://dav.example/alex/"

    /** A server that counts the syncs by their calendar listings. */
    private class Server : CalDav {
        val listings = AtomicInteger()
        override fun findHome() = error("not asked")
        override fun calendars(home: String): List<DavCalendar> {
            listings.incrementAndGet()
            return listOf(DavCalendar(home + "work/", "Work", null, "ctag-1", false))
        }
        override fun syncCollection(calendar: String, token: String?) = DavDelta("t1", emptyList(), emptyList())
        override fun etags(calendar: String) = emptyList<DavItem>()
        override fun multiget(calendar: String, hrefs: List<String>) = emptyList<DavItem>()
        override fun get(href: String): DavItem? = null
        override fun put(href: String, ics: String, etag: String?, create: Boolean): Pair<Int, String?> = 201 to "\"e1\""
        override fun delete(href: String, etag: String?) = 204
        override fun setColor(calendar: String, color: String) = 200
    }

    @Test
    fun openingTheAppSyncsOnce() {
        val server = Server()
        val graph = Graph(
            store = MemoryCalendarStore(),
            settings = MemorySettings(),
            account = MemoryAccount().also {
                it.address = home
                it.user = "alex"
                it.password = "made-up-password-1"
                it.home = home
            },
            alarms = object : AlarmScheduler {
                override fun set(at: Long) = Unit
                override fun cancel() = Unit
            },
            rungLog = MemoryRungLog(),
            zone = { ZoneId.of("Asia/Ho_Chi_Minh") },
            clock = { Instant.parse("2026-12-03T01:00:00Z") },
            client = { server },
        )
        // What MainActivity does on a cold start: onCreate, then onResume.
        graph.start()
        graph.syncSoon(0)
        val until = System.currentTimeMillis() + 10_000
        while (server.listings.get() == 0 && System.currentTimeMillis() < until) Thread.sleep(20)
        // Time enough for a second one to follow, as it did.
        Thread.sleep(1_500)
        assertEquals(1, server.listings.get())
        // The phone's own calendar is made all the same.
        assertEquals(1, kotlinx.coroutines.runBlocking { graph.store.calendars().count { it.local } })
    }
}
