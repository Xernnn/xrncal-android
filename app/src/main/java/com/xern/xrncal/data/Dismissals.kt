package com.xern.xrncal.data

import android.content.SharedPreferences
import com.xern.xrncal.domain.Dismissal
import com.xern.xrncal.domain.DismissalSync

/**
 * The reminders dismissed here and on the laptop, kept on the phone (in [prefs], as [DismissalSync]
 * writes them; in memory without) and brought together with the server's ([merge]).
 */
class DismissalStore(private val prefs: SharedPreferences? = null, private val clock: () -> Long = System::currentTimeMillis) {
    private var kept = DismissalSync.read(prefs?.getString(KEY, null)).orEmpty()

    /** When the date of [uid] starting at [start] ([DismissalSync.start]) was dismissed; null when it wasn't. */
    @Synchronized
    fun at(uid: String, start: String): Long? = kept.firstOrNull { it.start == start && it.uid == uid }?.at

    /** Dismissed now. */
    @Synchronized
    fun add(uid: String, start: String) = set(DismissalSync.add(kept, Dismissal(uid, start, clock())))

    /** Takes in what the server holds ([text]); what it should hold instead, or null when it lacks nothing. */
    @Synchronized
    fun merge(text: String?): String? {
        val (list, wanted) = DismissalSync.exchange(kept, DismissalSync.read(text) ?: return null, clock())
        set(list)
        return wanted
    }

    private fun set(list: List<Dismissal>) {
        if (list == kept) return
        kept = list
        prefs?.edit()?.putString(KEY, DismissalSync.write(list))?.apply()
    }

    companion object {
        const val KEY = "dismissed"
    }
}

/**
 * A reminder's notification on the phone now: the date it is for as the devices share it ([uid],
 * [start]), what a dismissal has to be as late as to settle it ([since]), and when it was shown.
 */
data class Showing(val tag: String, val uid: String, val start: String, val since: Long, val shownAt: Long)

/** The notifications of the reminders the laptop shows too. Android's shade on the phone, a list in tests. */
interface Shade {
    fun showing(): List<Showing>
    fun withdraw(tag: String)

    companion object {
        /** How long after a reminder is shown it is asked whether the laptop has dismissed it. */
        private val CHECKS_MS = listOf(2, 5, 15).map { it * 60_000L }

        /** When to ask next, for reminders [shownAt] those times; null once each has been asked about enough. */
        fun nextCheck(shownAt: List<Long>, now: Long): Long? = shownAt.flatMap { t -> CHECKS_MS.map { t + it } }.filter { it > now }.minOrNull()
    }
}

object NoShade : Shade {
    override fun showing() = emptyList<Showing>()
    override fun withdraw(tag: String) = Unit
}
