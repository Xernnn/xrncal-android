package com.xern.xrncal

import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.MemoryAccount
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.OkCalDav
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.SyncEngine
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A server may cut a sync-collection answer short (RFC 6578 3.6: a 507 for the collection itself in
 * the multistatus). What it listed is then only part of what changed, so that calendar is read
 * whole, with its ETags, as a server without sync-collection is. The server here is a stand-in
 * answering OkHttp's requests itself; nothing goes on the network.
 */
class TruncatedSyncTest {
    private val base = "https://dav.example/alex/"
    private val work = base + "work/"

    /** The server's events: name to (ETag, text). */
    private val events = linkedMapOf(
        "a" to ("\"a1\"" to ics("a", "Dentist")),
        "b" to ("\"b1\"" to ics("b", "Choir")),
        "c" to ("\"c1\"" to ics("c", "Swim")),
    )

    /** What its sync-collection lists before the 507: the first event only. */
    private var listedBeforeCut = listOf("a")
    private val reports = mutableListOf<String>()

    private fun ics(uid: String, title: String) =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Laptop//EN\r\nBEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20261101T000000Z\r\n" +
            "SUMMARY:$title\r\nDTSTART:20261204T090000Z\r\nDTEND:20261204T100000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"

    private fun item(name: String, data: Boolean = false): String {
        val (etag, text) = events.getValue(name)
        val calendarData = if (data) "<C:calendar-data>${OkCalDav.escape(text)}</C:calendar-data>" else ""
        return "<D:response><D:href>/alex/work/$name.ics</D:href><D:propstat><D:prop><D:getetag>${OkCalDav.escape(etag)}</D:getetag>$calendarData</D:prop>" +
            "<D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>"
    }

    private fun multistatus(inner: String) =
        """<?xml version="1.0" encoding="utf-8"?><D:multistatus xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav" xmlns:CS="http://calendarserver.org/ns/">$inner</D:multistatus>"""

    private fun answer(req: Request): Response {
        val body = req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
        val text = when {
            req.method == "PROPFIND" -> multistatus(
                "<D:response><D:href>/alex/work/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/><C:calendar/></D:resourcetype>" +
                    "<D:displayname>Work</D:displayname><CS:getctag>ctag-2</CS:getctag></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>",
            )
            body.contains("sync-collection") -> {
                reports += "sync-collection"
                multistatus(
                    listedBeforeCut.joinToString("") { item(it) } +
                        "<D:response><D:href>/alex/work/</D:href><D:status>HTTP/1.1 507 Insufficient Storage</D:status></D:response>" +
                        "<D:sync-token>https://dav.example/sync/partial-1</D:sync-token>",
                )
            }
            body.contains("calendar-query") -> {
                reports += "calendar-query"
                multistatus(events.keys.joinToString("") { item(it) })
            }
            body.contains("calendar-multiget") -> {
                reports += "calendar-multiget"
                val asked = Regex("""/alex/work/(\w+)\.ics""").findAll(body).map { it.groupValues[1] }.toList()
                multistatus(asked.filter { it in events }.joinToString("") { item(it, data = true) })
            }
            else -> return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found").body("".toResponseBody()).build()
        }
        return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(207).message("Multi-Status")
            .body(text.toResponseBody("application/xml; charset=utf-8".toMediaType())).build()
    }

    private val http = OkHttpClient.Builder().addInterceptor { chain -> answer(chain.request()) }.build()
    private val account = MemoryAccount().also {
        it.address = base
        it.user = "alex"
        it.password = "made-up-password-1"
        it.home = base
    }
    private val store = MemoryCalendarStore()
    private val engine = SyncEngine(store, account, client = { OkCalDav(it.address, it.user, it.password, http) })

    private suspend fun titles() = store.everything().filter { !it.deleted }.map { it.title }.sorted()

    @Test
    fun aFirstListingCutShortReadsTheWholeCalendar() = runBlocking {
        engine.sync()
        assertEquals(listOf("Choir", "Dentist", "Swim"), titles())
        assertTrue(reports.toString(), "calendar-query" in reports)
        // The token of the part listed: the next sync asks what changed since then.
        assertEquals("https://dav.example/sync/partial-1", store.calendar(work)!!.syncToken)
    }

    @Test
    fun aChangeListCutShortStillTakesEveryChangeAndRemoval() = runBlocking {
        // In sync with the server as it was: a, b, c and d.
        store.putCalendar(CalendarEntity(work, CalendarEntity.CALDAV, "Work", 0, ctag = "ctag-1", syncToken = "https://dav.example/sync/1"))
        val before = events + ("d" to ("\"d1\"" to ics("d", "Old class")))
        for ((name, v) in before) {
            val href = "$work$name.ics"
            store.putRaw(ResourceEntity.indexed(ResourceEntity("row-$name", work, href, ResourceEntity.keyOf(href), v.first, v.second)))
        }
        // Since then a changed, c changed, and d went; the answer lists the change of c and stops.
        events["a"] = "\"a2\"" to ics("a", "Dentist (moved)")
        events["c"] = "\"c2\"" to ics("c", "Swim (pool 2)")
        listedBeforeCut = listOf("c")
        engine.sync()
        assertEquals(listOf("Choir", "Dentist (moved)", "Swim (pool 2)"), titles())
        assertEquals(null, store.resource("row-d"))
    }
}
