package com.xern.xrncal.domain

import com.xern.xrncal.domain.ical.ICalParser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An event's alarm, which rings in the clock app (docs/spec.md, "Alarms"). */
class EventAlarmsTest {
    private val sydney = ZoneId.of("Australia/Sydney")
    private val now = Instant.parse("2026-11-24T02:00:00Z")
    private val usual = EventAlarm(60, AlarmPlace.PHONE)

    private fun at(local: String) = LocalDateTime.parse(local).atZone(sydney).toInstant()
    private fun ms(local: String) = at(local).toEpochMilli()

    private fun draft(title: String, day: String, from: String = "09:00", to: String = "10:00") =
        EventDraft(title, false, LocalDate.parse(day), LocalTime.parse(from), LocalDate.parse(day), LocalTime.parse(to), sydney)

    private fun event(title: String, day: String, from: String, alarm: EventAlarm? = null) =
        expand(Edits.create(draft(title, day, from, "23:00").copy(alarm = alarm), title, now), day, day, sydney).single().copy(resourceId = title)

    @Test
    fun itIsKeptInTheEventWithoutBecomingAReminder() {
        val text = Edits.create(draft("Lecture", "2026-11-26").copy(alarm = EventAlarm(75, AlarmPlace.BOTH), reminders = listOf(EventReminder(10))), "u", now)
        assertTrue(text, text.contains("X-XRNCAL-ALARM;X-RINGS=BOTH:-PT1H15M\r\n"))
        assertEquals("one VALARM, the reminder's", 1, Regex("BEGIN:VALARM").findAll(text).count())
        val o = expand(text, "2026-11-26", "2026-11-26", sydney).single()
        assertEquals(EventAlarm(75, AlarmPlace.BOTH), o.alarm)
        assertEquals(listOf(EventReminder(10)), o.reminders)
        assertEquals(o.alarm, Edits.draftOf(ParsedResource.parse(text, sydney), o, sydney).alarm)

        val off = Edits.update(text, o, Edits.draftOf(ParsedResource.parse(text, sydney), o, sydney).copy(alarm = null), Scope.ALL, now)
        assertFalse(off.contains(EventAlarms.PROPERTY))
    }

    @Test
    fun anAlarmAtTheStartIsOneToo() {
        val text = Edits.create(draft("Train", "2026-11-26").copy(alarm = EventAlarm(0, AlarmPlace.WATCH)), "u", now)
        assertEquals(EventAlarm(0, AlarmPlace.WATCH), expand(text, "2026-11-26", "2026-11-26", sydney).single().alarm)
        assertEquals(listOf("At the start", "1 hour before"), listOf(0, 60).map(EventAlarms::choiceLabel))
    }

    @Test
    fun anAllDayEventHasNone() {
        val day = draft("Trip", "2026-11-26").copy(allDay = true, alarm = usual)
        assertFalse(Edits.create(day, "u", now).contains(EventAlarms.PROPERTY))
        val timed = Edits.create(draft("Trip", "2026-11-26").copy(alarm = usual), "u", now)
        val o = expand(timed, "2026-11-26", "2026-11-26", sydney).single()
        assertFalse(Edits.update(timed, o, day, Scope.ALL, now).contains(EventAlarms.PROPERTY))
    }

    @Test
    fun oneThatCantBeReadIsNone() {
        for (bad in listOf("X-XRNCAL-ALARM:soon", "X-XRNCAL-ALARM:PT1H", "X-XRNCAL-ALARM:-P400D", "X-XRNCAL-ALARM:")) {
            val ev = ICalParser.parse(ics(vevent("UID:u", "SUMMARY:A", "DTSTART:20261126T090000Z", bad))).children("VEVENT").single()
            assertNull(bad, EventAlarms.read(ev))
        }
        // Another place than those known here: the phone, which always rings.
        val ev = ICalParser.parse(ics(vevent("UID:u", "DTSTART:20261126T090000Z", "X-XRNCAL-ALARM;X-RINGS=LAMP:-PT30M"))).children("VEVENT").single()
        assertEquals(EventAlarm(30, AlarmPlace.PHONE), EventAlarms.read(ev))
    }

