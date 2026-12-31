package com.xern.xrncal.domain

import com.xern.xrncal.domain.ical.ICalTime
import com.xern.xrncal.domain.ical.Zones
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.zone.ZoneRules
import java.util.Locale

enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

/** How a series ends: never, after [count] dates, or on [until] (that day included). */
data class RepeatEnd(val count: Int? = null, val until: LocalDate? = null)

/**
 * A repeat the editor can show and change: every [interval] days, weeks (on [weekdays]), months
 * (on the date, or on the nth weekday with [monthlyByWeekday], the last one with [lastWeekday]) or
 * years. A rule from another program that says more than this is kept as it is and shown as
 * "Custom".
 */
data class Repeat(
    val frequency: Frequency,
    val interval: Int = 1,
    val weekdays: Set<DayOfWeek> = emptySet(),
    val monthlyByWeekday: Boolean = false,
    val end: RepeatEnd = RepeatEnd(),
    /**
     * The month's last such weekday (BYDAY=-1FR), as a rule read says it: a start on the fourth
     * Friday that is also the last was written back as the fourth (4FR), a week early in a month
     * with five.
     */
    val lastWeekday: Boolean = false,
)

object RepeatRules {
    private val DAY_CODES = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
    private fun code(d: DayOfWeek) = DAY_CODES[d.value - 1]

    /** The preset choices, by the date the event starts on. */
    enum class Preset { NONE, DAILY, WEEKDAYS, WEEKLY, MONTHLY, YEARLY, CUSTOM }

    fun preset(rule: String?, start: LocalDate): Preset {
        if (rule == null) return Preset.NONE
        val r = parse(rule, start) ?: return Preset.CUSTOM
        if (r.interval != 1 || r.end != RepeatEnd()) return Preset.CUSTOM
        return when (r.frequency) {
            Frequency.DAILY -> Preset.DAILY
            Frequency.WEEKLY -> when (r.weekdays) {
                setOf(start.dayOfWeek) -> Preset.WEEKLY
                WEEKDAYS -> Preset.WEEKDAYS
                else -> Preset.CUSTOM
            }
            Frequency.MONTHLY -> if (r.monthlyByWeekday) Preset.CUSTOM else Preset.MONTHLY
            Frequency.YEARLY -> Preset.YEARLY
        }
    }

    val WEEKDAYS = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

    fun ofPreset(p: Preset, start: LocalDate): Repeat? = when (p) {
        Preset.NONE, Preset.CUSTOM -> null
        Preset.DAILY -> Repeat(Frequency.DAILY)
        Preset.WEEKDAYS -> Repeat(Frequency.WEEKLY, weekdays = WEEKDAYS)
        Preset.WEEKLY -> Repeat(Frequency.WEEKLY, weekdays = setOf(start.dayOfWeek))
        Preset.MONTHLY -> Repeat(Frequency.MONTHLY)
        Preset.YEARLY -> Repeat(Frequency.YEARLY)
    }

    /** What a monthly repeat falls on: the start's date, its nth weekday (BYDAY=4FR), or the month's last such weekday (-1FR). */
    enum class MonthlyOn { DATE, NTH_WEEKDAY, LAST_WEEKDAY }

    private fun nth(start: LocalDate) = (start.dayOfMonth - 1) / 7 + 1

    /**
     * The repeat form's monthly choices for a series starting on [start], as Google Calendar
     * offers them: the date, then the nth weekday ("the fourth Friday") while every month has one
     * (the first to the fourth), and "the last Friday" when the start is in the month's last seven
     * days, so a fourth Friday that is also the last offers both. A start outside the last week
     * has no "last": its own date isn't one of that rule's (see [monthlyWeekdayFor]).
     */
    fun monthlyChoices(start: LocalDate): List<MonthlyOn> = buildList {
        add(MonthlyOn.DATE)
        if (nth(start) <= 4) add(MonthlyOn.NTH_WEEKDAY)
        if (inLastWeek(start)) add(MonthlyOn.LAST_WEEKDAY)
    }

    private fun inLastWeek(d: LocalDate) = d.plusWeeks(1).month != d.month

