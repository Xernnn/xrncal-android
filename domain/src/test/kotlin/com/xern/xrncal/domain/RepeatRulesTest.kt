package com.xern.xrncal.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The editor's repeat choices, as RRULEs and back, and in words. */
class RepeatRulesTest {
    private val tue = LocalDate.parse("2026-11-24")
    private val hcm = ZoneId.of("Asia/Ho_Chi_Minh")

    @Test
    fun presetsAreTheRulesOtherCalendarsWrite() {
        fun rule(p: RepeatRules.Preset) = RepeatRules.rule(RepeatRules.ofPreset(p, tue)!!, tue, false, hcm)
        assertEquals("FREQ=DAILY", rule(RepeatRules.Preset.DAILY))
        assertEquals("FREQ=WEEKLY", rule(RepeatRules.Preset.WEEKLY))
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", rule(RepeatRules.Preset.WEEKDAYS))
        assertEquals("FREQ=MONTHLY", rule(RepeatRules.Preset.MONTHLY))
        assertEquals("FREQ=YEARLY", rule(RepeatRules.Preset.YEARLY))
        for (p in listOf(RepeatRules.Preset.DAILY, RepeatRules.Preset.WEEKLY, RepeatRules.Preset.WEEKDAYS, RepeatRules.Preset.MONTHLY, RepeatRules.Preset.YEARLY)) {
            assertEquals(p, RepeatRules.preset(rule(p), tue))
        }
        assertEquals(RepeatRules.Preset.NONE, RepeatRules.preset(null, tue))
        assertEquals(RepeatRules.Preset.WEEKLY, RepeatRules.preset("FREQ=WEEKLY;BYDAY=TU", tue))
    }

