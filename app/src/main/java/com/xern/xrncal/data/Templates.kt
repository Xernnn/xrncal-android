package com.xern.xrncal.data

import android.content.SharedPreferences
import com.xern.xrncal.domain.EventTemplate
import com.xern.xrncal.domain.EventTemplates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The event templates, kept on the phone alone (in [prefs], as [EventTemplates.encode] writes
 * them; in memory without). Newest first, one per title.
 */
class TemplateStore(private val prefs: SharedPreferences? = null) {
    private val state = MutableStateFlow(EventTemplates.decode(prefs?.getString(KEY, null)))
    val flow: StateFlow<List<EventTemplate>> = state
    val value: List<EventTemplate> get() = state.value

    /** [t] kept, in place of one with the same title. */
    fun put(t: EventTemplate) = set(EventTemplates.put(state.value, t))

    fun remove(t: EventTemplate) = set(state.value.filter { it != t })

    private fun set(list: List<EventTemplate>) {
        state.value = list
        prefs?.edit()?.putString(KEY, EventTemplates.encode(list))?.apply()
    }

    companion object {
        const val KEY = "templates"
    }
}