    private val MONTHLY_WEEKDAY = Regex("^([+-]?\\d)(MO|TU|WE|TH|FR|SA|SU)$", RegexOption.IGNORE_CASE)

    /**
     * A monthly rule on its start's weekday ("the fourth Friday", BYDAY=4FR, or "the last", -1FR)
     * once the start moves from [from] to [to], as the laptop's repeatPresetFor keeps its kind:
     * the nth of the new start's weekday, "the last" while the new start is in its month's last
     * week, and a fifth written as the last. Left as it was, "the last Friday" of a series moved
     * from 25 to 11 December kept BYDAY=-1FR under DTSTART 11 December: both apps skip that
     * date, other programs (counting DTSTART, RFC 5545 3.8.5.3) show it as an extra one, and the
     * editor opened it as Custom. Any other rule is returned as it is.
     */
    /** Whether [rule] is monthly on one weekday by its place in the month (BYDAY=4FR, -1FR) and nothing else. */
    fun isMonthlyWeekday(rule: String): Boolean {
        val parts = partsOf(rule)
        return parts["FREQ"] == "MONTHLY" && parts.keys.none { it in setOf("BYMONTHDAY", "BYMONTH", "BYSETPOS", "BYYEARDAY", "BYWEEKNO") } &&
            parts["BYDAY"]?.let { MONTHLY_WEEKDAY.matches(it) } == true
    }

    fun monthlyWeekdayFor(rule: String, from: LocalDate, to: LocalDate): String {
        if (from == to) return rule
        val parts = rule.split(';')
        val keys = parts.map { it.substringBefore('=').uppercase() }
        if (parts.firstOrNull { it.startsWith("FREQ=", true) }?.substringAfter('=')?.uppercase() != "MONTHLY") return rule
        if (keys.any { it in setOf("BYMONTHDAY", "BYMONTH", "BYSETPOS", "BYYEARDAY", "BYWEEKNO") }) return rule
        val i = keys.indexOf("BYDAY").takeIf { it >= 0 } ?: return rule
        val m = MONTHLY_WEEKDAY.matchEntire(parts[i].substringAfter('=')) ?: return rule
        val ordinal = m.groupValues[1].toInt()
        if (m.groupValues[2].uppercase() != code(from.dayOfWeek)) return rule
        val last = ordinal == -1 && inLastWeek(from)
        if (!last && ordinal != nth(from)) return rule
        val next = (if (last && inLastWeek(to) || nth(to) == 5) "-1" else nth(to).toString()) + code(to.dayOfWeek)
        return parts.toMutableList().also { it[i] = "BYDAY=$next" }.joinToString(";")
    }

    /**
     * The day a monthly rule on one weekday by its place ([isMonthlyWeekday]: BYDAY=2TU, -1FR) falls
     * on in [month], or null when that month has no such day (a fifth).
     */
    fun monthlyWeekdayIn(rule: String, month: YearMonth): LocalDate? {
        val m = MONTHLY_WEEKDAY.matchEntire(partsOf(rule)["BYDAY"] ?: return null) ?: return null
        val ordinal = m.groupValues[1].toInt()
        val weekday = DayOfWeek.of(DAY_CODES.indexOf(m.groupValues[2].uppercase()) + 1)
        return if (ordinal < 0) {
            month.atEndOfMonth().with(java.time.temporal.TemporalAdjusters.previousOrSame(weekday)).minusWeeks((-ordinal - 1).toLong()).takeIf { it.month == month.month }
        } else {
            month.atDay(1).with(java.time.temporal.TemporalAdjusters.nextOrSame(weekday)).plusWeeks((ordinal - 1).toLong()).takeIf { it.month == month.month }
        }
    }

