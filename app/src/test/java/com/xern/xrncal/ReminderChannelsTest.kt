package com.xern.xrncal

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import com.xern.xrncal.data.Ring
import com.xern.xrncal.domain.Occurrence
import com.xern.xrncal.work.ReminderChannels
import com.xern.xrncal.work.ReminderNotes
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * A notification channel per calendar, so Android's own settings (HyperOS's) can make Deadlines
 * ring loudly and keep another calendar silent. Up to 1.2.4 every reminder rang on one channel,
 * "Reminders"; an updated phone's calendars take its settings, so they ring as they did.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ReminderChannelsTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val notes get() = context.getSystemService(NotificationManager::class.java)
    private val work = "https://dav.example/alex/work/"
    private val deadlines = "https://dav.example/alex/deadlines/"
    private val calendars = listOf(work to "Work", deadlines to "Deadlines", "local:1" to "Phone")

    @Test
    fun theChannelsFollowTheCalendars() {
        val plan = ReminderChannels.plan(calendars, mapOf("autostart" to "Autostart", ReminderChannels.id("gone") to "Old", ReminderChannels.id(work) to "Work (old name)"))
        assertEquals(listOf(ReminderChannels.id(deadlines) to "Deadlines", ReminderChannels.id("local:1") to "Phone"), plan.create)
        assertEquals(listOf(ReminderChannels.id(work) to "Work"), plan.rename)
        // A calendar gone takes its channel; Autostart's isn't the calendars' to remove.
        assertEquals(listOf(ReminderChannels.id("gone")), plan.delete)
        assertFalse(plan.dropLegacy)
        // One calendar's channel made as its reminder rings leaves the others.
        assertEquals(emptyList<String>(), ReminderChannels.plan(listOf(work to "Work"), mapOf(ReminderChannels.id(deadlines) to "Deadlines"), prune = false).delete)
        // The old channel stays until there is a calendar to take its settings.
        assertFalse(ReminderChannels.plan(emptyList(), mapOf(ReminderChannels.LEGACY to "Reminders")).dropLegacy)
        assertTrue(ReminderChannels.plan(calendars, mapOf(ReminderChannels.LEGACY to "Reminders")).dropLegacy)
    }

    @Test
    fun aReminderRingingBeforeTheChannelsAreMadeLeavesTheOldChannelForTheOthers() {
        assertFalse(ReminderChannels.plan(listOf(work to "Work"), mapOf(ReminderChannels.LEGACY to "Reminders"), prune = false).dropLegacy)
        // Updated from 1.2.4 with the old channel made quiet; a Work reminder rings before the app is opened.
        notes.createNotificationChannel(NotificationChannel(ReminderChannels.LEGACY, "Reminders", NotificationManager.IMPORTANCE_LOW).apply { enableVibration(false) })
        ReminderNotes.channel(context, work, "Work")
        assertEquals(NotificationManager.IMPORTANCE_LOW, notes.getNotificationChannel(ReminderChannels.id(work)).importance)
        assertEquals(NotificationManager.IMPORTANCE_LOW, notes.getNotificationChannel(ReminderChannels.LEGACY)?.importance)
        // Then the app opens: the other calendars take the old channel's settings too, and it goes.
        ReminderNotes.keepChannels(context, calendars)
        for ((id, _) in calendars) {
            val c = notes.getNotificationChannel(ReminderChannels.id(id))
            assertEquals(NotificationManager.IMPORTANCE_LOW, c.importance)
            assertFalse(c.shouldVibrate())
        }
        assertEquals(null, notes.getNotificationChannel(ReminderChannels.LEGACY))
    }

    @Test
    fun anUpdatedPhonesCalendarsRingAsTheOldChannelWasSet() {
        // 1.2.4's channel, which the owner had made quiet and without vibration.
        notes.createNotificationChannel(NotificationChannel(ReminderChannels.LEGACY, "Reminders", NotificationManager.IMPORTANCE_LOW).apply { enableVibration(false) })
        ReminderNotes.keepChannels(context, calendars)
        for ((id, name) in calendars) {
            val c = notes.getNotificationChannel(ReminderChannels.id(id))
            assertEquals(name, c.name)
            assertEquals(ReminderChannels.GROUP, c.group)
            assertEquals(NotificationManager.IMPORTANCE_LOW, c.importance)
            assertFalse(c.shouldVibrate())
        }
        assertNull(notes.getNotificationChannel(ReminderChannels.LEGACY))
        assertEquals("Reminders", notes.getNotificationChannelGroup(ReminderChannels.GROUP).name)
    }

    @Test
    fun aNewInstallsChannelsRingAndVibrate() {
        ReminderNotes.keepChannels(context, calendars)
        val c = notes.getNotificationChannel(ReminderChannels.id(deadlines))
        assertEquals(NotificationManager.IMPORTANCE_HIGH, c.importance)
        assertTrue(c.shouldVibrate())
        // A calendar gone (signed out, unsubscribed) takes its channel with it.
        ReminderNotes.keepChannels(context, calendars.filter { it.first != deadlines })
        assertNull(notes.getNotificationChannel(ReminderChannels.id(deadlines)))
        assertEquals("Work", notes.getNotificationChannel(ReminderChannels.id(work)).name)
    }

    @Test
    fun aReminderRingsOnItsCalendarsChannel() {
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ReminderNotes.keepChannels(context, calendars)
        val start = Instant.parse("2026-12-05T02:00:00Z")
        val o = Occurrence("r1", deadlines, "u1", null, "Essay due", "", "", false, start, start.plusSeconds(3600), LocalDate.parse("2026-12-05"), LocalDate.parse("2026-12-05"), false, false, null)
        ReminderNotes.show(context, Ring(o, 15, start.toEpochMilli() - 900_000), h24 = true, calendarName = "Deadlines")
        val posted = Shadows.shadowOf(notes).allNotifications.single()
        assertEquals(ReminderChannels.id(deadlines), posted.channelId)
        // A calendar whose channel wasn't made yet gets one as its reminder rings, the others kept.
        val other = o.copy(resourceId = "r2", calendarId = "feed:1")
        ReminderNotes.show(context, Ring(other, 15, start.toEpochMilli() - 900_000), h24 = true, calendarName = "Fixtures")
        assertEquals("Fixtures", notes.getNotificationChannel(ReminderChannels.id("feed:1")).name)
        assertEquals("Deadlines", notes.getNotificationChannel(ReminderChannels.id(deadlines)).name)
    }

    /** "09:00 – 10:00" a week ahead read as today's. */
    @Test
    fun aReminderOfAnotherDaysEventSaysWhichDay() {
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val zone = java.time.ZoneId.systemDefault()
        val start = java.time.LocalDateTime.parse("2027-01-01T09:00").atZone(zone).toInstant()
        val day = LocalDate.parse("2027-01-01")
        val o = Occurrence("r1", work, "u1", null, "Brunch", "12 Made-up Street", "", false, start, start.plusSeconds(3600), day, day, false, false, null)
        fun line(o: Occurrence, minutes: Int): String {
            val now = start.minusSeconds(minutes * 60L)
            ReminderNotes.show(context, Ring(o, minutes, now.toEpochMilli()), h24 = true, now = now)
            return notes.activeNotifications.single().notification.extras.getCharSequence("android.text").toString()
        }
        assertEquals("Fri 1 Jan 09:00 – 10:00 · 12 Made-up Street", line(o, 1440))
        assertEquals("09:00 – 10:00 · 12 Made-up Street", line(o, 30))
        assertEquals("Fri 1 Jan", line(o.copy(allDay = true, location = ""), 1440))
    }

    /** Android 12 knows no notification permission, so it calls it refused: "Autostart off" never showed there. */
    @Test
    fun whetherNotificationsShowIsAndroidsSwitchAndNotAPermissionItMayNotKnow() {
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Shadows.shadowOf(notes).setNotificationsEnabled(true)
        assertTrue(ReminderNotes.allowed(context))
        Shadows.shadowOf(notes).setNotificationsEnabled(false)
        assertFalse(ReminderNotes.allowed(context))
    }
}
