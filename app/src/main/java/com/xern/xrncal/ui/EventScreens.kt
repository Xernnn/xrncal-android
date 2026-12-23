package com.xern.xrncal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xern.xrncal.data.CalendarInfo
import com.xern.xrncal.domain.AlarmPlace
import com.xern.xrncal.domain.EventAlarm
import com.xern.xrncal.domain.EventAlarms
import com.xern.xrncal.domain.EventDraft
import com.xern.xrncal.domain.EventReminder
import com.xern.xrncal.domain.Frequency
import com.xern.xrncal.domain.Reminders
import com.xern.xrncal.domain.Repeat
import com.xern.xrncal.domain.RepeatEnd
import com.xern.xrncal.domain.RepeatRules
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

// ---------------- shared ----------------

fun problemLabel(p: String): String = when (p) {
    "conflict" -> "Changed on the server too"
    "gone" -> "Deleted on the server"
    else -> p
}

/** "This event", "This and following events" or "All events", asked before editing or deleting a date of a series. */
@Composable
fun ScopeDialog(title: String, onThis: () -> Unit, onFollowing: () -> Unit, onAll: () -> Unit, onDismiss: () -> Unit) {
    val ink = LocalInk.current
    // Taking dates away, the choices are in the warning colour.
    val tint = if (title == "Delete") ink.warn else null
    PopupSheet(onDismiss) {
        PopupHeader(title)
        PopupChoice(Icons.Outlined.Event, "This event", onThis, tint)
        PopupChoice(Icons.Outlined.EventRepeat, "This and following events", onFollowing, tint)
        PopupChoice(Icons.Outlined.Repeat, "All events", onAll, tint)
        PopupButtons(onDismiss)
    }
}

// ---------------- editor ----------------

/** The editor's fields while they are being changed. [timePicked]: the start was chosen (an hour tapped), so a template keeps it. */
@Stable
class EditorState(draft: EventDraft, calendarId: String, private val timePicked: Boolean = true) {
    /** What the editor opened with: ✓ with nothing changed saves nothing. */
    private val initial = draft
    private val initialCalendar = calendarId

    var title by mutableStateOf(draft.title)
    var calendarId by mutableStateOf(calendarId)
    var allDay by mutableStateOf(draft.allDay)
    var startDate by mutableStateOf(draft.startDate)
    var startTime by mutableStateOf(draft.startTime)
    var endDate by mutableStateOf(draft.endDate)
    var endTime by mutableStateOf(draft.endTime)
    var zone by mutableStateOf(draft.zone)
    var rule by mutableStateOf(draft.rrule)
    var reminders by mutableStateOf(draft.reminders)
    var location by mutableStateOf(draft.location)
    var notes by mutableStateOf(draft.notes)
    var color by mutableStateOf(draft.color)
    var alarm by mutableStateOf(draft.alarm)

    /** What a date, time or repeat typed into a new event's title said (the laptop's natural entry). */
    var entry by mutableStateOf<com.xern.xrncal.domain.ParsedEntry?>(null)
        private set
    /** The fields as they were before the title said anything, to go back to when it no longer does. */
    private var entryBase: EventDraft? = null

    /** The title saved: the typed one without the date and time it gave. */
    val savedTitle: String get() = entry?.title ?: title

    fun draft() = EventDraft(savedTitle, allDay, startDate, startTime, endDate, endTime, zone, rule?.let { RepeatRules.fitUntil(it, allDay, zone) }, reminders, location, notes, color, alarm.takeIf { !allDay })

    /**
     * The title typed: for a new event ([context] given) the date, time, length and repeat it
     * names fill those fields, from what they were before it named any (so typing on re-reads it).
     */
    fun typeTitle(text: String, context: com.xern.xrncal.domain.EntryContext?, minutes: Int) {
        title = text
        if (context == null) return
        val e = com.xern.xrncal.domain.NaturalEntry.parse(text, context)
        val base = entryBase
        if (e == null) {
            if (base != null) setTimes(base)
            entryBase = null
            entry = null
            return
        }
        val from = base ?: draft().copy(title = text).also { entryBase = it }
        val d = com.xern.xrncal.domain.NaturalEntry.applyEntry(from, e, minutes)
        setTimes(d.copy(rrule = e.repeat?.toRepeat(d.startDate)?.let { RepeatRules.rule(it, d.startDate, d.allDay, d.zone) } ?: from.rrule))
        entry = e
    }