    /**
     * How a series with one date in each of its months - monthly on a date or on a weekday by its
     * place, or yearly - moves when one of its dates goes from [from] to [to] (the laptop's
     * monthlyMove): so many months on, to the day [rule] names there. Null for any other series.
     *
     * Moved by as many days instead, "the 28th" since June, its December date put on 2 January,
     * began on 3 July and went on with the 3rd: months differ in length.
     */
    fun monthMove(stored: String, rule: String, from: LocalDate, to: LocalDate): MonthMove? {
        val was = monthGrid(stored, from) ?: return null
        val moved = forMovedStart(rule, from, to)
        val now = monthGrid(moved, to) ?: return null
        if (partsOf(stored)["FREQ"] != partsOf(moved)["FREQ"]) return null
        val step = (partsOf(moved)["INTERVAL"]?.toLongOrNull()?.takeIf { it >= 1 } ?: 1) * (if (partsOf(moved)["FREQ"] == "YEARLY") 12 else 1)
        val months = ChronoUnit.MONTHS.between(YearMonth.from(from), YearMonth.from(to))
        val nearest = Math.floorMod(months, step).let { if (it > step / 2) it - step else it }
        // One that starts whole periods later is on the same dates.
        val dates = if (Math.abs(ChronoUnit.DAYS.between(from, to)) < 28) months else nearest
        return MonthMove(moved, step, months, dates, was, now)
    }

    /** Where a series on [rule] has its date of a month (null: that month has none), when [day] is one of them and each month has one at most. */
    private fun monthGrid(rule: String, day: LocalDate): ((YearMonth) -> LocalDate?)? {
        if (isMonthlyWeekday(rule)) return { m: YearMonth -> monthlyWeekdayIn(rule, m) }.takeIf { it(YearMonth.from(day)) == day }
        val parts = partsOf(rule)
        val yearly = parts["FREQ"] == "YEARLY"
        if (!yearly && parts["FREQ"] != "MONTHLY" || parts.keys.any { it in setOf("BYDAY", "BYSETPOS", "BYYEARDAY", "BYWEEKNO") }) return null
        if (parts["BYMONTHDAY"] != null && parts["BYMONTHDAY"] != day.dayOfMonth.toString()) return null
        if (parts["BYMONTH"] != null && (!yearly || parts["BYMONTH"] != day.monthValue.toString())) return null
        return { m -> if (day.dayOfMonth <= m.lengthOfMonth()) m.atDay(day.dayOfMonth) else null }
    }

    /** A move made by [monthMove]; [rule] names the days moved to. */
    class MonthMove internal constructor(
        val rule: String,
        private val step: Long,
        private val months: Long,
        private val dates: Long,
        private val was: (YearMonth) -> LocalDate?,
        private val now: (YearMonth) -> LocalDate?,
    ) {
        /** The series' first date moved: the first of its months to have the day (28 April moved to the 31st begins in May), eight years on at most for 29 February. */
        fun first(day: LocalDate): LocalDate? = generateSequence(YearMonth.from(day).plusMonths(months)) { it.plusMonths(step) }.take(12).firstNotNullOfOrNull(now)

        /** A deleted or changed date moved; in a month without the day, its last. */
        fun date(day: LocalDate): LocalDate = YearMonth.from(day).plusMonths(dates).let { now(it) ?: it.atEndOfMonth() }

        /** The day the series ends on, moved with the last date it has from [first] to [until]; null when it has none. */
        fun end(first: LocalDate, until: LocalDate): LocalDate? =
            generateSequence(YearMonth.from(first)) { it.plusMonths(step) }.takeWhile { !it.atDay(1).isAfter(until) }
                .mapNotNull(was).lastOrNull { !it.isBefore(first) && !it.isAfter(until) }
                ?.let { YearMonth.from(it).plusMonths(months) }?.let { now(it) ?: it.atEndOfMonth() }
    }

    /** Which of [monthlyChoices] a monthly [r] is: a fifth weekday is written as the last (see [rule]). */
    fun monthlyOn(r: Repeat, start: LocalDate): MonthlyOn = when {
        !r.monthlyByWeekday -> MonthlyOn.DATE
        r.lastWeekday || nth(start) == 5 -> MonthlyOn.LAST_WEEKDAY
        else -> MonthlyOn.NTH_WEEKDAY
    }

    /** [r] falling [on] that day of the month. */
    fun withMonthlyOn(r: Repeat, on: MonthlyOn): Repeat =
        r.copy(monthlyByWeekday = on != MonthlyOn.DATE, lastWeekday = on == MonthlyOn.LAST_WEEKDAY)

