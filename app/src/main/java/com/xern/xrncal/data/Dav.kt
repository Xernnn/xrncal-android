package com.xern.xrncal.data

import com.xern.xrncal.domain.EventView
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * A failed call: [status] 0 when the server couldn't be reached. Temporary ones are tried again on
 * their own; the others need the owner (a wrong password, a wrong address).
 */
class DavFailure(val status: Int, message: String) : IOException(message) {
    val temporary: Boolean get() = status == 0 || status == 429 || status >= 500

    fun text(): String = when {
        status == 0 -> "Server not reachable"
        status == 401 -> "Wrong name or password"
        status == 403 -> "Not allowed"
        status == 404 -> "No calendars at this address"
        status >= 500 -> "Server error $status"
        else -> "Server answered $status"
    }
}

data class DavCalendar(val href: String, val name: String, val color: Int?, val ctag: String?, val readOnly: Boolean)

data class DavItem(val href: String, val etag: String?, val ics: String? = null)

/**
 * What changed in a collection since a sync-token: changed hrefs (with their ETags), removed ones,
 * the new token. [truncated]: the server cut the answer short (RFC 6578 3.6), so the lists are only
 * part of what changed.
 */
data class DavDelta(val token: String?, val changed: List<DavItem>, val removed: List<String>, val truncated: Boolean = false)

/** The calendar home: its calendars, and the event templates and dismissed reminders kept on it (null: none, or a server that keeps none). */
data class DavHome(val calendars: List<DavCalendar>, val templates: String? = null, val dismissals: String? = null)

/** What the sync engine needs of a CalDAV server; [OkCalDav] over HTTP. */
interface CalDav {
    /** The calendar home, found from the address the owner typed (RFC 6764 style). */
    fun findHome(): String

    /**
     * The calendars at [home]. Anything but a multistatus listing throws [DavFailure]: read as an
     * empty list, a 403 or 404 would remove every calendar from the phone.
     */
    fun calendars(home: String): List<DavCalendar>

    /** [calendars], with what the home itself keeps from the same answer. */
    fun listing(home: String): DavHome = DavHome(calendars(home))

    /** Keeps [text], the shared templates, on the home with PROPPATCH; returns the property's status, as [setColor] does. */
    fun setTemplates(home: String, text: String): Int = 501

    /** The dismissed reminders kept on [home], alone: nothing is listed, so it costs next to nothing. */
    fun dismissals(home: String): String? = null

    /** [setTemplates], for the dismissed reminders. */
    fun setDismissals(home: String, text: String): Int = 501

    /** Changes since [token] (null: everything); null when the server won't answer with a token. */
    fun syncCollection(calendar: String, token: String?): DavDelta?

    /** Every event resource with its ETag, no data. */
    fun etags(calendar: String): List<DavItem>

    /** The named resources with their data, in batches. */
    fun multiget(calendar: String, hrefs: List<String>): List<DavItem>

    fun get(href: String): DavItem?

    /** PUT; [etag] makes it If-Match, [create] If-None-Match: *. Returns the status and the new ETag. */
    fun put(href: String, ics: String, etag: String?, create: Boolean): Pair<Int, String?>

    fun delete(href: String, etag: String?): Int

    /**
     * Sets the calendar's colour (Apple's `calendar-color`) with PROPPATCH; returns the property's
     * status: 200 when it was taken, else what the server answered (403, 409, 424...).
     */
    fun setColor(calendar: String, color: String): Int
}

/**
 * CalDAV over OkHttp: HttpURLConnection refuses PROPFIND and REPORT. Basic auth goes only to the
 * account's own host, and never from https to http; redirects are followed by hand, the same way.
 */