    @Test
    fun customRulesRoundTrip() {
        val r = Repeat(Frequency.WEEKLY, 2, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), end = RepeatEnd(count = 10))
        val text = RepeatRules.rule(r, tue, false, hcm)
        assertEquals("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,TH;COUNT=10", text)
        assertEquals(r, RepeatRules.parse(text, tue))
        assertEquals(RepeatRules.Preset.CUSTOM, RepeatRules.preset(text, tue))
        val monthly = Repeat(Frequency.MONTHLY, monthlyByWeekday = true)
        assertEquals("FREQ=MONTHLY;BYDAY=4TU", RepeatRules.rule(monthly, tue, false, hcm))
        assertEquals(monthly, RepeatRules.parse("FREQ=MONTHLY;BYDAY=4TU", tue))
        // The fifth Tuesday is written as the last.
        assertEquals("FREQ=MONTHLY;BYDAY=-1TU", RepeatRules.rule(monthly, LocalDate.parse("2026-12-29"), false, hcm))
    }

    @Test
    fun theLastWeekdayOfTheMonthStaysTheLastWhenTheFormChangesSomethingElse() {
        // 24 November 2026 is the fourth Tuesday and the last; "last" falls on the fifth in March 2027.
        val last = RepeatRules.parse("FREQ=MONTHLY;BYDAY=-1TU", tue)!!
        assertEquals("FREQ=MONTHLY;BYDAY=-1TU;COUNT=6", RepeatRules.rule(last.copy(end = RepeatEnd(count = 6)), tue, false, hcm))
        assertEquals("Every month on the last Tuesday", RepeatRules.describe("FREQ=MONTHLY;BYDAY=-1TU", tue))
        // The fourth stays the fourth.
        val fourth = RepeatRules.parse("FREQ=MONTHLY;BYDAY=4TU", tue)!!
        assertEquals("FREQ=MONTHLY;BYDAY=4TU;COUNT=6", RepeatRules.rule(fourth.copy(end = RepeatEnd(count = 6)), tue, false, hcm))
        assertEquals("Every month on the fourth Tuesday", RepeatRules.describe("FREQ=MONTHLY;BYDAY=4TU", tue))
    }

    @Test
    fun aStartInTheMonthsLastWeekOffersTheFourthAndTheLastWeekday() {
        val on = RepeatRules.MonthlyOn.entries
        // Friday 25 December 2026 is the fourth Friday and the last: both, as Google Calendar offers them.
        val fourthAndLast = LocalDate.parse("2026-12-25")
        val choices = RepeatRules.monthlyChoices(fourthAndLast)
        assertEquals(on, choices)
        assertEquals(listOf("day 25", "the fourth Friday", "the last Friday"), choices.map { RepeatRules.monthlyLabel(it, fourthAndLast) })
        val monthly = Repeat(Frequency.MONTHLY)
        assertEquals("FREQ=MONTHLY;BYDAY=4FR", RepeatRules.rule(RepeatRules.withMonthlyOn(monthly, RepeatRules.MonthlyOn.NTH_WEEKDAY), fourthAndLast, false, hcm))
        val last = RepeatRules.withMonthlyOn(monthly, RepeatRules.MonthlyOn.LAST_WEEKDAY)
        val text = RepeatRules.rule(last, fourthAndLast, false, hcm)
        assertEquals("FREQ=MONTHLY;BYDAY=-1FR", text)
        // Read back, the form shows the last, and going back to the date drops it.
        val read = RepeatRules.parse(text, fourthAndLast)!!
        assertEquals(RepeatRules.MonthlyOn.LAST_WEEKDAY, RepeatRules.monthlyOn(read, fourthAndLast))
        assertEquals("FREQ=MONTHLY", RepeatRules.rule(RepeatRules.withMonthlyOn(read, RepeatRules.MonthlyOn.DATE), fourthAndLast, false, hcm))
        assertEquals("Every month on the last Friday", RepeatRules.describe(text, fourthAndLast))
    }

    @Test
    fun theLastWeekdayIsOfferedOnlyInTheMonthsLastWeek() {
        // Friday 18 December 2026, the third: the date and the third Friday.
        val third = LocalDate.parse("2026-12-18")
        assertEquals(listOf(RepeatRules.MonthlyOn.DATE, RepeatRules.MonthlyOn.NTH_WEEKDAY), RepeatRules.monthlyChoices(third))
        assertEquals("the third Friday", RepeatRules.monthlyLabel(RepeatRules.MonthlyOn.NTH_WEEKDAY, third))
        // Friday 22 January 2027, the fourth, with the 29th still to come: not the last, so no "last".
        val fourth = LocalDate.parse("2027-01-22")
        assertEquals(listOf(RepeatRules.MonthlyOn.DATE, RepeatRules.MonthlyOn.NTH_WEEKDAY), RepeatRules.monthlyChoices(fourth))
        // Tuesday 29 December 2026, the fifth: no fifth in every month, so the last alone (as written before).
        val fifth = LocalDate.parse("2026-12-29")
        assertEquals(listOf(RepeatRules.MonthlyOn.DATE, RepeatRules.MonthlyOn.LAST_WEEKDAY), RepeatRules.monthlyChoices(fifth))
        assertEquals(RepeatRules.MonthlyOn.LAST_WEEKDAY, RepeatRules.monthlyOn(Repeat(Frequency.MONTHLY, monthlyByWeekday = true), fifth))
        // A "last" rule under a start outside the last week doesn't hold its own start: Custom, as on the laptop.
        assertNull(RepeatRules.parse("FREQ=MONTHLY;BYDAY=-1FR", third))
        assertEquals("Custom", RepeatRules.describe("FREQ=MONTHLY;BYDAY=-1FR", third))
    }

    @Test
    fun aMonthlyWeekdayFollowsAMovedStartAsTheLaptopKeepsItsKind() {
        val last = "FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20270730T225959Z"
        // The last Friday (25 Dec) moved to the 11th: the second Friday. It used to stay -1FR, a
        // DTSTART its own rule skips and other programs show as an extra date.
        assertEquals("FREQ=MONTHLY;BYDAY=2FR;UNTIL=20270730T225959Z", RepeatRules.monthlyWeekdayFor(last, LocalDate.parse("2026-12-25"), LocalDate.parse("2026-12-11")))
        // To another month's last week, it stays the last.
        assertEquals(last, RepeatRules.monthlyWeekdayFor(last, LocalDate.parse("2026-12-25"), LocalDate.parse("2027-01-29")))
        // To a Thursday: that Thursday's place.
        assertEquals("FREQ=MONTHLY;BYDAY=4TH;UNTIL=20270730T225959Z", RepeatRules.monthlyWeekdayFor(last, LocalDate.parse("2026-12-25"), LocalDate.parse("2026-12-24")))
        // The fourth moved to a fifth is the last; to a first, the first.
        assertEquals("FREQ=MONTHLY;BYDAY=-1TU", RepeatRules.monthlyWeekdayFor("FREQ=MONTHLY;BYDAY=4TU", LocalDate.parse("2026-12-22"), LocalDate.parse("2026-12-29")))
        assertEquals("FREQ=MONTHLY;BYDAY=1FR", RepeatRules.monthlyWeekdayFor("FREQ=MONTHLY;BYDAY=4FR", LocalDate.parse("2026-12-25"), LocalDate.parse("2027-01-01")))
        // Rules that aren't the start's weekday by its place are left alone.
        assertEquals("FREQ=MONTHLY;BYDAY=2TU", RepeatRules.monthlyWeekdayFor("FREQ=MONTHLY;BYDAY=2TU", LocalDate.parse("2026-12-25"), LocalDate.parse("2026-12-11")))
        assertEquals("FREQ=MONTHLY;BYDAY=2TU,4TU", RepeatRules.monthlyWeekdayFor("FREQ=MONTHLY;BYDAY=2TU,4TU", LocalDate.parse("2026-12-08"), LocalDate.parse("2026-12-15")))
        assertEquals("FREQ=MONTHLY", RepeatRules.monthlyWeekdayFor("FREQ=MONTHLY", LocalDate.parse("2026-12-25"), LocalDate.parse("2026-12-11")))
        // And a whole series moved takes it the same way.
        assertEquals("FREQ=MONTHLY;BYDAY=2FR", RepeatRules.forMovedStart("FREQ=MONTHLY;BYDAY=-1FR", LocalDate.parse("2026-12-25"), LocalDate.parse("2026-12-11")))
    }

    @Test
    fun anEndDateIsThatDaysEndInTheEventsZone() {
        val r = Repeat(Frequency.DAILY, end = RepeatEnd(until = LocalDate.parse("2026-12-31")))
        assertEquals("FREQ=DAILY;UNTIL=20261231T165959Z", RepeatRules.rule(r, tue, false, hcm))
        assertEquals("FREQ=DAILY;UNTIL=20261231", RepeatRules.rule(r, tue, true, hcm))
        assertEquals("FREQ=DAILY;UNTIL=20261231T165959Z", RepeatRules.fitUntil("FREQ=DAILY;UNTIL=20261231", false, hcm))
        assertEquals("FREQ=DAILY;UNTIL=20261231", RepeatRules.fitUntil("FREQ=DAILY;UNTIL=20261231T165959Z", true, hcm))
    }

    @Test
    fun aRuleThatSaysMoreIsCustomAndKept() {
        assertNull(RepeatRules.parse("FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=1", tue))
        assertNull(RepeatRules.parse("FREQ=HOURLY", tue))
        assertEquals(RepeatRules.Preset.CUSTOM, RepeatRules.preset("FREQ=YEARLY;BYWEEKNO=1", tue))
        assertEquals("Custom", RepeatRules.describe("FREQ=YEARLY;BYWEEKNO=1", tue))
    }

    @Test
    fun describesARuleInAFewWords() {
        assertEquals("Every day", RepeatRules.describe("FREQ=DAILY", tue))
        assertEquals("Every week on Tue", RepeatRules.describe("FREQ=WEEKLY", tue))
        assertEquals("Every 2 weeks on Mon, Thu, 10 times", RepeatRules.describe("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,TH;COUNT=10", tue))
        assertEquals("Every week on weekdays", RepeatRules.describe("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", tue))
        assertEquals("Every month on day 24", RepeatRules.describe("FREQ=MONTHLY", tue))
        assertEquals("Every month on the fourth Tuesday", RepeatRules.describe("FREQ=MONTHLY;BYDAY=4TU", tue))
        assertEquals("Every year on 24 Nov, until 31 Dec 2030", RepeatRules.describe("FREQ=YEARLY;UNTIL=20301231T165959Z", tue))
    }

    /** One Calendar's compact form: every [N] [unit] on [days] ends [never / on a date / after N], to an RRULE and back. */
    @Test
    fun theRepeatFormRoundTripsToAnRrule() {
        val forms = listOf(
            Repeat(Frequency.DAILY, 3) to "FREQ=DAILY;INTERVAL=3",
            Repeat(Frequency.WEEKLY, 1, setOf(DayOfWeek.TUESDAY)) to "FREQ=WEEKLY",
            Repeat(Frequency.WEEKLY, 2, setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), end = RepeatEnd(count = 5)) to "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;COUNT=5",
            Repeat(Frequency.MONTHLY, 1, monthlyByWeekday = true) to "FREQ=MONTHLY;BYDAY=4TU",
            Repeat(Frequency.MONTHLY, 6) to "FREQ=MONTHLY;INTERVAL=6",
            Repeat(Frequency.YEARLY, end = RepeatEnd(until = LocalDate.parse("2030-11-24"))) to "FREQ=YEARLY;UNTIL=20301124T165959Z",
        )
        for ((form, rule) in forms) {
            assertEquals(rule, RepeatRules.rule(form, tue, false, hcm))
            assertEquals(form, RepeatRules.parse(rule, tue))
        }
        // An all-day series ends on a date.
        val allDay = Repeat(Frequency.WEEKLY, 1, setOf(DayOfWeek.TUESDAY), end = RepeatEnd(until = LocalDate.parse("2026-12-29")))
        assertEquals("FREQ=WEEKLY;UNTIL=20261229", RepeatRules.rule(allDay, tue, true, hcm))
        assertEquals(allDay, RepeatRules.parse("FREQ=WEEKLY;UNTIL=20261229", tue))
        // A rule the form can't show is not one of its forms.
        assertNull(RepeatRules.parse("FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=-1", tue))
    }

    @Test
    fun aMonthlyWeekdayIsFoundInEachMonthOrNotAtAll() {
        val ym = { s: String -> java.time.YearMonth.parse(s) }
        assertEquals(LocalDate.parse("2026-12-08"), RepeatRules.monthlyWeekdayIn("FREQ=MONTHLY;BYDAY=2TU", ym("2026-12")))
        assertEquals(LocalDate.parse("2026-11-30"), RepeatRules.monthlyWeekdayIn("FREQ=MONTHLY;BYDAY=-1MO", ym("2026-11")))
        assertEquals(LocalDate.parse("2026-12-29"), RepeatRules.monthlyWeekdayIn("FREQ=MONTHLY;BYDAY=5TU", ym("2026-12")))
        // November 2026 has four Tuesdays.
        assertNull(RepeatRules.monthlyWeekdayIn("FREQ=MONTHLY;BYDAY=5TU", ym("2026-11")))
        assertNull(RepeatRules.monthlyWeekdayIn("FREQ=MONTHLY;BYMONTHDAY=8", ym("2026-11")))
    }

    @Test
    fun theLastDateOfAMonthlySeriesMovedKeepsItsInterval() {
        val d = { t: String -> LocalDate.parse(t) }
        val first = d("2026-10-13")
        // The second Tuesday to the second Wednesday: ending on or after 9 February it ends on the 10th.
        val monthly = RepeatRules.monthMove("FREQ=MONTHLY;BYDAY=2TU", "FREQ=MONTHLY;BYDAY=2TU", first, d("2026-10-14"))!!
        assertEquals(d("2027-02-10"), monthly.end(first, d("2027-03-08")))
        assertEquals(d("2027-02-10"), monthly.end(first, d("2027-02-09")))
        assertNull(monthly.end(first, d("2026-10-12")))
        // Every other month from October: December and February, not January or March.
        val other = RepeatRules.monthMove("FREQ=MONTHLY;INTERVAL=2;BYDAY=2TU", "FREQ=MONTHLY;INTERVAL=2;BYDAY=2TU", first, d("2026-10-14"))!!
        assertEquals(d("2026-12-09"), other.end(first, d("2027-02-08")))
        // Not of a series with several dates in a month, or on another day than the one moved.
        assertNull(RepeatRules.monthMove("FREQ=MONTHLY;BYMONTHDAY=1,13", "FREQ=MONTHLY;BYMONTHDAY=1,13", first, d("2026-10-14")))
        assertNull(RepeatRules.monthMove("FREQ=MONTHLY;BYDAY=3TU", "FREQ=MONTHLY;BYDAY=3TU", first, d("2026-10-14")))
        assertNull(RepeatRules.monthMove("FREQ=WEEKLY", "FREQ=WEEKLY", first, d("2026-10-14")))
    }

    @Test
    fun anUntilInUtcIsReadOnTheSeriesClock() {
        val sydney = java.time.ZoneId.of("Australia/Sydney").rules
        // 23:59:59 on 9 Feb in Sydney is 12:59:59 UTC; 14:00 UTC is already the 10th there.
        assertEquals(LocalDate.parse("2027-02-09"), RepeatRules.untilDay("FREQ=MONTHLY;UNTIL=20270209T125959Z", sydney))
        assertEquals(LocalDate.parse("2027-02-10"), RepeatRules.untilDay("FREQ=MONTHLY;UNTIL=20270209T140000Z", sydney))
        assertEquals(LocalDate.parse("2027-02-09"), RepeatRules.untilDay("FREQ=MONTHLY;UNTIL=20270209", sydney))
        assertNull(RepeatRules.untilDay("FREQ=MONTHLY;COUNT=3", sydney))
    }
}