    private fun setTimes(d: EventDraft) {
        allDay = d.allDay
        startDate = d.startDate
        startTime = d.startTime
        endDate = d.endDate
        endTime = d.endTime
        rule = d.rrule
    }

    /** A title suggestion picked: its title (keeping an emoji typed), and its calendar, kind, length and place. */
    fun takeSuggestion(s: com.xern.xrncal.domain.TitleSuggestion, calendars: List<String>) {
        title = com.xern.xrncal.domain.TitleEmoji.fromSuggestion(title, s.title)
        entry = null
        entryBase = null
        if (s.calendarId in calendars) calendarId = s.calendarId
        if (location.isBlank()) s.location?.let { location = it }
        allDay = s.allDay
        if (s.allDay) {
            if (endDate.isBefore(startDate)) endDate = startDate
        } else {
            val start = java.time.LocalDateTime.of(startDate, startTime)
            val end = start.plusMinutes((s.durationMinutes ?: java.time.Duration.between(start, java.time.LocalDateTime.of(endDate, endTime)).toMinutes().takeIf { it > 0 }?.toInt() ?: 60).toLong())
            endDate = end.toLocalDate()
            endTime = end.toLocalTime()
        }
    }

    /** The start a template gave, which the next one picked may change again. */
    private var templateTime: LocalTime? = null

    /** A template picked for a new event: its title, calendar (when it can take events), kind, length, place, colour and reminders, at the start chosen, or at its own time while none was. */
    fun takeTemplate(t: com.xern.xrncal.domain.EventTemplate, calendars: List<String>) {
        val untouched = !timePicked && startDate == initial.startDate && startTime == (templateTime ?: initial.startTime)
        val d = com.xern.xrncal.domain.EventTemplates.apply(t, draft(), atItsTime = untouched)
        if (untouched) templateTime = d.startTime
        startTime = d.startTime
        title = d.title
        entry = null
        entryBase = null
        if (t.calendarId in calendars) calendarId = t.calendarId
        allDay = d.allDay
        endDate = d.endDate
        endTime = d.endTime
        location = d.location
        color = d.color
        reminders = d.reminders
    }

    /**
     * All day on or off: the reminders swap for the other kind's [defaults] while they are untouched, and
     * an end no longer after its start moves (to the start's day, or an hour after it).
     */
    fun switchAllDay(on: Boolean, defaults: Reminders.Defaults?) {
        if (defaults != null && reminders.orEmpty() == defaults.forNew(allDay)) reminders = defaults.forNew(on)
        allDay = on
        if (on && endDate.isBefore(startDate)) endDate = startDate
        val start = java.time.LocalDateTime.of(startDate, startTime)
        if (!on && java.time.LocalDateTime.of(endDate, endTime) <= start) {
            endDate = start.plusHours(1).toLocalDate()
            endTime = start.plusHours(1).toLocalTime()
        }
    }

    /** The event as a template, in the calendar it is in. */
    fun template(): com.xern.xrncal.domain.EventTemplate = com.xern.xrncal.domain.EventTemplates.of(draft(), calendarId)

    /** Whether anything differs from what the editor opened with. */
    fun changed(): Boolean = calendarId != initialCalendar || draft() != initial.copy(rrule = initial.rrule?.let { RepeatRules.fitUntil(it, initial.allDay, initial.zone) })

    /** A new start moves the end with it, so the event keeps its length. */
    fun moveStart(date: LocalDate, time: LocalTime) {
        val before = java.time.LocalDateTime.of(startDate, startTime)
        val after = java.time.LocalDateTime.of(date, time)
        val length = Duration.between(before, java.time.LocalDateTime.of(endDate, endTime))
        // "The last Friday" or "the fourth" follows the start, as on the laptop.
        rule = rule?.let { RepeatRules.monthlyWeekdayFor(it, startDate, date) }
        startDate = date
        startTime = time
        val end = after.plus(if (length.isNegative) Duration.ZERO else length)
        endDate = end.toLocalDate()
        endTime = end.toLocalTime()
    }
}

/** The editor's fields can't be changed: a read-only calendar's event, or a holiday. */
val LocalLocked = compositionLocalOf { false }

/**
 * The editor, opened straight from an event as the laptop does (docs/spec.md, phase 2 items 8 and
 * 9): ✕, Delete, ⋮ (Copy, Share as text, Share as .ics, Save as template) and ✓ over a grey page; the
 * title in large letters beside the event's colour; then white cards of rows, each its name and what
 * it is set to on one line. When: All day, Starts, Ends, Time zone. Where it goes: Calendar with the
 * colour, and Template for a new event. What it does: Repeat, Reminder, Alarm. Last, the place and the
 * description. An event that couldn't be sent says why at the top, with Keep mine and Keep theirs. A
 * [locked] event (a read-only calendar's, a holiday) shows its fields without ✓ or Delete; only an
 * alarm can be set on it.
 */
