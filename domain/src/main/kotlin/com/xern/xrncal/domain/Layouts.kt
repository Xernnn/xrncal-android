package com.xern.xrncal.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The month grid: which days its rows hold, and where each event's bar goes in a week row. */
object MonthLayout {
    /**
     * The weeks shown for [month], from the week its first day falls in: [rows] of them (six fit
     * every month), or just as many as the month needs when [rows] is null.
     */
    fun weeks(month: YearMonth, first: DayOfWeek, rows: Int? = 6): List<List<LocalDate>> {
        val start = WeekStart.startOfWeek(month.atDay(1), first)
        val needed = ((ChronoUnit.DAYS.between(start, month.atEndOfMonth()) / 7) + 1).toInt()
        val n = rows ?: needed
        return (0 until n).map { w -> (0 until 7).map { d -> start.plusDays((w * 7 + d).toLong()) } }
    }

    /** One bar in a week row: columns [from]..[to] (0-6) on line [lane]. */
    data class Bar(val occurrence: Occurrence, val from: Int, val to: Int, val lane: Int, val continuesBefore: Boolean, val continuesAfter: Boolean)

    /** A week row: its bars, and per day how many events didn't fit ("+N"). */
    data class Week(val days: List<LocalDate>, val bars: List<Bar>, val more: List<Int>)

    /**
     * How many one-line chips fit a month cell [cellHeight] tall under its [header] (the day's
     * number), [lane] tall each with [gap] between: One Calendar fills the cell, about five on the
     * owner's phone. At least one.
     */
    fun lanes(cellHeight: Float, header: Float, lane: Float, gap: Float): Int =
        maxOf(1, ((cellHeight - header + gap) / (lane + gap)).toInt())

    /**
     * Lays out one week row with [lanes] lines a day. Events that span days come first, longest
     * first, then the day's all-day events, then timed ones by start, each on the first line free
     * across its days. What doesn't fit is counted in [Week.more]: One Calendar shows "+N" beside
     * the day's number, so no line is kept back for it unless [keepLineForMore] (a "+N" drawn on
     * the last line instead). [days] is a week, or fewer days (the day view's strip).
     */
    fun week(days: List<LocalDate>, occurrences: List<Occurrence>, lanes: Int, keepLineForMore: Boolean = false): Week {
        val first = days.first()
        val last = days.last()
        val items = occurrences.filter { !it.firstDay.isAfter(last) && !it.lastDay.isBefore(first) }
            .sortedWith(
                compareBy<Occurrence>({ if (it.multiDay) 0 else if (it.allDay) 1 else 2 })
                    .thenBy { if (it.multiDay) -ChronoUnit.DAYS.between(maxOf(it.firstDay, first), minOf(it.lastDay, last)) else 0 }
                    .thenBy { it.firstDay }
                    .thenBy { it.start }
                    .thenBy { it.title },
            )
        val n = days.size
        val taken = Array(n) { BooleanArray(items.size + 1) }
        data class Placed(val o: Occurrence, val from: Int, val to: Int, val lane: Int)
        val placed = items.map { o ->
            val from = maxOf(0, ChronoUnit.DAYS.between(first, o.firstDay).toInt())
            val to = minOf(n - 1, ChronoUnit.DAYS.between(first, o.lastDay).toInt())
            var lane = 0
            while ((from..to).any { taken[it][lane] }) lane++
            for (c in from..to) taken[c][lane] = true
            Placed(o, from, to, lane)
        }
        val total = IntArray(n)
        placed.forEach { p -> for (c in p.from..p.to) total[c]++ }
        val limit = IntArray(n) { if (keepLineForMore && total[it] > lanes) maxOf(0, lanes - 1) else lanes }
        val bars = mutableListOf<Bar>()
        val shown = IntArray(n)
        for (p in placed) {
            // A bar shows on the days where its line is within that day's limit, in runs.
            var c = p.from
            while (c <= p.to) {
                if (p.lane >= limit[c]) {
                    c++
                    continue
                }
                val runStart = c
                while (c + 1 <= p.to && p.lane < limit[c + 1]) c++
                bars += Bar(p.o, runStart, c, p.lane, continuesBefore = runStart > p.from || p.o.firstDay.isBefore(days[runStart]), continuesAfter = c < p.to || p.o.lastDay.isAfter(days[c]))
                for (k in runStart..c) shown[k]++
                c++
            }
        }
        return Week(days, bars, (0 until n).map { total[it] - shown[it] })
    }
}

