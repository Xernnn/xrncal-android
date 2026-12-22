package com.xern.xrncal.data

import android.content.SharedPreferences
import com.xern.xrncal.domain.EventTemplate
import com.xern.xrncal.domain.EventTemplates
import com.xern.xrncal.domain.KeptTemplate
import com.xern.xrncal.domain.TemplateSync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The event templates, kept on the phone (in [prefs], as [EventTemplates.encode] writes them; in
 * memory without) and shared with the laptop by the sync ([merge]). Newest first, one per title.
 */
class TemplateStore(private val prefs: SharedPreferences? = null, private val clock: () -> Long = System::currentTimeMillis) {
    /** With those deleted, which the laptop has yet to hear of. */
    private var kept = TemplateSync.tidy(EventTemplates.decode(prefs?.getString(KEY, null)))
    private val state = MutableStateFlow(live())
    val flow: StateFlow<List<EventTemplate>> = state
    val value: List<EventTemplate> get() = state.value

    /** [t] kept, in place of one with the same title. */
    @Synchronized
    fun put(t: EventTemplate) = set(TemplateSync.keep(kept, t, clock()))

    @Synchronized
    fun remove(t: EventTemplate) = set(TemplateSync.drop(kept, t, clock()))

    /** Takes in what the server holds ([text]); what it should hold instead, or null when it already does. */
    @Synchronized
    fun merge(text: String?, origin: String): String? {
        val there = TemplateSync.read(text, origin) ?: return null
        set(TemplateSync.merge(kept, there, origin))
        return TemplateSync.write(kept, origin).takeIf { it != TemplateSync.write(there, origin) }
    }

    private fun live() = kept.mapNotNull { it.template }

    private fun set(list: List<KeptTemplate>) {
        if (list == kept) return
        kept = list
        state.value = live()
        prefs?.edit()?.putString(KEY, EventTemplates.encode(list))?.apply()
    }

    companion object {
        const val KEY = "templates"
    }
}
