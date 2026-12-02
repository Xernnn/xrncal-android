package com.xern.xrncal

import com.xern.xrncal.ui.Pages
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Test

/** How far the views' pagers reach from the period they were made at (ui/Anchor.kt). */
class PagesTest {
    private fun d(s: String) = LocalDate.parse(s)

    /** The day a day pager made at [made] shows on the page it opens at for [date]. */
    private fun dayShown(made: LocalDate, date: LocalDate): LocalDate =
        made.plusDays((Pages.of(Pages.DAYS, ChronoUnit.DAYS.between(made, date)) - Pages.DAYS).toLong())

    @Test
    fun theDayViewReachesACalendarsFirstDaysYearsLater() {
        // A calendar kept since 2023, opened in the Day view in 2027.
        assertEquals(d("2023-09-04"), dayShown(d("2027-06-01"), d("2023-09-04")))
        assertEquals(d("2019-01-01"), dayShown(d("2026-12-02"), d("2019-01-01")))
        assertEquals(d("2040-12-31"), dayShown(d("2026-12-02"), d("2040-12-31")))
    }

    @Test
    fun everyViewReachesAHundredYearsEitherWay() {
        val made = d("2026-12-02")
        val far = listOf(made.minusYears(100), made.plusYears(99))
        for (date in far) {
            assertEquals(date, dayShown(made, date))
            val weeks = ChronoUnit.WEEKS.between(made, date)
            assertEquals(weeks, (Pages.of(Pages.WEEKS, weeks) - Pages.WEEKS).toLong())
            val months = ChronoUnit.MONTHS.between(YearMonth.from(made), YearMonth.from(date))
            assertEquals(months, (Pages.of(Pages.MONTHS, months) - Pages.MONTHS).toLong())
            val years = (date.year - made.year).toLong()
            assertEquals(years, (Pages.of(Pages.YEARS, years) - Pages.YEARS).toLong())
        }
    }

    @Test
    fun aDatePastThePagerOpensOnItsFirstOrLastPageNotOutsideIt() {
        assertEquals(0, Pages.of(Pages.DAYS, -Pages.DAYS - 500L))
        assertEquals(2 * Pages.DAYS - 1, Pages.of(Pages.DAYS, Pages.DAYS + 500L))
    }
}