/** The list view: upcoming events grouped by day, days without any left out. */
object Agenda {
    data class Day(val date: LocalDate, val items: List<Occurrence>)

    /** Each event on every day it covers from [from] to [to]: all-day ones first, then by start. */
    fun group(occurrences: List<Occurrence>, from: LocalDate, to: LocalDate): List<Day> {
        val byDay = sortedMapOf<LocalDate, MutableList<Occurrence>>()
        for (o in occurrences) {
            for (d in AllDay.days(o.firstDay, o.lastDay, from..to)) {
                if (d.isBefore(from) || d.isAfter(to)) continue
                byDay.getOrPut(d) { mutableListOf() } += o
            }
        }
        return byDay.map { (d, list) -> Day(d, sortDay(list, d)) }
    }

    fun sortDay(list: List<Occurrence>, day: LocalDate): List<Occurrence> =
        list.sortedWith(compareBy<Occurrence>({ !(it.allDay || (it.multiDay && it.firstDay.isBefore(day))) }, { it.start }, { it.end }, { it.title }))

    /** What a row of the list is: a month's name (where the month changes), a day's header, or the day's events. */
    enum class Kind { MONTH, DAY, EVENTS }

    data class Row(val kind: Kind, val date: LocalDate, val day: Day) {
        val key: String get() = when (kind) {
            Kind.MONTH -> "m" + java.time.YearMonth.from(date)
            Kind.DAY -> "d$date"
            Kind.EVENTS -> "e$date"
        }
    }

    /** The list's rows, in order: each day's header and events, a month's name before its first day after the list's first month. */
    fun rows(days: List<Day>): List<Row> {
        val out = ArrayList<Row>(days.size * 2)
        var lastMonth: java.time.YearMonth? = null
        for (day in days) {
            val ym = java.time.YearMonth.from(day.date)
            if (lastMonth != null && ym != lastMonth) out += Row(Kind.MONTH, day.date, day)
            lastMonth = ym
            out += Row(Kind.DAY, day.date, day)
            out += Row(Kind.EVENTS, day.date, day)
        }
        return out
    }

    /** The row the list opens at for [date]: the header of its first day with events from [date] on (the last row when none). */
    fun indexOf(rows: List<Row>, date: LocalDate): Int =
        rows.indexOfFirst { it.kind == Kind.DAY && !it.date.isBefore(date) }.takeIf { it >= 0 } ?: maxOf(0, rows.size - 1)
}

/**
 * The days the List view has read, as One Calendar's agenda keeps going: [STEP] months from the
 * date it was opened at ([start]), then [STEP] more at either end that comes within [NEAR] rows
 * of the screen. An end whose last [STEP] months brought no day with events reaches on to the
 * next one further out ([earlier] and [later], looked up by [emptyBefore] and [emptyAfter]), so
 * an empty half-year doesn't end the list; it stops once there is none (the past before the
 * calendars' first event), and never goes past [LIMIT] years from [start].
 */
data class AgendaWindow(val start: LocalDate, val from: LocalDate = start, val to: LocalDate = start.plusMonths(STEP)) {
    /** The furthest back and ahead the list goes. */
    val oldest: LocalDate get() = start.minusYears(LIMIT)
    val newest: LocalDate get() = start.plusYears(LIMIT)

