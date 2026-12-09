package com.xern.xrncal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * Jump to a date: a month and year picker, opened by tapping the top bar's title or holding Today,
 * as One Calendar's Windows app has one. September 2023 was about forty swipes away in the month
 * and hundreds in the week.
 */
object Jump {
    /** How far the picker goes either way of this year: the pagers reach a hundred years ([Pages]). */
    const val YEARS = 99

    /** The date a jump to [month] opens the views on: today in this month, else the month's first day. */
    fun dateOf(month: YearMonth, today: LocalDate): LocalDate = if (month == YearMonth.from(today)) today else month.atDay(1)

    /** The years the picker offers. */
    fun years(today: LocalDate): IntRange = (today.year - YEARS)..(today.year + YEARS)

    /** The months as the picker writes them: `Jan`, `Feb`. */
    fun monthName(m: Month): String = m.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
}

/**
 * The picker: the year between ‹ and ›, then the twelve months in four rows of three. The month
 * on screen is filled in the accent, this month written in the signal colour.
 */
@Composable
fun JumpDialog(shown: YearMonth, today: LocalDate, onPick: (YearMonth) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) { JumpPicker(shown, today, onPick) }
}

@Composable
fun JumpPicker(shown: YearMonth, today: LocalDate, onPick: (YearMonth) -> Unit) {
    val ink = LocalInk.current
    val range = Jump.years(today)
    var year by remember(shown) { mutableIntStateOf(shown.year.coerceIn(range)) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ink.sheet).padding(vertical = 12.dp, horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BarIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, { if (year > range.first) year-- }, if (year > range.first) ink.text else ink.faint, "Previous year")
            Text("$year", style = type(20, FontWeight.SemiBold, ink.text), textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            BarIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight, { if (year < range.last) year++ }, if (year < range.last) ink.text else ink.faint, "Next year")
        }
        for (row in Month.entries.chunked(3)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in row) {
                    val ym = YearMonth.of(year, m)
                    val on = ym == shown
                    val now = ym == YearMonth.from(today)
                    Box(
                        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (on) ink.accent else Color.Transparent)
                            .border(1.dp, if (on) ink.accent else ink.line, RoundedCornerShape(8.dp))
                            .semantics { selected = on }
                            .clickable(role = Role.Button) { onPick(ym) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            Jump.monthName(m),
                            style = type(16, if (now || on) FontWeight.SemiBold else FontWeight.Normal, when {
                                on -> onColor(ink.accent)
                                now -> ink.today
                                else -> ink.text
                            }),
                        )
                    }
                }
            }
        }
    }
}
