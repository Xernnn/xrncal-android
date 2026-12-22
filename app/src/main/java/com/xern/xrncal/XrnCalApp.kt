package com.xern.xrncal

import android.app.Application
import android.content.Context
import com.xern.xrncal.data.Account
import com.xern.xrncal.data.AlarmScheduler
import com.xern.xrncal.data.CalDav
import com.xern.xrncal.data.CalendarDatabase
import com.xern.xrncal.data.CalendarStore
import com.xern.xrncal.data.DavFailure
import com.xern.xrncal.data.EventRepository
import com.xern.xrncal.data.OkCalDav
import com.xern.xrncal.data.PrefsAccount
import com.xern.xrncal.data.PrefsSettings
import com.xern.xrncal.data.ReminderPlanner
import com.xern.xrncal.data.Ring
import com.xern.xrncal.data.RoomCalendarStore
import com.xern.xrncal.data.RungLog
import com.xern.xrncal.data.SettingsStore
import com.xern.xrncal.data.SyncEngine
import com.xern.xrncal.domain.TimeLink
import com.xern.xrncal.work.AndroidAlarmScheduler
import com.xern.xrncal.work.PrefsRungLog
import com.xern.xrncal.work.SyncWork
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class XrnCalApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph.android(this)
        // The background sync, booked while an account or a subscription is set; WorkManager keeps
        // it across reboots.
        graph.scope.launch { if (graph.wantsSync()) SyncWork.keep(this@XrnCalApp, graph.settings.value.syncMinutes) }
        // HyperOS turns Autostart off at every install: say so while it is.
        com.xern.xrncal.work.OemAutostart.check(this)
    }
}

/** The sync line in Settings: running, the last good sync, or what went wrong. */
data class SyncStatus(val running: Boolean = false, val lastSync: Long = 0, val error: String = "")

/** How a sync ended: through, failed (the sync line says why), or refused the network by Android. */
enum class SyncEnd { DONE, FAILED, REFUSED }

/**
 * Requests made of the calendar screen (open this event, show this day) that wait for it: one
 * asked before anything collects is kept, not dropped as a SharedFlow without subscribers drops
 * it, and each is handed to one collector once. A request asked while another still waits
 * replaces it: the last tap wins.
 */
class Requests<T : Any> {
    private val held = MutableStateFlow<T?>(null)

    fun ask(request: T) {
        held.value = request
    }

    /** Each request once, as it comes, a held one first. */
    val flow: Flow<T> = flow {
        held.collect { r -> if (r != null && held.compareAndSet(r, null)) emit(r) }
    }
}