    /**
     * Whether the [STEP] months last read at the top held no day with events, [firstDay] the first
     * read. The day where they meet the months read before counts as theirs, so a step that
     * reached a day found past an empty half-year ([earlier]) isn't empty.
     */
    fun emptyBefore(firstDay: LocalDate?): Boolean = from != start && firstDay?.isAfter(from.plusMonths(STEP)) != false

    /** Whether the [STEP] months last read at the end held no day with events, [lastDay] the last read (see [emptyBefore]). */
    fun emptyAfter(lastDay: LocalDate?): Boolean = to != start.plusMonths(STEP) && lastDay?.isBefore(to.minusMonths(STEP)) != false

    /**
     * The span after the screen shows rows [first] to [last] of [rows] (the list's own count),
     * with [firstDay] and [lastDay] the first and last days with events read for this span, and
     * [earlier] and [later] the nearest days with events before [from] and after [to] (looked up
     * only for an end that is [emptyBefore] or [emptyAfter]; null: none, or not looked up).
     */
    fun next(first: Int, last: Int, rows: Int, firstDay: LocalDate?, lastDay: LocalDate?, earlier: LocalDate? = null, later: LocalDate? = null): AgendaWindow {
        val back = first < NEAR && from.isAfter(oldest) && (!emptyBefore(firstDay) || earlier != null)
        val ahead = last >= rows - 1 - NEAR && to.isBefore(newest) && (!emptyAfter(lastDay) || later != null)
        if (!back && !ahead) return this
        // Past an empty half-year, the step reaches the next day with events and goes [STEP] months on from it.
        val nextFrom = minOf(from.minusMonths(STEP), earlier?.takeIf { emptyBefore(firstDay) }?.minusMonths(STEP) ?: from).let { maxOf(it, oldest) }
        val nextTo = maxOf(to.plusMonths(STEP), later?.takeIf { emptyAfter(lastDay) }?.plusMonths(STEP) ?: to).let { minOf(it, newest) }
        return copy(from = if (back) nextFrom else from, to = if (ahead) nextTo else to)
    }

    companion object {
        const val STEP = 6L
        const val NEAR = 10
        const val LIMIT = 100L
    }
}

/** The time grid of the day and week views: where each timed event sits and how wide. */
object DayLayout {
    /**
     * Where the grid's scroll goes when its range becomes [max]: to [target] (the day's start,
     * 08:00), held within the range, as long as nothing moved it since it was last [placed] there
     * (null: never yet). Null leaves it where it is.
     *
     * The range isn't final at the first layout: placing it once then stopped the grid wherever
     * that early, shorter range ended (04:00 on the owner's phone), and nothing put it back.
     */
    /**
     * The blank below midnight, in the grid's units, that lets [dayStart] reach the top of a
     * [viewport] [hour]s tall: the day's start to midnight may be shorter than the screen (8 to 24
     * at 45 dp is 720 dp on a 750 dp grid), and then the grid could only scroll to 07:20, or to
     * 04:00 at the old 40 dp. One Calendar leaves the same blank under its last hour.
     */
    fun roomBelow(viewport: Float, hour: Float, dayStart: Int): Float =
        maxOf(0f, viewport - hour * (24 - dayStart))

    fun openAt(max: Int, value: Int, placed: Int?, target: Int): Int? = when {
        max <= 0 -> null
        placed == null || value == placed -> target.coerceIn(0, max)
        else -> null
    }

    /** An event on one day's grid: minutes from the top by the clock face, and its column of [columns]. */
    data class Placed(val occurrence: Occurrence, val startMin: Int, val endMin: Int, val column: Int, val columns: Int)

    /** The shortest an event is drawn, so a five-minute one can still be tapped. */
    const val MIN_MINUTES = 30

