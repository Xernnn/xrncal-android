package com.xern.xrncal

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.xern.xrncal.data.DayWeather
import com.xern.xrncal.data.Weather
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.ui.AgendaList
import com.xern.xrncal.ui.Look
import com.xern.xrncal.ui.XrnTheme
import com.xern.xrncal.ui.rememberWeather
import com.xern.xrncal.ui.weatherPicture
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The weather beside a day in the List view, from a stand-in for the weather app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class WeatherTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private val monday = LocalDate.parse("2027-01-18")

    class StandIn : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = answer()
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
    }

    private fun weatherApp(say: () -> Cursor?) {
        answer = say
        Robolectric.buildContentProvider(StandIn::class.java).create(ProviderInfo().apply { authority = "com.xern.xrnwea.days" })
    }

    private fun rows(vararg rows: Array<Any?>, columns: Array<String> = arrayOf("day", "code", "high", "low")) = MatrixCursor(columns).apply { rows.forEach { addRow(it) } }

    @Test
    fun theDaysAreReadAndNonsenseIsLeftOut() {
        weatherApp { rows(arrayOf("2027-01-18", 61, 26.4, 17.0), arrayOf("soon", 0, 1.0, 1.0), arrayOf("2027-01-19", null, null, 999.0), arrayOf(null, 1, 2.0, 3.0)) }
        assertEquals(mapOf(monday to DayWeather(61, 26.4, 17.0), monday.plusDays(1) to DayWeather(null, null, null)), Weather.read(context))
        weatherApp { rows(*Array(500) { arrayOf(monday.plusDays(it.toLong()).toString(), 0, 1.0, 1.0) }) }
        assertEquals(20, Weather.read(context).size)
    }

    @Test
    fun withoutTheAppOrItsLeaveThereIsNone() {
        assertTrue(Weather.read(context).isEmpty())
        weatherApp { null }
        assertTrue(Weather.read(context).isEmpty())
        weatherApp { throw SecurityException("Permission Denial") }
        assertTrue(Weather.read(context).isEmpty())
        weatherApp { rows(arrayOf("2027-01-18"), columns = arrayOf("date")) }
        assertTrue(Weather.read(context).isEmpty())
    }

    @Test
    fun aDaysHeaderHasItsWeatherAndADayWithoutHasNone() {
        weatherApp { rows(arrayOf("2027-01-18", 61, 26.4, 17.0)) }
        val zone = ZoneId.of("Australia/Sydney")
        val events = listOf(monday, monday.plusDays(1)).map { d ->
            val s = d.atTime(9, 0).atZone(zone)
            Occurrence("r-$d", "work", "u-$d", null, "Visit", "", "", false, s.toInstant(), s.plusHours(1).toInstant(), d, d, false, false, null)
        }
        compose.setContent {
            XrnTheme(dark = true) { AgendaList(events, monday, monday.plusDays(7), Look(today = monday, zone = zone, weather = rememberWeather()), {}) }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("High 26°, low 17°")).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithContentDescription("High 26°, low 17°").assertIsDisplayed()
        compose.onNodeWithText("19 TUESDAY").assertIsDisplayed()
    }

    @Test
    fun everyCodeTheForecastUsesHasAPicture() {
        for (code in listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99)) assertNotNull("$code", weatherPicture(code))
        assertNull(weatherPicture(null))
        assertNull(weatherPicture(42))
    }

    private companion object {
        var answer: () -> Cursor? = { null }
    }
}
