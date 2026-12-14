package com.xern.xrncal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xern.xrncal.Graph
import com.xern.xrncal.data.CalendarInfo
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.Problem
import com.xern.xrncal.data.View
import com.xern.xrncal.domain.Agenda
import com.xern.xrncal.domain.AgendaWindow
import com.xern.xrncal.domain.EntryContext
import com.xern.xrncal.domain.LocationSuggestions
import com.xern.xrncal.domain.TitleEmoji
import com.xern.xrncal.domain.TitleSuggestions
import com.xern.xrncal.domain.HolidayCalendar
import com.xern.xrncal.domain.MonthLayout
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.Reminders
import com.xern.xrncal.domain.Scope
import com.xern.xrncal.domain.WeekStart
import com.xern.xrncal.domain.ical.Zones
import com.xern.xrncal.work.SyncWork
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is open over the calendar, last on top. */
sealed interface Screen {
    /**
     * The editor: a new event ([occ] null), or [occ] opened on its own date's fields; [locked] for
     * one that can't be changed, [problem] when it couldn't be sent.
     */
    data class Edit(val state: EditorState, val occ: Occurrence?, val locked: Boolean = false, val problem: String? = null) : Screen
    data object Search : Screen
    data object Options : Screen
    data class Option(val page: OptionPage) : Screen
    data object Accounts : Screen
}

/** The first day of the week: Settings', or the phone's when it is one of the three offered. */
fun firstDayOf(choice: DayOfWeek?): DayOfWeek =
    choice ?: WeekFields.of(Locale.getDefault()).firstDayOfWeek.takeIf { it in WeekStart.CHOICES } ?: DayOfWeek.MONDAY

/**
 * The app: One Calendar's top bar (menu, the period's name, `+`, Today) over the chosen view, the
 * drawer, and the screens opened over them (detail, editor, search, settings).
 */
