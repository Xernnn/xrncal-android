package com.xern.xrncal.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.xern.xrncal.data.CalendarInfo
import com.xern.xrncal.data.Pending
import com.xern.xrncal.data.View
import java.time.DayOfWeek
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// How the app moves (docs/spec.md, "Motion"). Every length here is Compose's, which the phone's own
// animator scale stretches or switches off.

/** Fast off the mark and slow to rest: something that comes in, or follows a finger let go. */
private val SETTLE = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private const val IN_MS = 280
private const val OUT_MS = 220

/** The view on screen: another one, another first day of the week or a jump makes it anew. */
data class Showing(val view: View, val firstDay: DayOfWeek, val turn: Int)

/** What the top bar says of the view under it. A turned page changes only this, so only the bar is drawn again. */
@Stable
class Heading {
    var title by mutableStateOf("")
        private set
    var subtitle by mutableStateOf<String?>(null)
        private set
    var onToday by mutableStateOf<() -> Unit>({})

    fun set(title: String, subtitle: String?) {
        this.title = title
        this.subtitle = subtitle
    }
}

/** The bar's [TopBar], read from [heading]. */
@Composable
fun HeadingBar(
    heading: Heading,
    today: Int,
    calendars: List<CalendarInfo>,
    serverName: String,
    onMenu: () -> Unit,
    onSubtitle: () -> Unit,
    onAdd: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onJump: () -> Unit,
    pending: Pending,
) = TopBar(heading.title, heading.subtitle, today, calendars, serverName, onMenu, onSubtitle, onAdd, { heading.onToday() }, onToggle, onJump, pending)

/** Keeps [heading] on [pager]'s page while its view is the one on screen ([active]). */
@Composable
fun Titled(active: Boolean, heading: Heading, pager: PagerState, text: (Int) -> Pair<String, String?>, onToday: () -> Unit) {
    if (!active) return
    val (title, subtitle) = text(pager.currentPage)
    SideEffect {
        heading.set(title, subtitle)
        heading.onToday = onToday
    }
}

/** The pages kept ready either side of the open one: none in a view's first frames, which it then reaches sooner, then one. */
@Composable
fun rememberNeighbours(): Int {
    var count by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        count = 1
    }
    return count
}

/** A page let go past a third of the way turns, where it took half; a flick turns it from anywhere. */
@Composable
fun turning(pager: PagerState): TargetedFlingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = 0.33f)

/** The page on top and how many are open; [screen] null for the calendar itself. */
private data class Open(val screen: Screen?, val depth: Int) {
    /** What the page's own state (scroll, a typed search) is kept under while another covers it. */
    val key: String get() = "$depth " + if (screen is Screen.Edit) System.identityHashCode(screen.state) else screen.toString()
}

/**
 * The pages open over the calendar, the last of [stack] on top. The editor rises into place, other
 * pages come from the side, and each leaves the way it came. A back swipe draws the page away under
 * the finger, on a phone that tells apps of it (Android 14), and lets it fall back if it's given up.
 */
@Composable
fun OpenScreens(stack: List<Screen>, onBack: () -> Unit, content: @Composable (Screen) -> Unit) {
    val now = Open(stack.lastOrNull(), stack.size)
    val seek = remember { SeekableTransitionState(now) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val holder = rememberSaveableStateHolder()
    val kept = remember { mutableSetOf<String>() }
    PredictiveBackHandler(enabled = stack.isNotEmpty()) { swipe ->
        val under = Open(stack.getOrNull(stack.lastIndex - 1), stack.size - 1)
        try {
            swipe.collect { seek.seekTo(it.progress.coerceIn(0f, 1f), under) }
            onBack()
        } catch (e: CancellationException) {
            scope.launch { seek.animateTo(now) }
            throw e
        }
    }
    LaunchedEffect(now) {
        if (now.depth < seek.currentState.depth) keyboard?.hide()
        if (seek.currentState != now || seek.targetState != now) seek.animateTo(now)
        // A page left for good opens afresh the next time.
        val open = stack.mapIndexed { i, s -> Open(s, i + 1).key }.toSet()
        for (k in kept - open) holder.removeState(k)
        kept.retainAll(open)
    }
    rememberTransition(seek, label = "page").AnimatedContent(
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val opening = targetState.depth >= initialState.depth
            val rises = (if (opening) targetState else initialState).screen is Screen.Edit
            val fade = tween<Float>(if (opening) IN_MS / 2 else OUT_MS)
            // The page underneath stands still, whole, until the other covers it or has gone.
            val change = if (opening) {
                (fadeIn(fade) + if (rises) slideInVertically(tween(IN_MS, easing = SETTLE)) { it / 8 } else slideInHorizontally(tween(IN_MS, easing = SETTLE)) { it / 5 }) togetherWith ExitTransition.KeepUntilTransitionsFinished
            } else {
                EnterTransition.None togetherWith (fadeOut(fade) + if (rises) slideOutVertically(tween(OUT_MS)) { it / 8 } else slideOutHorizontally(tween(OUT_MS)) { it / 5 })
            }
            change.targetContentZIndex = targetState.depth.toFloat()
            change using null
        },
    ) { open ->
        val leaving = transition.targetState != EnterExitState.Visible
        Box(Modifier.fillMaxSize().then(if (leaving) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } } else Modifier)) {
            if (open.screen != null) {
                Cover()
                SideEffect { kept += open.key }
                holder.SaveableStateProvider(open.key) { content(open.screen) }
            }
        }
    }
}
