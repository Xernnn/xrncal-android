package com.xern.xrncal.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate

/**
 * The date the views open on: the page each view's pager settles on, or a tapped day. Another
 * app's time link [jump]s it, and the pager is made again at the new date.
 *
 * Each pager follows the date only from the [turn] it was made in. A link that starts the app
 * arrives in the first frame, and the first pager (made at today) reports its first page just
 * after the link moved the date. Followed, today would win and the link's date would be lost.
 */
@Stable
class Anchor(start: LocalDate) {
    var date by mutableStateOf(start)

    /** Counts the jumps; the views are keyed on it, so each jump makes the pager again. */
    var turn by mutableIntStateOf(0)
        private set

    fun jump(to: LocalDate) {
        date = to
        turn++
    }

    /** A pager made in [turn] settled on a page: [follow] runs only if no jump came since. */
    fun settled(turn: Int, follow: () -> Unit) {
        if (turn == this.turn) follow()
    }
}

/**
 * How many pages each view's pager has either way of the period it was made at. A pager is lazy,
 * so its length costs nothing: a hundred years of months, weeks and days, and more of years. The
 * day view had the months' 1,200 pages, three years and four months, so it couldn't reach a
 * calendar's first days, and a day further off asked for a page before its first.
 */
object Pages {
    const val MONTHS = 1200
    const val WEEKS = 5218
    const val DAYS = 36525
    const val YEARS = 1200

    /** The page [offset] periods from the middle of a pager of [mid] pages each way, held within it. */
    fun of(mid: Int, offset: Long): Int = (mid + offset).coerceIn(0L, 2L * mid - 1).toInt()
}