class OkCalDav(address: String, private val user: String, private val password: String, client: OkHttpClient? = null) : CalDav {
    val base: String = address.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }.let { if (it.endsWith("/")) it else "$it/" }
    private val baseUri = URI(base)

    init {
        val host = baseUri.host.orEmpty()
        val local = host == "127.0.0.1" || host == "10.0.2.2" || host == "localhost"
        require(baseUri.scheme == "https" || (baseUri.scheme == "http" && local)) { "The address must start with https://" }
    }

    private val http = client ?: shared

    private val xml = "application/xml; charset=utf-8".toMediaType()
    private val calendar = "text/calendar; charset=utf-8".toMediaType()

    private fun mayCarryLogin(url: String): Boolean {
        val u = runCatching { URI(url) }.getOrNull() ?: return false
        if (baseUri.scheme == "https" && u.scheme != "https") return false
        return u.host.equals(baseUri.host, true) && (if (u.port == -1) defaultPort(u.scheme) else u.port) == (if (baseUri.port == -1) defaultPort(baseUri.scheme) else baseUri.port)
    }

    private fun defaultPort(scheme: String?) = if (scheme == "https") 443 else 80

    private class Reply(val status: Int, val body: String, val etag: String?, val location: String?, val url: String)

    private fun call(method: String, url: String, body: RequestBody? = null, headers: Map<String, String> = emptyMap(), hops: Int = 3): Reply {
        val target = url.toHttpUrlOrNull() ?: throw DavFailure(0, "bad address $url")
        val req = Request.Builder().url(target).method(method, body).apply {
            if (mayCarryLogin(url)) header("Authorization", Credentials.basic(user, password, Charsets.UTF_8))
            for ((k, v) in headers) header(k, v)
        }.build()
        val reply = try {
            http.newCall(req).execute().use { r ->
                val text = r.body?.let { b ->
                    // A calendar of thousands of events is a few MB of XML; far more is not an answer.
                    if (b.contentLength() > MAX_BYTES) throw DavFailure(r.code, "answer too large")
                    b.string()
                }.orEmpty()
                Reply(r.code, text, r.header("ETag"), r.header("Location"), url)
            }
        } catch (e: DavFailure) {
            throw e
        } catch (e: IOException) {
            throw DavFailure(0, e.toString())
        }
        if (reply.status in listOf(301, 302, 307, 308) && reply.location != null && hops > 0) {
            val next = URI(url).resolve(reply.location).toString()
            if (mayCarryLogin(next)) return call(method, next, body, headers, hops - 1)
        }
        if (reply.status == 401) throw DavFailure(401, "unauthorized")
        return reply
    }

    private fun propfind(url: String, depth: String, props: String): Reply =
        call("PROPFIND", url, PROPFIND.format(props).toRequestBody(xml), mapOf("Depth" to depth))

    private fun propHref(url: String, prop: String, element: String): String? {
        val r = propfind(url, "0", prop)
        if (r.status != 207) return null
        val doc = parse(r.body) ?: return null
        val el = doc.byName(element).firstOrNull() ?: return null
        val href = el.byName("href").firstOrNull()?.textContent?.trim() ?: return null
        return URI(r.url).resolve(href).toString()
    }

    override fun findHome(): String {
        if (calendarsAt(base, probe = true).isNotEmpty()) return base
        val principal = propHref(base, "<D:current-user-principal/>", "current-user-principal")
            ?: propHref(URI(base).resolve("/.well-known/caldav").toString(), "<D:current-user-principal/>", "current-user-principal")
            ?: throw DavFailure(404, "no principal")
        return propHref(principal, "<C:calendar-home-set/>", "calendar-home-set") ?: throw DavFailure(404, "no calendar home")
    }

    /** The calendars listed at [url]; a [probe] (discovery trying the address as typed) reads a refusal as none there. */
    private fun calendarsAt(url: String, probe: Boolean): List<DavCalendar> = homeAt(url, probe).calendars

    private fun homeAt(url: String, probe: Boolean): DavHome {
        val r = propfind(url, "1", CALENDAR_PROPS)
        if (probe && r.status in listOf(403, 404, 405, 501)) return DavHome(emptyList())
        if (r.status != 207) throw DavFailure(r.status, r.body.take(200))
        val doc = parse(r.body) ?: throw DavFailure(r.status, "not a multistatus")
        var templates: String? = null
        var dismissals: String? = null
        val calendars = doc.byName("response").mapNotNull { resp ->
            val href = resp.byName("href").firstOrNull()?.textContent?.trim() ?: return@mapNotNull null
            val ok = resp.byName("propstat").filter { ps -> ps.byName("status").firstOrNull()?.textContent?.contains(" 200") != false }
            // On the home itself, not on anything in it.
            if (samePlace(URI(r.url).resolve(href).toString(), url)) {
                templates = ok.text(TEMPLATES)
                dismissals = ok.text(DISMISSALS)
            }
            val types = ok.flatMap { it.byName("resourcetype") }
            if (types.none { t -> t.childElements().any { it.localName == "calendar" } }) return@mapNotNull null
            // A collection that names its components and leaves out VEVENT holds tasks only.
            val comps = ok.flatMap { it.byName("comp") }.mapNotNull { it.getAttribute("name")?.uppercase() }
            if (comps.isNotEmpty() && "VEVENT" !in comps) return@mapNotNull null
            val name = ok.flatMap { it.byName("displayname") }.firstOrNull()?.textContent?.trim().orEmpty()
            val color = ok.flatMap { it.byName("calendar-color") }.firstOrNull()?.textContent?.let(EventView::hexColor)
            val ctag = ok.flatMap { it.byName("getctag") }.firstOrNull()?.textContent?.trim()
            val privileges = ok.flatMap { it.byName("current-user-privilege-set") }
            val readOnly = privileges.isNotEmpty() && privileges.none { set -> set.byName("write").isNotEmpty() || set.byName("all").isNotEmpty() || set.byName("write-content").isNotEmpty() }
            val absolute = URI(r.url).resolve(href).toString()
            DavCalendar(absolute, name.ifEmpty { absolute.trimEnd('/').substringAfterLast('/') }, color, ctag, readOnly)
        }
        return DavHome(calendars, templates, dismissals)
    }

    private fun List<Element>.text(property: String): String? = flatMap { it.byName(property) }.firstOrNull()?.textContent?.takeIf { it.isNotBlank() }

    override fun dismissals(home: String): String? {
        val r = propfind(home, "0", "<X:$DISMISSALS/>")
        if (r.status != 207) throw DavFailure(r.status, r.body.take(200))
        val doc = parse(r.body) ?: throw DavFailure(r.status, "not a multistatus")
        return doc.byName("propstat").filter { ps -> ps.byName("status").firstOrNull()?.textContent?.contains(" 200") != false }.text(DISMISSALS)
    }

    /** The same collection, whether or not either address ends in a slash or escapes a letter the other doesn't. */
    private fun samePlace(a: String, b: String) = URI(a).path.trimEnd('/') == URI(b).path.trimEnd('/')

    override fun listing(home: String): DavHome = homeAt(home, probe = false)

    override fun calendars(home: String): List<DavCalendar> = calendarsAt(home, probe = false)

    override fun syncCollection(calendar: String, token: String?): DavDelta? {
        val body = SYNC_COLLECTION.format(if (token.isNullOrEmpty()) "<D:sync-token/>" else "<D:sync-token>${escape(token)}</D:sync-token>")
        val r = call("REPORT", calendar, body.toRequestBody(xml), mapOf("Depth" to "1"))
        if (r.status != 207) {
            // An unknown or expired token (403/409 valid-sync-token), or no sync-collection at all.
            if (r.status in 400..499 || r.status == 501) return null
            throw DavFailure(r.status, r.body.take(200))
        }
        val doc = parse(r.body) ?: throw DavFailure(r.status, "not a multistatus")
        val changed = mutableListOf<DavItem>()
        val removed = mutableListOf<String>()
        var truncated = false
        for (resp in doc.byName("response")) {
            val href = resp.byName("href").firstOrNull()?.textContent?.trim() ?: continue
            val absolute = URI(r.url).resolve(href).toString()
            val top = resp.childElements().firstOrNull { it.localName == "status" }?.textContent.orEmpty()
            if (absolute.trimEnd('/') == calendar.trimEnd('/')) {
                // The collection itself with 507 Insufficient Storage: the server listed only part.
                if (top.contains(" 507")) truncated = true
                continue
            }
            if (top.contains(" 404")) {
                removed += absolute
                continue
            }
            val etag = resp.byName("propstat").filter { it.byName("status").firstOrNull()?.textContent?.contains(" 200") != false }
                .flatMap { it.byName("getetag") }.firstOrNull()?.textContent?.trim()
            if (etag != null || !absolute.endsWith("/")) changed += DavItem(absolute, etag)
        }
        val newToken = doc.documentElement.childElements().firstOrNull { it.localName == "sync-token" }?.textContent?.trim()
        return DavDelta(newToken, changed, removed, truncated)
    }

    override fun etags(calendar: String): List<DavItem> {
        val r = call("REPORT", calendar, QUERY.toRequestBody(xml), mapOf("Depth" to "1"))
        if (r.status != 207) throw DavFailure(r.status, r.body.take(200))
        // A 2xx that isn't a multistatus (a captive portal's page) lists nothing, and must not
        // read as every event deleted on the server.
        return items(r) ?: throw DavFailure(r.status, "not a multistatus")
    }

    override fun multiget(calendar: String, hrefs: List<String>): List<DavItem> {
        val out = mutableListOf<DavItem>()
        val origin = URI(calendar).let { "${it.scheme}://${it.rawAuthority}" }
        for (batch in hrefs.chunked(MULTIGET_BATCH)) {
            val refs = batch.joinToString("\n") { h ->
                val path = if (h.startsWith(origin)) URI(h).rawPath else h
                "  <D:href>${escape(path)}</D:href>"
            }
            val r = call("REPORT", calendar, MULTIGET.format(refs).toRequestBody(xml), mapOf("Depth" to "1"))
            if (r.status != 207) {
                if (r.status in listOf(400, 403, 405, 415, 501)) return batch.mapNotNull { get(it) }
                throw DavFailure(r.status, r.body.take(200))
            }
            out += (items(r) ?: throw DavFailure(r.status, "not a multistatus")).filter { it.ics != null }
        }
        return out
    }

    override fun get(href: String): DavItem? {
        val r = call("GET", href)
        if (r.status == 404 || r.status == 410) return null
        if (r.status !in 200..299) throw DavFailure(r.status, r.body.take(200))
        return DavItem(href, r.etag, r.body)
    }

    override fun put(href: String, ics: String, etag: String?, create: Boolean): Pair<Int, String?> {
        val headers = buildMap {
            if (create) put("If-None-Match", "*") else if (etag != null) put("If-Match", etag)
        }
        val r = call("PUT", href, ics.toRequestBody(calendar), headers)
        return r.status to r.etag
    }

    override fun delete(href: String, etag: String?): Int = call("DELETE", href, null, if (etag != null) mapOf("If-Match" to etag) else emptyMap()).status

    override fun setColor(calendar: String, color: String): Int = setProperty(calendar, "calendar-color", PROPPATCH_COLOR.format(escape(color)))

    override fun setTemplates(home: String, text: String): Int = setProperty(home, TEMPLATES, PROPPATCH_SHARED.format(TEMPLATES, escape(text), TEMPLATES))

    override fun setDismissals(home: String, text: String): Int = setProperty(home, DISMISSALS, PROPPATCH_SHARED.format(DISMISSALS, escape(text), DISMISSALS))

    private fun setProperty(url: String, name: String, body: String): Int {
        val r = call("PROPPATCH", url, body.toRequestBody(xml))
        if (r.status >= 500) throw DavFailure(r.status, r.body.take(200))
        if (r.status != 207) return r.status
        // The property's own status: a multistatus can refuse it while the request went through.
        val doc = parse(r.body) ?: return 500
        val status = doc.byName("propstat").firstOrNull { ps -> ps.byName(name).isNotEmpty() }
            ?.byName("status")?.firstOrNull()?.textContent?.trim()
            ?: return 200
        return Regex(""" (\d{3})( |$)""").find(status)?.groupValues?.get(1)?.toInt() ?: 500
    }

    private fun items(r: Reply): List<DavItem>? {
        val doc = parse(r.body) ?: return null
        return doc.byName("response").mapNotNull { resp ->
            val href = resp.byName("href").firstOrNull()?.textContent?.trim() ?: return@mapNotNull null
            val ok = resp.byName("propstat").filter { it.byName("status").firstOrNull()?.textContent?.contains(" 200") != false }
            val absolute = URI(r.url).resolve(href).toString()
            if (absolute.endsWith("/")) return@mapNotNull null
            DavItem(absolute, ok.flatMap { it.byName("getetag") }.firstOrNull()?.textContent?.trim(), ok.flatMap { it.byName("calendar-data") }.firstOrNull()?.textContent)
        }
    }

    private class Doc(val documentElement: Element) {
        fun byName(local: String): List<Element> = documentElement.byName(local)
    }

    /** A multistatus, or null for anything else. A DOCTYPE is refused outright (no entities from a server). */
    private fun parse(body: String): Doc? {
        if (body.contains("<!DOCTYPE", ignoreCase = true)) return null
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            val _ = runCatching { isExpandEntityReferences = false }
        }
        val doc = runCatching { factory.newDocumentBuilder().parse(InputSource(body.reader())) }.getOrNull() ?: return null
        if (doc.documentElement?.localName != "multistatus") return null
        return Doc(doc.documentElement)
    }

    companion object {
        /**
         * One for every sync, so one soon after another (each edit has its own) goes over the
         * connection already open: a client of its own made each a new one, with its handshake.
         */
        private val shared: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        }

        const val MULTIGET_BATCH = 100
        const val MAX_BYTES = 200L * 1024 * 1024

        private const val PROPFIND = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav" xmlns:CS="http://calendarserver.org/ns/" xmlns:I="http://apple.com/ns/ical/" xmlns:X="https://github.com/Xernnn/xrncal">
  <D:prop>
    %s
  </D:prop>