    @Test
    fun aSeriesAlarmReachesTheDatesThatWereChanged() {
        val text = ics(
            vevent("UID:s", "SUMMARY:Lab", "DTSTART;TZID=Australia/Sydney:20261005T090000", "DTEND;TZID=Australia/Sydney:20261005T100000", "RRULE:FREQ=WEEKLY;BYDAY=MO"),
            vevent("UID:s", "RECURRENCE-ID;TZID=Australia/Sydney:20261012T090000", "SUMMARY:Lab", "DTSTART;TZID=Australia/Sydney:20261012T110000", "DTEND;TZID=Australia/Sydney:20261012T120000"),
            vevent("UID:s", "RECURRENCE-ID;TZID=Australia/Sydney:20261019T090000", "SUMMARY:Lab", "DTSTART;TZID=Australia/Sydney:20261019T090000", "DTEND;TZID=Australia/Sydney:20261019T100000", "X-XRNCAL-ALARM;X-RINGS=WATCH:-PT2H"),
        )
        val o = expand(text, "2026-10-26", "2026-10-26", sydney).single()
        val set = Edits.update(text, o, Edits.draftOf(ParsedResource.parse(text, sydney), o, sydney).copy(alarm = usual), Scope.ALL, now)
        assertEquals(
            listOf(usual, usual, EventAlarm(120, AlarmPlace.WATCH), usual),
            expand(set, "2026-10-01", "2026-10-31", sydney).map { it.alarm },
        )
        // One date's alone.
        val one = Edits.update(text, o, Edits.draftOf(ParsedResource.parse(text, sydney), o, sydney).copy(alarm = usual), Scope.THIS, now)
        assertEquals(listOf(null, null, EventAlarm(120, AlarmPlace.WATCH), usual), expand(one, "2026-10-01", "2026-10-31", sydney).map { it.alarm })
    }

    @Test
    fun theAlarmsToComeAreThoseOfEventsThatHaveOneAndOfSuggestionsTaken() {
        val lecture = event("Lecture", "2026-11-26", "09:00", EventAlarm(90, AlarmPlace.BOTH))
        val lab = event("Lab", "2026-11-26", "13:00")
        val shift = event("Shift", "2026-11-27", "07:00")
        val wakes = Wakes.of(listOf(shift, lab, lecture), mapOf(shift.key to usual), now)
        assertEquals(listOf("Lecture" to ms("2026-11-26T07:30"), "Shift" to ms("2026-11-27T06:00")), wakes.map { it.title to it.at })
        assertEquals(listOf(AlarmPlace.BOTH, AlarmPlace.PHONE), wakes.map { it.place })
        // Not one that is over.
        assertEquals(listOf("Shift"), Wakes.of(listOf(shift, lecture), mapOf(shift.key to usual), at("2026-11-26T07:30")).map { it.title })
    }

    private fun suggestion(now: String, events: List<Occurrence>, taken: Map<String, EventAlarm> = emptyMap(), rings: List<Long> = emptyList()) =
        Wakes.suggest(events, taken, rings, usual, at(now), sydney)?.let { it.title to it.at }

    @Test
    fun tomorrowsFirstEventIsSuggestedFromEightInTheEvening() {
        val day = listOf(event("Lab", "2026-11-26", "11:00"), event("Lecture", "2026-11-26", "09:00"))
        assertNull(suggestion("2026-11-25T19:59", day))
        assertEquals("Lecture" to ms("2026-11-26T08:00"), suggestion("2026-11-25T20:00", day))
        // After midnight it is today's, while there is still time.
        assertEquals("Lecture" to ms("2026-11-26T08:00"), suggestion("2026-11-26T00:30", day))
        assertNull(suggestion("2026-11-26T08:00", day))
    }

    @Test
    fun nothingIsSuggestedForADayThatDoesntNeedIt() {
        val lecture = event("Lecture", "2026-11-26", "09:00")
        val evening = "2026-11-25T21:00"
        assertNull("it has one", suggestion(evening, listOf(event("Lecture", "2026-11-26", "09:00", usual))))
        assertNull("one was taken", suggestion(evening, listOf(lecture), taken = mapOf(lecture.key to usual)))
        assertNull("something rings before it", suggestion(evening, listOf(lecture), rings = listOf(ms("2026-11-26T06:30"))))
        assertNull("the first begins in the afternoon", suggestion(evening, listOf(event("Lab", "2026-11-26", "12:00"))))
        assertNull("nothing on", suggestion(evening, emptyList()))
        // Tonight's alarm, and one later than the event, don't count as a way to be up for it.
        assertEquals("Lecture", suggestion(evening, listOf(lecture), rings = listOf(ms("2026-11-25T23:00"), ms("2026-11-26T10:00")))?.first)
    }

    @Test
    fun whatIsSentIsAJsonListWhateverTheTitle() {
        val wake = Wake("r1|", "r1", 1_795_644_000_000, 1_795_640_400_000, "Lab \"A\" \\ hall\n2 🧪", AlarmPlace.BOTH)
        assertEquals("[]", Wakes.json(emptyList()))
        assertEquals(
            """[{"id":"r1","start":1795644000000,"at":1795640400000,"title":"Lab \"A\" \\ hall\u000a2 🧪","place":"both"}]""",
            Wakes.json(listOf(wake)),
        )
    }

    @Test
    fun theNextEveningIsTodaysOrTomorrows() {
        assertEquals(at("2026-11-25T20:00"), Wakes.evening(at("2026-11-25T19:59"), sydney))
        assertEquals(at("2026-11-26T20:00"), Wakes.evening(at("2026-11-25T20:00"), sydney))
    }
}