@Composable
fun EditorScreen(
    state: EditorState,
    adding: Boolean,
    calendars: List<CalendarInfo>,
    look: Look,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    locked: Boolean = false,
    syncProblem: String? = null,
    onDelete: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onShareText: (() -> Unit)? = null,
    onKeepMine: () -> Unit = {},
    onKeepTheirs: () -> Unit = {},
    aids: EditorAids = EditorAids(),
    /** The templates a new event can start from. */
    templates: List<com.xern.xrncal.domain.EventTemplate> = emptyList(),
    onSaveTemplate: (() -> Unit)? = null,
    onRemoveTemplate: (com.xern.xrncal.domain.EventTemplate) -> Unit = {},
    /** The event's meeting link, to open; it is set on the laptop. */
    link: String? = null,
) = CompositionLocalProvider(LocalInk provides LocalInk.current.solid, LocalLocked provides locked) {
    val ink = LocalInk.current
    val cal = calendars.firstOrNull { it.id == state.calendarId }
    var emojiOpen by remember { mutableStateOf(false) }
    var titleFocus by remember { mutableStateOf(false) }
    var placeFocus by remember { mutableStateOf(false) }
    val color = (state.color ?: cal?.color)?.let { Color(it) } ?: ink.accent
    val problem = state.draft().problem()
    var picking by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(ink.ground).imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BarIcon(Icons.Filled.Close, onCancel, ink.text, "Cancel")
            Spacer(Modifier.weight(1f))
            if (!locked && onDelete != null) BarIcon(Icons.Outlined.Delete, onDelete, ink.text, "Delete")
            EditorMenu(onCopy, onShareText, onShare, onSaveTemplate?.takeIf { state.savedTitle.isNotBlank() })
            if (!locked) BarIcon(Icons.Filled.Check, { if (problem == null) onSave() }, if (problem == null) ink.accent else ink.faint, "Save")
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (syncProblem != null) {
                EditorCard {
                    Text(problemLabel(syncProblem), style = type(15, FontWeight.SemiBold, ink.warn), modifier = Modifier.padding(start = 16.dp, top = 14.dp))
                    Row(Modifier.padding(horizontal = 4.dp)) {
                        TextButton(onClick = onKeepMine) { Text("Keep mine", style = type(15, FontWeight.Medium, ink.accent)) }
                        TextButton(onClick = onKeepTheirs) { Text("Keep theirs", style = type(15, FontWeight.Medium, ink.accent)) }
                    }
                }
            }
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(vertical = 10.dp).width(4.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(color))
                    PlainField(
                        state.title, { state.typeTitle(it.replace('\n', ' '), if (adding) aids.entry else null, aids.eventMinutes) }, "Title",
                        Modifier.weight(1f).padding(start = 14.dp, top = 8.dp, bottom = 8.dp), type(26, FontWeight.SemiBold, ink.text), maxLines = 3, onFocus = { titleFocus = it },
                    )
                    if (aids.emoji && !locked) EmojiButton { emojiOpen = true }
                }
                // "Saved as …": the title without the date and time typed into it (the laptop's).
                state.entry?.let { e -> Text("Saved as \u201c${e.title}\u201d", style = type(13, color = ink.muted), modifier = Modifier.padding(start = 38.dp, bottom = 4.dp)) }
                if (adding && titleFocus && !locked) {
                    val ids = calendars.map { it.id }
                    // The templates the title starts first: one fills in more than a title used before does.
                    val kept = com.xern.xrncal.domain.EventTemplates.matching(templates, state.title).filter { it.title != state.title }.take(3)
                    val found = remember(state.title, state.startDate, state.startTime, state.allDay) { aids.titles(state.title) }.filter { f -> kept.none { it.title == f.title } }
                    fun colorOf(id: String) = calendars.firstOrNull { it.id == id }?.color
                    SuggestionRows(
                        kept.map { Suggested(it.title, it.color ?: colorOf(it.calendarId), template = true) } + found.map { Suggested(it.title, colorOf(it.calendarId)) },
                    ) { i -> if (i < kept.size) state.takeTemplate(kept[i], ids) else state.takeSuggestion(found[i - kept.size], ids) }
                }
            }
            EditorCard {
                SwitchRow("All day", state.allDay) { on -> state.switchAllDay(on, aids.reminderDefaults) }
                WhenRow("Starts", state.startDate, state.startTime, state.allDay, look, picking?.removePrefix("start"), { picking = "startDate" }, { picking = "startTime" })
                if (look.lunar) Text("Âm lịch " + Format.lunarLong(state.startDate), style = type(13, color = ink.muted), textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(end = 16.dp, bottom = 8.dp))
                WhenRow("Ends", state.endDate, state.endTime, state.allDay, look, picking?.removePrefix("end"), { picking = "endDate" }, { picking = "endTime" })
                if (problem != null) Text(problem, style = type(13, color = ink.warn), textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                // Seldom touched, so quieter than the rest, until it's another zone than the calendar's.
                if (!state.allDay) ValueRow("Time zone", Format.zonePlace(state.zone), { picking = "zone" }, quiet = state.zone == look.zone)
            }
            EditorCard {
                CalendarRow(calendars, state, cal)
                if (adding && !locked) ValueRow("Template", "", { picking = "template" })
            }
            EditorCard {
                RepeatRow(state) { picking = "until" }
                ValueRow("Reminder", reminderLine(state.reminders.orEmpty()), { picking = "reminder" })
                // Without the clock app there is nothing to ring it.
                if (aids.alarm != null && !state.allDay) {
                    CompositionLocalProvider(LocalLocked provides (locked && aids.onAlarm == null)) {
                        AlarmRows(state.alarm, aids.alarm) {
                            state.alarm = it
                            aids.onAlarm?.invoke(it)
                        }
                    }
                }
            }
            EditorCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlainField(state.location, { state.location = it.replace('\n', ' ') }, "Location", Modifier.weight(1f).padding(16.dp), maxLines = 3, onFocus = { placeFocus = it })
                    // One Calendar's "Navigation": the place in the owner's maps app (locked or not).
                    if (state.location.isNotBlank()) {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        BarIcon(Icons.Outlined.Map, { openMap(context, state.location) }, ink.muted, "Map")
                    }
                }
                if (placeFocus && !locked && state.location.isNotBlank()) {
                    val places = remember(state.location) { aids.places(state.location) }
                    SuggestionRows(places.map { Suggested(it.location) }, card = false) { i -> state.location = places[i].location }
                }
                if (link != null) {
                    HorizontalDivider(color = ink.line, modifier = Modifier.padding(horizontal = 16.dp))
                    LinkRow(link)
                }
                HorizontalDivider(color = ink.line, modifier = Modifier.padding(horizontal = 16.dp))
                PlainField(state.notes, { state.notes = it }, "Description", Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 44.dp))
                NotesLinks(state.notes, link)
            }
        }
    }
    when (picking) {
        "startDate" -> DatePick(state.startDate, { picking = null }) { state.moveStart(it, state.startTime) }
        "endDate" -> DatePick(state.endDate, { picking = null }) { state.endDate = it }
        "startTime" -> TimeListPick(state.startTime, aids.timeStep, look.h24, { picking = null }) { state.moveStart(state.startDate, it) }
        "endTime" -> TimeListPick(state.endTime, aids.timeStep, look.h24, { picking = null }) { state.endTime = it }
        "zone" -> ZonePick(state.zone, aids.preferredZones, { picking = null }) { state.zone = it }
        "reminder" -> ReminderPick(state.reminders.orEmpty(), { picking = null }) { state.reminders = it }
        "template" -> TemplatePick(
            templates, calendars, { picking = null },
            onPick = { state.takeTemplate(it, calendars.map { c -> c.id }) },
            onRemove = onRemoveTemplate,
            onSave = onSaveTemplate?.takeIf { state.savedTitle.isNotBlank() },
        )
        "until" -> {
            val r = state.rule?.let { RepeatRules.parse(it, state.startDate) }
            DatePick(r?.end?.until ?: state.startDate, { picking = null }) { u ->
                if (r != null) state.rule = RepeatRules.rule(r.copy(end = RepeatEnd(until = u)), state.startDate, state.allDay, state.zone)
            }
        }
    }
    if (emojiOpen) {
        val lead = com.xern.xrncal.domain.TitleEmoji.leading(state.title)
        EmojiPanel(lead?.emoji, aids.emojiFavorites, onPick = { e ->
            state.title = com.xern.xrncal.domain.TitleEmoji.withLeading(state.title, e)
            aids.onEmoji(e)
            emojiOpen = false
        }, onRemove = {
            state.title = com.xern.xrncal.domain.TitleEmoji.withoutLeading(state.title).trimStart()
            emojiOpen = false
        }, onDismiss = { emojiOpen = false })
    }
}