</D:propfind>"""

        // No sync-token here: Radicale works it out from every item, which costs seconds on a
        // large calendar (the laptop app measured it); the ctag decides whether to look further.
        private const val CALENDAR_PROPS = "<D:resourcetype/><D:displayname/><I:calendar-color/><CS:getctag/><D:current-user-privilege-set/><C:supported-calendar-component-set/><X:event-templates/><X:dismissed-reminders/>"

        private const val SYNC_COLLECTION = """<?xml version="1.0" encoding="utf-8" ?>
<D:sync-collection xmlns:D="DAV:">
  %s
  <D:sync-level>1</D:sync-level>
  <D:prop>
    <D:getetag/>
  </D:prop>
</D:sync-collection>"""

        private const val QUERY = """<?xml version="1.0" encoding="utf-8" ?>
<C:calendar-query xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav">
  <D:prop>
    <D:getetag/>
  </D:prop>
  <C:filter>
    <C:comp-filter name="VCALENDAR">
      <C:comp-filter name="VEVENT"/>
    </C:comp-filter>
  </C:filter>
</C:calendar-query>"""

        private const val MULTIGET = """<?xml version="1.0" encoding="utf-8" ?>
<C:calendar-multiget xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav">
  <D:prop>
    <D:getetag/>
    <C:calendar-data/>
  </D:prop>
