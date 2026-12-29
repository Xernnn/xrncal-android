package com.xern.xrncal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.xern.xrncal.data.ThemeMode
import com.xern.xrncal.ui.App
import com.xern.xrncal.ui.Backdrop
import com.xern.xrncal.ui.LocalBackdrop
import com.xern.xrncal.ui.Wallpapers
import com.xern.xrncal.ui.XrnTheme
import com.xern.xrncal.ui.rememberWallpaper
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val graph get() = (application as XrnCalApp).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        graph.start()
        setThemedContent(graph) { App(graph) }
        if (savedInstanceState == null) opened(graph, intent)
        // Reminders are notifications: Android 13 and later ask once.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        opened(graph, intent)
    }

    override fun onResume() {
        super.onResume()
        // The sync on opening the app, a cold start's too (Graph.start doesn't sync).
        graph.syncSoon(0)
        com.xern.xrncal.work.OemAutostart.check(this)
    }

    companion object {
        /**
         * This screen by the name this app's own notifications, widgets and shortcuts start it with:
         * an activity-alias that isn't exported, so Android lets no other app send to it. Anything
         * may start the screen by its own name, so what an intent asks there is only what any app
         * may ask. (Until 1.16.0 the extras were believed from anyone: an app could have reminders
         * dismissed on every device, or stop this one with a week no calendar has.)
         */
        const val FROM_HERE = "com.xern.xrncal.FromHere"

        fun fromHere(context: android.content.Context): Intent = Intent().setClassName(context, FROM_HERE)

        const val OPEN = "open"
        const val START = "start"

        /** With [OPEN]: from the reminder's own notification. */
        const val REMINDER = "reminder"

        /** From a widget: the Week view on the week of this day (an epoch day), or [THIS_WEEK]. */
        const val WEEK = "week"
        const val THIS_WEEK = Long.MIN_VALUE

        /** From the icon's shortcuts: which of [Graph.Ask]. */
        const val ASK = "ask"

        /** The calendar, asked for [ask] ([Graph.Ask]'s name) over whatever it has open. */
        fun asking(context: android.content.Context, ask: String): Intent =
            fromHere(context).putExtra(ASK, ask).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** On a time link: the iCalendar UID of the event to open on that day (xrnhub's search). */
        const val UID = "uid"

        /**
         * Another app's time link (`content://com.android.calendar/time/<millis>`): the Day view on its
         * date, and the event its [UID] extra names over it. Another app's [OPEN] (xrntool's, from an
         * event's alarm): that event. The rest only by [FROM_HERE], the door no other app can use: a
         * reminder's notification, whose event is then dealt with ([REMINDER]); a widget, wherever it
         * was tapped: the Week view ([WEEK]); and, held down, the app's icon, which offers a new event,
         * Search and Today ([ASK]).
         */
        internal fun opened(graph: Graph, intent: Intent?) {
            intent ?: return
            val ours = intent.component?.className == FROM_HERE
            if (ours && intent.hasExtra(ASK)) {
                // Not again when the app is only brought back from the recent apps.
                if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) graph.ask(intent.getStringExtra(ASK))
                return
            }
            if (ours && intent.hasExtra(WEEK)) {
                graph.openWeek(intent.getLongExtra(WEEK, THIS_WEEK).takeIf { it != THIS_WEEK }?.let { day -> runCatching { java.time.LocalDate.ofEpochDay(day) }.getOrNull() })
                return
            }
            if (intent.action == Intent.ACTION_VIEW) {
                intent.data?.let { graph.openTimeLink(it.toString(), intent.getStringExtra(UID)) }
                return
            }
            val id = intent.getStringExtra(OPEN) ?: return
            val start = intent.getLongExtra(START, -1).takeIf { it >= 0 }
            // Opened from its reminder: dealt with, on the laptop too.
            if (ours && start != null && intent.getBooleanExtra(REMINDER, false)) graph.scope.launch { graph.dismissed(id, start) }
            graph.open(id, start)
        }
    }
}

/**
 * [content] in the app's theme and wallpaper as Options set them, edge to edge, the status bar's
 * icons following the app's theme rather than the phone's.
 */
fun ComponentActivity.setThemedContent(graph: Graph, content: @Composable () -> Unit) {
    enableEdgeToEdge()
    setContent {
        val s by graph.settings.flow.collectAsState()
        val dark = when (s.theme) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        LaunchedEffect(dark) {
            val clear = android.graphics.Color.TRANSPARENT
            enableEdgeToEdge(if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear), if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear))
        }
        val wallpaper = rememberWallpaper(s.wallpaper)
        XrnTheme(dark = dark, wallpaper = s.wallpaper != Wallpapers.NONE, signal = Color(s.signalFor(dark))) {
            CompositionLocalProvider(LocalBackdrop provides { Backdrop(wallpaper, s.overlay, s.blur, dark) }, content = content)
        }
    }
}