@Composable
fun App(graph: Graph) {
    val ink = LocalInk.current
    val context = LocalContext.current
    val settings by graph.settings.flow.collectAsState()
    val revision by graph.store.revision.collectAsState()
    val status by graph.status.collectAsState()
    val now = rememberNow()
    val zone = settings.zoneId()
    val today = now.atZone(zone).toLocalDate()
    val firstDay = firstDayOf(settings.weekStart)
    val calendars by produceState(emptyList<CalendarInfo>(), revision, settings.holidays) { value = graph.events.calendars() }
    val templates by graph.templates.flow.collectAsState()
    // The mark by the title: read again with every change in the store (a push marks one sent) and every sync.
    val pending by produceState(com.xern.xrncal.data.Pending.NONE, revision, status) { value = graph.events.pending(graph.account.connected, status.error) }
    val look = lookOf(context, settings, calendars, today)
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val hourHeight = settings.hourSize.dp.dp
    val stack = remember { mutableStateListOf<Screen>() }
    var view by rememberSaveable { mutableStateOf(settings.defaultView) }
    // The week and day views' all-day strip: shut at three lines, or opened by a tap (kept while paging).
    var allDayOpen by rememberSaveable { mutableStateOf(false) }
    val anchorState = remember { Anchor(today) }
    var anchor by anchorState::date
    var popup by remember { mutableStateOf<LocalDate?>(null) }
    // The month picker (Jump), open while not null: the month on screen when it was opened.
    var jumping by remember { mutableStateOf<YearMonth?>(null) }
    var asking by remember { mutableStateOf<Pair<String, (Scope) -> Unit>?>(null) }
    // "Deleted", "Moved", "Changed" or "Copied", with what Undo puts back.
    var undo by remember { mutableStateOf<Pair<String, EventRepository.Undo>?>(null) }
    // A drop asking Move here or Copy here (null: none).
    var dropping by remember { mutableStateOf<Drop?>(null) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val writable = writableOf(calendars)
    val defaults = Reminders.Defaults(settings.timedReminder, settings.allDayReminder)

    fun defaultCalendar(): String? = defaultCalendarOf(writable, settings.defaultCalendar)

    fun add(day: LocalDate, hour: Int? = null) {
        val cal = defaultCalendar() ?: return
        stack += Screen.Edit(EditorState(newDraft(day, hour, now, zone, settings.eventMinutes, defaults.forNew(false)), cal), null)
    }

    /** A new event over the hours picked on [day], [from] to [to] minutes past midnight (1440: the next midnight). */
    fun addRange(day: LocalDate, from: Int, to: Int) {
        val cal = defaultCalendar() ?: return
        val end = if (to >= 24 * 60) day.plusDays(1) to java.time.LocalTime.MIDNIGHT else day to java.time.LocalTime.of(to / 60, to % 60)
        val draft = newDraft(day, from / 60, now, zone, settings.eventMinutes, defaults.forNew(false))
            .copy(startDate = day, startTime = java.time.LocalTime.of(from / 60, from % 60), endDate = end.first, endTime = end.second)
        stack += Screen.Edit(EditorState(draft, cal), null)
    }

    // Tapping an event opens the editor straight away, as One Calendar and the laptop do.
    suspend fun editorFor(o: Occurrence): Screen.Edit? {
        val holiday = HolidayCalendar.of(o.calendarId) != null
        val draft = if (holiday) {
            com.xern.xrncal.domain.EventDraft(o.title, true, o.firstDay, java.time.LocalTime.MIDNIGHT, o.lastDay, java.time.LocalTime.MIDNIGHT, zone, notes = o.notes, color = o.color)
        } else {
            graph.events.draft(o, Scope.THIS) ?: return null
        }
        val problem = if (holiday) null else graph.events.resource(o.resourceId)?.problem
        // Asked of the store: a notification's event can open before the calendars are on screen.
        val locked = holiday || graph.store.calendar(o.calendarId)?.readOnly == true
        return Screen.Edit(EditorState(draft, o.calendarId), o, locked = locked, problem = problem)
    }

    /** A drop moved: saved through the editor's path, of a repeating event that date alone (the laptop doesn't ask), then "Moved" with Undo, or "Changed" for a new start or end. */
    fun moveDrop(d: Drop) {
        dropping = null
        val o = d.occurrence
        scope.launch {
            graph.events.move(o, if (o.recurring) Scope.THIS else Scope.ALL) { draft -> d.change(draft, zone, settings.eventMinutes, defaults) }
                ?.let { undo = (if (d.edge) "Changed" else "Moved") to it }
        }
    }

    fun copyDrop(d: Drop, series: Boolean) {
        dropping = null
        scope.launch {
            graph.events.copy(d.occurrence, series) { draft -> d.change(draft, zone, settings.eventMinutes, defaults) }
                ?.let { undo = "Copied" to it }
        }
    }

    /** A held and dragged event dropped, as the laptop takes a drop: a timed event at another time asks Move here or Copy here ([DropDialog]); anything else moves. */
    fun drop(d: Drop) {
        if (d.copyable) dropping = d else moveDrop(d)
    }

    fun open(o: Occurrence) {
        popup = null
        scope.launch { editorFor(o)?.let { stack += it } }
    }

    LaunchedEffect(Unit) {
        graph.open.collect { (id, start) ->
            graph.events.find(id, start)?.let { o ->
                val e = editorFor(o) ?: return@let
                stack.clear()
                stack += e
            }
        }
    }

    // Another app's time link: the Day view on its date, over anything open, with the event it names
    // over that. The jump makes the pager again at that date when the Day view is already showing.
    LaunchedEffect(Unit) {
        graph.dayAsked.collect { (day, uid, at) ->
            stack.clear()
            popup = null
            anchorState.jump(day)
            view = View.DAY
            drawer.close()
            if (uid != null) graph.events.findUid(uid, at)?.let { editorFor(it) }?.let { stack += it }
        }
    }

    // A widget, tapped anywhere: the Week view on the week it names, over anything open.
    LaunchedEffect(Unit) {
        graph.weekAsked.collect { day ->
            stack.clear()
            popup = null
            asking = null
            dropping = null
            anchorState.jump(day)
            view = View.WEEK
            drawer.close()
        }
    }

    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.isEmpty() && drawer.isOpen) { scope.launch { drawer.close() } }

    // Each view opens on the page that holds [anchor], the date the last one was on.
    val months = remember { YearMonth.from(today) }
    val weeks = remember(firstDay) { WeekStart.startOfWeek(today, firstDay) }
    val days = remember { today }

    var title by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf<String?>(null) }
    var todayAction by remember { mutableStateOf<() -> Unit>({}) }
    val serverName = graph.account.address.let { a -> runCatching { java.net.URI(a.trim()).host }.getOrNull() ?: a }.ifBlank { "CalDAV" }

    LocalBackdrop.current()
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = stack.isEmpty(),
        drawerContent = {
            DrawerContent(
                view = view,
                syncing = status.running,
                onView = {
                    view = it
                    scope.launch { drawer.close() }
                },
                onSearch = {
                    stack += Screen.Search
                    scope.launch { drawer.close() }
                },
                onSync = { scope.launch { graph.syncNow(everyFeed = true) } },
                onAccounts = {
                    stack += Screen.Accounts
                    scope.launch { drawer.close() }
                },
                onOptions = {
                    stack += Screen.Options
                    scope.launch { drawer.close() }
                },
            )
        },
    ) {
        Column(Modifier.fillMaxSize().then(if (stack.isEmpty()) Modifier else Modifier.clearAndSetSemantics {})) {
            TopBar(
                title, subtitle, today.dayOfMonth, calendars, serverName,
                onMenu = { scope.launch { drawer.open() } },
                onSubtitle = { view = View.MONTH },
                onAdd = { add(if (view == View.DAY || YearMonth.from(anchor) != YearMonth.from(today)) anchor else today) },
                onToday = { todayAction() },
                onToggle = { id, on -> scope.launch { graph.events.setShown(id, on, graph.settings) } },
                onJump = { jumping = YearMonth.from(anchor) },
                pending = pending,
            )
            Box(Modifier.fillMaxSize().navigationBarsPadding()) {
                key(view, firstDay, anchorState.turn) {
                    when (view) {
                        View.MONTH -> {
                            val pager = rememberPagerState(initialPage = Pages.of(Pages.MONTHS, ChronoUnit.MONTHS.between(months, YearMonth.from(anchor)))) { 2 * Pages.MONTHS }
                            Follow(pager, anchorState) { p -> anchor = months.plusMonths((p - Pages.MONTHS).toLong()).let { if (it == YearMonth.from(today)) today else it.atDay(1) } }
                            title = Format.month(months.plusMonths((pager.currentPage - Pages.MONTHS).toLong()), today)
                            subtitle = null
                            todayAction = { scope.launch { pager.animateScrollToPage(Pages.of(Pages.MONTHS, ChronoUnit.MONTHS.between(months, YearMonth.from(today)))) } }
                            HorizontalPager(pager, beyondViewportPageCount = 1) { page ->
                                val ym = months.plusMonths((page - Pages.MONTHS).toLong())
                                val grid = MonthLayout.weeks(ym, firstDay)
                                val list = occurrences(graph, grid.first().first(), grid.last().last(), revision, settings.holidays)
                                MonthPage(ym, firstDay, list, look, onDay = { d ->
                                    // One Calendar's "Show month day popup"; off, a day opens its Day view.
                                    if (settings.monthPopup) popup = d else {
                                        anchor = d
                                        view = View.DAY
                                    }
                                }, onEvent = ::open, onDrop = ::drop)
                            }
                        }
                        View.LIST -> {
                            val pager = rememberPagerState(initialPage = Pages.of(Pages.MONTHS, ChronoUnit.MONTHS.between(months, YearMonth.from(anchor)))) { 2 * Pages.MONTHS }
                            val ym = months.plusMonths((pager.currentPage - Pages.MONTHS).toLong())
                            title = Format.month(ym, today)
                            subtitle = null
                            var from by remember { mutableStateOf(anchor) }
                            Follow(pager, anchorState) { p ->
                                val m = months.plusMonths((p - Pages.MONTHS).toLong())
                                val start = if (m == YearMonth.from(today)) today else m.atDay(1)
                                if (YearMonth.from(from) != m) from = start
                                anchor = start
                            }
                            // One Calendar's agenda keeps going: six months from [from] at first, then six
                            // more at whichever end comes into view (it used to stop six months on), on past
                            // an empty half-year to the next day with events.
                            var window by remember(from) { mutableStateOf(AgendaWindow(from)) }
                            val read by produceState<ListRead?>(null, window, revision, settings.holidays) {
                                val w = window
                                val rows = Agenda.rows(Agenda.group(graph.events.occurrences(w.from, w.to), w.from, w.to))
                                val earlier = if (w.emptyBefore(rows.firstOrNull()?.date)) graph.events.dayWithEvents(w.from, back = true, limit = w.oldest) else null
                                val later = if (w.emptyAfter(rows.lastOrNull()?.date)) graph.events.dayWithEvents(w.to, back = false, limit = w.newest) else null
                                value = ListRead(w, rows, earlier, later)
                            }
                            val rows = read?.rows.orEmpty()
                            val listState = rememberLazyListState()
                            // At [from] once its days are read; rows read in above it later keep the screen where it is.
                            var placed by remember { mutableStateOf<LocalDate?>(null) }
                            LaunchedEffect(read) {
                                if (read?.window?.start == from && placed != from) {
                                    listState.scrollToItem(Agenda.indexOf(rows, from))
                                    placed = from
                                }
                            }
                            LaunchedEffect(listState, read) {
                                snapshotFlow {
                                    val info = listState.layoutInfo
                                    if (placed != from) null else Triple(info.visibleItemsInfo.firstOrNull()?.index ?: 0, info.visibleItemsInfo.lastOrNull()?.index ?: 0, info.totalItemsCount)
                                }.collect { shown ->
                                    val (first, last, count) = shown ?: return@collect
                                    // Not laid out yet.
                                    if (count == 0) return@collect
                                    val r = read ?: return@collect
                                    if (r.window != window) return@collect
                                    window = r.window.next(first, last, count, rows.firstOrNull()?.date, rows.lastOrNull()?.date, r.earlier, r.later)
                                }
                            }
                            todayAction = {
                                if (from == today) scope.launch { listState.scrollToItem(Agenda.indexOf(rows, today)) }
                                from = today
                                scope.launch { pager.animateScrollToPage(Pages.of(Pages.MONTHS, ChronoUnit.MONTHS.between(months, YearMonth.from(today)))) }
                            }
                            Column {
                                HorizontalPager(pager, beyondViewportPageCount = 1) { page ->
                                    val m = months.plusMonths((page - Pages.MONTHS).toLong())
                                    val grid = MonthLayout.weeks(m, firstDay, rows = null)
                                    MiniMonth(m, firstDay, occurrences(graph, grid.first().first(), grid.last().last(), revision, settings.holidays), look) { d -> from = d }
                                }
                                AgendaRows(rows, look, ::open, listState)
                            }
                        }
                        View.WEEK -> {
                            val pager = rememberPagerState(initialPage = Pages.of(Pages.WEEKS, ChronoUnit.WEEKS.between(weeks, WeekStart.startOfWeek(anchor, firstDay)))) { 2 * Pages.WEEKS }
                            Follow(pager, anchorState) { p -> anchor = weeks.plusWeeks((p - Pages.WEEKS).toLong()).let { if (WeekStart.startOfWeek(today, firstDay) == it) today else it } }
                            val start = weeks.plusWeeks((pager.currentPage - Pages.WEEKS).toLong())
                            title = Format.month(YearMonth.from(start.plusDays(3)), today)
                            subtitle = "week ${WeekStart.isoWeekOfRow(start)}"
                            todayAction = { scope.launch { pager.animateScrollToPage(Pages.of(Pages.WEEKS, ChronoUnit.WEEKS.between(weeks, WeekStart.startOfWeek(today, firstDay)))) } }
                            // Opened at the day's start (08:00), as One Calendar.
                            val scroll = rememberDayStartScroll(with(density) { (hourHeight * settings.dayStart).roundToPx() })
                            HorizontalPager(pager, beyondViewportPageCount = 1) { page ->
                                val d0 = weeks.plusWeeks((page - Pages.WEEKS).toLong())
                                val week = (0L until 7L).map { d0.plusDays(it) }
                                TimeGridPage(week, occurrences(graph, week.first(), week.last(), revision, settings.holidays), look, now, ::open, { d, h -> add(d, h) }, scroll, hourHeight, settings.dayStart, allDayOpen, { allDayOpen = it }, ::drop, settings.eventMinutes, onRange = ::addRange)
                            }
                        }
                        View.YEAR -> {
                            val pager = rememberPagerState(initialPage = Pages.of(Pages.YEARS, (anchor.year - today.year).toLong())) { 2 * Pages.YEARS }
                            Follow(pager, anchorState) { p -> anchor = (today.year + p - Pages.YEARS).let { y -> if (y == today.year) today else LocalDate.of(y, 1, 1) } }
                            title = "${today.year + pager.currentPage - Pages.YEARS}"
                            subtitle = null
                            todayAction = { scope.launch { pager.animateScrollToPage(Pages.YEARS) } }
                            HorizontalPager(pager, beyondViewportPageCount = 0) { page ->
                                val y = today.year + page - Pages.YEARS
                                val list = occurrences(graph, LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), revision, settings.holidays)
                                YearPage(y, firstDay, list, look) { d ->
                                    anchor = d
                                    view = View.DAY
                                }
                            }
                        }
                        View.DAY -> {
                            val pager = rememberPagerState(initialPage = Pages.of(Pages.DAYS, ChronoUnit.DAYS.between(days, anchor))) { 2 * Pages.DAYS }
                            Follow(pager, anchorState) { p -> anchor = days.plusDays((p - Pages.DAYS).toLong()) }
                            val shown = days.plusDays((pager.currentPage - Pages.DAYS).toLong())
                            title = Format.dayTitle(shown, today)
                            subtitle = Format.month(YearMonth.from(shown), today)
                            todayAction = { scope.launch { pager.animateScrollToPage(Pages.of(Pages.DAYS, ChronoUnit.DAYS.between(days, today))) } }
                            // Opened at the day's start (08:00), as One Calendar.
                            val scroll = rememberDayStartScroll(with(density) { (hourHeight * settings.dayStart).roundToPx() })
                            HorizontalPager(pager, beyondViewportPageCount = 1) { page ->
                                val d = days.plusDays((page - Pages.DAYS).toLong())
                                TimeGridPage(listOf(d), occurrences(graph, d, d, revision, settings.holidays), look, now, ::open, { day, h -> add(day, h) }, scroll, hourHeight, settings.dayStart, allDayOpen, { allDayOpen = it }, ::drop, settings.eventMinutes, onRange = ::addRange)
                            }
                        }
                    }
                }
            }
        }
    }

    // The pager is made again at the month picked, in whichever view is open.
    jumping?.let { shown ->
        JumpDialog(shown, today, onPick = { ym ->
            jumping = null
            anchorState.jump(Jump.dateOf(ym, today))
        }, onDismiss = { jumping = null })
    }

    popup?.let { day ->
        val list = occurrences(graph, day, day, revision, settings.holidays)
        DayPopup(day, Agenda.sortDay(list, day), look, onEvent = ::open, onAdd = {
            popup = null
            add(day)
        }, onDayView = {
            popup = null
            anchor = day
            view = View.DAY
        }, onDismiss = { popup = null })
    }

    if (stack.isNotEmpty()) Cover()
    when (val top = stack.lastOrNull()) {
        is Screen.Edit -> {
            val state = top.state
            val occ = top.occ
            fun close() {
                stack.removeAll { it is Screen.Edit }
            }
            // A date of a series stays in its calendar unless the whole series is saved; the
            // event's own calendar is offered even when it can't take changes (to show it).
            val choices = if (top.locked) calendars.filter { it.id == state.calendarId } else writable
            // The laptop's suggestions learn from the events already there, read once the editor opens.
            val history by produceState<EventRepository.History?>(null, top) { value = graph.events.history() }
            val aids = editorAids(graph, settings, state, history, now, zone, EntryContext(today, firstDay), if (occ == null) defaults else null)
            EditorScreen(
                state, occ == null, choices, look,
                onCancel = { stack.removeAt(stack.lastIndex) },
                onSave = {
                    val draft = state.draft()
                    fun save(s: Scope) {
                        asking = null
                        scope.launch {
                            if (occ == null) graph.events.create(state.calendarId, draft)
                            else graph.events.update(occ, draft, s, state.calendarId)
                            anchor = draft.startDate
                            close()
                        }
                    }
                    when {
                        occ == null -> save(Scope.ALL)
                        !state.changed() -> close()
                        // "This event", "This and following events" or "All events" is asked when there is something to save.
                        occ.recurring && state.calendarId == occ.calendarId -> asking = "Save" to ::save
                        else -> save(Scope.ALL)
                    }
                },
                locked = top.locked,
                syncProblem = top.problem,
                onDelete = occ?.let { o ->
                    {
                        fun delete(s: Scope) {
                            asking = null
                            scope.launch {
                                undo = graph.events.delete(o, s)?.let { "Deleted" to it }
                                close()
                            }
                        }
                        if (o.recurring) asking = "Delete" to ::delete else delete(Scope.ALL)
                    }
                },
                onCopy = {
                    // A new event with the same fields, in a calendar that can take it.
                    val cal = writable.firstOrNull { it.id == state.calendarId }?.id ?: defaultCalendar()
                    if (cal != null) stack += Screen.Edit(EditorState(state.draft().copy(reminders = state.reminders ?: defaults.forNew(state.allDay)), cal), null)
                },
                onShare = occ?.let { o -> { scope.launch { shareEvent(context, o.title, graph.events.shareText(o)) } } },
                onShareText = occ?.let { o -> { shareText(context, o.title, Format.shareText(o, look.h24, zone)) } },
                onKeepMine = { occ?.let { o -> scope.launch { graph.events.keepMine(o.resourceId); close() } } },
                onKeepTheirs = {
                    occ?.let { o ->
                        scope.launch {
                            val _ = runCatching { graph.engine.keepTheirs(o.resourceId) }
                            graph.syncSoon(0)
                            close()
                        }
                    }
                },
                aids = aids,
                templates = templates,
                onSaveTemplate = {
                    graph.templates.put(state.template())
                    android.widget.Toast.makeText(context, "Template saved", android.widget.Toast.LENGTH_SHORT).show()
                },
                onRemoveTemplate = { graph.templates.remove(it) },
            )
        }
        Screen.Search -> {
            var query by rememberSaveable { mutableStateOf("") }
            var past by rememberSaveable { mutableStateOf(false) }
            val results by produceState(emptyList<Occurrence>(), query, past, revision) {
                delay(200)
                value = graph.events.search(query, past)
            }
            SearchScreen(query, { query = it }, past, { past = it }, results, look, onBack = { stack.removeAt(stack.lastIndex) }, onEvent = ::open)
        }
        Screen.Options -> OptionsList(onPage = { stack += Screen.Option(it) }, onBack = { stack.removeAt(stack.lastIndex) })
        is Screen.Option -> OptionPageScreen(
            top.page, settings, calendars,
            onChange = { change ->
                val before = graph.settings.value
                graph.settings.update(change)
                val after = graph.settings.value
                if (after.syncMinutes != before.syncMinutes) scope.launch { if (graph.wantsSync()) SyncWork.keep(context, after.syncMinutes) }
                scope.launch { graph.reminders.rearm() }
                graph.refreshWidgets()
            },
            onColor = { id, color -> scope.launch { graph.events.setColor(id, color, graph.settings) } },
            onBack = { stack.removeAt(stack.lastIndex) },
        )
        Screen.Accounts -> {
            var connecting by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            // Sign out asks first, with the changes it would throw away (null: not asking).
            var signingOut by remember { mutableStateOf<Int?>(null) }
            val problems by produceState(emptyList<Problem>(), revision) { value = graph.events.problems() }
            val feeds by produceState(emptyList<com.xern.xrncal.data.Subscription>(), revision) { value = graph.feeds.list() }
            var subscribing by remember { mutableStateOf(false) }
            var feedError by remember { mutableStateOf<String?>(null) }
            var refreshing by remember { mutableStateOf<String?>(null) }
            // Remove asks first (null: not asking).
            var removing by remember { mutableStateOf<com.xern.xrncal.data.Subscription?>(null) }
            val account = AccountView(graph.account.address, graph.account.user, graph.account.connected, status, calendars.count { it.group == EventRepository.SERVER_GROUP })
            AccountsScreen(
                account, problems, look, connecting, error,
                onBack = { stack.removeAt(stack.lastIndex) },
                onConnect = { a, u, p ->
                    connecting = true
                    error = null
                    scope.launch {
                        error = graph.connect(a, u, p)
                        connecting = false
                        if (error == null) SyncWork.keep(context, settings.syncMinutes)
                    }
                },
                onSync = { scope.launch { graph.syncNow(everyFeed = true) } },
                onSignOut = { scope.launch { signingOut = graph.events.unsent() } },
                onKeepMine = { id -> scope.launch { graph.events.keepMine(id) } },
                onKeepTheirs = { id -> scope.launch { val _ = runCatching { graph.engine.keepTheirs(id) } } },
                feeds = feeds,
                subscribing = subscribing,
                feedError = feedError,
                refreshing = refreshing,
                onSubscribe = { link, name ->
                    subscribing = true
                    feedError = null
                    scope.launch {
                        feedError = graph.subscribe(link, name)
                        subscribing = false
                        if (feedError == null) SyncWork.keep(context, settings.syncMinutes)
                    }
                },
                onRefreshFeed = { id ->
                    refreshing = id
                    scope.launch {
                        // A failure is kept on the subscription's row.
                        val _ = graph.refreshFeed(id)
                        refreshing = null
                    }
                },
                onRemoveFeed = { id -> removing = feeds.firstOrNull { it.id == id } },
            )
            removing?.let { f ->
                RemoveFeedDialog(f.name, onRemove = {
                    removing = null
                    scope.launch {
                        graph.unsubscribe(f.id)
                        if (!graph.wantsSync()) SyncWork.stop(context)
                    }
                }, onDismiss = { removing = null })
            }
            signingOut?.let { unsent ->
                SignOutDialog(unsent, onSignOut = {
                    signingOut = null
                    scope.launch {
                        graph.signOut()
                        // The subscriptions still sync without the account.
                        if (!graph.wantsSync()) SyncWork.stop(context)
                    }
                }, onDismiss = { signingOut = null })
            }
        }
        null -> Unit
    }

    asking?.let { (what, go) -> ScopeDialog(what, { go(Scope.THIS) }, { go(Scope.FOLLOWING) }, { go(Scope.ALL) }, { asking = null }) }
    dropping?.let { d -> DropDialog(d, look, { moveDrop(d) }, { series -> copyDrop(d, series) }, { dropping = null }) }

    // "Deleted", "Moved" or "Changed" with Undo for a few seconds, as the laptop does.
    undo?.let { shown ->
        val (label, u) = shown
        LaunchedEffect(shown) {
            delay(UNDO_MS)
            if (undo === shown) undo = null
        }
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
            Row(
                Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).background(ink.sheet).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = type(15, color = ink.text), modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    undo = null
                    scope.launch { graph.events.undo(u) }
                }) { Text("Undo", style = type(15, FontWeight.SemiBold, ink.accent)) }
            }
        }
    }
}

