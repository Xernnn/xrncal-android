package com.xern.xrncal.data

import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.Edits
import com.xern.xrncal.domain.HolidayCalendar
import com.xern.xrncal.domain.Holidays
import com.xern.xrncal.domain.IcsFiles
import com.xern.xrncal.domain.Moves
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.Occurrences
import com.xern.xrncal.domain.ParsedResource
import com.xern.xrncal.domain.Recurrence
import com.xern.xrncal.domain.Scope
import com.xern.xrncal.domain.TextFold
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A calendar as the drawer and the editor show it: the stored ones and the holiday calendars. */
data class CalendarInfo(val id: String, val name: String, val color: Int, val readOnly: Boolean, val shown: Boolean, val group: String)

/** A resource that couldn't be sent, for Settings to list. */
data class Problem(val id: String, val title: String, val calendar: String, val problem: String)

/**
 * The top bar's mark beside the title: changes made here wait to be sent ([WAITING]), or the last
 * sync failed or a change was refused or is in conflict ([FAILED]), so the owner knows the laptop
 * doesn't have an edit yet. [NONE] when everything is on the server.
 */
enum class Pending { NONE, WAITING, FAILED }

/**
 * The events the screens show and change. Reading parses the resources of the shown calendars that
 * can have dates in the range (kept parsed while they don't change) and expands them in the phone's
 * zone; every change goes to the store as the resource's new text, marked to be sent, and [changed]
 * then books a sync and sets the reminders again.
 */