/** ⋮: what can be done with the event as it stands; no button when there is nothing. */
@Composable
private fun EditorMenu(onCopy: (() -> Unit)?, onShareText: (() -> Unit)?, onShare: (() -> Unit)?, onSaveTemplate: (() -> Unit)?) {
    val items = listOf("Copy" to onCopy, "Share as text" to onShareText, "Share as .ics" to onShare, "Save as template" to onSaveTemplate)
    if (items.all { it.second == null }) return
    var open by remember { mutableStateOf(false) }
    Box {
        BarIcon(Icons.Filled.MoreVert, { open = true }, LocalInk.current.text, "More")
        PopupMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((name, act) in items) {
                if (act != null) DropdownMenuItem(text = { Text(name, style = type(15)) }, onClick = {
                    open = false
                    act()
                })
            }
        }
    }
}

/**
 * The templates a new event can start from, each in its colour with its length: a tap fills the event
 * in, the bin takes one away. [onSave], when the event has a title, keeps it as one.
 */
@Composable
fun TemplatePick(
    templates: List<com.xern.xrncal.domain.EventTemplate>,
    calendars: List<CalendarInfo>,
    onDismiss: () -> Unit,
    onPick: (com.xern.xrncal.domain.EventTemplate) -> Unit,
    onRemove: (com.xern.xrncal.domain.EventTemplate) -> Unit,
    onSave: (() -> Unit)? = null,
) {
    val ink = LocalInk.current
    PopupSheet(onDismiss) {
        PopupHeader("Templates")
        if (templates.isEmpty()) Text("None yet", style = type(16, color = ink.muted), modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            items(templates, key = { it.title }) { t ->
                val color = t.color ?: calendars.firstOrNull { it.id == t.calendarId }?.color
                Row(
                    Modifier.fillMaxWidth().clickable {
                        onPick(t)
                        onDismiss()
                    }.padding(start = 24.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Swatch(color?.let { Color(it) } ?: ink.faint, 12.dp)
                    Text(t.title, style = type(16, color = ink.text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                    Text(templateLength(t), style = type(14, color = ink.muted))
                    IconButton(onClick = { onRemove(t) }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete template ${t.title}", tint = ink.faint) }
                }
            }
        }
        PopupButtons(onDismiss, if (onSave == null) null else "Save this one", {
            onSave?.invoke()
            onDismiss()
        })
    }
}

/** How long a template's event is: "45 min", "1 h 30 min", "All day", "3 days". */
fun templateLength(t: com.xern.xrncal.domain.EventTemplate): String = when {
    t.allDay && t.days > 1 -> "${t.days} days"
    t.allDay -> "All day"
    t.minutes < 60 -> "${t.minutes} min"
    t.minutes % 60 == 0 -> "${t.minutes / 60} h"
    else -> "${t.minutes / 60} h ${t.minutes % 60} min"
}

/** A card of the editor's rows. */
@Composable
fun EditorCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp)).background(LocalInk.current.card), content = content)
}

