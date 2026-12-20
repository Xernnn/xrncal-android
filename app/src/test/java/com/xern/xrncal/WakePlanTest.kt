package com.xern.xrncal

import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalendarEntity
import com.xern.xrncal.data.ClockLink
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.MemoryCalendarStore
import com.xern.xrncal.data.MemoryWakeLog
import com.xern.xrncal.data.PrefsSettings
import com.xern.xrncal.data.ResourceEntity
import com.xern.xrncal.data.Settings
import com.xern.xrncal.data.WakePlanner
import com.xern.xrncal.domain.AlarmPlace
import com.xern.xrncal.domain.Edits
import com.xern.xrncal.domain.EventAlarm
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.Scope
import com.xern.xrncal.domain.Wake
import com.xern.xrncal.ui.EditorState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clock app's alarms kept as the events have them, and the evening's suggestion (docs/spec.md, "Alarms"). */
class WakePlanTest {
    private val zone = ZoneId.of("Australia/Sydney")
    private var now = at("2026-11-25T12:00")
    private var settings = Settings()
    private val store = MemoryCalendarStore()
    private val events = EventRepository(store, { settings }, { zone }, { now })
    private val log = MemoryWakeLog()

    private class FakeClock : ClockLink {
        override var there = true
        var answers = true
        var rings = emptyList<Long>()
        val asked = mutableListOf<List<Wake>>()
        override fun set(wakes: List<Wake>): List<Long>? {
            asked += wakes
            return if (answers) rings + wakes.map { it.at } else null
        }
    }

    private val clock = FakeClock()
    private var evening: Long? = null
    private val suggested = mutableListOf<Wake>()
    private val withdrawn = mutableListOf<String>()
    private val planner = WakePlanner(
        events, { settings }, clock, log,
        object : AlarmScheduler {
            override fun set(at: Long) { evening = at }
            override fun cancel() { evening = null }
        },
        { suggested += it }, { withdrawn += it }, { zone }, { now },
    )

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private fun draft(title: String, day: String, from: String, alarm: EventAlarm? = null, rule: String? = null) =
        EventDraft(title, false, LocalDate.parse(day), LocalTime.parse(from), LocalDate.parse(day), LocalTime.parse(from).plusHours(1), zone, alarm = alarm, rrule = rule)

    private fun add(d: EventDraft) = runBlocking {
        store.putCalendar(CalendarEntity("cal", CalendarEntity.LOCAL, "Phone", 0))
        events.create("cal", d)
    }

    private fun day(d: String) = runBlocking { events.occurrences(LocalDate.parse(d), LocalDate.parse(d)).single() }

    @Test
    fun anEventsAlarmIsSetMovedAndTakenBackWithIt() = runBlocking {
        add(draft("Lecture", "2026-11-27", "09:00", EventAlarm(60, AlarmPlace.BOTH)))
        planner.push()
        assertEquals(listOf(at("2026-11-27T08:00").toEpochMilli()), clock.asked.last().map { it.at })

        events.update(day("2026-11-27"), draft("Lecture", "2026-11-27", "11:00", EventAlarm(60, AlarmPlace.BOTH)), Scope.ALL)
        planner.push()
        assertEquals(listOf(at("2026-11-27T10:00").toEpochMilli()), clock.asked.last().map { it.at })

        events.delete(day("2026-11-27"), Scope.ALL)
        planner.push()
        assertEquals(emptyList<Wake>(), clock.asked.last())
        // Once it has been told there is none, it is left alone.
        val asked = clock.asked.size
        planner.push()
        assertEquals(asked, clock.asked.size)
    }

    @Test
    fun aClockAppThatDidntAnswerIsAskedAgain() = runBlocking {
        add(draft("Lecture", "2026-11-27", "09:00", EventAlarm()))
        planner.push()
        events.delete(day("2026-11-27"), Scope.ALL)
        clock.answers = false
        planner.push()
        clock.answers = true
        planner.push()
        assertEquals("the delete reaches it in the end", emptyList<Wake>(), clock.asked.last())
        assertFalse(log.sent)
    }

    @Test
    fun withoutTheClockAppNothingIsAskedOrSuggested() = runBlocking {
        clock.there = false
        add(draft("Lecture", "2026-11-26", "09:00", EventAlarm()))
        now = at("2026-11-25T21:00")
        planner.push()
        assertTrue(clock.asked.isEmpty() && suggested.isEmpty())
        assertNull(evening)
    }

    @Test
    fun theEveningBeforeOneAlarmIsSuggestedAndOnlyOnce() = runBlocking {
        add(draft("Lecture", "2026-11-26", "09:00"))
        planner.push()
        assertEquals(at("2026-11-25T20:00").toEpochMilli(), evening)
        assertTrue(suggested.isEmpty())
        now = at("2026-11-25T20:00")
        planner.push()
        planner.push()
        assertEquals(listOf("Lecture" to at("2026-11-26T08:00").toEpochMilli()), suggested.map { it.title to it.at })
        assertEquals("nothing is set that wasn't asked for", emptyList<Wake>(), clock.asked.flatten())
        assertEquals(at("2026-11-26T20:00").toEpochMilli(), evening)
    }

    @Test
    fun nothingIsSuggestedWithTheSwitchOffOrWithAnAlarmAlreadyThatMorning() = runBlocking {
        add(draft("Lecture", "2026-11-26", "09:00"))
        now = at("2026-11-25T20:00")
        settings = settings.copy(suggestAlarm = false)
        planner.push()
        settings = settings.copy(suggestAlarm = true)
        clock.rings = listOf(at("2026-11-26T06:30").toEpochMilli())
        planner.push()
        assertTrue(suggested.isEmpty())
    }

