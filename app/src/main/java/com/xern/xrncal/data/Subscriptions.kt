package com.xern.xrncal.data

import com.xern.xrncal.domain.Feeds
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * A feed that couldn't be fetched: [status] is the HTTP answer, 0 when it couldn't be reached (then
 * it is tried again at the next sync; an answer waits until it is due again). [message] is the
 * line Accounts shows. The link itself is never in it: a private feed's address is its password.
 */
class FeedFailure(val status: Int, message: String) : IOException(message)

/** A feed's [text], and what its host called that copy ([mark], null when it said nothing), to ask later only for a newer one. */
data class FeedCopy(val text: String, val mark: String? = null)

/**
 * Fetches a feed; [OkFeeds] over HTTP, a map in the tests. Null: the host says it is still the copy
 * it called [mark]. Throws [FeedFailure].
 */
fun interface FeedClient {
    fun get(url: String, mark: String?): FeedCopy?
}

/** A feed over OkHttp: https only, never redirected to http, at most [Feeds.MAX_BYTES], and a calendar or refused. */
class OkFeeds(client: OkHttpClient? = null) : FeedClient {
    private val http = client ?: OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    override fun get(url: String, mark: String?): FeedCopy? {
        val req = Request.Builder().url(url).header("Accept", "text/calendar, */*;q=0.5").apply {
            val (etag, modified) = mark?.split('\n')?.takeIf { it.size == 2 } ?: return@apply
            if (etag.isNotEmpty()) header("If-None-Match", etag)
            if (modified.isNotEmpty()) header("If-Modified-Since", modified)
        }.build()
        val reply = try {
            http.newCall(req).execute()
        } catch (e: IOException) {
            throw FeedFailure(0, "Not reachable")
        }
        reply.use { r ->
            if (r.code == 304 && mark != null) return null
            if (!r.isSuccessful) throw FeedFailure(r.code, "Answered ${r.code}")
            val body = r.body ?: throw FeedFailure(r.code, NOT_CALENDAR)
            if (body.contentLength() > Feeds.MAX_BYTES) throw FeedFailure(r.code, TOO_LARGE)
            val text = try {
                val source = body.source()
                // Read under the cap: the feed's server is anyone's.
                if (source.request(Feeds.MAX_BYTES + 1L)) throw FeedFailure(r.code, TOO_LARGE)
                source.buffer.readString(body.contentType()?.charset() ?: Charsets.UTF_8)
            } catch (e: FeedFailure) {
                throw e
            } catch (e: IOException) {
                throw FeedFailure(0, "Not reachable")
            }
            if (!text.contains("BEGIN:VCALENDAR", ignoreCase = true)) throw FeedFailure(r.code, NOT_CALENDAR)
            val (etag, modified) = listOf("ETag", "Last-Modified").map { r.header(it).orEmpty().takeIf(::sendable).orEmpty() }
            return FeedCopy(text, if (etag.isEmpty() && modified.isEmpty()) null else "$etag\n$modified")
        }
    }

    /** Whether a host's own header can be sent back to it: OkHttp refuses to send some of what it takes. */
    private fun sendable(value: String) = value.length <= 1000 && value.all { it in ' '..'~' }

    companion object {
        const val NOT_CALENDAR = "Not a calendar"
        const val TOO_LARGE = "Too large"
    }
}

/** A subscription as Accounts lists it; [tooLarge]: how many of its events are left out for their size. */
data class Subscription(val id: String, val name: String, val color: Int, val host: String, val refreshedAt: Long, val error: String?, val tooLarge: Int = 0)

/**
 * The calendars subscribed to by link (docs/spec.md, "Subscriptions"), as the laptop has them: each
 * a read-only calendar, fetched when added, then again every six hours with the sync (or at once
 * on Sync now), its events replaced by the feed's whole calendar each time it changed.
 */