class EventRepository(
    private val store: CalendarStore,
    private val settings: () -> Settings,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Instant = Instant::now,
    private val work: CoroutineContext = Dispatchers.Default,
    private val changed: () -> Unit = {},
) {
    private val parsed = object : LinkedHashMap<String, Pair<String, ParsedResource>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, ParsedResource>>) = size > 4000
    }

    /** What a range of dates was read at: anything that changes its answer. */
    private data class RangeKey(val from: LocalDate, val to: LocalDate, val onlyShown: Boolean, val revision: Long, val zone: ZoneId, val holidays: Set<String>, val holidayColors: Map<String, Int>, val historyYears: Int, val day: LocalDate)

    /** The last ranges read, so a page seen again, or a view changed to, has its events in its first frame, and the reminders, set again after every sync, aren't worked out again when nothing changed. */
    private val ranges = object : LinkedHashMap<RangeKey, List<Occurrence>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RangeKey, List<Occurrence>>) = size > KEPT_RANGES
    }

    private fun rangeKey(from: LocalDate, to: LocalDate, onlyShown: Boolean): RangeKey {
        val s = settings()
        val z = zone()
        // The history's edge moves on with the clock; a day is near enough.
        return RangeKey(from, to, onlyShown, store.revision.value, z, s.holidays, s.holidayColors, s.historyYears, clock().atZone(z).toLocalDate())
    }

    /** The shown calendars' dates from [from] to [to] if they have been read and nothing changed since, without waiting. */
    fun ready(from: LocalDate, to: LocalDate): List<Occurrence>? = rangeKey(from, to, true).let { k -> synchronized(ranges) { ranges[k] } }

    /** [r] parsed: from the cache when it holds this version, else read (and kept, if [keep]). */
    private fun parse(r: ResourceEntity, z: ZoneId, keep: Boolean = true): ParsedResource? {
        val key = "${r.version}|${r.etag}|${r.ics.length}|${r.ics.hashCode()}|${z.id}"
        synchronized(parsed) { parsed[r.id]?.takeIf { it.first == key }?.let { return it.second } }
        val res = ParsedResource.parseOrNull(r.ics, z) ?: return null
        if (keep) synchronized(parsed) { parsed[r.id] = key to res }
        return res
    }

    /** [history]'s last answer, and what it was read at: the store's revision, the zone and the day. */
    @Volatile private var kept: Pair<List<Any>, History>? = null

    suspend fun calendars(): List<CalendarInfo> {
        val s = settings()
        val stored = store.calendars().map { c ->
            CalendarInfo(c.id, c.name, c.color, c.readOnly, c.shown, if (c.local) LOCAL_GROUP else if (c.feed) FEED_GROUP else SERVER_GROUP)
        }
        val holidays = HolidayCalendar.entries.map { CalendarInfo(it.id, it.title, s.holidayColors[it.id] ?: it.color, true, it.id in s.holidays, HOLIDAY_GROUP) }
        return stored + holidays
    }

    /**
     * A calendar's colour, picked here: a server calendar's is written to the server at the next
     * sync (CalDAV PROPPATCH), the phone's own, a subscription's and the holiday calendars' stay here.
     */
    suspend fun setColor(id: String, color: Int, settingsStore: SettingsStore) {
        if (HolidayCalendar.of(id) != null) {
            settingsStore.update { it.copy(holidayColors = it.holidayColors + (id to color)) }
        } else {
            val c = store.calendar(id) ?: return
            store.putCalendar(c.copy(color = color, colorState = if (c.account != CalendarEntity.CALDAV) CalendarEntity.COLOR_SERVER else CalendarEntity.COLOR_TO_SEND, lastError = null))
        }
        changed()
    }

    suspend fun setShown(id: String, shown: Boolean, settingsStore: SettingsStore) {
        if (HolidayCalendar.of(id) != null) {
            settingsStore.update { it.copy(holidays = if (shown) it.holidays + id else it.holidays - id) }
        } else {
            store.calendar(id)?.let { store.putCalendar(it.copy(shown = shown)) }
        }
        changed()
    }

    /** The phone's own calendar, made on first use. */
    suspend fun localCalendar(): CalendarEntity =
        store.calendars().firstOrNull { it.local } ?: CalendarEntity("local:" + UUID.randomUUID(), CalendarEntity.LOCAL, "Phone", 0xFF308FFE.toInt(), sortKey = "000").also { store.putCalendar(it) }

    /** Every date from [from] to [to] (inclusive) of the shown calendars, holidays included. */
    suspend fun occurrences(from: LocalDate, to: LocalDate, onlyShown: Boolean = true): List<Occurrence> {
        // The key is taken before reading: a change that comes in while it runs has another revision, and is read again.
        val key = rangeKey(from, to, onlyShown)
        synchronized(ranges) { ranges[key] }?.let { return it }
        return read(from, to, onlyShown).also { synchronized(ranges) { ranges[key] = it } }
    }

    private suspend fun read(from: LocalDate, to: LocalDate, onlyShown: Boolean): List<Occurrence> = withContext(work) {
        val z = zone()
        val cals = store.calendars().filter { !onlyShown || it.shown }.map { it.id }
        val lo = from.atStartOfDay(z).toInstant().toEpochMilli() - DAY
        val hi = to.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli() + DAY
        // Options' history: events over before it are not shown (every year by default, as on the laptop).
        val cutoff = settings().historyYears.takeIf { it > 0 }?.let { clock().atZone(z).minusYears(it.toLong()).toInstant().toEpochMilli() } ?: Long.MIN_VALUE
        val rows = store.inRange(cals, maxOf(lo, cutoff), hi)
        // A series running on past the history shows none of its dates before it either.
        val since = if (cutoff == Long.MIN_VALUE) from else maxOf(from, Instant.ofEpochMilli(cutoff).atZone(z).toLocalDate())
        val budgets = HashMap<String, Recurrence.Budget>()
        val out = ArrayList<Occurrence>()
        if (!since.isAfter(to)) for (r in rows) {
            val res = parse(r, z) ?: continue
            val budget = budgets.getOrPut(r.calendarId) { Recurrence.budget(since, to) }
            out += Occurrences.expand(res, r.id, r.calendarId, since, to, z, budget)
        }
        val s = settings()
        for (h in HolidayCalendar.entries) {
            if (onlyShown && h.id !in s.holidays) continue
            for (d in Holidays.between(h, from, to)) out += holiday(h, d, z).let { o -> s.holidayColors[h.id]?.let { o.copy(color = it) } ?: o }
        }
        out.sortWith(compareBy<Occurrence>({ it.firstDay }, { !it.allDay }, { it.start }, { it.title }))
        out
    }

    /**
     * The nearest day with events of the shown calendars after [day] (before it, with [back]), up
     * to [limit]: where the List view reads on to past an empty half-year. Looked for a year out,
     * then two, four and so on, so a gap of decades takes a few reads and a near day costs one.
     */
    suspend fun dayWithEvents(day: LocalDate, back: Boolean, limit: LocalDate): LocalDate? {
        var edge = day
        var years = 1L
        while (if (back) edge.isAfter(limit) else edge.isBefore(limit)) {
            if (back) {
                val lo = maxOf(limit, edge.minusYears(years))
                val hi = edge.minusDays(1)
                occurrences(lo, hi).maxOfOrNull { minOf(it.lastDay, hi) }?.let { return it }
                edge = lo
            } else {
                val lo = edge.plusDays(1)
                val hi = minOf(limit, edge.plusYears(years))
                occurrences(lo, hi).minOfOrNull { maxOf(it.firstDay, lo) }?.let { return it }
                edge = hi
            }
            years *= 2
        }
        return null
    }

    private fun holiday(h: HolidayCalendar, d: com.xern.xrncal.domain.Holiday, z: ZoneId) = Occurrence(
        resourceId = "${h.id}|${d.date}", calendarId = h.id, uid = "${h.id}-${d.date}", recurrenceId = null,
        title = d.title, location = "", notes = d.notes, allDay = true,
        start = d.date.atStartOfDay(z).toInstant(), end = d.date.plusDays(1).atStartOfDay(z).toInstant(),
        firstDay = d.date, lastDay = d.date, recurring = false, exception = false, reminders = emptyList(), color = d.color,
    )

    /** The occurrence a reminder or a search opens: [resourceId]'s date starting at [start], or its nearest. */
    suspend fun find(resourceId: String, start: Long?): Occurrence? = withContext(work) {
        val r = store.resource(resourceId) ?: return@withContext null
        val z = zone()
        val res = parse(r, z) ?: return@withContext null
        if (start != null) {
            val day = Instant.ofEpochMilli(start).atZone(z).toLocalDate()
            Occurrences.expand(res, r.id, r.calendarId, day.minusDays(1), day.plusDays(1), z).firstOrNull { it.start.toEpochMilli() == start }?.let { return@withContext it }
        }
        Occurrences.nearest(res, r.id, r.calendarId, clock(), z)
    }

    /**
     * The event another app names by its [uid]: its date starting [at] that moment, else one on that
     * day, else the nearest to it. Null when no calendar here has it.
     */
    suspend fun findUid(uid: String, at: Instant): Occurrence? = withContext(work) {
        val z = zone()
        val day = at.atZone(z).toLocalDate()
        store.withUid(uid).firstNotNullOfOrNull { r ->
            val res = parse(r, z) ?: return@firstNotNullOfOrNull null
            val there = Occurrences.expand(res, r.id, r.calendarId, day, day, z)
            there.firstOrNull { it.start == at } ?: there.firstOrNull() ?: Occurrences.nearest(res, r.id, r.calendarId, at, z)
        }
    }

    suspend fun resource(id: String): ResourceEntity? = store.resource(id)

    suspend fun parsed(id: String): ParsedResource? = store.resource(id)?.let { parse(it, zone()) }

    /** The editor's draft for an occurrence: this date as it is, or ([Scope.ALL]) the series. */
    suspend fun draft(occ: Occurrence, scope: Scope): EventDraft? = withContext(work) {
        val res = parsed(occ.resourceId) ?: return@withContext null
        if (scope == Scope.ALL && occ.recurrenceId != null) Edits.seriesDraft(res, occ, zone()) else Edits.draftOf(res, occ, zone())
    }

    suspend fun create(calendarId: String, draft: EventDraft): String = withContext(work) { createHere(calendarId, draft) }

    private suspend fun createHere(calendarId: String, draft: EventDraft): String {
        val cal = store.calendar(calendarId) ?: error("no calendar $calendarId")
        require(!cal.readOnly) { "read-only calendar" }
        val uid = UUID.randomUUID().toString()
        val r = store.saveLocal(ResourceEntity(ResourceEntity.newId(), calendarId, ics = Edits.create(draft, uid, clock())))
        changed()
        return r.id
    }

    /**
     * Saves an edit. A different [calendarId] moves the event: the whole resource is written into
     * the new calendar and deleted from the old one (on the server too, at the next sync).
     * [Scope.FOLLOWING] ends the series before [occ]'s date and starts a new one there (a resource
     * of its own, in [calendarId]); from the series' first date it is the whole series.
     */
    suspend fun update(occ: Occurrence, draft: EventDraft, scope: Scope, calendarId: String = occ.calendarId): String =
        withContext(work) { updateHere(occ, draft, scope, calendarId) }

    private suspend fun updateHere(occ: Occurrence, draft: EventDraft, scope: Scope, calendarId: String): String {
        // Gone while the editor was open (a sync took a delete made on the laptop): the change is
        // kept as an event of its own, as "Keep mine" keeps one deleted on the server, where it
        // used to throw out of ✓ and close the app. One date of a series stays one date.
        val r = store.resource(occ.resourceId)
            ?: return createHere(calendarId, if (scope == Scope.THIS && occ.recurrenceId != null) draft.copy(rrule = null) else draft)
        val from = store.calendar(r.calendarId) ?: error("no calendar")
        require(!from.readOnly) { "read-only calendar" }
        if (scope == Scope.FOLLOWING) {
            Edits.split(r.ics, occ, draft, UUID.randomUUID().toString(), clock())?.let { (before, after) ->
                val to = store.calendar(calendarId) ?: error("no calendar $calendarId")
                require(!to.readOnly) { "read-only calendar" }
                store.saveLocal(r.copy(ics = before))
                val rest = store.saveLocal(ResourceEntity(ResourceEntity.newId(), calendarId, ics = after))
                changed()
                return rest.id
            }
        }
        val ics = Edits.update(r.ics, occ, draft, if (scope == Scope.FOLLOWING) Scope.ALL else scope, clock())
        if (calendarId == r.calendarId) {
            store.saveLocal(r.copy(ics = ics))
            changed()
            return r.id
        }
        val to = store.calendar(calendarId) ?: error("no calendar $calendarId")
        require(!to.readOnly) { "read-only calendar" }
        val moved = store.saveLocal(ResourceEntity(ResourceEntity.newId(), calendarId, ics = ics))
        store.deleteLocal(r.id)
        changed()
        return moved.id
    }

    /**
     * A resource as it was before a delete or a move, for Undo; [made] the resource a move's
     * "This and following" split off, or a copy made, which Undo takes away again (a copy has no
     * [before]: nothing of the old event changed).
     */
    data class Undo(val before: ResourceEntity?, val made: String? = null)

    /**
     * Moves [occ] as a hold-and-drag dropped it: the editor's draft of it ([Edits.draftOf]) as
     * [moved] changes it ([Moves]), saved for [scope] through the editor's own
     * [update], so a date of a series becomes a changed date, the series moves, or it splits, and
     * the sync sends it as any edit. Returns what Undo needs, or null when the event is gone or
     * its calendar can't take changes (holidays, subscriptions, read-only calendars).
     */
    suspend fun move(occ: Occurrence, scope: Scope, moved: (EventDraft) -> EventDraft): Undo? = withContext(work) {
        val r = store.resource(occ.resourceId) ?: return@withContext null
        val cal = store.calendar(r.calendarId) ?: return@withContext null
        if (cal.readOnly) return@withContext null
        val res = parse(r, zone()) ?: return@withContext null
        val draft = moved(Edits.draftOf(res, occ, zone()))
        val id = updateHere(occ, draft, scope, r.calendarId)
        Undo(r, made = id.takeIf { it != r.id })
    }

    /**
     * Copies [occ] where a hold-and-drag dropped it ([moved] changes the editor's draft of it, as
     * for [move]), into its own calendar, as the laptop's drop menu does. A copy of one date
     * ([series] false), or of an event that doesn't repeat, is a new event that only shares its
     * title ([Moves.bareCopy]); [series] copies a repeating event whole: every date, moved as
     * "All events" moves them, under a UID of its own. Returns what Undo needs to take it away,
     * or null when the event is gone or its calendar can't take changes.
     */
    suspend fun copy(occ: Occurrence, series: Boolean, moved: (EventDraft) -> EventDraft): Undo? = withContext(work) {
        val r = store.resource(occ.resourceId) ?: return@withContext null
        val cal = store.calendar(r.calendarId) ?: return@withContext null
        if (cal.readOnly) return@withContext null
        val res = parse(r, zone()) ?: return@withContext null
        val draft = moved(Edits.draftOf(res, occ, zone()))
        val id = if (series && occ.recurring) {
            val ics = Edits.duplicate(Edits.update(r.ics, occ, draft, Scope.ALL, clock()), UUID.randomUUID().toString(), clock())
            store.saveLocal(ResourceEntity(ResourceEntity.newId(), r.calendarId, ics = ics)).id.also { changed() }
        } else {
            createHere(r.calendarId, Moves.bareCopy(draft, zone()))
        }
        Undo(null, made = id)
    }

    /** Deletes [occ] (that date, or the whole event); returns what Undo needs to put it back. */
    suspend fun delete(occ: Occurrence, scope: Scope): Undo? = withContext(work) {
        val r = store.resource(occ.resourceId) ?: return@withContext null
        val cal = store.calendar(r.calendarId) ?: return@withContext null
        require(!cal.readOnly) { "read-only calendar" }
        val ics = Edits.delete(r.ics, occ, scope, clock())
        if (ics == null) store.deleteLocal(r.id) else store.saveLocal(r.copy(ics = ics))
        changed()
        Undo(r)
    }

    /**
     * Puts a deleted or moved event back as it was, as the laptop's Undo does: its resource again
     * if the delete is still waiting to go to the server, else made again (with the same UID) if it
     * has gone there or was never sent; what a move split off goes. Returns the resource's id.
     */
    suspend fun undo(u: Undo): String? = withContext(work) {
        u.made?.let { store.deleteLocal(it) }
        val before = u.before ?: return@withContext null.also { changed() }
        val now = store.resource(before.id)
        val id = if (now != null) {
            store.saveLocal(now.copy(ics = before.ics, deleted = false)).id
        } else {
            store.saveLocal(ResourceEntity(ResourceEntity.newId(), before.calendarId, ics = before.ics)).id
        }
        changed()
        id
    }

    /** How an import went: the events added, and those the calendar held already. */
    data class ImportResult(val added: Int, val alreadyThere: Int)

    /**
     * A file's events added to [calendarId], each as a new resource to send (docs/spec.md, "Other
     * apps"). One whose UID the calendar holds is there already and skipped; one whose UID another
     * calendar holds, or an event of this one waiting to be deleted on the server, is saved under
     * a UID of its own (IcsFiles.copyUid), the same at every import.
     */
    suspend fun import(calendarId: String, events: List<IcsFiles.FileEvent>): ImportResult = withContext(work) {
        val cal = store.calendar(calendarId) ?: error("no calendar $calendarId")
        require(!cal.readOnly) { "read-only calendar" }
        val rows = store.calendars().flatMap { store.inCalendar(it.id) }
        val (here, elsewhere) = rows.partition { it.calendarId == calendarId && !it.deleted }
        val plan = IcsFiles.plan(events, calendarId, here.map { it.uid }.toSet(), elsewhere.map { it.uid }.toSet())
        for (e in plan.add) store.saveLocal(ResourceEntity(ResourceEntity.newId(), calendarId, ics = e.ics))
        if (plan.add.isNotEmpty()) changed()
        ImportResult(plan.add.size, plan.alreadyThere)
    }

    /** The iCalendar text to share for [occ]: its resource, or a holiday written as an event. */
    suspend fun shareText(occ: Occurrence): String = withContext(work) {
        store.resource(occ.resourceId)?.ics ?: Edits.create(
            EventDraft(occ.title, occ.allDay, occ.firstDay, java.time.LocalTime.MIDNIGHT, occ.lastDay, java.time.LocalTime.MIDNIGHT, zone(), notes = occ.notes),
            occ.uid, clock(),
        )
    }

    /**
     * Events whose title, place or notes have every word typed, as One Calendar's search tabs list
     * them: [past] false, each at its next date, soonest first (Future); true, each at its last
     * date before now, latest first (Past), as far back as Options' history.
     */
    suspend fun search(query: String, past: Boolean = false): List<Occurrence> = withContext(work) {
        val words = TextFold.forMatch(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return@withContext emptyList()
        val z = zone()
        val now = clock()
        val cals = store.calendars().map { it.id }
        val rows = store.matching(cals, words.maxBy { it.length }).filter { r -> TextFold.matches(r.search, query) }
        val years = settings().historyYears.takeIf { it > 0 }?.toLong() ?: 50L
        // An event whose dates are all over has none to come, and one not begun has none gone.
        val found = rows.filter { r -> if (past) r.rangeStart <= now.toEpochMilli() else r.rangeEnd >= now.toEpochMilli() }.mapNotNull { r ->
            val res = parse(r, z) ?: return@mapNotNull null
            if (past) Occurrences.last(res, r.id, r.calendarId, now, z, years) else Occurrences.next(res, r.id, r.calendarId, now, z)
        }
        if (past) found.sortedByDescending { it.start } else found.sortedBy { it.start }
    }

    /** What the editor's suggestions learn from: the titles and the places of the events already there. */
    data class History(val titles: List<com.xern.xrncal.domain.TitleSample>, val places: List<com.xern.xrncal.domain.LocationSample>)

    /**
     * Every event of the last two years (the laptop's look-back for places; titles look back one),
     * as the suggestion rankings take them: an all-day event's days as floating dates, as the
     * laptop stores them. Read when the editor opens: only the rows of those two years come out of
     * the store, the ones not parsed yet are parsed without going into the views' cache (5,000 of
     * them pushed the views' events out), and the answer is kept until the store, the zone or the
     * day changes.
     */
    suspend fun history(): History = withContext(work) {
        val z = zone()
        val now = clock()
        val at = listOf(store.revision.value, z.id, now.atZone(z).toLocalDate())
        kept?.takeIf { it.first == at }?.let { return@withContext it.second }
        val since = now.minus(java.time.Duration.ofDays(com.xern.xrncal.domain.LocationSuggestions.LOOKBACK_DAYS)).toEpochMilli()
        val titles = ArrayList<com.xern.xrncal.domain.TitleSample>()
        val places = ArrayList<com.xern.xrncal.domain.LocationSample>()
        for (r in store.live(store.calendars().map { it.id }, since)) {
            val res = parse(r, z, keep = false) ?: continue
            for (e in res.masters) {
                val s = e.startInstant ?: continue
                val first = e.start!!.date
                val start = if (e.allDay) com.xern.xrncal.domain.TitleSuggestions.floatingDay(first) else s
                val end = if (e.allDay) com.xern.xrncal.domain.TitleSuggestions.floatingDay(first.plusDays(e.extraDays)) else s.plus(e.length)
                if (e.title.isNotBlank()) titles += com.xern.xrncal.domain.TitleSample(e.title, r.calendarId, start, end, e.allDay, e.location.ifBlank { null }, e.rrule)
                if (e.location.isNotBlank()) places += com.xern.xrncal.domain.LocationSample(e.location, s, e.rrule)
            }
        }
        History(titles, places).also { kept = at to it }
    }

    /**
     * The changes made here to the server's calendars and not yet on the server (edits, new events,
     * deletes, conflicts): what signing out would throw away with those calendars.
     */
    suspend fun unsent(): Int = store.calendars().filter { it.account == CalendarEntity.CALDAV }.sumOf { c -> store.dirty(c.id).size }

    /**
     * The mark for the server's calendars ([Pending]): [syncError] is the last sync's failure, ""
     * when it went through. A calendar the server couldn't sync, a refused change or a conflict
     * fail it; a change not yet sent waits. The phone's own calendar never goes to the server, and
     * with no account nothing is to be sent.
     */
    suspend fun pending(connected: Boolean, syncError: String): Pending {
        if (!connected) return Pending.NONE
        val server = store.calendars().filter { it.account == CalendarEntity.CALDAV }
        if (syncError.isNotEmpty() || server.any { it.lastError != null }) return Pending.FAILED
        val unsent = server.flatMap { store.dirty(it.id) }
        return when {
            unsent.any { it.problem != null } -> Pending.FAILED
            unsent.isNotEmpty() -> Pending.WAITING
            else -> Pending.NONE
        }
    }

    suspend fun problems(): List<Problem> {
        val names = store.calendars().associate { it.id to it.name }
        return store.withProblems().map { Problem(it.id, it.title.ifBlank { "(no title)" }, names[it.calendarId].orEmpty(), it.problem!!) }
    }

    suspend fun keepMine(id: String) {
        store.keepMine(id)
        changed()
    }

    companion object {
        private const val DAY = 86_400_000L

        /** Enough for the pages either side of the open one, in each view. */
        private const val KEPT_RANGES = 20
        const val SERVER_GROUP = "server"
        const val LOCAL_GROUP = "local"
        const val HOLIDAY_GROUP = "holidays"
        const val FEED_GROUP = "feeds"
    }
}
