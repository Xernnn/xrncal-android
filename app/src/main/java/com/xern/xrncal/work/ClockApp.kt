package com.xern.xrncal.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import com.xern.xrncal.MainActivity
import com.xern.xrncal.R
import com.xern.xrncal.data.ClockLink
import com.xern.xrncal.data.WakeLog
import com.xern.xrncal.domain.AlarmPlace
import com.xern.xrncal.domain.EventAlarm
import com.xern.xrncal.domain.Wake
import com.xern.xrncal.domain.Wakes
import com.xern.xrncal.ui.Format
import java.time.Instant
import java.time.ZoneId
import org.json.JSONObject

/**
 * xrnclk, the owner's clock app (com.xern.xrntool). It takes alarms only from an app signed with its
 * own key, so for anyone who builds this app themselves there is no clock, and the rows for it are
 * left out.
 */
class XrnClock(private val context: Context) : ClockLink {
    /**
     * The clock app, and not another that took its provider's name while it isn't installed: that
     * one would be told the events' titles and times. The permission alone doesn't tell them apart,
     * since this app may be the one that defines it.
     */
    override val there: Boolean
        get() {
            val pm = context.packageManager
            val app = pm.resolveContentProvider(AUTHORITY, 0)?.packageName ?: return false
            return pm.checkSignatures(context.packageName, app) == PackageManager.SIGNATURE_MATCH && context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
        }

    /** Waits for the other app, so not on the main thread. */
    override fun set(wakes: List<Wake>): List<Long>? = runCatching {
        val b = context.contentResolver.call(Uri.parse("content://$AUTHORITY"), "set", Wakes.json(wakes), null)
        b?.takeIf { it.getBoolean("set") }?.getLongArray("rings")?.toList()
    }.getOrNull()

    companion object {
        const val AUTHORITY = "com.xern.xrntool.events"
        const val PERMISSION = "com.xern.xrntool.permission.ALARMS"
    }
}

/** What is remembered of the suggestions, in prefs. */
class PrefsWakeLog(private val prefs: SharedPreferences) : WakeLog {
    override var taken: Map<String, EventAlarm>
        get() = runCatching {
            val o = JSONObject(prefs.getString("taken", "{}")!!)
            o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { a -> EventAlarm(a.getInt("before"), AlarmPlace.entries.first { it.id == a.getString("place") }) } }
        }.getOrDefault(emptyMap())
        set(v) {
            val o = JSONObject()
            for ((k, a) in v) o.put(k, JSONObject().put("before", a.minutesBefore).put("place", a.place.id))
            prefs.edit().putString("taken", o.toString()).apply()
        }

    override var shown: Set<String>
        get() = prefs.getStringSet("shown", null)?.toSet().orEmpty()
        set(v) = prefs.edit().putStringSet("shown", v).apply()

    override var sent: Boolean
        get() = prefs.getBoolean("sent", false)
        set(v) = prefs.edit().putBoolean("sent", v).apply()
}

/** "09:00 Lecture · Alarm 08:00", with a button that sets it. */
object WakeNotes {
    const val CHANNEL = "alarms"
    const val TAKE = "com.xern.xrncal.TAKE"
    const val EVENING = "com.xern.xrncal.EVENING"

    private fun tag(key: String) = "wake|$key"

    fun show(context: Context, wake: Wake, h24: Boolean, zone: ZoneId, sensitive: Boolean) {
        if (!ReminderNotes.allowed(context)) return
        val notes = context.getSystemService(NotificationManager::class.java)
        notes.createNotificationChannel(NotificationChannel(CHANNEL, "Alarms", NotificationManager.IMPORTANCE_DEFAULT))
        fun clock(at: Long) = Format.time(Instant.ofEpochMilli(at).atZone(zone).toLocalTime(), h24)
        val code = wake.key.hashCode()
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            context, code,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.OPEN, wake.resourceId).putExtra(MainActivity.START, wake.start).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            flags,
        )
        val take = PendingIntent.getBroadcast(context, code, intent(context, wake), flags)
        val alarm = "Alarm ${clock(wake.at)}" + if (wake.place == AlarmPlace.PHONE) "" else " · ${wake.place.label}"
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${clock(wake.start)} ${wake.title}")
            .setContentText(alarm)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(wake.at - System.currentTimeMillis())
            .addAction(Notification.Action.Builder(null, "Set ${clock(wake.at)}", take).build())
            .setVisibility(if (sensitive) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC)
            .apply { if (sensitive) setPublicVersion(Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(alarm).build()) }
            .build()
        notes.notify(tag(wake.key), 2, n)
    }

    fun withdraw(context: Context, key: String) = context.getSystemService(NotificationManager::class.java).cancel(tag(key), 2)

    private fun intent(context: Context, w: Wake) = Intent(context, ReminderReceiver::class.java).setAction(TAKE)
        .putExtra("key", w.key).putExtra("id", w.resourceId).putExtra("start", w.start).putExtra("at", w.at).putExtra("title", w.title).putExtra("place", w.place.id)

    fun wakeOf(i: Intent): Wake? {
        val place = AlarmPlace.entries.firstOrNull { it.id == i.getStringExtra("place") } ?: return null
        return Wake(i.getStringExtra("key") ?: return null, i.getStringExtra("id") ?: return null, i.getLongExtra("start", 0), i.getLongExtra("at", 0), i.getStringExtra("title").orEmpty(), place)
    }
}
