package com.xern.xrncal.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.withTransaction
import com.xern.xrncal.domain.ResourceIndex
import java.net.URI
import java.net.URLDecoder
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.utf8Size

/**
 * A calendar: a CalDAV collection (its URL is its id), the phone's own, or a subscription to a
 * published .ics feed ([FEED], read-only, refreshed from [feedUrl]).
 */
@Entity(tableName = "calendars")
data class CalendarEntity(
    @PrimaryKey val id: String,
    /** [CALDAV] or [LOCAL]. */
    val account: String,
    val name: String,
    val color: Int,
    val readOnly: Boolean = false,
    /** The drawer's switch. */
    val shown: Boolean = true,
    val ctag: String? = null,
    /**
     * The last sync-token; [NO_SYNC_COLLECTION] when the server can't do sync-collection. A
     * subscription's: what its host called the last copy fetched ([FeedCopy.mark]).
     */
    val syncToken: String? = null,
    val sortKey: String = "",
    val lastError: String? = null,
    /**
     * Whose [color] this is: the server's ([COLOR_SERVER], taken at every sync), one picked here to
     * be written to the server ([COLOR_TO_SEND]), or one the server refused, kept here only
     * ([COLOR_HERE]).
     */
    @androidx.room.ColumnInfo(defaultValue = "0") val colorState: Int = COLOR_SERVER,
    /** A subscription's link (its [ctag] is the hash of the last copy fetched). */
    val feedUrl: String? = null,
    /** When a subscription was last fetched, in epoch milliseconds; 0 for never. */
    @androidx.room.ColumnInfo(defaultValue = "0") val refreshedAt: Long = 0,
) {
    val local: Boolean get() = account == LOCAL
    val feed: Boolean get() = account == FEED

    companion object {
        const val CALDAV = "caldav"
        const val LOCAL = "local"
        const val FEED = "feed"
        const val NO_SYNC_COLLECTION = "-"
        const val COLOR_SERVER = 0
        const val COLOR_TO_SEND = 1
        const val COLOR_HERE = 2
    }
}

/**
 * One calendar object resource: its text, where the server keeps it, and what the screens and the
 * sync need to know of it without reading the text.
 */
@Entity(
    tableName = "resources",
    indices = [Index("calendarId"), Index("hrefKey"), Index("dirty"), Index("calendarId", "rangeStart", "rangeEnd")],
)
data class ResourceEntity(
    @PrimaryKey val id: String,
    val calendarId: String,
    /** Where the server has it, as the server lists it (or as it was sent); null until it is. */
    val href: String? = null,
    /** [href]'s path, percent-escapes undone, which is what two spellings of one address share. */
    val hrefKey: String? = null,
    val etag: String? = null,
    val ics: String,
    val uid: String = "",
    val title: String = "",
    val rangeStart: Long = Long.MIN_VALUE,
    val rangeEnd: Long = Long.MAX_VALUE,
    val recurring: Boolean = false,
    val search: String = "",
    /** Changed here and not yet on the server. */
    val dirty: Boolean = false,
    /** Deleted here; the server's copy is still to be deleted. */
    val deleted: Boolean = false,
    /** Why it can't be sent: [CONFLICT], [GONE], or what the server refused it with. */
    val problem: String? = null,
    /** The server's version when [problem] is a conflict. */
    val serverIcs: String? = null,
    val serverEtag: String? = null,
    /** The owner chose this version over the server's: sent without a precondition. */
    val keepMine: Boolean = false,
    /** Counts changes made here, so a push only marks done what it actually sent. */
    val version: Long = 0,
) {
    /** Whether Android can read this row back: see [ROW_BYTES]. */
    val fits: Boolean
        get() {
            val texts = listOfNotNull(ics, serverIcs, search, title, uid)
            // Three bytes a letter at most, so nearly every one is told without counting.
            return texts.sumOf { it.length * 3L } <= ROW_BYTES || texts.sumOf { it.utf8Size() } <= ROW_BYTES
        }

    /**
     * This row as it can be kept. Of one too large the server's address and version stay, so it isn't
     * downloaded again at every sync and is read again once it changes there, and nothing is shown of it
     * but its count ([CalendarStore.tooLarge], which knows it by [NEVER]).
     */
    fun fitting(): ResourceEntity = when {
        fits -> this
        serverIcs != null -> copy(serverIcs = null).fitting()
        dirty -> throw IllegalArgumentException("event too large")
        else -> copy(ics = "", title = "", search = "", recurring = false, rangeStart = NEVER, rangeEnd = Long.MIN_VALUE)
    }

    companion object {
        /**
         * Android hands rows over in a window of two megabytes, and one that doesn't fit fails the
         * whole read: an event with a photo in its text stopped every view, the widgets and the
         * reminders, at each start.
         */
        const val ROW_BYTES = 1_900_000L

        /** The start of the span of an event too large to keep: no date is in it, and no other row's starts there. */
        const val NEVER = Long.MAX_VALUE

        const val CONFLICT = "conflict"
        const val GONE = "gone"

        fun keyOf(href: String?): String? = href?.let {
            val path = runCatching { URI(it).rawPath }.getOrNull() ?: it
            runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)
        }

        /** [r] with the columns worked out from its text again. */
        fun indexed(r: ResourceEntity): ResourceEntity {
            val i = ResourceIndex.of(r.ics)
            return r.copy(uid = i.uid, title = i.title, rangeStart = i.rangeStart, rangeEnd = i.rangeEnd, recurring = i.recurring, search = i.search)
        }

        fun newId(): String = UUID.randomUUID().toString()
    }
}

