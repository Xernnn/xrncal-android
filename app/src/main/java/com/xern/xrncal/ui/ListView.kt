package com.xern.xrncal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.xern.xrncal.domain.Agenda
import com.xern.xrncal.domain.AgendaWindow
import com.xern.xrncal.domain.MonthLayout
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.domain.WeekStart
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

/**
 * One Calendar's list: a compact month pinned on top (week numbers, one-letter weekdays, and above
 * each date thin bars in its events' colours, one bar across the days of a span), then every day
 * with events, each under a "24 FRIDAY" header (today's red, with its lunar date), a month header
 * when the month changes, and the day's events as one block of cards in their colours.
 */
@Composable
fun ListPage(
    month: YearMonth,
    firstDay: DayOfWeek,
    monthEvents: List<Occurrence>,
    listEvents: List<Occurrence>,
    from: LocalDate,
    to: LocalDate,
    look: Look,
    onDate: (LocalDate) -> Unit,
    onEvent: (Occurrence) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(LocalInk.current.page)) {
        MiniMonth(month, firstDay, monthEvents, look, onDate)
        AgendaList(listEvents, from, to, look, onEvent)
    }
}

/** The days with events from [from] to [to], under their headers. */
@Composable
fun AgendaList(listEvents: List<Occurrence>, from: LocalDate, to: LocalDate, look: Look, onEvent: (Occurrence) -> Unit, state: LazyListState = rememberLazyListState()) =
    AgendaRows(Agenda.rows(Agenda.group(listEvents, from, to)), look, onEvent, state)

/**
 * The list's [rows] (Agenda.rows): each keyed by what it shows, so rows read in above keep the
 * screen where it is. [hold], when given, is what a finger held on an event (listed on a day) does.
 */
@Composable
fun AgendaRows(rows: List<Agenda.Row>, look: Look, onEvent: (Occurrence) -> Unit, state: LazyListState = rememberLazyListState(), hold: ((Occurrence, LocalDate) -> Modifier)? = null) {
    val ink = LocalInk.current
    // Room under the last day, as padding: a blank item there was all the list held before its
    // days were read, and the list then kept it in view, at the end.
    LazyColumn(Modifier.fillMaxSize().background(ink.page), state = state, contentPadding = PaddingValues(bottom = 80.dp)) {
        for (row in rows) {
            val day = row.day
            when (row.kind) {
                Agenda.Kind.MONTH -> item(key = row.key) {
                    Text(Format.monthUpper(day.date, look.today), style = type(24, color = ink.text), modifier = Modifier.padding(start = 24.dp, top = 22.dp, bottom = 2.dp))
                }
                Agenda.Kind.DAY -> item(key = row.key) {
                    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                        Text(Format.listDay(day.date), style = type(15, FontWeight.Medium, if (day.date == look.today) ink.today else ink.text))
                        Spacer(Modifier.weight(1f))
                        look.weather[day.date]?.let { WeatherMark(it) }
                        // As wide as the full moon's chip, so the weather stands in one column down the list.
                        if (look.lunar) Box(Modifier.widthIn(min = 56.dp), contentAlignment = Alignment.CenterEnd) { LunarMark(day.date, Format.lunar(day.date), type(12, color = ink.lunar)) }
                    }
                }
                Agenda.Kind.EVENTS -> item(key = row.key) {
                    Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(4.dp)), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        for (o in day.items) EventCard(o, look, day.date, { onEvent(o) }, RoundedCornerShape(0.dp), drag = hold?.invoke(o, day.date) ?: Modifier)
                    }
                }
            }
        }
    }
}