    /** "day 27", "the fourth Friday", "the last Friday". */
    fun monthlyLabel(on: MonthlyOn, start: LocalDate, locale: Locale = Locale.ENGLISH): String {
        val weekday = start.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        return when (on) {
            MonthlyOn.DATE -> "day ${start.dayOfMonth}"
            MonthlyOn.NTH_WEEKDAY -> "the ${listOf("first", "second", "third", "fourth").getOrElse(nth(start) - 1) { "last" }} $weekday"
            MonthlyOn.LAST_WEEKDAY -> "the last $weekday"
        }
    }

    /** The RRULE for [r], for a series starting on [start]. */
    fun rule(r: Repeat, start: LocalDate, allDay: Boolean, zone: ZoneId): String = buildString {
        append("FREQ=").append(r.frequency.name)
        if (r.interval > 1) append(";INTERVAL=").append(r.interval)
        when (r.frequency) {
            Frequency.WEEKLY -> {
                val days = r.weekdays.ifEmpty { setOf(start.dayOfWeek) }
                if (days != setOf(start.dayOfWeek)) append(";BYDAY=").append(DayOfWeek.entries.filter { it in days }.joinToString(",") { code(it) })
            }
            Frequency.MONTHLY -> if (r.monthlyByWeekday) {
                val nth = (start.dayOfMonth - 1) / 7 + 1
                append(";BYDAY=").append(if (nth == 5 || r.lastWeekday) "-1" else "$nth").append(code(start.dayOfWeek))
            }
            else -> Unit
        }
        r.end.count?.let { append(";COUNT=").append(maxOf(1, it)) }
        if (r.end.count == null) r.end.until?.let { append(";UNTIL=").append(until(it, allDay, zone)) }
    }

    /**
     * UNTIL for a series that ends on [day], that day included: the date for an all-day series, and
     * for a timed one the end of that day in its zone, as UTC (RFC 5545 3.3.10).
     */
    fun until(day: LocalDate, allDay: Boolean, zone: ZoneId): String =
        if (allDay) day.format(ICalTime.DATE)
        else Zones.instantOf(LocalDateTime.of(day, LocalTime.of(23, 59, 59)), zone.rules).atOffset(ZoneOffset.UTC).toLocalDateTime().format(ICalTime.DATE_TIME) + "Z"

    /**
     * A series' rule once its first date moves from [from] to [to] (the laptop's ruleForMovedStart):
     * the days that named the old start move with it. A weekly rule's weekdays turn round by as many
     * days as the start moved (unless the new day is one of them: every weekday stays every
     * weekday), a monthly rule's numbered days shift by as many, its "nth or last weekday" follows
     * the new start ([monthlyWeekdayFor]), a yearly date becomes the new one.
     * A rule that doesn't name the old start's day is left as it is.
     */
    fun forMovedStart(rule: String, from: LocalDate, to: LocalDate): String {
        val days = ChronoUnit.DAYS.between(from, to).toInt()
        if (days == 0 || !Regex("^[A-Z0-9=;,+-]+$", RegexOption.IGNORE_CASE).matches(rule)) return rule
        val parts = rule.split(';').map { it.substringBefore('=').uppercase() to it.substringAfter('=', "") }.toMutableList()
        fun value(key: String) = parts.firstOrNull { it.first == key }?.second
        fun list(key: String) = value(key).orEmpty().split(',').filter { it.isNotEmpty() }
        var changed = false
        fun set(key: String, next: String) {
            val i = parts.indexOfFirst { it.first == key }
            if (parts[i].second != next) changed = true
            parts[i] = key to next
        }
        val freq = value("FREQ")?.uppercase()
        val pickers = listOf("BYDAY", "BYYEARDAY", "BYWEEKNO", "BYSETPOS").filter { value(it) != null }
        if (freq == "WEEKLY" && value("BYDAY") != null) {
            val named = list("BYDAY").map { DAY_CODES.indexOf(it.uppercase()) }
            if (-1 !in named && (from.dayOfWeek.value - 1) in named && (to.dayOfWeek.value - 1) !in named) {
                set("BYDAY", named.joinToString(",") { DAY_CODES[((it + days) % 7 + 7) % 7] })
            }
        } else if (freq == "MONTHLY" && pickers == listOf("BYDAY")) {
            return monthlyWeekdayFor(rule, from, to)
        } else if (freq == "MONTHLY" && pickers.isEmpty()) {
            val named = list("BYMONTHDAY").map { it.toIntOrNull() ?: return rule }
            if (from.dayOfMonth in named) {
                // A day counted from the end of the month (-1) is not a date that moves.
                val shifted = named.map { if (it > 0) it + to.dayOfMonth - from.dayOfMonth else it }
                val valid = shifted.all { it < 0 || it in 1..31 }
                set("BYMONTHDAY", (if (valid) shifted else named.map { if (it == from.dayOfMonth) to.dayOfMonth else it }).joinToString(","))
            }
        } else if (freq == "YEARLY" && pickers.isEmpty()) {
            if (value("BYMONTH") == from.monthValue.toString()) set("BYMONTH", to.monthValue.toString())
            if (value("BYMONTHDAY") == from.dayOfMonth.toString()) set("BYMONTHDAY", to.dayOfMonth.toString())
        }
        return if (changed) parts.joinToString(";") { "${it.first}=${it.second}" } else rule
    }