    @Test
    fun aSuggestionTakenIsSetAndFollowsItsEvent() = runBlocking {
        add(draft("Lecture", "2026-11-26", "09:00"))
        now = at("2026-11-25T20:00")
        planner.push()
        assertTrue(planner.take(suggested.single()))
        assertEquals(listOf(at("2026-11-26T08:00").toEpochMilli()), clock.asked.last().map { it.at })
        assertEquals(EventAlarm(60, AlarmPlace.PHONE), planner.takenFor(day("2026-11-26")))
        assertNull("the event itself is as it was", day("2026-11-26").alarm)
        // Moved an hour later, on the laptop or by a drag: so is its alarm.
        events.move(day("2026-11-26"), Scope.ALL) { it.copy(startTime = LocalTime.parse("10:00"), endTime = LocalTime.parse("11:00")) }
        planner.push()
        assertEquals(listOf(at("2026-11-26T09:00").toEpochMilli()), clock.asked.last().map { it.at })
        // Over: nothing is kept of it.
        now = at("2026-11-27T09:00")
        planner.push()
        assertTrue(log.taken.isEmpty() && log.shown.isEmpty())
    }

    @Test
    fun aSuggestionTakenTooLateOrWithoutAnAnswerIsntSet() = runBlocking {
        add(draft("Lecture", "2026-11-26", "09:00"))
        now = at("2026-11-25T20:00")
        planner.push()
        val wake = suggested.single()
        clock.answers = false
        assertFalse(planner.take(wake))
        clock.answers = true
        now = at("2026-11-26T08:30")
        assertFalse(planner.take(wake))
        assertTrue(log.taken.isEmpty())
    }

    @Test
    fun theEditorShowsTheAlarmTakenAndSavingItPutsItInTheEvent() = runBlocking {
        add(draft("Lecture", "2026-11-26", "09:00"))
        log.taken = mapOf(day("2026-11-26").key to EventAlarm())
        val o = day("2026-11-26")
        val state = EditorState(events.draft(o, Scope.THIS)!!.copy(alarm = planner.takenFor(o)), o.calendarId)
        assertFalse("looking at it changes nothing", state.changed())
        state.alarm = null
        assertTrue(state.changed())
        events.update(o, planner.saving(o, state.draft(), Scope.ALL), Scope.ALL)
        assertNull(day("2026-11-26").alarm)
        assertNull("and it stays off", planner.takenFor(day("2026-11-26")))
        assertEquals(listOf(o.key), withdrawn)

        state.alarm = EventAlarm(30, AlarmPlace.WATCH)
        events.update(o, planner.saving(o, state.draft(), Scope.ALL), Scope.ALL)
        assertEquals(EventAlarm(30, AlarmPlace.WATCH), day("2026-11-26").alarm)
    }

    @Test
    fun anAlarmTakenForOneDateDoesntSpreadToItsSeries() = runBlocking {
        add(draft("Lecture", "2026-11-26", "09:00", rule = "FREQ=WEEKLY;COUNT=4"))
        val o = day("2026-11-26")
        log.taken = mapOf(o.key to EventAlarm())
        val renamed = events.draft(o, Scope.THIS)!!.copy(title = "Lecture, hall 2", alarm = EventAlarm())
        events.update(o, planner.saving(o, renamed, Scope.ALL), Scope.ALL)
        assertEquals(listOf("Lecture, hall 2", "Lecture, hall 2"), listOf("2026-11-26", "2026-12-03").map { day(it).title })
        assertNull(day("2026-12-03").alarm)
        assertEquals(EventAlarm(), planner.takenFor(day("2026-11-26")))
        // Another one picked in the editor is for all of them.
        events.update(o, planner.saving(o, renamed.copy(alarm = EventAlarm(90)), Scope.ALL), Scope.ALL)
        assertEquals(EventAlarm(90), day("2026-12-03").alarm)
        assertTrue(log.taken.isEmpty())
    }

    @Test
    fun anEventThatCantBeChangedHasItsAlarmOnThePhone() = runBlocking {
        store.putCalendar(CalendarEntity("feed", CalendarEntity.LOCAL, "Timetable", 0, readOnly = true))
        store.putRaw(ResourceEntity.indexed(ResourceEntity("r1", "feed", ics = Edits.create(draft("Lecture", "2026-11-27", "09:00"), "u-1", now))))
        val o = day("2026-11-27")
        planner.keep(o, EventAlarm(45, AlarmPlace.WATCH))
        assertEquals(listOf(at("2026-11-27T08:15").toEpochMilli() to AlarmPlace.WATCH), clock.asked.last().map { it.at to it.place })
        planner.keep(o, null)
        assertEquals(emptyList<Wake>(), clock.asked.last())
    }

    @Test
    fun theUsualAlarmIsAnHourBeforeOnThePhoneAndIsKept() {
        val s = Settings()
        assertEquals(Triple(60, AlarmPlace.PHONE, true), Triple(s.alarmMinutes, s.alarmPlace, s.suggestAlarm))
        val prefs = MapPrefs(mapOf("version" to com.xern.xrncal.data.SettingsMigration.VERSION))
        PrefsSettings(prefs).update { it.copy(alarmMinutes = 90, alarmPlace = AlarmPlace.WATCH, suggestAlarm = false) }
        val read = PrefsSettings(prefs).value
        assertEquals(Triple(90, AlarmPlace.WATCH, false), Triple(read.alarmMinutes, read.alarmPlace, read.suggestAlarm))
    }
}
