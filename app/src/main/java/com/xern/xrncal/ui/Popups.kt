package com.xern.xrncal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** The corners of every pop-up, and of the rows and buttons in them. */
val POPUP_SHAPE = RoundedCornerShape(20.dp)
private val ROW_SHAPE = RoundedCornerShape(12.dp)

/**
 * The frame every pop-up of the app sits in: the sheet colour, round corners, a hairline edge and a
 * shadow, as wide as the phone less a margin (at most [maxWidth]), opening with a short fade and
 * grow. [content] is laid out in a column; [padded] gives it the frame's own room at the top and
 * bottom.
 */
@Composable
fun PopupSheet(onDismiss: () -> Unit, maxWidth: Dp = 400.dp, padded: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val ink = LocalInk.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
            AnimatedVisibility(
                shown,
                enter = fadeIn(tween(140)) + scaleIn(tween(200, easing = FastOutSlowInEasing), initialScale = 0.94f),
            ) {
                Column(
                    Modifier.widthIn(max = maxWidth).fillMaxWidth()
                        .shadow(18.dp, POPUP_SHAPE, ambientColor = Color.Black, spotColor = Color.Black)
                        .clip(POPUP_SHAPE).background(ink.sheet).border(1.dp, ink.line, POPUP_SHAPE)
                        .then(if (padded) Modifier.padding(top = 18.dp, bottom = 10.dp) else Modifier),
                    content = content,
                )
            }
        }
    }
}

/**
 * A pop-up's title, with [subtitle] under it in the muted colour; [color], an event's or a
 * calendar's, as a bar before them.
 */
@Composable
fun PopupHeader(title: String, subtitle: String? = null, color: Color? = null, titleColor: Color? = null, trailing: (@Composable () -> Unit)? = null) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (color != null) {
            Box(Modifier.width(4.dp).heightIn(min = if (subtitle == null) 22.dp else 40.dp).clip(RoundedCornerShape(2.dp)).background(color))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = type(19, FontWeight.SemiBold, titleColor ?: ink.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = type(14, color = ink.muted), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/**
 * One choice in a pop-up: its icon on a tint of [tint] (the accent, or the warning colour for one
 * that takes something away), and its words.
 */
@Composable
fun PopupChoice(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color? = null) {
    val ink = LocalInk.current
    val color = tint ?: ink.accent
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(ROW_SHAPE).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(label, style = type(16, FontWeight.Medium, if (tint == ink.warn) ink.warn else ink.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A pop-up's buttons, at its foot on the right: Cancel, and [confirm] filled in the accent, or the
 * warning colour when it takes something away ([danger]).
 */
@Composable
fun PopupButtons(onDismiss: () -> Unit, confirm: String? = null, onConfirm: () -> Unit = {}, danger: Boolean = false, dismiss: String = "Cancel") {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onDismiss, shape = ROW_SHAPE) { Text(dismiss, style = type(15, FontWeight.Medium, ink.muted)) }
        if (confirm != null) {
            Box(
                Modifier.clip(ROW_SHAPE).background(if (danger) ink.warn else ink.accent).clickable(onClick = onConfirm).padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(confirm, style = type(15, FontWeight.SemiBold, Color.White)) }
        }
    }
}

/** A menu dropped from a button, in the pop-ups' colours: the sheet, round corners and a hairline edge. */
@Composable
fun PopupMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val ink = LocalInk.current
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier,
        shape = RoundedCornerShape(14.dp), containerColor = ink.sheet, shadowElevation = 12.dp, border = BorderStroke(1.dp, ink.line),
        content = content,
    )
}