@Dao
interface CalendarDao {
    @Query("SELECT * FROM calendars ORDER BY account, sortKey, name")
    suspend fun all(): List<CalendarEntity>

    @Query("SELECT * FROM calendars WHERE id = :id")
    suspend fun get(id: String): CalendarEntity?

    @Upsert
    suspend fun put(c: CalendarEntity)

    @Query("DELETE FROM calendars WHERE id = :id")
    suspend fun delete(id: String)
}

/** What the sync compares with the server's list: a resource's address and version, without its text. */
data class Stored(val href: String?, val hrefKey: String, val etag: String?)

/** What a server's copy may take the place of ([CalendarStore.applyServer]), without its text. */
data class Known(val id: String, val href: String?, val hrefKey: String?, val uid: String, val dirty: Boolean, val problem: String?, val version: Long)

/** Which calendar has which event, without the events. */
data class HeldUid(val calendarId: String, val uid: String, val deleted: Boolean)

/** How many events of a calendar are too large to keep ([ResourceEntity.fitting]). */
data class TooLarge(val calendarId: String, val count: Int)

@Dao
interface ResourceDao {
    @Query("SELECT * FROM resources WHERE id = :id")
    suspend fun get(id: String): ResourceEntity?

    // The plus keeps SQLite off the calendar's index, by which it read the calendar through.
    @Query("SELECT * FROM resources WHERE +calendarId = :calendarId AND hrefKey = :key LIMIT 1")
    suspend fun byHrefKey(calendarId: String, key: String): ResourceEntity?

    @Query("SELECT * FROM resources WHERE calendarId = :calendarId AND uid = :uid AND uid != '' ORDER BY dirty LIMIT 1")
    suspend fun byUid(calendarId: String, uid: String): ResourceEntity?

    @Query("SELECT * FROM resources WHERE calendarId = :calendarId")
    suspend fun inCalendar(calendarId: String): List<ResourceEntity>

    @Query("SELECT href, hrefKey, etag FROM resources WHERE calendarId = :calendarId AND hrefKey IS NOT NULL")
    suspend fun stored(calendarId: String): List<Stored>

    @Query("SELECT id, href, hrefKey, uid, dirty, problem, version FROM resources WHERE calendarId = :calendarId AND (hrefKey IN (:keys) OR (uid IN (:uids) AND uid != '')) ORDER BY dirty")
    suspend fun known(calendarId: String, keys: List<String>, uids: List<String>): List<Known>

    @Query("SELECT calendarId, uid, deleted FROM resources")
    suspend fun uids(): List<HeldUid>

    // The index on the span answers it alone: no event's text is read.
    @Query("SELECT calendarId, COUNT(*) AS count FROM resources WHERE rangeStart = :start GROUP BY calendarId")
    suspend fun tooLarge(start: Long): List<TooLarge>

    @Query("SELECT * FROM resources WHERE calendarId = :calendarId AND dirty = 1")
    suspend fun dirty(calendarId: String): List<ResourceEntity>

    @Query("SELECT * FROM resources WHERE deleted = 0 AND calendarId IN (:calendars) AND rangeStart < :to AND rangeEnd > :from")
    suspend fun inRange(calendars: List<String>, from: Long, to: Long): List<ResourceEntity>