class Subscriptions(
    private val store: CalendarStore,
    private val zone: () -> ZoneId,
    private val clock: () -> Instant,
    private val client: FeedClient = OkFeeds(),
    private val io: CoroutineContext = Dispatchers.IO,
) {
    suspend fun list(): List<Subscription> {
        val tooLarge = store.tooLarge()
        return store.calendars().filter { it.feed }.map {
            Subscription(it.id, it.name, it.color, Feeds.host(it.feedUrl.orEmpty()), it.refreshedAt, it.lastError, tooLarge[it.id] ?: 0)
        }
    }

    suspend fun any(): Boolean = store.calendars().any { it.feed }

    /**
     * Subscribes to [link] (`webcal://`, `https://` or an address without one), named [name] or
     * the feed's own name or its host. The feed is fetched and read before anything is made, so a
     * wrong link is refused with the reason rather than leaving an empty calendar. Returns the
     * calendar's id; throws [FeedFailure] or IllegalArgumentException with the line to show.
     */
    suspend fun add(link: String, name: String = ""): String {
        val url = Feeds.normalise(link)
        val (text, mark) = withContext(io) { client.get(url, null) } ?: throw FeedFailure(304, "Answered 304")
        val id = "feed:" + UUID.randomUUID()
        val entries = Feeds.entries(text, id, zone()) ?: throw FeedFailure(200, OkFeeds.NOT_CALENDAR)
        val now = clock().toEpochMilli()
        val title = name.trim().ifEmpty { Feeds.name(text) ?: Feeds.host(url) }
        // Down as fetched only once its events are in: killed in between, it said "unchanged" for ever and stayed empty.
        store.putCalendar(CalendarEntity(id, CalendarEntity.FEED, title, Feeds.COLOR, readOnly = true, sortKey = "%013d".format(now), feedUrl = url))
        store.replaceFeed(id, rows(id, entries))
        store.calendar(id)?.let { store.putCalendar(it.copy(ctag = Feeds.hash(text), syncToken = mark, refreshedAt = now)) }
        return id
    }

    suspend fun remove(id: String) {
        if (store.calendar(id)?.feed == true) store.removeCalendar(id)
    }

    /**
     * Fetches [id]'s feed again: an unchanged one (the usual case) costs one request and no change
     * to its events, and no download from a host that says it is unchanged. [whole] downloads it
     * whatever its host says (the row's Refresh, for a host that is wrong about it). Returns how many
     * events it now holds when they changed, else 0. A failure is kept on the calendar for Accounts
     * and thrown; the events stay as they were.
     */
    suspend fun refresh(id: String, whole: Boolean = false): Int {
        val cal = store.calendar(id)?.takeIf { it.feed } ?: return 0
        val url = cal.feedUrl ?: return 0
        val now = clock().toEpochMilli()
        try {
            val copy = withContext(io) { client.get(url, if (whole) null else cal.syncToken) }
            if (copy == null) {
                store.calendar(id)?.let { store.putCalendar(it.copy(refreshedAt = now, lastError = null)) }
                return 0
            }
            val (text, mark) = copy
            val hash = Feeds.hash(text)
            if (hash == cal.ctag) {
                store.calendar(id)?.let { store.putCalendar(it.copy(syncToken = mark, refreshedAt = now, lastError = null)) }
                return 0
            }
            val entries = Feeds.entries(text, id, zone()) ?: throw FeedFailure(200, OkFeeds.NOT_CALENDAR)
            // Unsubscribed while it was being fetched: nothing to put back (checked in the write's own step).
            if (!store.replaceFeed(id, rows(id, entries))) return 0
            store.calendar(id)?.let { store.putCalendar(it.copy(ctag = hash, syncToken = mark, refreshedAt = now, lastError = null)) }
            return entries.size
        } catch (e: CancellationException) {
            throw e
        } catch (e: FeedFailure) {
            // An answer (a 404, a page that isn't a calendar) waits until the feed is due again,
            // so a dead link isn't asked at every sync; one not reached is tried at the next.
            store.calendar(id)?.let { store.putCalendar(it.copy(refreshedAt = if (e.status == 0) it.refreshedAt else now, lastError = e.message)) }
            throw e
        }
    }

    /**
     * Fetches the feeds due ([Feeds.REFRESH_MS] after their last fetch), or every one with [all]
     * (Sync now). One failing doesn't stop the rest. Returns whether any feed's events changed.
     */
    suspend fun refreshDue(all: Boolean = false): Boolean {
        val now = clock().toEpochMilli()
        var changed = false
        for (c in store.calendars().filter { it.feed && (all || Feeds.due(it.refreshedAt, now) && !resting(it.id, now)) }) {
            try {
                if (refresh(c.id) > 0) changed = true
                synchronized(unreached) { unreached.remove(c.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Kept on the calendar by refresh; shown in Accounts. One not reached rests a while.
                if (e is FeedFailure && e.status == 0) synchronized(unreached) { unreached[c.id] = now }
                else synchronized(unreached) { unreached.remove(c.id) }
            }
        }
        return changed
    }

    /**
     * When each feed that couldn't be reached was last tried. Its fetched time stays as it was
     * (Accounts shows it), so it stays due; without this, a host that is down was tried again at
     * every sync, each edit's included, a 15-second connect each time. Kept while the app runs.
     */
    private val unreached = HashMap<String, Long>()

    /** Whether [id] was not reached less than [RETRY_MS] before [now]; Sync now asks it anyway. */
    private fun resting(id: String, now: Long): Boolean = synchronized(unreached) { unreached[id]?.let { now - it < RETRY_MS } ?: false }

    companion object {
        /** How long a feed that couldn't be reached waits before the sync tries it again. */
        const val RETRY_MS = 30 * 60 * 1000L
    }

    private fun rows(calendarId: String, entries: List<Feeds.Entry>) =
        entries.map { ResourceEntity.indexed(ResourceEntity(it.id, calendarId, ics = it.ics)) }
}
