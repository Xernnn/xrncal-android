package com.xern.xrncal

import android.database.sqlite.SQLiteDatabase
import com.xern.xrncal.data.CalendarDatabase
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.RoomCalendarStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The phone's database as 1.2.4 left it (schema 2, from Room's own export) opened by this version:
 * the calendars and events stay, and the calendars take a subscription's link and last fetch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DatabaseMigrationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    /** An empty database made exactly as schema [version] says, with Room's own identity. */
    private fun makeVersion(file: File, version: Int) {
        val schema = JSONObject(File("schemas/com.xern.xrncal.data.CalendarDatabase/$version.json").readText()).getJSONObject("database")
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = e.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL("INSERT INTO calendars (id, account, name, color, readOnly, shown, ctag, syncToken, sortKey, lastError, colorState) VALUES ('https://dav.example/alex/work/', 'caldav', 'Work', -13388315, 0, 1, 'c1', 't1', '000', NULL, 0)")
            db.execSQL(
                "INSERT INTO resources (id, calendarId, href, hrefKey, etag, ics, uid, title, rangeStart, rangeEnd, recurring, search, dirty, deleted, problem, serverIcs, serverEtag, keepMine, version) " +
                    "VALUES ('r1', 'https://dav.example/alex/work/', 'https://dav.example/alex/work/standup.ics', '/alex/work/standup.ics', '\"e1\"', 'BEGIN:VCALENDAR', 'standup', 'Standup', 0, 1, 0, 'standup', 0, 0, NULL, NULL, NULL, 0, 3)",
            )
            db.version = version
        }
    }

    @Test
    fun aVersion2DatabaseKeepsEverythingAndTakesSubscriptions() = runBlocking {
        val file = context.getDatabasePath("calendar.db")
        makeVersion(file, 2)
        val db = CalendarDatabase.open(context)
        try {
            val store = RoomCalendarStore(db)
            val work = store.calendars().single()
            assertEquals("Work", work.name)
            assertNull(work.feedUrl)
            assertEquals(0L, work.refreshedAt)
            assertEquals("Standup", store.inCalendar(work.id).single().title)
            // A subscription kept and read back, and its events replaced in one step.
            store.putCalendar(CalendarEntity("feed:1", CalendarEntity.FEED, "Made-up FC", 0, readOnly = true, ctag = "hash", feedUrl = "https://fixtures.example.com/team.ics", refreshedAt = 42))
            val feed = store.calendar("feed:1")!!
            assertEquals("https://fixtures.example.com/team.ics", feed.feedUrl)
            assertEquals(42L, feed.refreshedAt)
            store.replaceFeed("feed:1", listOf(ResourceEntity("feed-a", "feed:1", ics = "x"), ResourceEntity("feed-b", "feed:1", ics = "y")))
            store.replaceFeed("feed:1", listOf(ResourceEntity("feed-b", "feed:1", ics = "z")))
            assertEquals(listOf("z"), store.inCalendar("feed:1").map { it.ics })
            // The account's events are untouched.
            assertEquals(1, store.inCalendar(work.id).size)
        } finally {
            db.close()
        }
    }
}