    @Query("SELECT * FROM resources WHERE deleted = 0 AND calendarId IN (:calendars) AND search LIKE '%' || :word || '%'")
    suspend fun matching(calendars: List<String>, word: String): List<ResourceEntity>

    @Query("SELECT * FROM resources WHERE problem IS NOT NULL")
    suspend fun withProblems(): List<ResourceEntity>

    @Query("SELECT * FROM resources WHERE deleted = 0 AND calendarId IN (:calendars) AND rangeEnd >= :since")
    suspend fun live(calendars: List<String>, since: Long): List<ResourceEntity>

    @Upsert
    suspend fun put(r: ResourceEntity)

    @Query("DELETE FROM resources WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM resources WHERE calendarId = :calendarId")
    suspend fun deleteCalendar(calendarId: String)
}

@Database(entities = [CalendarEntity::class, ResourceEntity::class], version = 3, exportSchema = true)
abstract class CalendarDatabase : RoomDatabase() {
    abstract fun calendars(): CalendarDao
    abstract fun resources(): ResourceDao

    companion object {
        /** 2: a calendar's colour can be picked here and sent to the server (phase 2). */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE calendars ADD COLUMN colorState INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 3: calendars subscribed to by link: the link and when it was last fetched. */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE calendars ADD COLUMN feedUrl TEXT")
                db.execSQL("ALTER TABLE calendars ADD COLUMN refreshedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun open(context: Context): CalendarDatabase =
            Room.databaseBuilder(context, CalendarDatabase::class.java, "calendar.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
    }
}

/**
 * Where calendars and resources are kept: Room on the phone, memory in the tests. The changes the
 * sync makes check, in the same step, what the owner did meanwhile: a push marks done only the
 * version it sent, and a pull never writes over a change not yet sent.
 */
abstract class CalendarStore {
    private val _revision = MutableStateFlow(0L)

    /** Moves on with every change, so the screens read again. */
    val revision: StateFlow<Long> = _revision

    protected fun changed() {
        _revision.value++
    }

    abstract suspend fun calendars(): List<CalendarEntity>
    abstract suspend fun calendar(id: String): CalendarEntity?
    abstract suspend fun putCalendar(c: CalendarEntity)

    /** A calendar gone, with everything in it. */
    abstract suspend fun removeCalendar(id: String)

    abstract suspend fun resource(id: String): ResourceEntity?
    abstract suspend fun inCalendar(calendarId: String): List<ResourceEntity>

    /** The resources of [calendarId] the server has an address for: a calendar's text is megabytes, and the sync only compares ETags. */
    abstract suspend fun stored(calendarId: String): List<Stored>
    abstract suspend fun uids(): List<HeldUid>

    /** How many events of each calendar are left out for their size; none for a calendar without any. */
    abstract suspend fun tooLarge(): Map<String, Int>
    abstract suspend fun dirty(calendarId: String): List<ResourceEntity>
    abstract suspend fun inRange(calendars: List<String>, from: Long, to: Long): List<ResourceEntity>
    abstract suspend fun matching(calendars: List<String>, word: String): List<ResourceEntity>
    /** The resources of [calendars] not deleted here with a date at or after [since] (a series running on has). */
    abstract suspend fun live(calendars: List<String>, since: Long): List<ResourceEntity>
    abstract suspend fun withProblems(): List<ResourceEntity>

    /** The event [uid] in each calendar that has it, what was deleted here left out. */
    suspend fun withUid(uid: String): List<ResourceEntity> {
        val ids = calendars().map { it.id }
        return atomically { ids.mapNotNull { byUid(it, uid) } }.filter { !it.deleted }
    }

    protected abstract suspend fun <T> atomically(block: suspend Ops.() -> T): T

    /** The few reads and writes a step is made of. */
    protected interface Ops {
        suspend fun get(id: String): ResourceEntity?
        suspend fun byHrefKey(calendarId: String, key: String): ResourceEntity?
        suspend fun byUid(calendarId: String, uid: String): ResourceEntity?
        /** The rows of [calendarId] at one of [keys] or with one of [uids], those not changed here first. */
        suspend fun known(calendarId: String, keys: List<String>, uids: List<String>): List<Known>
        suspend fun put(r: ResourceEntity)
        suspend fun delete(id: String)
        /** Every resource of [calendarId] gone. */
        suspend fun clear(calendarId: String)
        suspend fun hasCalendar(id: String): Boolean
    }

    /** A change made here: kept, and marked to be sent. */
    suspend fun saveLocal(r: ResourceEntity): ResourceEntity = saveLocal(listOf(r)).single()

    /** Several made at once (an import), in one step: the screens read again once for the lot. */
    suspend fun saveLocal(all: List<ResourceEntity>): List<ResourceEntity> {
        if (all.isEmpty()) return emptyList()
        val indexed = all.map(ResourceEntity::indexed)
        return atomically {
            indexed.map { r -> r.copy(dirty = true, version = (get(r.id)?.version ?: r.version) + 1).also { put(it) } }
        }.also { changed() }
    }

    /** Deleted here: a resource never sent just goes; one on the server waits to be deleted there. */
    suspend fun deleteLocal(id: String) {
        atomically {
            val r = get(id) ?: return@atomically
            if (r.href == null) delete(id) else put(r.copy(deleted = true, dirty = true, version = r.version + 1))
        }
        changed()
    }

    /** A PUT went through: done, if nothing changed here since [sent]. */
    suspend fun pushed(sent: ResourceEntity, href: String, etag: String?) {
        atomically {
            val now = get(sent.id) ?: return@atomically
            val same = now.version == sent.version
            put(now.copy(href = href, hrefKey = ResourceEntity.keyOf(href), etag = etag, dirty = !same, problem = if (same) null else now.problem, serverIcs = if (same) null else now.serverIcs, keepMine = if (same) false else now.keepMine))
        }
        changed()
    }

    /**
     * A DELETE went through (or the server had nothing there). Put back meanwhile (Undo while the
     * DELETE was on its way), the resource stays, to be made again: its address and ETag are gone.
     */
    suspend fun pushedDelete(sent: ResourceEntity) {
        atomically {
            val now = get(sent.id) ?: return@atomically
            if (now.deleted) delete(sent.id) else if (now.href != null) put(now.copy(href = null, hrefKey = null, etag = null))
        }
        changed()
    }

    /** The server refused a change, or someone else changed it first: kept here, and shown. */
    suspend fun flag(id: String, problem: String, serverIcs: String? = null, serverEtag: String? = null) {
        atomically {
            val now = get(id) ?: return@atomically
            put(now.copy(problem = problem, serverIcs = serverIcs ?: now.serverIcs, serverEtag = serverEtag ?: now.serverEtag, keepMine = false))
        }
        changed()
    }

    /**
     * The server's copy of [href] in [calendarId]: taken, unless the resource was changed here and
     * not yet sent (the push decides about that one). Returns whether it was taken.
     */
    suspend fun applyServer(calendarId: String, href: String, etag: String?, ics: String): Boolean =
        applyServer(calendarId, listOf(DavItem(href, etag, ics))) == 1

    /**
     * The server's copies of [items] (each with its text) in [calendarId], in one step, as
     * [applyServer] takes one: the screens read again once for the lot. One step per event made
     * them read again thousands of times during a first sync. Returns how many were taken.
     */
    suspend fun applyServer(calendarId: String, items: List<DavItem>): Int {
        val fresh = items.mapNotNull { item ->
            val ics = item.ics ?: return@mapNotNull null
            ResourceEntity.indexed(ResourceEntity(ResourceEntity.newId(), calendarId, item.href, ResourceEntity.keyOf(item.href)!!, item.etag, ics))
        }
        if (fresh.isEmpty()) return 0
        val taken = atomically {
            // Read once for them all: no index finds a UID, so each event of a first sync read
            // the calendar through, twice.
            val byKey = HashMap<String, Known>()
            val byUid = HashMap<String, Known>()
            for (k in known(calendarId, fresh.map { it.hrefKey!! }, fresh.map { it.uid })) {
                k.hrefKey?.let { byKey.putIfAbsent(it, k) }
                if (k.uid.isNotEmpty()) byUid.putIfAbsent(k.uid, k)
            }
            var n = 0
            for (f in fresh) {
                val key = f.hrefKey!!
                val known = byKey[key] ?: byUid[f.uid]?.takeIf { it.href == null || it.hrefKey == key }
                if (known != null && (known.dirty || known.problem != null)) continue
                val row = if (known == null) f else f.copy(id = known.id, version = known.version)
                put(row)
                n++
                val now = Known(row.id, row.href, row.hrefKey, row.uid, dirty = false, problem = null, version = row.version)
                byKey[key] = now
                if (row.uid.isNotEmpty()) byUid[row.uid] = now
            }
            n
        }
        if (taken > 0) changed()
        return taken
    }

    /** [href] is gone from the server: gone here too, unless it was changed here (then a conflict). */
    suspend fun removeGone(calendarId: String, href: String) = removeGone(calendarId, listOf(href))

    /** [hrefs] are gone from the server, each as [removeGone] takes one, in one step. */
    suspend fun removeGone(calendarId: String, hrefs: List<String>) {
        if (hrefs.isEmpty()) return
        atomically {
            for (href in hrefs) {
                val known = byHrefKey(calendarId, ResourceEntity.keyOf(href)!!) ?: continue
                when {
                    known.deleted -> delete(known.id)
                    known.dirty -> put(known.copy(problem = ResourceEntity.GONE, serverIcs = null, serverEtag = null))
                    else -> delete(known.id)
                }
            }
        }
        changed()
    }

    /** "Keep mine": sent again without a precondition (or made again, for one gone from the server). */
    suspend fun keepMine(id: String) {
        atomically {
            val r = get(id) ?: return@atomically
            val gone = r.problem == ResourceEntity.GONE
            put(r.copy(problem = null, keepMine = !gone, dirty = true, href = if (gone) null else r.href, hrefKey = if (gone) null else r.hrefKey, etag = if (gone) null else r.etag, version = r.version + 1))
        }
        changed()
    }

    /** "Keep theirs": the server's copy (or nothing, for one gone from the server or deleted here). */
    suspend fun keepTheirs(id: String, ics: String?, etag: String?) {
        atomically {
            val r = get(id) ?: return@atomically
            if (ics == null || r.problem == ResourceEntity.GONE) delete(id)
            else put(ResourceEntity.indexed(r.copy(ics = ics, etag = etag, dirty = false, deleted = false, problem = null, serverIcs = null, serverEtag = null, keepMine = false, version = r.version + 1)))
        }
        changed()
    }

    /**
     * A subscription's events, replaced by what its feed holds now ([rows], each under the id its
     * UID gives it), in one step: the views read once, and never see the calendar half empty.
     */
    open suspend fun replaceFeed(calendarId: String, rows: List<ResourceEntity>): Boolean {
        // Removed while its feed was being fetched: its rows would stay behind under no calendar,
        // never shown and never cleared. Looked at in the same step as the write, so a remove
        // can't come between.
        val written = atomically {
            if (!hasCalendar(calendarId)) return@atomically false
            clear(calendarId)
            for (r in rows) put(r)
            true
        }
        if (written) changed()
        return written
    }

    /** A resource made here by the sync, as it is (for tests and the local calendar's first start). */
    suspend fun putRaw(r: ResourceEntity) {
        atomically { put(r) }
        changed()
    }
}

class RoomCalendarStore(private val db: CalendarDatabase) : CalendarStore() {
    private val cal = db.calendars()
    private val res = db.resources()

    override suspend fun calendars() = cal.all()
    override suspend fun calendar(id: String) = cal.get(id)
    override suspend fun putCalendar(c: CalendarEntity) {
        cal.put(c)
        changed()
    }

    override suspend fun removeCalendar(id: String) {
        db.withTransaction {
            res.deleteCalendar(id)
            cal.delete(id)
        }
        changed()
    }

    override suspend fun resource(id: String) = res.get(id)
    override suspend fun inCalendar(calendarId: String) = res.inCalendar(calendarId)
    override suspend fun stored(calendarId: String) = res.stored(calendarId)
    override suspend fun uids() = res.uids()
    override suspend fun tooLarge() = res.tooLarge(ResourceEntity.NEVER).associate { it.calendarId to it.count }
    override suspend fun dirty(calendarId: String) = res.dirty(calendarId)
    override suspend fun inRange(calendars: List<String>, from: Long, to: Long) = if (calendars.isEmpty()) emptyList() else res.inRange(calendars, from, to)
    override suspend fun matching(calendars: List<String>, word: String) = if (calendars.isEmpty()) emptyList() else res.matching(calendars, word)
    override suspend fun live(calendars: List<String>, since: Long) = if (calendars.isEmpty()) emptyList() else res.live(calendars, since)
    override suspend fun withProblems() = res.withProblems()

    private val ops = object : Ops {
        override suspend fun get(id: String) = res.get(id)
        override suspend fun byHrefKey(calendarId: String, key: String) = res.byHrefKey(calendarId, key)
        override suspend fun byUid(calendarId: String, uid: String) = res.byUid(calendarId, uid)
        override suspend fun known(calendarId: String, keys: List<String>, uids: List<String>) = res.known(calendarId, keys, uids)
        override suspend fun put(r: ResourceEntity) = res.put(r.fitting())
        override suspend fun delete(id: String) = res.delete(id)
        override suspend fun clear(calendarId: String) = res.deleteCalendar(calendarId)
        override suspend fun hasCalendar(id: String) = cal.get(id) != null
    }

    override suspend fun <T> atomically(block: suspend Ops.() -> T): T = db.withTransaction { ops.block() }
}

/**
 * The store in memory, for the JVM tests. As with Room, a step asked by a cancelled coroutine is
 * refused with a CancellationException.
 */
open class MemoryCalendarStore : CalendarStore() {
    private val mutex = Mutex()
    private val cals = LinkedHashMap<String, CalendarEntity>()
    private val rows = LinkedHashMap<String, ResourceEntity>()

    override suspend fun calendars() = mutex.withLock { cals.values.sortedWith(compareBy({ it.account }, { it.sortKey }, { it.name })) }
    override suspend fun calendar(id: String) = mutex.withLock { cals[id] }
    override suspend fun putCalendar(c: CalendarEntity) {
        mutex.withLock { cals[c.id] = c }
        changed()
    }

    override suspend fun removeCalendar(id: String) {
        mutex.withLock {
            cals.remove(id)
            rows.values.removeAll { it.calendarId == id }
        }
        changed()
    }

    override suspend fun resource(id: String) = mutex.withLock { rows[id] }
    override suspend fun inCalendar(calendarId: String) = mutex.withLock { rows.values.filter { it.calendarId == calendarId } }
    override suspend fun stored(calendarId: String) = mutex.withLock { rows.values.filter { it.calendarId == calendarId && it.hrefKey != null }.map { Stored(it.href, it.hrefKey!!, it.etag) } }
    override suspend fun uids() = mutex.withLock { rows.values.map { HeldUid(it.calendarId, it.uid, it.deleted) } }
    override suspend fun tooLarge() = mutex.withLock { rows.values.filter { it.rangeStart == ResourceEntity.NEVER }.groupingBy { it.calendarId }.eachCount() }
    override suspend fun dirty(calendarId: String) = mutex.withLock { rows.values.filter { it.calendarId == calendarId && it.dirty } }
    override suspend fun inRange(calendars: List<String>, from: Long, to: Long) =
        mutex.withLock { rows.values.filter { !it.deleted && it.calendarId in calendars && it.rangeStart < to && it.rangeEnd > from } }
    override suspend fun matching(calendars: List<String>, word: String) =
        mutex.withLock { rows.values.filter { !it.deleted && it.calendarId in calendars && it.search.contains(word) } }
    override suspend fun live(calendars: List<String>, since: Long) = mutex.withLock { rows.values.filter { !it.deleted && it.calendarId in calendars && it.rangeEnd >= since } }
    override suspend fun withProblems() = mutex.withLock { rows.values.filter { it.problem != null } }

    private val ops = object : Ops {
        override suspend fun get(id: String) = rows[id]
        override suspend fun byHrefKey(calendarId: String, key: String) = rows.values.firstOrNull { it.calendarId == calendarId && it.hrefKey == key }
        override suspend fun byUid(calendarId: String, uid: String) = rows.values.filter { it.calendarId == calendarId && it.uid == uid && uid.isNotEmpty() }.minByOrNull { if (it.dirty) 1 else 0 }
        override suspend fun known(calendarId: String, keys: List<String>, uids: List<String>) =
            rows.values.filter { it.calendarId == calendarId && (it.hrefKey in keys || (it.uid.isNotEmpty() && it.uid in uids)) }.sortedBy { if (it.dirty) 1 else 0 }
                .map { Known(it.id, it.href, it.hrefKey, it.uid, it.dirty, it.problem, it.version) }
        override suspend fun put(r: ResourceEntity) {
            rows[r.id] = r.fitting()
        }
        override suspend fun delete(id: String) {
            rows.remove(id)
        }
        override suspend fun clear(calendarId: String) {
            rows.values.removeAll { it.calendarId == calendarId }
        }
        override suspend fun hasCalendar(id: String) = id in cals
    }

    override suspend fun <T> atomically(block: suspend Ops.() -> T): T {
        currentCoroutineContext().ensureActive()
        return mutex.withLock { ops.block() }
    }

    /** Every row, for the tests. */
    suspend fun everything(): List<ResourceEntity> = mutex.withLock { rows.values.toList() }
}
