package com.xern.xrncal

import com.xern.xrncal.ui.Anchor
import com.xern.xrncal.ui.Jump
import com.xern.xrncal.ui.Pages
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Jump to a date: the month picker opened from the title or a long press on Today. September 2023
 * was about forty swipes back in the month and hundreds in the week.
 */
class JumpTest {
    private val today = LocalDate.of(2026, 12, 4)

    @Test
    fun aMonthOpensOnItsFirstDayAndThisMonthOnToday() {
        assertEquals(LocalDate.of(2023, 9, 1), Jump.dateOf(YearMonth.of(2023, 9), today))
        assertEquals(today, Jump.dateOf(YearMonth.of(2026, 12), today))
        assertEquals(LocalDate.of(2027, 2, 1), Jump.dateOf(YearMonth.of(2027, 2), today))
    }

    @Test
    fun theJumpMakesEveryViewsPagerAgainAtThePickedMonth() {
        val anchor = Anchor(today)
        val before = anchor.turn
        anchor.jump(Jump.dateOf(YearMonth.of(2023, 9), today))
        // App keys the views on the turn, so the pager is made again at the new date.
        assertTrue(anchor.turn != before)
        assertEquals(LocalDate.of(2023, 9, 1), anchor.date)
        // The pages each view then opens on: 39 months, 170 weeks and 1,190 days back.
        val months = ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(anchor.date))
        assertEquals(-39L, months)
        assertEquals(Pages.MONTHS - 39, Pages.of(Pages.MONTHS, months))
        assertEquals(Pages.DAYS - 1190, Pages.of(Pages.DAYS, ChronoUnit.DAYS.between(today, anchor.date)))
    }

    @Test
    fun thePickerStaysWithinWhatThePagersReach() {
        val years = Jump.years(today)
        assertEquals(1927, years.first)
        assertEquals(2125, years.last)
        // The furthest month either way is still a page of the month pager, not clamped to its end.
        val first = ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.of(years.first, 1))
        val last = ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.of(years.last, 12))
        assertTrue(Pages.MONTHS + first >= 0)
        assertTrue(Pages.MONTHS + last < 2 * Pages.MONTHS)
        // And the day pager reaches both ends' days.
        assertTrue(Pages.DAYS + ChronoUnit.DAYS.between(today, LocalDate.of(years.first, 1, 1)) >= 0)
        assertTrue(Pages.DAYS + ChronoUnit.DAYS.between(today, LocalDate.of(years.last, 12, 31)) < 2 * Pages.DAYS)
    }

    @Test
    fun monthsAreWrittenShort() {
        assertEquals("Sep", Jump.monthName(Month.SEPTEMBER))
        assertEquals("Dec", Jump.monthName(Month.DECEMBER))
    }
}