/** Text typed straight onto the page: no box and no label, only [hint] while it is empty. */
@Composable
fun PlainField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, style: TextStyle = type(16, color = LocalInk.current.text), maxLines: Int = Int.MAX_VALUE, onFocus: (Boolean) -> Unit = {}) {
    val ink = LocalInk.current
    BasicTextField(
        value = value, onValueChange = onChange, readOnly = LocalLocked.current, textStyle = style, maxLines = maxLines, cursorBrush = SolidColor(ink.accent),
        modifier = modifier.semantics { contentDescription = hint }.onFocusChanged { onFocus(it.isFocused) },
        decorationBox = { field ->
            Box {
                // The field is already named by it.
                if (value.isEmpty()) Text(hint, style = style.copy(color = ink.faint), modifier = Modifier.clearAndSetSemantics { })
                field()
            }
        },
    )
}

/** A row of the editor: what it is, and what it's set to at the right. [quiet]: one seldom touched. */
@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit, quiet: Boolean = false, menu: @Composable () -> Unit = {}) {
    val ink = LocalInk.current
    val locked = LocalLocked.current
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !locked, role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = type(if (quiet) 14 else 16, color = if (quiet) ink.muted else ink.text))
        Box(Modifier.weight(1f).padding(start = 16.dp), contentAlignment = Alignment.CenterEnd) {
            Text(value, style = type(if (quiet) 14 else 16, color = ink.muted), textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // The menu drops from the value, at the right, not from the row's far side.
            Box(Modifier.align(Alignment.BottomEnd)) { menu() }
        }
        if (!locked) Icon(Icons.Filled.UnfoldMore, contentDescription = null, tint = ink.faint, modifier = Modifier.padding(start = 4.dp).size(18.dp))
    }
}