/** Everything the screens use, made once (manual wiring, as in the other xrn apps). */
class Graph(
    val store: CalendarStore,
    val settings: SettingsStore,
    val account: Account,
    alarms: AlarmScheduler,
    rungLog: RungLog,
    snoozes: com.xern.xrncal.data.SnoozeLog = com.xern.xrncal.data.MemorySnoozeLog(),
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Instant = Instant::now,
    client: (Account) -> CalDav = { OkCalDav(it.address, it.user, it.password) },
    /** The home-screen widgets drawn again (after a sync, a change, or new Options). */
    val refreshWidgets: () -> Unit = {},
    /** The reminders' notification channels kept to the calendars (id to name): one each. */
    private val keepChannels: (List<Pair<String, String>>) -> Unit = {},
    /** Fetches subscribed calendars' feeds. */
    feedClient: com.xern.xrncal.data.FeedClient = com.xern.xrncal.data.OkFeeds(),
    /** The owner's clock app, if it's there, and the evening's look at the next morning (docs/spec.md, "Alarms"). */
    clockApp: com.xern.xrncal.data.ClockLink = com.xern.xrncal.data.NoClock,
    wakeLog: com.xern.xrncal.data.WakeLog = com.xern.xrncal.data.MemoryWakeLog(),
    evening: AlarmScheduler = object : AlarmScheduler {
        override fun set(at: Long) = Unit
        override fun cancel() = Unit
    },
    suggestWake: (com.xern.xrncal.domain.Wake) -> Unit = {},
    withdrawWake: (key: String) -> Unit = {},
    /** The event templates, shared with the laptop by the sync. */
    val templates: com.xern.xrncal.data.TemplateStore = com.xern.xrncal.data.TemplateStore(),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _status = MutableStateFlow(SyncStatus(lastSync = account.lastSync, error = account.lastError))
    val status: StateFlow<SyncStatus> = _status

    /** Whether a view has read its events since the process started: the app is then open (App). */
    val eventsRead = MutableStateFlow(false)

    val engine = SyncEngine(store, account, client = client, templates = templates)
    val events = EventRepository(store, { settings.value }, zone, clock, changed = { changedHere() })
    val reminders = ReminderPlanner(events, { settings.value }, rungLog, alarms, zone, clock, snoozes)
    /** The events' alarms, which ring in the clock app. */
    val wakes = com.xern.xrncal.data.WakePlanner(events, { settings.value }, clockApp, wakeLog, evening, suggestWake, withdrawWake, zone, clock)
    val feeds = com.xern.xrncal.data.Subscriptions(store, zone, clock, feedClient)

    /** Whether there is a subscription, so a sync has something to do without an account. */
    @Volatile private var subscribed = false

    /** [syncSoon]'s sync: one waiting out its delay, whether one is running, and whether to run again after it. */
    private val soon = Any()
    private var waiting: Job? = null
    private var running = false
    private var again = false

    private val opens = Requests<Pair<String, Long?>>()

    /**
     * An event a reminder's notification or the agenda widget asks to open: its resource and the
     * start of its date. Held until the calendar collects it, since a tap that starts the app asks
     * before the calendar's first frame; each is handled once.
     */
    val open: Flow<Pair<String, Long?>> = opens.flow

    fun open(resourceId: String, start: Long?) = opens.ask(resourceId to start)

    /** A day to show, and the event on it ([uid], at [at]) to open if a calendar here has it. */
    data class DayAsked(val day: LocalDate, val uid: String? = null, val at: Instant = Instant.EPOCH)

    private val days = Requests<DayAsked>()

    /** A day another app asked to see (a time link, docs/spec.md "Other apps"), held the same way. */
    val dayAsked: Flow<DayAsked> = days.flow

    /** What a time link asks for: the day its moment falls on, with the event its sender named; nothing for any other address. */
    fun openTimeLink(uri: String, uid: String? = null) {
        val at = TimeLink.at(uri) ?: return
        days.ask(DayAsked(TimeLink.day(uri, settings.value.zoneId()) ?: return, TimeLink.uid(uid), at))
    }

    private val weeks = Requests<LocalDate>()

    /** A week a widget asked to see: the Week view on the week holding the day it gives, held the same way. */
    val weekAsked: Flow<LocalDate> = weeks.flow

    /** A widget was tapped: the Week view on [day]'s week, or this week's with none. */
    fun openWeek(day: LocalDate?) = weeks.ask(day ?: clock().atZone(settings.value.zoneId()).toLocalDate())

    /** The events, the clock or the settings may have changed: the next reminder's alarm, then the clock app's. */
    suspend fun replan() {
        val _ = reminders.rearm()
        wakes.push()
    }

    /** Something changed on this phone: to the server soon, and the alarm follows it now. */
    private fun changedHere() {
        syncSoon()
        scope.launch { replan() }
        refreshWidgets()
    }

    /**
     * A sync in [delayMs] (2 seconds after changes stop), if an account is set. A change made while
     * that sync runs doesn't cancel it, since a PUT or DELETE the server took would then never be
     * marked sent and come back as a conflict: the sync finishes, and another one follows it.
     */
    fun syncSoon(delayMs: Long = 2_000) {
        if (!account.connected && !subscribed) return
        synchronized(soon) {
            if (running) {
                again = true
                return
            }
            waiting?.cancel()
            waiting = scope.launch {
                delay(delayMs)
                synchronized(soon) {
                    // Put off by a later change in the moment the delay ended.
                    if (!isActive) return@launch
                    running = true
                    waiting = null
                }
                try {
                    syncNow()
                } finally {
                    val more = synchronized(soon) {
                        running = false
                        again.also { again = false }
                    }
                    if (more) syncSoon(delayMs)
                }
            }
        }
    }

    /**
     * Syncs, then sets the alarm again. [refused] says whether Android is refusing this app the
     * network (the background sync asks): a server out of reach then says nothing about the server,
     * so the sync line keeps what it said. The subscriptions due are fetched after the server's
     * calendars, so a feed whose host is slow or down never holds up an edit's push or the
     * server's changes; [withFeeds] off (a ringing reminder's sync) leaves them out.
     */
    suspend fun syncNow(refused: () -> Boolean = { false }, everyFeed: Boolean = false, withFeeds: Boolean = true): SyncEnd {
        if (!account.connected) {
            // The subscriptions alone: each feed's failure is its own, shown in Accounts.
            if (withFeeds && feeds.refreshDue(everyFeed)) {
                replan()
                refreshWidgets()
            }
            channels()
            return SyncEnd.DONE
        }
        _status.value = _status.value.copy(running = true)
        var end = SyncEnd.FAILED
        val error = try {
            engine.sync()
            account.lastSync = clock().toEpochMilli()
            end = SyncEnd.DONE
            ""
        } catch (e: CancellationException) {
            _status.value = _status.value.copy(running = false)
            throw e
        } catch (e: DavFailure) {
            if (e.status == 0 && refused()) {
                end = SyncEnd.REFUSED
                null
            } else {
                e.text()
            }
        } catch (e: Exception) {
            e.message ?: e.toString()
        }
        if (error != null) account.lastError = error
        // Each feed's failure is its own, kept on it for Accounts.
        if (withFeeds) feeds.refreshDue(everyFeed)
        _status.value = SyncStatus(false, account.lastSync, account.lastError)
        replan()
        refreshWidgets()
        channels()
        return end
    }

    /** A channel for each calendar's reminders, named after it, and none for one gone. */
    private suspend fun channels() {
        val list = store.calendars().map { it.id to it.name }
        val _ = runCatching { keepChannels(list) }
    }

    /**
     * The reminder alarm went off: a sync of the server's calendars first, so an event moved or
     * deleted on the laptop doesn't ring, but waited for [waitMs] at most. A call blocked on a slow or dead connection can't be
     * interrupted (8 seconds used to become about 75), so the sync isn't stopped either: it goes on
     * by itself while the reminders due are shown, and the alarm is set again.
     */
    suspend fun ring(waitMs: Long = RING_WAIT_MS, show: (Ring) -> Unit) {
        // The server's calendars only: a subscription's download isn't worth a late reminder.
        val sync = scope.launch { syncNow(withFeeds = false) }
        withTimeoutOrNull(waitMs) { sync.join() }
        reminders.ringing().forEach(show)
        replan()
    }

    /** Signs in: finds the calendars at [address]; returns what went wrong, or null. */
    suspend fun connect(address: String, user: String, password: String): String? {
        account.address = address.trim()
        account.user = user.trim()
        if (password.isNotEmpty()) account.password = password
        account.home = null
        return try {
            engine.connect()
            account.lastError = ""
            syncNow()
            null
        } catch (e: DavFailure) {
            e.text()
        } catch (e: IllegalArgumentException) {
            e.message ?: "Check the address"
        }
    }

    /**
     * Subscribes to a feed by its link ([com.xern.xrncal.data.Subscriptions.add]); returns what
     * went wrong, or null. Its events ring and show at once, and the sync refreshes it from then on.
     */
    suspend fun subscribe(link: String, name: String): String? = try {
        feeds.add(link, name)
        subscribed = true
        replan()
        refreshWidgets()
        channels()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: java.io.IOException) {
        e.message ?: "Not reachable"
    } catch (e: IllegalArgumentException) {
        e.message ?: com.xern.xrncal.domain.Feeds.NOT_A_LINK
    }

    /** A subscription gone, with its events. */
    suspend fun unsubscribe(id: String) {
        feeds.remove(id)
        subscribed = feeds.any()
        replan()
        refreshWidgets()
        channels()
    }

    /** A subscription fetched again now (its row's refresh); returns what went wrong, or null. */
    suspend fun refreshFeed(id: String): String? = try {
        if (feeds.refresh(id) > 0) {
            replan()
            refreshWidgets()
        }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: "Not reachable"
    }

    /** Whether the background sync has anything to do: an account, or a subscription. */
    suspend fun wantsSync(): Boolean = account.connected || feeds.any().also { subscribed = it }

    /**
     * Signs out: the account's calendars leave the phone (the server keeps them); the phone's own
     * and the subscriptions stay.
     */
    suspend fun signOut() {
        account.address = ""
        account.user = ""
        account.password = ""
        account.home = null
        account.lastError = ""
        account.lastSync = 0
        for (c in store.calendars()) if (c.account == com.xern.xrncal.data.CalendarEntity.CALDAV) store.removeCalendar(c.id)
        _status.value = SyncStatus()
        replan()
        refreshWidgets()
        channels()
    }

    /**
     * The app opened: the phone's own calendar, and the alarm set from what is here. The sync on
     * opening is the one onResume asks for (MainActivity), which comes straight after; this one
     * syncing too made every cold start sync twice.
     */
    fun start() {
        scope.launch {
            events.localCalendar()
            subscribed = feeds.any()
            // onResume's sync came before this knew of the subscriptions: without an account, it did nothing.
            if (subscribed && !account.connected) syncSoon(0)
            replan()
            channels()
        }
    }

    companion object {
        /** How long a reminder waits for the sync before it rings. */
        const val RING_WAIT_MS = 5_000L

        fun android(context: Context): Graph {
            // Looked at before Room makes it: there, the app was used on this phone before.
            val installedBefore = context.getDatabasePath("calendar.db").exists()
            val db = CalendarDatabase.open(context)
            val settings = PrefsSettings(context.getSharedPreferences("settings", Context.MODE_PRIVATE), installedBefore)
            return Graph(
                store = RoomCalendarStore(db),
                settings = settings,
                // Options, Time zone: the phone's, or one chosen there.
                zone = { settings.value.zoneId() },
                account = PrefsAccount(context.getSharedPreferences("account", Context.MODE_PRIVATE)),
                alarms = AndroidAlarmScheduler(context),
                rungLog = PrefsRungLog(context.getSharedPreferences("reminders", Context.MODE_PRIVATE)),
                snoozes = com.xern.xrncal.work.PrefsSnoozeLog(context.getSharedPreferences("reminders", Context.MODE_PRIVATE)),
                clockApp = com.xern.xrncal.work.XrnClock(context),
                wakeLog = com.xern.xrncal.work.PrefsWakeLog(context.getSharedPreferences("wakes", Context.MODE_PRIVATE)),
                evening = AndroidAlarmScheduler(context, com.xern.xrncal.work.WakeNotes.EVENING, exactly = false),
                suggestWake = { w ->
                    val s = settings.value
                    com.xern.xrncal.work.WakeNotes.show(context, w, com.xern.xrncal.ui.Format.is24(context, s.clock), s.zoneId(), s.privateNotifications)
                },
                withdrawWake = { com.xern.xrncal.work.WakeNotes.withdraw(context, it) },
                refreshWidgets = { com.xern.xrncal.work.Widgets.refresh(context) },
                keepChannels = { com.xern.xrncal.work.ReminderNotes.keepChannels(context, it) },
                templates = com.xern.xrncal.data.TemplateStore(context.getSharedPreferences("templates", Context.MODE_PRIVATE)),
            )
        }
    }
}