/** How the screens draw: the calendars' colours, today, the clock, the zone, and the Views options. */
fun lookOf(context: android.content.Context, settings: com.xern.xrncal.data.Settings, calendars: List<CalendarInfo>, today: LocalDate): Look {
    val zone = settings.zoneId()
    return Look(
        colors = calendars.associate { it.id to it.color }, today = today, h24 = Format.is24(context, settings.clock),
        lunar = settings.lunar, weekNumbers = settings.weekNumbers, zone = zone,
        readOnly = calendars.filter { it.readOnly }.map { it.id }.toSet(),
        monthTimes = settings.monthTimes,
        secondZone = settings.secondZone?.let { runCatching { ZoneId.of(it) }.getOrNull() }?.takeIf { it.rules != zone.rules },
    )
}

/** The calendars a new event can go in: neither read-only nor a holiday calendar. */
fun writableOf(calendars: List<CalendarInfo>): List<CalendarInfo> = calendars.filter { !it.readOnly && HolidayCalendar.of(it.id) == null }

/** Where a new event goes: Options' default calendar, else the server's first, else the phone's. */
fun defaultCalendarOf(writable: List<CalendarInfo>, chosen: String?): String? = writable.firstOrNull { it.id == chosen }?.id
    ?: writable.firstOrNull { it.group == EventRepository.SERVER_GROUP }?.id ?: writable.firstOrNull()?.id

