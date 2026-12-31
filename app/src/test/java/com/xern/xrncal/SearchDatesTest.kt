package com.xern.xrncal

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.ui.EventRow
import com.xern.xrncal.ui.Look
import com.xern.xrncal.ui.XrnTheme
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The date of each match in Search, which looks back over every year. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SearchDatesTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("Australia/Sydney")

    private fun match(title: String, from: String, allDay: Boolean = false): Occurrence {
        val s = LocalDateTime.parse(from).atZone(zone)
        val e = s.plusHours(1)
        return Occurrence("r-$title", "work", "u-$title", null, title, "", "", allDay, s.toInstant(), e.toInstant(), s.toLocalDate(), e.toLocalDate(), false, false, null)
    }

    @Test
    fun aDateInAnotherYearHasItsYear() {
        val look = Look(emptyMap(), LocalDate.parse("2027-01-01"), h24 = true, lunar = false, weekNumbers = false, zone = zone)
        compose.setContent {
            XrnTheme(dark = true) {
                Column {
                    for (o in listOf(match("Checkup", "2026-12-14T09:00"), match("Whitening", "2025-12-14T09:00"), match("Dentist closed", "2025-12-25T00:00", allDay = true), match("Next checkup", "2027-06-14T09:00"))) {
                        EventRow(o, look, {}, showDate = true)
                    }
                }
            }
        }
        for (line in listOf("Mon 14 Dec 2026  09:00", "Sun 14 Dec 2025  09:00", "Thu 25 Dec 2025", "Mon 14 Jun  09:00")) compose.onNodeWithText(line).assertIsDisplayed()
    }
}
