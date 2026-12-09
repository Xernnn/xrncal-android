package com.xern.xrncal.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The List view keeps going either way, as One Calendar's agenda does, six months at a time. */
class AgendaWindowTest {
    private fun d(s: String) = LocalDate.parse(s)

    /** One day with events a week, from [first] to [last]. */
    private fun weekly(first: String, last: String) = generateSequence(d(first)) { it.plusWeeks(1) }.takeWhile { !it.isAfter(d(last)) }.toList()

    private fun AgendaWindow.next(first: Int, last: Int, rows: Int, days: List<LocalDate>, earlier: LocalDate? = null, later: LocalDate? = null) =
        next(first, last, rows, days.firstOrNull(), days.lastOrNull(), earlier, later)

    @Test
    fun theListLoadsSixMonthsMoreAsItsEndComesIntoView() {
        val w = AgendaWindow(d("2026-12-03"))
        assertEquals(d("2026-12-03") to d("2027-06-03"), w.from to w.to)
        val days = weekly("2026-12-03", "2027-06-03")
        // Scrolled down to within ten rows of the end: six more months.
        val later = w.copy(from = d("2026-06-03")).next(first = 60, last = 70, rows = 79, days = days)
        assertEquals(d("2027-12-03"), later.to)
        // Further up, nothing more is read.
        val still = w.copy(from = d("2026-06-03"))
        assertSame(still, still.next(first = 30, last = 40, rows = 79, days = days))
    }

    @Test
    fun theListAlsoLoadsTheMonthsBeforeItsFirstDay() {
        val w = AgendaWindow(d("2026-12-03"))
        // Opened at its first day, the six months before are read too, so it can scroll back.
        val opened = w.next(first = 0, last = 12, rows = 79, days = weekly("2026-12-03", "2027-06-03"))
        assertEquals(d("2026-06-03"), opened.from)
        // Scrolled back to within ten rows of the top: six months more.
        val back = opened.next(first = 4, last = 16, rows = 120, days = weekly("2026-06-04", "2027-06-03"))
        assertEquals(d("2025-12-03"), back.from)
    }

    @Test
    fun anEndStopsOnceItsLastSixMonthsHadNoEvents() {
        // Nothing before 1 August 2026, the calendar's first event.
        val w = AgendaWindow(d("2026-12-03"), from = d("2026-06-03"))
        val days = weekly("2026-08-01", "2027-06-03")
        val back = w.next(first = 0, last = 12, rows = 100, days = days)
        assertEquals(d("2025-12-03"), back.from)
        // The six months read found none: the top stays where it is.
        assertSame(back, back.next(first = 0, last = 12, rows = 100, days = days))
        // The same at the end, with nothing after March 2027.
        val ahead = AgendaWindow(d("2026-12-03"), to = d("2027-12-03"))
        val upToMarch = weekly("2026-12-03", "2027-03-01")
        assertSame(ahead, ahead.next(first = 20, last = 30, rows = 31, days = upToMarch))
    }

    @Test
    fun anEmptyHalfYearDoesntEndTheListWhenThereAreEventsFurtherOn() {
        // Read to 3 December 2027 with nothing after March: the end was empty.
        val ahead = AgendaWindow(d("2026-12-03"), to = d("2027-12-03"))
        val upToMarch = weekly("2026-12-03", "2027-03-01")
        assertEquals(true, ahead.emptyAfter(upToMarch.last()))
        // The next day with events is a renewal on 14 March 2030: the end reads to six months past it.
        val on = ahead.next(first = 20, last = 30, rows = 31, days = upToMarch, later = d("2030-03-14"))
        assertEquals(d("2030-09-14"), on.to)
        assertEquals(false, on.emptyAfter(d("2030-03-14")))
        // The same at the top: nothing from June to 9 December 2026, a trip on 1 May 2024 before it.
        val back = AgendaWindow(d("2026-12-03"), from = d("2026-06-03"))
        val sinceDecember = weekly("2026-12-10", "2027-06-03")
        assertEquals(true, back.emptyBefore(sinceDecember.first()))
        assertEquals(d("2023-11-01"), back.next(first = 0, last = 12, rows = 100, days = sinceDecember, earlier = d("2024-05-01")).from)
        // A day found beyond an end that wasn't empty changes nothing: the step is six months.
        val full = AgendaWindow(d("2026-12-03"), to = d("2027-12-03"))
        assertEquals(d("2028-06-03"), full.next(first = 20, last = 30, rows = 31, days = weekly("2026-12-03", "2027-12-01"), later = d("2031-01-01")).to)
    }

    @Test
    fun anEndReachesNoFurtherThanAHundredYears() {
        val w = AgendaWindow(d("2026-12-03"), to = d("2027-12-03"))
        val far = w.next(first = 20, last = 30, rows = 31, days = weekly("2026-12-03", "2027-03-01"), later = d("2126-09-01"))
        assertEquals(d("2126-12-03"), far.to)
        assertEquals(d("1926-12-03") to d("2126-12-03"), w.oldest to w.newest)
    }

    @Test
    fun anEmptyListReadsOneStepEachWayAndStops() {
        val w = AgendaWindow(d("2026-12-03"))
        val once = w.next(first = 0, last = 0, rows = 1, days = emptyList())
        assertEquals(d("2026-06-03") to d("2027-12-03"), once.from to once.to)
        assertSame(once, once.next(first = 0, last = 0, rows = 1, days = emptyList()))
    }

    @Test
    fun theRowsAreHeadersAndEventsWithTheMonthNamedWhereItChanges() {
        val o = occurrence(java.time.Instant.parse("2026-11-30T09:00:00Z"), java.time.Instant.parse("2026-11-30T10:00:00Z"), d("2026-11-30"), "Call")
        val p = occurrence(java.time.Instant.parse("2026-12-02T09:00:00Z"), java.time.Instant.parse("2026-12-02T10:00:00Z"), d("2026-12-02"), "Lunch")
        val rows = Agenda.rows(Agenda.group(listOf(o, p), d("2026-11-01"), d("2026-12-31")))
        assertEquals(listOf("d2026-11-30", "e2026-11-30", "m2026-12", "d2026-12-02", "e2026-12-02"), rows.map { it.key })
        // The list opens at the first day with events from the date asked.
        assertEquals(0, Agenda.indexOf(rows, d("2026-11-01")))
        assertEquals(3, Agenda.indexOf(rows, d("2026-12-01")))
        assertEquals(3, Agenda.indexOf(rows, d("2026-12-02")))
        assertEquals(4, Agenda.indexOf(rows, d("2027-01-01")))
    }
}
