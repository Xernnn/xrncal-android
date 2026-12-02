package com.xern.xrncal

import com.xern.xrncal.data.PrefsSettings
import com.xern.xrncal.data.SettingsMigration
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The day start and the second zone took the laptop's defaults (07:00, none) in settings version
 * 5. A phone that had the app before keeps what it showed (08:00, Ho Chi Minh) unless they were
 * picked: only a new install starts with the new ones.
 */
class DefaultsMigrationTest {
    @Test
    fun aPhoneWithItsSettingsSavedKeepsWhatItHad() {
        val prefs = MapPrefs(mapOf("version" to 4, "defaultView" to "WEEK", "dayStart" to 8, "secondZone" to "Asia/Ho_Chi_Minh"))
        val s = PrefsSettings(prefs, installedBefore = true).value
        assertEquals(8 to "Asia/Ho_Chi_Minh", s.dayStart to s.secondZone)
        assertEquals(SettingsMigration.VERSION, prefs.values["version"])
    }

    @Test
    fun aPhoneThatNeverSavedASettingKeepsTheOldDefaults() {
        // Nothing saved: no setting was ever changed, and no update since needed to save one.
        val prefs = MapPrefs(emptyMap())
        val s = PrefsSettings(prefs, installedBefore = true).value
        assertEquals(8 to "Asia/Ho_Chi_Minh", s.dayStart to s.secondZone)
        // Saved now, so they stay as the defaults move on.
        assertEquals(8, prefs.values["dayStart"])
        assertEquals("Asia/Ho_Chi_Minh", prefs.values["secondZone"])
        assertEquals(SettingsMigration.VERSION, prefs.values["version"])
        val again = PrefsSettings(prefs, installedBefore = true).value
        assertEquals(8 to "Asia/Ho_Chi_Minh", again.dayStart to again.secondZone)
    }

    @Test
    fun aPhoneSavedBeforeTheseSettingsExistedKeepsTheDefaultsItShowed() {
        val prefs = MapPrefs(mapOf("version" to 2, "defaultView" to "MONTH"))
        val s = PrefsSettings(prefs, installedBefore = true).value
        assertEquals(8 to "Asia/Ho_Chi_Minh", s.dayStart to s.secondZone)
    }

    @Test
    fun whatWasPickedStays() {
        val none = PrefsSettings(MapPrefs(mapOf("version" to 4, "defaultView" to "WEEK", "dayStart" to 6, "secondZone" to "")), installedBefore = true).value
        assertEquals(6 to null, none.dayStart to none.secondZone)
        val tokyo = PrefsSettings(MapPrefs(mapOf("version" to 3, "defaultView" to "WEEK", "dayStart" to 7, "secondZone" to "Asia/Tokyo")), installedBefore = true).value
        assertEquals(7 to "Asia/Tokyo", tokyo.dayStart to tokyo.secondZone)
    }

    @Test
    fun aNewInstallTakesTheNewDefaultsAndKeepsThem() {
        val prefs = MapPrefs(emptyMap())
        val first = PrefsSettings(prefs, installedBefore = false).value
        assertEquals(7 to null, first.dayStart to first.secondZone)
        // Saved at once, so the next start (the app's data there by then) isn't taken for an old phone.
        assertEquals(SettingsMigration.VERSION, prefs.values["version"])
        val next = PrefsSettings(prefs, installedBefore = true).value
        assertEquals(7 to null, next.dayStart to next.secondZone)
    }

    @Test
    fun theOldDefaultsArePinnedOnlyBelowVersionFive() {
        assertEquals(8 to "Asia/Ho_Chi_Minh", SettingsMigration.dayStart(4, null) to SettingsMigration.secondZone(4, false, null))
        assertEquals(7 to null, SettingsMigration.dayStart(5, null) to SettingsMigration.secondZone(5, false, null))
        assertEquals(9, SettingsMigration.dayStart(4, 9))
        assertEquals(null, SettingsMigration.secondZone(4, true, null))
    }
}