/**
 * The editor's aids as Options set them: the emoji panel, the title and place suggestions learnt
 * from [history], typed dates ([entry], for a new event) and the time steps.
 */
fun editorAids(
    graph: Graph,
    settings: com.xern.xrncal.data.Settings,
    state: EditorState,
    history: EventRepository.History?,
    now: java.time.Instant,
    zone: ZoneId,
    entry: EntryContext?,
    reminderDefaults: Reminders.Defaults?,
) = EditorAids(
    emoji = settings.emoji,
    emojiFavorites = TitleEmoji.favorites(settings.emojiUse),
    onEmoji = { e -> graph.settings.update { it.copy(emojiUse = TitleEmoji.recordUse(it.emojiUse, e)) } },
    titles = { q ->
        if (!settings.suggestions || history == null) emptyList()
        else {
            val at = if (state.allDay) TitleSuggestions.floatingDay(state.startDate) else java.time.LocalDateTime.of(state.startDate, state.startTime).atZone(state.zone).toInstant()
            TitleSuggestions.rank(history.titles, q, at, state.allDay, now, zone)
        }
    },
    places = { q -> history?.takeIf { settings.suggestions }?.let { LocationSuggestions.rank(it.places, q, now) }.orEmpty() },
    entry = entry,
    preferredZones = settings.preferredZones,
    timeStep = settings.timeStep,
    eventMinutes = settings.eventMinutes,
    reminderDefaults = reminderDefaults,
)