    private val UNTIL_PART = Regex("""(^|;)UNTIL=(\d{8})(?:T(\d{6})(Z?))?(?=;|$)""", RegexOption.IGNORE_CASE)

    /** The day [rule]'s UNTIL is on by the clock of [rules] (a UTC time read there), or null when it has none. */
    fun untilDay(rule: String, rules: ZoneRules): LocalDate? {
        val m = UNTIL_PART.find(rule) ?: return null
        val date = LocalDate.parse(m.groupValues[2], ICalTime.DATE)
        if (m.groupValues[3].isEmpty() || m.groupValues[4].isEmpty()) return date
        val utc = LocalDateTime.of(date, LocalTime.parse(m.groupValues[3], java.time.format.DateTimeFormatter.ofPattern("HHmmss")))
        return Zones.localOf(utc.toInstant(ZoneOffset.UTC), rules).toLocalDate()
    }

    /** [rule] ending on [day], that day included ([until]); one without an UNTIL as it is. */
    fun endingOn(rule: String, day: LocalDate, allDay: Boolean, zone: ZoneId): String =
        UNTIL_PART.replace(rule) { m -> m.groupValues[1] + "UNTIL=" + until(day, allDay, zone) }

    /** A rule's UNTIL as written, or null when it has none. */
    fun untilOf(rule: String?): String? = rule?.let { UNTIL_PART.find(it)?.value?.trimStart(';')?.uppercase() }

    /**
     * A series' rule once all its dates moved from [from] to [to] (wall-clock starts, in the
     * zones of [fromRules] and [toRules]): its UNTIL as much later or earlier on the clock, so
     * the series ends on the date it ended on before, moved like the others (the laptop's
     * untilForMovedStart). Left where it was, a series moved later lost its last dates: Google
     * and Thunderbird put UNTIL at the last date's start, so five mornings moved an hour later
     * were four. A date-only UNTIL moves by as many days as the start's date did.
     */
    fun untilForMovedStart(rule: String, from: LocalDateTime, to: LocalDateTime, fromRules: ZoneRules, toRules: ZoneRules): String {
        val shift = java.time.Duration.between(from, to)
        if (shift.isZero && fromRules == toRules) return rule
        val days = ChronoUnit.DAYS.between(from.toLocalDate(), to.toLocalDate())
        return UNTIL_PART.replace(rule) { m ->
            val lead = m.groupValues[1]
            val date = m.groupValues[2]
            val time = m.groupValues[3]
            if (time.isEmpty()) {
                val day = runCatching { LocalDate.parse(date, ICalTime.DATE) }.getOrNull() ?: return@replace m.value
                return@replace lead + "UNTIL=" + day.plusDays(days).format(ICalTime.DATE)
            }
            val stamp = runCatching { LocalDateTime.parse(date + "T" + time, ICalTime.DATE_TIME) }.getOrNull() ?: return@replace m.value
            if (m.groupValues[4].isEmpty()) return@replace lead + "UNTIL=" + stamp.plus(shift).format(ICalTime.DATE_TIME)
            val wall = Zones.localOf(stamp.toInstant(ZoneOffset.UTC), fromRules).plus(shift)
            lead + "UNTIL=" + Zones.instantOf(wall, toRules).atOffset(ZoneOffset.UTC).toLocalDateTime().format(ICalTime.DATE_TIME) + "Z"
        }
    }