/** The pinned month above the list. */
@Composable
fun MiniMonth(month: YearMonth, firstDay: DayOfWeek, events: List<Occurrence>, look: Look, onDate: (LocalDate) -> Unit, over: LocalDate? = null, onCell: ((LocalDate, Rect) -> Unit)? = null) {
    val ink = LocalInk.current
    val weeks = MonthLayout.weeks(month, firstDay, rows = null)
    Column(Modifier.fillMaxWidth().background(ink.bar).padding(bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            if (look.weekNumbers) Spacer(Modifier.width(30.dp))
            for (d in WeekStart.order(firstDay)) {
                Text(Format.weekdayLetter(d), style = type(12, color = ink.muted), textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        for (week in weeks) {
            val layout = MonthLayout.week(week, events, lanes = 3)
            Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                if (look.weekNumbers) Text("${WeekStart.isoWeekOfRow(week.first())}", style = type(11, color = ink.muted), textAlign = TextAlign.Center, modifier = Modifier.width(30.dp))
                BoxWithConstraints(Modifier.weight(1f).height(30.dp)) {
                    val cell = maxWidth / 7
                    for (bar in layout.bars) {
                        Box(
                            Modifier.offset(x = cell * bar.from + 8.dp, y = (2 + bar.lane * 4).dp)
                                .width(cell * (bar.to - bar.from + 1) - 16.dp).height(3.dp)
                                .clip(RoundedCornerShape(2.dp)).background(look.color(bar.occurrence)),
                        )
                    }
                    Row(Modifier.fillMaxSize()) {
                        for (d in week) {
                            val today = d == look.today
                            Box(
                                Modifier.weight(1f).height(30.dp)
                                    .then(if (onCell == null) Modifier else Modifier.onGloballyPositioned { onCell(d, it.boundsInRoot()) })
                                    // The day a held event would go to.
                                    .then(if (d == over && d.month == month.month) Modifier.border(1.5.dp, ink.accent, RoundedCornerShape(4.dp)) else Modifier)
                                    .clickable { onDate(d) },
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                Text(
                                    "${d.dayOfMonth}",
                                    style = type(16, if (today) FontWeight.Bold else FontWeight.Normal, when {
                                        today -> ink.today
                                        d.month == month.month -> ink.text
                                        else -> ink.faint
                                    }),
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What the List view read for [window]: its [rows], and the nearest days with events past an empty end ([AgendaWindow.next]). */
private data class ListRead(val window: AgendaWindow, val rows: List<Agenda.Row>, val earlier: LocalDate?, val later: LocalDate?)

/** An event held in the list, listed on [day]: the finger at [finger], in the root's px. */
@Stable
private class ListLift(val occurrence: Occurrence, val day: LocalDate, finger: Offset) {
    var finger by mutableStateOf(finger)
}

/**
 * The List view: the small month over the list, opened at [anchor]'s date. The list keeps going
 * either way (AgendaWindow), and the small month and the title ([onMonth]) follow the month the
 * list shows at its top as it is scrolled. Swiping the small month brings the list to that month
 * (today in this month), tapping a date to that date, every time; a date already read is scrolled
 * to, one further off is read anew. An event held and dragged onto a date of the small month moves
 * there by whole days, as in the month view ([onDrop]). [read] reads the events from a day to a
 * day, [dayWithEvents] the nearest day with events past one, and [monthEvents] the small month's.
 */
@Composable
fun ListScreen(
    base: YearMonth,
    anchor: Anchor,
    firstDay: DayOfWeek,
    look: Look,
    revision: Any?,
    read: suspend (LocalDate, LocalDate) -> List<Occurrence>,
    dayWithEvents: suspend (LocalDate, Boolean, LocalDate) -> LocalDate?,
    monthEvents: @Composable (LocalDate, LocalDate) -> List<Occurrence>,
    onEvent: (Occurrence) -> Unit,
    onMonth: (YearMonth) -> Unit,
    onToday: (() -> Unit) -> Unit = {},
    onDrop: ((Drop) -> Unit)? = null,
) {
    val ink = LocalInk.current
    val today = look.today
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    fun pageOf(m: YearMonth) = Pages.of(Pages.MONTHS, ChronoUnit.MONTHS.between(base, m))
    fun monthOf(page: Int): YearMonth = base.plusMonths((page - Pages.MONTHS).toLong())
    val start = remember { anchor.date }
    val pager = rememberPagerState(initialPage = pageOf(YearMonth.from(start))) { 2 * Pages.MONTHS }
    val listState = rememberLazyListState()
    var window by remember { mutableStateOf(AgendaWindow(start)) }
    // The date to bring to the top once its days are read; null once it is there.
    var target by remember { mutableStateOf<LocalDate?>(start) }
    // The row at the top (its key) and how far into it, while months read in above come in.
    var keep by remember { mutableStateOf<Pair<String, Int>?>(null) }
    // The month at the list's top, which the small month shows.
    var listMonth by remember { mutableStateOf(YearMonth.from(start)) }
    // Whether the owner scrolled the list since it was last sent somewhere: only then does the small month follow it.
    var scrolled by remember { mutableStateOf(false) }
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) scrolled = true }

    val reading by produceState<ListRead?>(null, window, revision) {
        val w = window
        val rows = Agenda.rows(Agenda.group(read(w.from, w.to), w.from, w.to))
        val earlier = if (w.emptyBefore(rows.firstOrNull()?.date)) dayWithEvents(w.from, true, w.oldest) else null
        val later = if (w.emptyAfter(rows.lastOrNull()?.date)) dayWithEvents(w.to, false, w.newest) else null
        value = ListRead(w, rows, earlier, later)
    }
    val rows = reading?.rows.orEmpty()

    /** The list to [day]: scrolled there when its days are read, else read anew from it. */
    fun go(day: LocalDate) {
        scrolled = false
        listMonth = YearMonth.from(day)
        anchor.date = day
        val r = reading
        if (r != null && r.window == window && !day.isBefore(window.from) && !day.isAfter(window.to)) {
            target = null
            scope.launch { listState.scrollToItem(Agenda.indexOf(r.rows, day)) }
        } else {
            target = day
            window = AgendaWindow(day)
        }
    }

    // At the date asked for once its days are read; rows read in above it later keep the screen where it is.
    LaunchedEffect(reading) {
        val r = reading ?: return@LaunchedEffect
        val t = target ?: return@LaunchedEffect
        if (r.window != window) return@LaunchedEffect
        // Asked for the measure that brings these rows in, so the list doesn't keep a row it held
        // before them in view (it kept the blank at its foot when it opened, and so opened at its end).
        listState.requestScrollToItem(Agenda.indexOf(r.rows, t))
        target = null
    }
    // Months read in above the top row: it stays where it was, by its key, before the rows are laid
    // out. The list kept it by itself only when it found it near its old place; half a year of a
    // busy calendar is hundreds of rows, so it stayed at the old place instead, half a year back,
    // near the top again, and read on and on up.
    SideEffect {
        val r = reading
        val k = keep ?: return@SideEffect
        if (r == null || r.window != window) return@SideEffect
        val at = r.rows.indexOfFirst { it.key == k.first }
        if (at >= 0) listState.requestScrollToItem(at, k.second)
        keep = null
    }
    // Near either end, more is read.
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            if (target != null || keep != null) null else Triple(info.visibleItemsInfo.firstOrNull()?.index ?: 0, info.visibleItemsInfo.lastOrNull()?.index ?: 0, info.totalItemsCount)
        }.collect { shown ->
            val (first, last, count) = shown ?: return@collect
            // Not laid out yet.
            if (count == 0) return@collect
            val r = reading ?: return@collect
            if (r.window != window) return@collect
            // Laid out with other rows than these yet (none when it opens): reading on from them read both ways at once.
            if (count != r.rows.size) return@collect
            val next = r.window.next(first, last, count, r.rows.firstOrNull()?.date, r.rows.lastOrNull()?.date, r.earlier, r.later)
            if (next.from.isBefore(r.window.from)) r.rows.getOrNull(listState.firstVisibleItemIndex)?.let { keep = it.key to listState.firstVisibleItemScrollOffset }
            window = next
        }
    }
    // The small month follows the list as it is scrolled.
    LaunchedEffect(listState) {
        snapshotFlow { if (!scrolled || target != null) null else reading?.rows?.getOrNull(listState.firstVisibleItemIndex)?.date }
            .collect { day ->
                if (day == null) return@collect
                anchor.date = day
                val m = YearMonth.from(day)
                if (m != listMonth) {
                    listMonth = m
                    pager.scrollToPage(pageOf(m))
                }
            }
    }
    // A swipe of the small month to another month brings the list there.
    val turn = anchor.turn
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            anchor.settled(turn) {
                val m = monthOf(page)
                if (m != listMonth) go(if (m == YearMonth.from(today)) today else m.atDay(1))
            }
        }
    }
    onMonth(monthOf(pager.currentPage))
    onToday {
        go(today)
        scope.launch { pager.animateScrollToPage(pageOf(YearMonth.from(today))) }
    }

    // An event held and dragged to a day of the small month.
    var lift by remember { mutableStateOf<ListLift?>(null) }
    // Where each day of the small months and each event card is, in the root's px; the list stays put while an event is held.
    val cells = remember { mutableMapOf<Pair<Int, LocalDate>, Rect>() }
    val cards = remember { mutableMapOf<Pair<String, LocalDate>, Offset>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val over by remember { derivedStateOf { lift?.let { l -> cells.entries.firstOrNull { (_, r) -> !r.isEmpty && r.contains(l.finger) }?.key?.second } } }
    val drop by rememberUpdatedState(onDrop)
    val hold: ((Occurrence, LocalDate) -> Modifier)? = if (onDrop == null) null else { o, day ->
        if (o.calendarId in look.readOnly) {
            Modifier
        } else {
            Modifier.pointerInput(o.key, day) {
                holdAndDrag(
                    onLift = { pos ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        lift = ListLift(o, day, (cards[o.key to day] ?: Offset.Zero) + pos)
                    },
                    onMove = { pos -> lift?.finger = (cards[o.key to day] ?: Offset.Zero) + pos },
                    onEnd = { dropped ->
                        val l = lift
                        val to = over
                        lift = null
                        if (dropped && l != null && to != null && to != l.day) drop?.invoke(Drop.Days(l.occurrence, ChronoUnit.DAYS.between(l.day, to)))
                    },
                )
            }.onGloballyPositioned { cards[o.key to day] = it.positionInRoot() }
        }
    }

    Box(Modifier.fillMaxSize().background(ink.page).onGloballyPositioned { origin = it.positionInRoot() }) {
        Column {
            HorizontalPager(pager, beyondViewportPageCount = 1) { page ->
                val m = monthOf(page)
                val grid = MonthLayout.weeks(m, firstDay, rows = null)
                MiniMonth(m, firstDay, monthEvents(grid.first().first(), grid.last().last()), look, { d -> go(d) }, over = over, onCell = { d, r -> cells[page to d] = r })
            }
            AgendaRows(rows, look, onEvent, listState, hold)
        }
        // The held event under the finger.
        lift?.let { l ->
            val density = LocalDensity.current
            Ghost(
                l.occurrence, look, null, 0,
                Modifier.offset { IntOffset((l.finger.x - origin.x).toInt() - with(density) { 80.dp.roundToPx() }, (l.finger.y - origin.y).toInt() - with(density) { 44.dp.roundToPx() }) }
                    .width(160.dp).height(28.dp),
            )
        }
    }
}