/** The meeting link, opened by a tap, in an event that can't be changed too. */
@Composable
private fun LinkRow(link: String) {
    val ink = LocalInk.current
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { openLink(context, link) }.heightIn(min = 52.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Meeting link", style = type(16, color = ink.text))
        Text(link.substringAfter("://"), style = type(16, color = ink.muted), textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 16.dp))
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = ink.faint, modifier = Modifier.padding(start = 6.dp).size(18.dp))
    }
}

/**
 * The addresses in the notes ([TextLinks]), each opened by a tap, in an event that can't be changed
 * too: the first [NOTES_LINKS], then a count that shows the rest. [meeting], which has its own row,
 * is left out. A row says the whole host, wrapped rather than cut, since invitations come from
 * other people.
 */
@Composable
private fun NotesLinks(notes: String, meeting: String?) {
    val ink = LocalInk.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val links = remember(notes, meeting) { com.xern.xrncal.domain.TextLinks.of(notes).filter { it != meeting } }
    var all by remember { mutableStateOf(false) }
    val shown = if (all || links.size <= NOTES_LINKS) links else links.take(NOTES_LINKS)
    for (link in shown) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { openNotesLink(context, link) }.heightIn(min = 48.dp).padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(com.xern.xrncal.domain.TextLinks.shown(link), style = type(14, color = ink.accent), modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = ink.faint, modifier = Modifier.padding(start = 6.dp).size(18.dp))
        }
    }
    if (shown.size < links.size) {
        Text(
            "+${links.size - shown.size}", style = type(14, color = ink.muted),
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { all = true }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

private const val NOTES_LINKS = 3

/** A [ValueRow] whose choices drop down from it. */
@Composable
private fun MenuRow(label: String, value: String, options: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ValueRow(label, value, { open = true }) {
        PopupMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, o ->
                DropdownMenuItem(text = { Text(o, style = type(15)) }, onClick = {
                    open = false
                    onPick(i)
                })
            }
        }
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, singleLine: Boolean = true, number: Boolean = false, password: Boolean = false, onFocus: (Boolean) -> Unit = {}) {
    val ink = LocalInk.current
    TextField(
        value = value,
        onValueChange = onChange,
        readOnly = LocalLocked.current,
        singleLine = singleLine,
        textStyle = type(16, color = ink.text),
        keyboardOptions = KeyboardOptions(keyboardType = when {
            number -> KeyboardType.Number
            password -> KeyboardType.Password
            else -> KeyboardType.Text
        }),
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(10.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = ink.field, unfocusedContainerColor = ink.field,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            cursorColor = ink.accent,
        ),
        modifier = modifier.fillMaxWidth().onFocusChanged { onFocus(it.isFocused) },
    )
}

@Composable
private fun Picker(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null) {
    val ink = LocalInk.current
    Row(
        modifier.height(52.dp).clip(RoundedCornerShape(10.dp)).background(ink.field).clickable(enabled = !LocalLocked.current, onClick = onClick).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Text(text, style = type(16, color = ink.text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = ink.muted)
    }
}

@Composable
fun CalendarPicker(calendars: List<CalendarInfo>, selected: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val cal = calendars.firstOrNull { it.id == selected }
    Box(Modifier.padding(horizontal = 16.dp)) {
        Picker(cal?.name ?: "", { open = true }, Modifier.fillMaxWidth(), leading = {
            Swatch(Color(cal?.color ?: 0))
            Spacer(Modifier.width(12.dp))
        })
        PopupMenu(expanded = open, onDismissRequest = { open = false }) {
            for (c in calendars) {
                DropdownMenuItem(
                    leadingIcon = { Swatch(Color(c.color)) },
                    text = { Text(c.name, style = type(15)) },
                    onClick = {
                        open = false
                        onPick(c.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val ink = LocalInk.current
    val locked = LocalLocked.current
    Row(Modifier.fillMaxWidth().clickable(enabled = !locked) { onChange(!on) }.height(56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = type(16, color = ink.text), modifier = Modifier.weight(1f))
        Switch(
            checked = on, onCheckedChange = onChange, enabled = !locked,
            colors = SwitchDefaults.colors(checkedTrackColor = ink.accent, checkedThumbColor = Color.White, uncheckedTrackColor = ink.faint, uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent),
            thumbContent = { },
        )
    }
}

/** "Starts" or "Ends" with its date and, for a timed event, its time, each opening its picker; the one being picked ([picking]: Date or Time) in the accent. */
@Composable
private fun WhenRow(label: String, date: LocalDate, time: LocalTime, allDay: Boolean, look: Look, picking: String?, onDate: () -> Unit, onTime: () -> Unit) {
    val ink = LocalInk.current
    val locked = LocalLocked.current
    @Composable
    fun part(text: String, what: String, onClick: () -> Unit) = Text(
        text, style = type(17, FontWeight.Medium, if (picking == what) ink.accent else ink.text), maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !locked, onClickLabel = "$label, ${what.lowercase()}", role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 12.dp),
    )
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = type(16, color = ink.text), modifier = Modifier.weight(1f))
        part(Format.editorDay(date, look.today), "Date", onDate)
        if (!allDay) part(Format.time(time, look.h24), "Time", onTime)
    }
}

/** The calendar the event goes in, and at the end of the row the event's own colour. */
@Composable
private fun CalendarRow(calendars: List<CalendarInfo>, state: EditorState, cal: CalendarInfo?) {
    val ink = LocalInk.current
    var open by remember { mutableStateOf(false) }
    var colouring by remember { mutableStateOf(false) }
    val locked = LocalLocked.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            ValueRow("Calendar", cal?.name.orEmpty(), { open = true }) {
                PopupMenu(expanded = open, onDismissRequest = { open = false }) {
                    for (c in calendars) {
                        DropdownMenuItem(leadingIcon = { Swatch(Color(c.color)) }, text = { Text(c.name, style = type(15)) }, onClick = {
                            open = false
                            state.calendarId = c.id
                        })
                    }
                }
            }
        }
        Box(
            Modifier.padding(end = 6.dp).size(44.dp).clip(CircleShape).clickable(enabled = !locked, role = Role.Button) { colouring = true }.semantics { contentDescription = "Event colour" },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(20.dp).clip(CircleShape).background(Color(state.color ?: cal?.color ?: ink.accent.toArgb()))) }
    }
    if (colouring) {
        ColorPickerDialog("Colour", state.color, cal?.color ?: 0, onPick = {
            state.color = it
            colouring = false
        }, onDismiss = { colouring = false })
    }
}

/** The usual repeats in a menu, and the whole form under the row for anything else ("Custom"). */
@Composable
private fun RepeatRow(state: EditorState, onPickUntil: () -> Unit) {
    var form by remember { mutableStateOf(false) }
    val rule = state.rule
    fun every(f: Frequency) = RepeatRules.rule(Repeat(f, weekdays = if (f == Frequency.WEEKLY) setOf(state.startDate.dayOfWeek) else emptySet()), state.startDate, state.allDay, state.zone)
    MenuRow("Repeat", rule?.let { RepeatRules.describe(it, state.startDate) } ?: "Never", listOf("Never", "Every day", "Every week", "Every month", "Every year", "Custom")) { i ->
        form = i == 5
        when (i) {
            0 -> state.rule = null
            5 -> if (rule == null) state.rule = every(Frequency.WEEKLY)
            else -> state.rule = every(listOf(Frequency.DAILY, Frequency.WEEKLY, Frequency.MONTHLY, Frequency.YEARLY)[i - 1])
        }
    }
    AnimatedVisibility(form && rule != null) { Column(Modifier.padding(bottom = 12.dp)) { RepeatForm(state, onPickUntil) } }
}

/** What the Reminder row says: "15 minutes, 1 day", one by email marked, or "None" (no VALARM and none chosen are the same: neither rings). */
fun reminderLine(list: List<EventReminder>): String =
    list.joinToString(", ") { Reminders.choiceLabel(it.minutesBefore) + if (it.email) " (email)" else "" }.ifEmpty { "None" }

/** [list] with [r] taken out, or put in when it wasn't there. */
fun toggled(list: List<EventReminder>, r: EventReminder): List<EventReminder> = if (r in list) list - r else Reminders.normalize(list + r)

/**
 * The reminders to choose from, those chosen ticked: a tap ticks or unticks one, and several can be.
 * One the list doesn't offer (set on the laptop, or sent by email) stays in it while this is open, so
 * that unticking it can be undone.
 */
@Composable
fun ReminderPick(chosen: List<EventReminder>, onDismiss: () -> Unit, onChange: (List<EventReminder>) -> Unit) {
    val ink = LocalInk.current
    val offered = remember { (Reminders.ONE_CALENDAR_CHOICES.map { EventReminder(it) } + chosen).distinct().sortedBy { it.minutesBefore } }
    PopupSheet(onDismiss) {
        PopupHeader("Reminder")
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
            items(offered) { r ->
                val on = r in chosen
                Row(
                    Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { onChange(toggled(chosen, r)) }.padding(horizontal = 24.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(reminderLine(listOf(r)), style = type(16, if (on) FontWeight.Medium else FontWeight.Normal, if (on) ink.accent else ink.text), modifier = Modifier.weight(1f))
                    if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = ink.accent, modifier = Modifier.size(20.dp)) else Spacer(Modifier.size(20.dp))
                }
            }
        }
        PopupButtons(onDismiss, dismiss = "Done")
    }
}

/** The event's alarm in the clock app: none, or what rings and how long before. [usual]: what one starts as. */
@Composable
private fun AlarmRows(alarm: EventAlarm?, usual: EventAlarm, onChange: (EventAlarm?) -> Unit) {
    MenuRow("Alarm", alarm?.place?.label ?: "None", listOf("None") + AlarmPlace.entries.map { it.label }) { i ->
        onChange(if (i == 0) null else (alarm ?: usual).copy(place = AlarmPlace.entries[i - 1]))
    }
    if (alarm != null) {
        MenuRow("Rings", EventAlarms.choiceLabel(alarm.minutesBefore), EventAlarms.CHOICES.map(EventAlarms::choiceLabel)) { i -> onChange(alarm.copy(minutesBefore = EventAlarms.CHOICES[i])) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DatePick(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val ink = LocalInk.current
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    PopupSheet(onDismiss, padded = false) {
        DatePicker(
            state = state, showModeToggle = false,
            colors = DatePickerDefaults.colors(containerColor = ink.sheet, selectedDayContainerColor = ink.accent, todayDateBorderColor = ink.today, todayContentColor = ink.today),
        )
        PopupButtons(onDismiss, "OK", {
            state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            onDismiss()
        })
        Spacer(Modifier.height(12.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimePick(initial: LocalTime, h24: Boolean, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val ink = LocalInk.current
    val state = rememberTimePickerState(initial.hour, initial.minute, h24)
    PopupSheet(onDismiss) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            TimePicker(state = state, colors = TimePickerDefaults.colors(clockDialColor = ink.field, selectorColor = ink.accent, timeSelectorSelectedContainerColor = ink.accentTint))
        }
        PopupButtons(onDismiss, "OK", {
            onPick(LocalTime.of(state.hour, state.minute))
            onDismiss()
        })
    }
}

/** Every zone the phone knows, found by any part of its name; the preferred ones and the phone's first. */
@Composable
fun ZonePick(current: ZoneId, preferred: List<String>, onDismiss: () -> Unit, onPick: (ZoneId) -> Unit) {
    val ink = LocalInk.current
    var query by remember { mutableStateOf("") }
    val all = remember { ZoneId.getAvailableZoneIds().filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }.sorted() + "UTC" }
    val ordered = remember(preferred, current) { zoneChoices(preferred, current, all) }
    val shown = ordered.filter { it.replace('_', ' ').contains(query.trim(), ignoreCase = true) }
    PopupSheet(onDismiss) {
        PopupHeader("Time zone")
        Field(query, { query = it }, Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(top = 8.dp)) {
            items(shown) { id ->
                val on = id == current.id
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (on) ink.accentTint else Color.Transparent)
                        .clickable {
                            onPick(ZoneId.of(id))
                            onDismiss()
                        }.padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(id.replace('_', ' '), style = type(15, if (on) FontWeight.SemiBold else FontWeight.Normal, if (on) ink.accent else ink.text), modifier = Modifier.weight(1f))
                    Text(offsetLabel(id), style = type(13, color = ink.muted))
                }
            }
        }
    }
}

/** A new event's draft: the next whole hour (or [hour] on [day]), as long as Settings say. */
fun newDraft(day: LocalDate, hour: Int?, now: Instant, zone: ZoneId, minutes: Int, reminders: List<EventReminder>? = null): EventDraft =
    com.xern.xrncal.domain.NewEvents.draft(day, hour, now, zone, minutes, reminders)