    fun day(day: LocalDate, occurrences: List<Occurrence>, zone: ZoneId): List<Placed> {
        val timed = occurrences.filter { !it.allDay && !it.firstDay.isAfter(day) && !it.lastDay.isBefore(day) }
            .map { o ->
                val s = ClockMinutes.ofDay(o.start.atZone(zone), day)
                val e = ClockMinutes.ofDay(o.end.atZone(zone), day)
                Triple(o, s, maxOf(e, s + MIN_MINUTES).coerceAtMost(ClockMinutes.DAY).let { if (it <= s) s + 1 else it })
            }
            .sortedWith(compareBy({ it.second }, { -it.third }, { it.first.title }))
        val out = mutableListOf<Placed>()
        var cluster = mutableListOf<Triple<Occurrence, Int, Int>>()
        var clusterEnd = -1
        fun flush() {
            if (cluster.isEmpty()) return
            val columnEnds = mutableListOf<Int>()
            val cols = cluster.map { (_, s, e) ->
                var c = columnEnds.indexOfFirst { it <= s }
                if (c < 0) {
                    columnEnds += e
                    c = columnEnds.size - 1
                } else {
                    columnEnds[c] = e
                }
                c
            }
            cluster.forEachIndexed { i, (o, s, e) -> out += Placed(o, s, e, cols[i], columnEnds.size) }
            cluster = mutableListOf()
        }
        for (t in timed) {
            if (t.second >= clusterEnd) flush()
            cluster += t
            clusterEnd = maxOf(clusterEnd, t.third)
        }
        flush()
        return out
    }

    /** The day's all-day events and timed ones running across it from another day. */
    fun allDay(day: LocalDate, occurrences: List<Occurrence>): List<Occurrence> =
        occurrences.filter { it.allDay && !it.firstDay.isAfter(day) && !it.lastDay.isBefore(day) }.sortedWith(compareBy({ it.firstDay }, { it.title }))

    /**
     * The lines of all-day events the strip above the hours shows while it is shut. The owner's
     * days with many all-day events (holidays, trips, deadlines) pushed the hours down: up to
     * 1.4.0 the strip grew to ten lines before it scrolled, 250 dp of a 700 dp grid.
     */
    const val COLLAPSED_ROWS = 3

    /** The lines the strip shows once opened, before the rest scroll within it (about a quarter of the owner's grid). */
    const val OPEN_ROWS = 8

    /** The all-day area over [rows] rows of chips: [shown] of them on screen, and whether the rest [scrolls]. */
    data class AllDayArea(val rows: Int, val shown: Int, val scrolls: Boolean) {
        /**
         * Its height, rows [lane] tall with [gap] between: the rows on screen, and when it scrolls
         * half of the next one under them, so that the cut chip shows there's more.
         */
        fun height(lane: Float, gap: Float): Float = span(shown, lane, gap) + if (scrolls) gap + lane / 2 else 0f

        /** The height of every row, to scroll through. */
        fun contentHeight(lane: Float, gap: Float): Float = span(rows, lane, gap)

        private fun span(n: Int, lane: Float, gap: Float) = if (n == 0) 0f else n * lane + (n - 1) * gap
    }

    /**
     * The all-day strip as drawn: its [bars], per day the events left out for a "+N" on the
     * strip's last line ([more]), its [area], and whether it [folds]: it has more lines than
     * [COLLAPSED_ROWS], so a tap opens or shuts it.
     */
    data class AllDayStrip(val bars: List<MonthLayout.Bar>, val more: List<Int>, val area: AllDayArea, val folds: Boolean) {
        /** The line a day's "+N" stands on. */
        val moreLane: Int get() = COLLAPSED_ROWS - 1
    }