%s
</C:calendar-multiget>"""

        private const val PROPPATCH_COLOR = """<?xml version="1.0" encoding="utf-8" ?>
<D:propertyupdate xmlns:D="DAV:" xmlns:I="http://apple.com/ns/ical/">
  <D:set>
    <D:prop>
      <I:calendar-color>%s</I:calendar-color>
    </D:prop>
  </D:set>
</D:propertyupdate>"""

        /** What is shared with the laptop, each a property of the calendar home; it asks for the same ones. */
        private const val TEMPLATES = "event-templates"
        private const val DISMISSALS = "dismissed-reminders"
        private const val PROPPATCH_SHARED = """<?xml version="1.0" encoding="utf-8" ?>
<D:propertyupdate xmlns:D="DAV:" xmlns:X="https://github.com/Xernnn/xrncal">
  <D:set>
    <D:prop>
      <X:%s>%s</X:%s>
    </D:prop>
  </D:set>
</D:propertyupdate>"""

        fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }
}

private fun Element.childElements(): List<Element> {
    val out = mutableListOf<Element>()
    val nodes = childNodes
    for (i in 0 until nodes.length) (nodes.item(i) as? Element)?.let(out::add)
    return out
}

/** Descendants by local name, whatever their namespace prefix. */
private fun Element.byName(local: String): List<Element> {
    val nodes = getElementsByTagNameNS("*", local)
    return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
}
