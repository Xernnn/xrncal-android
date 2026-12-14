package com.xern.xrncal

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.ui.ColorPickerDialog
import com.xern.xrncal.ui.DatePick
import com.xern.xrncal.ui.DayPopup
import com.xern.xrncal.ui.Drop
import com.xern.xrncal.ui.DropDialog
import com.xern.xrncal.ui.JumpDialog
import com.xern.xrncal.ui.Look
import com.xern.xrncal.ui.RemoveFeedDialog
import com.xern.xrncal.ui.ScopeDialog
import com.xern.xrncal.ui.SignOutDialog
import com.xern.xrncal.ui.TimeListPick
import com.xern.xrncal.ui.TimePick
import com.xern.xrncal.ui.XrnTheme
import com.xern.xrncal.ui.ZonePick
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every pop-up of the app drawn with made-up events, dark and light, saved as pictures (-Pshots=<dir>, or build/shots). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class PopupsTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("Australia/Sydney")
    private val day = LocalDate.parse("2026-11-25")
    private val look = Look(mapOf("work" to 0xFF33B679.toInt(), "home" to 0xFF3F51B5.toInt()), day, h24 = true, lunar = true, weekNumbers = false, zone = zone)

    private fun timed(title: String, from: String, to: String, cal: String = "work", place: String = "", recurring: Boolean = false): Occurrence {
        val s = LocalDateTime.parse(from).atZone(zone)
        val e = LocalDateTime.parse(to).atZone(zone)
        return Occurrence("r-$title", cal, "u-$title", null, title, place, "", false, s.toInstant(), e.toInstant(), s.toLocalDate(), e.toLocalDate(), recurring, false, null)
    }

    private val lunch = timed("Lunch with Sam", "2026-11-25T12:00", "2026-11-25T13:00", place = "Corner cafe")
    private val standup = timed("Standup", "2026-11-25T09:00", "2026-11-25T09:15", cal = "home", recurring = true)

    /** [content] drawn over the app, dark or light, and saved as [name]-dark.png or [name]-light.png. */
    private fun shot(name: String, dark: Boolean, still: Boolean = false, content: @Composable () -> Unit) {
        // A field's blinking cursor never lets the clock rest.
        if (still) compose.mainClock.autoAdvance = false
        compose.setContent { XrnTheme(dark = dark) { content() } }
        if (still) compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val image = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        val dir = File(System.getProperty("xrncal.shots") ?: "build/shots", "popups").apply { mkdirs() }
        File(dir, "$name-${if (dark) "dark" else "light"}.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun drop() = shot("drop", true) { DropDialog(Drop.Timed(lunch, day, 12 * 60, day.plusDays(1), 14 * 60), look, {}, {}, {}) }
    @Test fun dropLight() = shot("drop", false) { DropDialog(Drop.Timed(lunch, day, 12 * 60, day.plusDays(1), 14 * 60), look, {}, {}, {}) }
    @Test fun dropSeries() = shot("drop-series", true) { DropDialog(Drop.Timed(standup, day, 9 * 60, day.plusDays(1), 10 * 60), look, {}, {}, {}) }
    @Test fun scope() = shot("scope", true) { ScopeDialog("Save", {}, {}, {}, {}) }
    @Test fun scopeDelete() = shot("scope-delete", false) { ScopeDialog("Delete", {}, {}, {}, {}) }
    @Test fun signOut() = shot("sign-out", true) { SignOutDialog(3, {}, {}) }
    @Test fun signOutLight() = shot("sign-out", false) { SignOutDialog(3, {}, {}) }
    @Test fun removeFeed() = shot("remove-feed", true) { RemoveFeedDialog("School holidays", {}, {}) }
    @Test fun colour() = shot("colour", true) { ColorPickerDialog("Colour", 0xFF33B679.toInt(), 0xFF3F51B5.toInt(), {}, {}) }
    @Test fun jump() = shot("jump", true) { JumpDialog(YearMonth.of(2026, 11), day, {}, {}) }
    @Test fun dayPopup() = shot("day", true) { DayPopup(day, listOf(standup, lunch), look, {}, {}, {}, {}) }
    @Test fun dayPopupLight() = shot("day", false) { DayPopup(day, listOf(standup, lunch), look, {}, {}, {}, {}) }
    @Test fun times() = shot("times", true) { TimeListPick(LocalTime.of(9, 30), 30, true, {}, {}) }
    @Test fun zones() = shot("zones", true, still = true) { ZonePick(zone, listOf("Asia/Ho_Chi_Minh"), {}, {}) }
    @Test fun date() = shot("date", true) { DatePick(day, {}, {}) }
    @Test fun time() = shot("time", true) { TimePick(LocalTime.of(9, 30), true, {}, {}) }
}