    /**
     * The strip over [days] (a week, or the day view's one day). Up to [COLLAPSED_ROWS] lines it
     * shows them all. More, and shut: each event keeps the line it has when open, but a day with
     * an event below the third line shows its first two and "+N" on the third (N: its events left
     * out), as Google Calendar's phone app and One Calendar's month cells do; [open]: every line,
     * up to [OPEN_ROWS] on screen and the rest scrolled to, as the laptop's strip (ten lines there).
     */
    fun allDayStrip(days: List<LocalDate>, occurrences: List<Occurrence>, open: Boolean): AllDayStrip {
        val full = allDayWeek(days, occurrences)
        val rows = rows(full)
        if (rows <= COLLAPSED_ROWS) return AllDayStrip(full.bars, full.more, AllDayArea(rows, rows, false), folds = false)
        if (open) return AllDayStrip(full.bars, full.more, AllDayArea(rows, minOf(rows, OPEN_ROWS), rows > OPEN_ROWS), folds = true)
        val n = days.size
        val crowded = BooleanArray(n) { c -> full.bars.any { it.lane >= COLLAPSED_ROWS && c in it.from..it.to } }
        val limit = IntArray(n) { if (crowded[it]) COLLAPSED_ROWS - 1 else COLLAPSED_ROWS }
        val bars = mutableListOf<MonthLayout.Bar>()
        val more = IntArray(n)
        for (b in full.bars) {
            for (c in b.from..b.to) if (b.lane >= limit[c]) more[c]++
            // Shown in runs over the days where its line is within the day's limit.
            var c = b.from
            while (c <= b.to) {
                if (b.lane >= limit[c]) {
                    c++
                    continue
                }
                val runStart = c
                while (c + 1 <= b.to && b.lane < limit[c + 1]) c++
                bars += b.copy(from = runStart, to = c, continuesBefore = b.continuesBefore || runStart > b.from, continuesAfter = b.continuesAfter || c < b.to)
                c++
            }
        }
        return AllDayStrip(bars, more.toList(), AllDayArea(COLLAPSED_ROWS, COLLAPSED_ROWS, false), folds = true)
    }

    /**
     * The week's all-day events as bars across the days they cover, each on the first line free
     * ([MonthLayout.week]), with no limit on lines: none is left out for a "+N".
     */
    fun allDayWeek(days: List<LocalDate>, occurrences: List<Occurrence>): MonthLayout.Week =
        MonthLayout.week(days, occurrences.filter { it.allDay }, lanes = Int.MAX_VALUE)

    /** The lines a week's all-day bars take. */
    fun rows(week: MonthLayout.Week): Int = (week.bars.maxOfOrNull { it.lane } ?: -1) + 1
}

/** The year view: which calendar's colour tints each day (One Calendar and the laptop's year). */
object YearLayout {
    /**
     * For each day of [year] with events, the calendar with the most of them that day; a tie goes
     * to the calendar whose event comes first in [occurrences]' order (the views' order: all-day
     * first, then by start). An event counts on every day it covers.
     */
    fun tints(occurrences: List<Occurrence>, year: Int): Map<LocalDate, String> {
        val first = LocalDate.of(year, 1, 1)
        val last = LocalDate.of(year, 12, 31)
        val counts = HashMap<LocalDate, LinkedHashMap<String, Int>>()
        for (o in occurrences) {
            if (o.lastDay.isBefore(first) || o.firstDay.isAfter(last)) continue
            for (d in AllDay.days(o.firstDay, o.lastDay, first..last)) {
                if (d.isBefore(first) || d.isAfter(last)) continue
                val day = counts.getOrPut(d) { LinkedHashMap() }
                day[o.calendarId] = (day[o.calendarId] ?: 0) + 1
            }
        }
        // maxBy keeps the first of equals, which is the calendar met first.
        return counts.mapValues { (_, byCalendar) -> byCalendar.entries.maxBy { it.value }.key }
    }

    /** The twelve months, each as its weeks from [firstDay], as many as it needs. */
    fun months(year: Int, firstDay: DayOfWeek): List<List<List<LocalDate>>> =
        (1..12).map { MonthLayout.weeks(YearMonth.of(year, it), firstDay, rows = null) }
}