/** What the List view read for [window]: its [rows], and the nearest days with events past an empty end ([AgendaWindow.next]). */
private data class ListRead(val window: AgendaWindow, val rows: List<Agenda.Row>, val earlier: LocalDate?, val later: LocalDate?)

/** How long "Deleted" offers Undo. */
private const val UNDO_MS = 6_000L

/** An event as an .ics file through Android's share sheet (written to the app's cache, shared by its file provider). */
private suspend fun shareEvent(context: android.content.Context, title: String, ics: String) {
    val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val dir = java.io.File(context.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val name = title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(60).ifEmpty { "event" } + ".ics"
        val file = java.io.File(dir, name)
        file.writeText(ics)
        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/calendar")
        .putExtra(android.content.Intent.EXTRA_STREAM, uri)
        .putExtra(android.content.Intent.EXTRA_SUBJECT, title)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(android.content.Intent.createChooser(send, "Share"))
}

/** An event as plain text through Android's share sheet, for a chat ([Format.shareText]). */
private fun shareText(context: android.content.Context, title: String, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
        .putExtra(android.content.Intent.EXTRA_SUBJECT, title)
    context.startActivity(android.content.Intent.createChooser(send, "Share"))
}

/**
 * Calls [onPage] whenever the pager settles on a page, the first one included, unless [anchor] has
 * jumped since the pager was made: that pager is on its way out (see [Anchor]).
 */
@Composable
private fun Follow(pager: PagerState, anchor: Anchor, onPage: (Int) -> Unit) {
    val turn = anchor.turn
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { p -> anchor.settled(turn) { onPage(p) } } }
}

/** The events from [from] to [to], read again when anything changes; the last ones stay until then. */
@Composable
fun occurrences(graph: Graph, from: LocalDate, to: LocalDate, revision: Long, holidays: Set<String>): List<Occurrence> {
    val state = produceState(emptyList<Occurrence>(), from, to, revision, holidays) { value = graph.events.occurrences(from, to) }
    return state.value
}
