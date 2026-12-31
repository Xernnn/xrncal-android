package com.xern.xrncal.work

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import com.xern.xrncal.MainActivity
import com.xern.xrncal.R
import com.xern.xrncal.XrnCalApp
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.Ring
import com.xern.xrncal.data.RungLog
import com.xern.xrncal.data.Shade
import com.xern.xrncal.data.Showing
import com.xern.xrncal.domain.DismissalSync
import com.xern.xrncal.ui.Format
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * The one exact alarm, on the soonest reminder. The app declares USE_EXACT_ALARM, which Android 13
 * and later grant at install; SCHEDULE_EXACT_ALARM covers Android 12. Should exact alarms still be
 * refused, the alarm is set inexact. [action] tells one such alarm from another; one that needn't be
 * on the minute isn't [exactly] set.
 */
class AndroidAlarmScheduler(private val context: Context, private val action: String = RING, private val exactly: Boolean = true) : AlarmScheduler {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    val exact: Boolean get() = alarms.canScheduleExactAlarms()

    override fun set(at: Long) {
        val pending = ring(context, action)
        if (exactly && exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    override fun cancel() = alarms.cancel(ring(context, action))

    companion object {
        const val RING = "com.xern.xrncal.RING"

        fun ring(context: Context, action: String = RING): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ReminderReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** The rung reminders in prefs. */
class PrefsRungLog(private val prefs: SharedPreferences) : RungLog {
    override var rung: Map<String, Long>
        get() = runCatching {
            val o = JSONObject(prefs.getString("rung", "{}")!!)
            o.keys().asSequence().associateWith { o.getLong(it) }
        }.getOrDefault(emptyMap())
        set(v) = prefs.edit().putString("rung", JSONObject(v as Map<*, *>).toString()).apply()
}

/** The snoozed reminders in prefs, as JSON. */
class PrefsSnoozeLog(private val prefs: SharedPreferences) : com.xern.xrncal.data.SnoozeLog {
    override var snoozed: Map<String, com.xern.xrncal.data.Snooze>
        get() = runCatching {
            val o = JSONObject(prefs.getString("snoozed", "{}")!!)
            o.keys().asSequence().associateWith { k ->
                val z = o.getJSONObject(k)
                com.xern.xrncal.data.Snooze(z.getString("id"), z.getLong("start"), z.getInt("before"), z.getLong("at"), z.optLong("set"))
            }
        }.getOrDefault(emptyMap())
        set(v) {
            val o = JSONObject()
            for ((k, z) in v) o.put(k, JSONObject().put("id", z.resourceId).put("start", z.start).put("before", z.minutesBefore).put("at", z.at).put("set", z.setAt))
            prefs.edit().putString("snoozed", o.toString()).apply()
        }
}

/**
 * Which notification channels the reminders want: one per calendar that can ring (the server's,
 * the phone's own, a subscription), named after it, so Android's own settings (HyperOS's too) can
 * make one calendar ring loudly and keep another silent, with no setting in the app.
 */
object ReminderChannels {
    /** The one channel every reminder rang on up to 1.2.4. */
    const val LEGACY = "reminders"

    /** The group the calendars' channels are listed under. */
    const val GROUP = "reminders"

    private const val PREFIX = "reminders:"

    fun id(calendarId: String) = PREFIX + calendarId

    fun isCalendars(channelId: String) = channelId.startsWith(PREFIX)

    /**
     * What to do with the channels there are ([existing]: id to name) for [calendars] (id to
     * name): make the missing ones, rename those whose calendar was renamed, and remove the ones
     * of calendars gone (another channel, Autostart's, is left alone), unless [prune] is off (one
     * calendar's channel made as its reminder rings). The old single channel goes once the
     * calendars' channels have been made from it, so its sound and importance carry over: on a
     * pass over every calendar only, since one calendar's channel made as its reminder rings
     * before the app is opened would otherwise take it from all the others.
     */
    data class Plan(val create: List<Pair<String, String>>, val rename: List<Pair<String, String>>, val delete: List<String>, val dropLegacy: Boolean)

    fun plan(calendars: List<Pair<String, String>>, existing: Map<String, String>, prune: Boolean = true): Plan {
        val wanted = calendars.associate { (cal, name) -> id(cal) to name.ifBlank { "Calendar" } }
        val create = wanted.filterKeys { it !in existing }.toList()
        val rename = wanted.filter { (k, v) -> k in existing && existing[k] != v }.toList()
        val delete = if (prune) existing.keys.filter { isCalendars(it) && it !in wanted } else emptyList()
        return Plan(create, rename, delete, dropLegacy = prune && LEGACY in existing && wanted.isNotEmpty())
    }
}

/** The notifications: a channel per calendar ([ReminderChannels]), in the group "Reminders". */
object ReminderNotes {
    /**
     * The channels made, renamed and removed as [calendars] (id to name) stand. A new calendar's
     * channel takes the old single channel's settings while that one is there (its importance,
     * sound, vibration, lights, lock-screen and badge), so a phone updated from 1.2.4 keeps
     * ringing as it did, then the old one goes; without it, a new channel rings and vibrates,
     * as the old one did by default.
     */
    fun keepChannels(context: Context, calendars: List<Pair<String, String>>, prune: Boolean = true) {
        val notes = context.getSystemService(NotificationManager::class.java)
        val existing = notes.notificationChannels.associate { it.id to it.name.toString() }
        val plan = ReminderChannels.plan(calendars, existing, prune)
        if (plan.create.isEmpty() && plan.rename.isEmpty() && plan.delete.isEmpty() && !plan.dropLegacy) return
        notes.createNotificationChannelGroup(android.app.NotificationChannelGroup(ReminderChannels.GROUP, "Reminders"))
        val legacy = notes.getNotificationChannel(ReminderChannels.LEGACY)
        for ((id, name) in plan.create) notes.createNotificationChannel(fresh(id, name, legacy))
        for ((id, name) in plan.rename) notes.getNotificationChannel(id)?.let { c ->
            c.name = name
            notes.createNotificationChannel(c)
        }
        for (id in plan.delete) notes.deleteNotificationChannel(id)
        if (plan.dropLegacy) notes.deleteNotificationChannel(ReminderChannels.LEGACY)
    }

    /** A calendar's new channel, as [from] (the old single channel) was set, or as it was made. */
    private fun fresh(id: String, name: String, from: NotificationChannel?): NotificationChannel =
        NotificationChannel(id, name, from?.importance ?: NotificationManager.IMPORTANCE_HIGH).apply {
            group = ReminderChannels.GROUP
            if (from == null) {
                enableVibration(true)
                return@apply
            }
            setSound(from.sound, from.audioAttributes)
            enableVibration(from.shouldVibrate())
            from.vibrationPattern?.let { vibrationPattern = it }
            enableLights(from.shouldShowLights())
            lightColor = from.lightColor
            lockscreenVisibility = from.lockscreenVisibility
            setShowBadge(from.canShowBadge())
        }

    /** The channel [calendarId]'s reminders ring on, made now if the calendars' weren't yet. */
    fun channel(context: Context, calendarId: String, name: String?): String {
        val id = ReminderChannels.id(calendarId)
        val notes = context.getSystemService(NotificationManager::class.java)
        if (notes.getNotificationChannel(id) == null) keepChannels(context, listOf(calendarId to (name ?: "Calendar")), prune = false)
        return id
    }

    /** Reminders may show. Android 12 has no permission for it, and calls one it doesn't know refused: only its own switch counts. */
    fun allowed(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    const val SNOOZE = "com.xern.xrncal.SNOOZE"

    /** Snoozed until the event starts. */
    const val SNOOZE_START = "com.xern.xrncal.SNOOZE_START"

    /** Swiped away, or cleared with the others; the app's own cancel and a tap don't send it. */
    const val DISMISS = "com.xern.xrncal.DISMISS"

    /** Time to ask whether the laptop has dismissed what is showing. */
    const val CHECK = "com.xern.xrncal.CHECK"

    private const val UID = "xrncal.uid"
    private const val START = "xrncal.start"
    private const val SINCE = "xrncal.since"

    /** The reminders showing that the laptop shows too, each known by what [show] put on it. */
    class AndroidShade(context: Context) : Shade {
        private val notes = context.getSystemService(NotificationManager::class.java)

        // Asked before every alarm is set: whatever Android says, that goes on.
        override fun showing(): List<Showing> = runCatching { notes.activeNotifications }.getOrNull().orEmpty().mapNotNull { n ->
            val x = n.notification.extras
            Showing(n.tag ?: return@mapNotNull null, x.getString(UID) ?: return@mapNotNull null, x.getString(START) ?: return@mapNotNull null, x.getLong(SINCE), n.postTime)
        }

        override fun withdraw(tag: String) = notes.cancel(tag, 1)
    }

    fun tag(o: com.xern.xrncal.domain.Occurrence) = o.resourceId + "|" + o.start.toEpochMilli()

    /**
     * A reminder's notification: the title, the time (with its day unless that is today, in [zone])
     * and the place, with Join when the event has a meeting link, Open, Snooze (by Options' snooze length) and, before the event starts, "Until it
     * starts", as on the laptop's card. Android shows three at most, so with all four Open goes: a
     * tap on the notification opens the event too. With "Notification data sensitive" on, the lock screen shows only
     * that a reminder is there.
     */
    fun show(context: Context, ring: Ring, h24: Boolean, snoozeMinutes: Int = 10, sensitive: Boolean = false, calendarName: String? = null, now: java.time.Instant = java.time.Instant.now(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()) {
        if (!allowed(context)) return
        val o = ring.occurrence
        val channel = channel(context, o.calendarId, calendarName)
        fun snooze(action: String) = PendingIntent.getBroadcast(
            context,
            ring.key.hashCode(),
            Intent(context, ReminderReceiver::class.java).setAction(action)
                .putExtra("id", o.resourceId).putExtra("start", o.start.toEpochMilli()).putExtra("before", ring.minutesBefore).putExtra("minutes", snoozeMinutes),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val untilStart = com.xern.xrncal.data.ReminderPlanner.startsLater(o, now)
        val open = PendingIntent.getActivity(
            context,
            ring.key.hashCode(),
            MainActivity.fromHere(context)
                .putExtra(MainActivity.OPEN, o.resourceId)
                .putExtra(MainActivity.START, o.start.toEpochMilli())
                .putExtra(MainActivity.REMINDER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val day = Format.dayShort(o.firstDay)
        val time = when {
            o.allDay -> day
            // Clock times alone read as today's. Its span has the days when it runs over several.
            o.multiDay || o.firstDay == now.atZone(zone).toLocalDate() -> Format.span(o, h24, zone)
            else -> day + " " + Format.span(o, h24, zone)
        }
        val text = listOf(time, o.location).filter { it.isNotBlank() }.joinToString(" · ")
        val n = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(o.title.ifBlank { "(no title)" })
            .setContentText(text)
            .setWhen(o.start.toEpochMilli())
            .setShowWhen(!o.allDay)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply {
                val link = o.link ?: return@apply
                val join = PendingIntent.getActivity(context, ring.key.hashCode(), com.xern.xrncal.ui.linkIntent(link), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                addAction(Notification.Action.Builder(null, "Join", join).build())
            }
            .apply {
                if (o.link == null || !untilStart) addAction(Notification.Action.Builder(null, "Open", open).build())
                addAction(Notification.Action.Builder(null, "Snooze " + com.xern.xrncal.domain.Reminders.choiceLabel(snoozeMinutes), snooze(SNOOZE)).build())
                if (untilStart) addAction(Notification.Action.Builder(null, "Until it starts", snooze(SNOOZE_START)).build())
            }
            .apply {
                if (!ring.shared) return@apply
                val swiped = Intent(context, ReminderReceiver::class.java).setAction(DISMISS).putExtra("id", o.resourceId).putExtra("start", o.start.toEpochMilli())
                setDeleteIntent(PendingIntent.getBroadcast(context, ring.key.hashCode(), swiped, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                addExtras(Bundle().apply {
                    putString(UID, o.uid)
                    putString(START, DismissalSync.start(o.start, o.allDay, o.firstDay))
                    putLong(SINCE, ring.since)
                })
            }
            .setVisibility(if (sensitive) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC)
            .apply {
                if (sensitive) setPublicVersion(Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_notification).setContentTitle("Reminder").build())
            }
            .build()
        context.getSystemService(NotificationManager::class.java).notify(tag(o), 1, n)
    }
}

/**
 * The reminder alarm, and the moments the alarm must be set again: a reboot, an update of the app,
 * a change of the time or the zone.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as XrnCalApp).graph
        val done = goAsync()
        graph.scope.launch {
            try {
                when (intent.action) {
                    AndroidAlarmScheduler.RING -> {
                        val names = graph.store.calendars().associate { it.id to it.name }
                        // An event moved or deleted on the laptop shouldn't ring: sync first, briefly.
                        graph.ring { ring ->
                            val s = graph.settings.value
                            ReminderNotes.show(context, ring, com.xern.xrncal.ui.Format.is24(context, s.clock), s.snoozeMinutes, s.privateNotifications, names[ring.occurrence.calendarId], zone = s.zoneId())
                        }
                    }
                    ReminderNotes.SNOOZE, ReminderNotes.SNOOZE_START -> {
                        val id = intent.getStringExtra("id") ?: return@launch
                        val start = intent.getLongExtra("start", 0)
                        context.getSystemService(NotificationManager::class.java).cancel("$id|$start", 1)
                        val minutes = if (intent.action == ReminderNotes.SNOOZE_START) null else intent.getIntExtra("minutes", graph.settings.value.snoozeMinutes)
                        graph.reminders.snooze(id, start, intent.getIntExtra("before", 0), minutes)
                    }
                    ReminderNotes.DISMISS -> {
                        val id = intent.getStringExtra("id") ?: return@launch
                        // Out of reach now: with the sync booked for when there is a network.
                        if (!graph.dismissed(id, intent.getLongExtra("start", 0))) SyncWork.now(context)
                    }
                    ReminderNotes.CHECK -> graph.checkBack()
                    WakeNotes.EVENING -> graph.wakes.push()
                    WakeNotes.TAKE -> {
                        val wake = WakeNotes.wakeOf(intent) ?: return@launch
                        val set = graph.wakes.take(wake)
                        if (set) WakeNotes.withdraw(context, wake.key)
                        val time = Format.time(java.time.Instant.ofEpochMilli(wake.at).atZone(graph.settings.value.zoneId()).toLocalTime(), Format.is24(context, graph.settings.value.clock))
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            android.widget.Toast.makeText(context, if (set) "Alarm $time" else "Not set", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                    else -> {
                        graph.replan() // boot, update, time, zone
                        Widgets.refresh(context)
                        if (intent.action == Intent.ACTION_BOOT_COMPLETED && graph.wantsSync()) SyncWork.now(context)
                    }
                }
            } finally {
                done.finish()
            }
        }
    }
}
