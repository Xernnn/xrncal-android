package com.xern.xrncal

import android.content.SharedPreferences
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.PrefsSettings
import com.xern.xrncal.data.Settings
import com.xern.xrncal.data.SettingsMigration
import com.xern.xrncal.domain.EventDraft
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every event the calendars hold is shown, however old, as on the laptop; a shorter history is a choice. */
class HistoryTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-12-02T01:00:00Z")

    @Test
    fun aNewInstallShowsEveryYear() {
        assertEquals(0, Settings().historyYears)
        assertEquals(0, PrefsSettings(MapPrefs(emptyMap())).value.historyYears)
    }

    @Test
    fun anEventFromThreeYearsAgoIsShownByDefault() = runBlocking {
        val store = MemoryCalendarStore()
        val events = EventRepository(store, { Settings() }, { zone }, { now })
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        // The calendar's first event, more than three years before today.
        events.create("cal", EventDraft("First day", false, LocalDate.parse("2023-08-14"), LocalTime.parse("09:00"), LocalDate.parse("2023-08-14"), LocalTime.parse("10:00"), zone))
        val shown = events.occurrences(LocalDate.parse("2023-08-01"), LocalDate.parse("2023-08-31")).filter { it.calendarId == "cal" }
        assertEquals(listOf("First day"), shown.map { it.title })
    }

    @Test
    fun onlyTheOldUnchangedDefaultMoves() {
        // Three years was the default until version 4, and every save wrote it down.
        assertEquals(0, SettingsMigration.history(3, 3))
        assertEquals(0, SettingsMigration.history(1, 3))
        assertEquals(5, SettingsMigration.history(3, 5))
        assertEquals(1, SettingsMigration.history(3, 1))
        // Picked again after the update, three years is a choice like any other.
        assertEquals(3, SettingsMigration.history(4, 3))
    }

    @Test
    fun aPhoneThatKeptTheOldDefaultShowsEverythingAndSavesIt() {
        val prefs = MapPrefs(mapOf("version" to 3, "defaultView" to "MONTH", "historyYears" to 3))
        assertEquals(0, PrefsSettings(prefs).value.historyYears)
        assertEquals(0, prefs.values["historyYears"])
        assertEquals(SettingsMigration.VERSION, prefs.values["version"])
        // Read again, nothing moves.
        assertEquals(0, PrefsSettings(prefs).value.historyYears)
    }

    @Test
    fun aHistoryPickedAfterTheUpdateStays() {
        val prefs = MapPrefs(mapOf("version" to SettingsMigration.VERSION, "defaultView" to "MONTH", "historyYears" to 3))
        assertEquals(3, PrefsSettings(prefs).value.historyYears)
    }
}

/** Preferences in memory, as Android keeps them (the settings tests share it). */
internal class MapPrefs(initial: Map<String, Any?>) : SharedPreferences {
    val values = initial.toMutableMap()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getString(key: String, defValue: String?): String? = if (key in values) values[key] as String? else defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = if (key in values) (values[key] as Set<String>?)?.toMutableSet() else defValues
    override fun getInt(key: String, defValue: Int): Int = values[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long): Long = values[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = values[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as Boolean? ?: defValue
    override fun contains(key: String): Boolean = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = mutableMapOf<String, Any?>()
        private var clear = false

        override fun putString(key: String, value: String?) = apply { changes[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { changes[key] = values?.toSet() }
        override fun putInt(key: String, value: Int) = apply { changes[key] = value }
        override fun putLong(key: String, value: Long) = apply { changes[key] = value }
        override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        override fun remove(key: String) = apply { changes[key] = null }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean {
            if (clear) values.clear()
            for ((k, v) in changes) if (v == null) values.remove(k) else values[k] = v
            return true
        }
        override fun apply() {
            commit()
        }
    }
}