    private fun partsOf(rule: String): Map<String, String> =
        rule.trim().removePrefix("RRULE:").uppercase().split(';').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }

    /** The days a rule names (BYDAY, BYMONTHDAY, BYMONTH), as one string to compare (the laptop's namedDays). */
    fun namedDays(rule: String): String {
        val parts = partsOf(rule)
        return listOf("BYDAY", "BYMONTHDAY", "BYMONTH").joinToString(";") { k -> parts[k].orEmpty().split(',').filter { it.isNotEmpty() }.sorted().joinToString(",") }
    }

    /**
     * How many days a series' deleted and changed dates move when its first date moves from
     * [from] to [to] and its rule goes from [stored] to [rule] (the laptop's occurrenceShift, in
     * days: the time of day is set apart). Not at all where the rule names days the move left
     * alone (every weekday, the second Tuesday); by the start's move within one period for a daily
     * or weekly series (a weekly series started a week later is on the same dates); by the change
     * of day of the month for a monthly one, and of date in the year for a yearly one.
     */
    fun datesShift(stored: String, rule: String, from: LocalDate, to: LocalDate): Long {
        val days = ChronoUnit.DAYS.between(from, to)
        val parts = partsOf(rule)
        val names = listOf("BYDAY", "BYMONTHDAY", "BYMONTH", "BYYEARDAY", "BYWEEKNO", "BYSETPOS").any { it in parts }
        if (names && namedDays(rule) == namedDays(stored)) return 0
        val interval = parts["INTERVAL"]?.toLongOrNull()?.takeIf { it >= 1 } ?: 1
        fun within(period: Long): Long {
            val rest = ((days % period) + period) % period
            return if (rest > period / 2) rest - period else rest
        }
        return when (parts["FREQ"]) {
            "DAILY" -> within(interval)
            "WEEKLY" -> within(7 * interval)
            "MONTHLY" -> (to.dayOfMonth - from.dayOfMonth).toLong()
            "YEARLY" -> to.withYear(from.year).takeIf { it.month == to.month }?.let { ChronoUnit.DAYS.between(from, it) } ?: days
            else -> days
        }
    }

    /** A rule's UNTIL in the form its series needs (a date, or UTC), the day it names kept. */
    fun fitUntil(rule: String, allDay: Boolean, zone: ZoneId): String {
        val m = Regex("""UNTIL=(\d{8})(T(\d{6})(Z?))?""", RegexOption.IGNORE_CASE).find(rule) ?: return rule
        val utc = m.groupValues[4].isNotEmpty()
        if (allDay && m.groupValues[2].isEmpty()) return rule
        if (!allDay && utc) return rule
        val day = LocalDate.parse(m.groupValues[1], ICalTime.DATE)
        return rule.replace(m.value, "UNTIL=" + until(day, allDay, zone))
    }

    /** What the editor can show of [rule], or null when it says more (BYSETPOS, several months, ...). */
    fun parse(rule: String, start: LocalDate): Repeat? {
        val parts = rule.trim().removePrefix("RRULE:").split(';').filter { it.isNotBlank() }.associate {
            it.substringBefore('=').uppercase() to it.substringAfter('=', "")
        }
        val freq = when (parts["FREQ"]?.uppercase()) {
            "DAILY" -> Frequency.DAILY
            "WEEKLY" -> Frequency.WEEKLY
            "MONTHLY" -> Frequency.MONTHLY
            "YEARLY" -> Frequency.YEARLY
            else -> return null
        }
        val known = setOf("FREQ", "INTERVAL", "BYDAY", "COUNT", "UNTIL", "WKST", "BYMONTHDAY", "BYMONTH")
        if (parts.keys.any { it !in known }) return null
        val interval = parts["INTERVAL"]?.toIntOrNull()?.takeIf { it >= 1 } ?: if (parts.containsKey("INTERVAL")) return null else 1
        val until = parts["UNTIL"]?.let { u -> runCatching { LocalDate.parse(u.take(8), ICalTime.DATE) }.getOrNull() ?: return null }
        val count = parts["COUNT"]?.let { it.toIntOrNull() ?: return null }
        val end = RepeatEnd(count, until)
        val byDay = parts["BYDAY"]?.split(',')?.map { it.trim().uppercase() }?.filter { it.isNotEmpty() }
        val byMonthDay = parts["BYMONTHDAY"]
        val byMonth = parts["BYMONTH"]
        return when (freq) {
            Frequency.DAILY -> if (byDay != null || byMonthDay != null || byMonth != null) null else Repeat(freq, interval, end = end)
            Frequency.WEEKLY -> {
                if (byMonthDay != null || byMonth != null) return null
                val days = byDay?.map { d -> DAY_CODES.indexOf(d).takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) } ?: return null }?.toSet() ?: setOf(start.dayOfWeek)
                Repeat(freq, interval, days, end = end)
            }
            Frequency.MONTHLY -> {
                if (byMonth != null) return null
                when {
                    byDay != null -> {
                        if (byMonthDay != null || byDay.size != 1) return null
                        val m = Regex("^([+-]?\\d)(MO|TU|WE|TH|FR|SA|SU)$").matchEntire(byDay[0]) ?: return null
                        val nth = m.groupValues[1].toInt()
                        if (code(start.dayOfWeek) != m.groupValues[2]) return null
                        if (nth != (start.dayOfMonth - 1) / 7 + 1 && nth != -1) return null
                        // "The last" from a start outside the last week doesn't hold its own start: Custom, as on the laptop.
                        if (nth == -1 && !inLastWeek(start)) return null
                        Repeat(freq, interval, monthlyByWeekday = true, end = end, lastWeekday = nth == -1)
                    }
                    byMonthDay != null -> if (byMonthDay.toIntOrNull() == start.dayOfMonth) Repeat(freq, interval, end = end) else null
                    else -> Repeat(freq, interval, end = end)
                }
            }
            Frequency.YEARLY -> {
                if (byDay != null) return null
                if (byMonth != null && byMonth.toIntOrNull() != start.monthValue) return null
                if (byMonthDay != null && byMonthDay.toIntOrNull() != start.dayOfMonth) return null
                Repeat(freq, interval, end = end)
            }
        }
    }

    /** A short description: "Every week on Tue", "Every 2 months", "Every day, 5 times", "Every year, until 31 Dec 2027". */
    fun describe(rule: String, start: LocalDate, locale: Locale = Locale.ENGLISH): String {
        val r = parse(rule, start) ?: return "Custom"
        val unit = when (r.frequency) {
            Frequency.DAILY -> "day"
            Frequency.WEEKLY -> "week"
            Frequency.MONTHLY -> "month"
            Frequency.YEARLY -> "year"
        }
        val every = if (r.interval == 1) "Every $unit" else "Every ${r.interval} ${unit}s"
        val detail = when (r.frequency) {
            Frequency.WEEKLY -> when {
                r.weekdays == WEEKDAYS -> " on weekdays"
                r.weekdays.size == 7 -> " on every day"
                else -> " on " + DayOfWeek.entries.filter { it in r.weekdays }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) }
            }
            Frequency.MONTHLY -> " on " + monthlyLabel(monthlyOn(r, start), start, locale)
            Frequency.YEARLY -> " on ${start.dayOfMonth} ${start.month.getDisplayName(TextStyle.SHORT, locale)}"
            Frequency.DAILY -> ""
        }
        val end = when {
            r.end.count != null -> if (r.end.count == 1) ", once" else ", ${r.end.count} times"
            r.end.until != null -> ", until ${r.end.until.dayOfMonth} ${r.end.until.month.getDisplayName(TextStyle.SHORT, locale)} ${r.end.until.year}"
            else -> ""
        }
        return every + detail + end
    }
}
