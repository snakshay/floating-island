package com.floatingisland.overlay.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.floatingisland.R
import com.floatingisland.core.ActionInfo
import com.floatingisland.core.CardContent
import com.floatingisland.core.DurationFormat
import com.floatingisland.core.NotificationActions
import com.floatingisland.core.ProgressMath
import com.floatingisland.core.SystemKind
import kotlinx.coroutines.delay

private val CompactPad = 12.dp
private val ExpandedPad = 16.dp

/** Compact layout shell: one row, vertically centered. */
@Composable
private fun CompactRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxSize().padding(horizontal = CompactPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Expanded layout shell: padded column. */
@Composable
private fun ExpandedColumn(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxSize().padding(ExpandedPad),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

// ---------------------------------------------------------------------------
// Notification (Requirements 4.6, 5.x, 21.2)
// ---------------------------------------------------------------------------

/**
 * @param redacted true when [LockScreenRedaction] replaced the text; actions and reply are then
 *   hidden so private content cannot be acted on from the lock screen.
 */
@Composable
internal fun NotificationCard(
    eventKey: String,
    c: CardContent.Notification,
    expanded: Boolean,
    redacted: Boolean,
    fg: Color,
    callbacks: CardCallbacks,
) {
    if (!expanded) {
        CompactRow {
            CardIcon(R.drawable.ic_notifications_fill, fg)
            CardText(c.title, fg, Modifier.weight(1f, fill = false), bold = true)
            if (c.text.isNotEmpty()) CardText(c.text, fg.copy(alpha = 0.7f), Modifier.weight(1f))
        }
        return
    }

    val actions = if (redacted) emptyList<ActionInfo>() else NotificationActions.visible(c.actions)
    val replyAction = actions.firstOrNull { it.acceptsReply }
    var replying by remember(eventKey) { mutableStateOf(false) }
    val dismissThresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    val currentDismiss by rememberUpdatedState(callbacks.onDismiss)

    ExpandedColumn(
        Modifier.pointerInput(eventKey, dismissThresholdPx) {
            // Swipe up dismisses the notification (Requirement 5.5).
            var total = 0f
            detectVerticalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = { if (total <= -dismissThresholdPx) currentDismiss(eventKey) },
                onDragCancel = { total = 0f },
            ) { _, dy -> total += dy }
        },
    ) {
        // Body tap opens the content intent (Requirement 5.6).
        Column(
            Modifier.fillMaxWidth().clickable { callbacks.onOpenContent(eventKey) },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CardText(c.title, fg, size = 15.sp, bold = true)
            CardText(c.text, fg.copy(alpha = 0.8f), maxLines = 3)
        }
        if (replying && replyAction != null) {
            ReplyField(eventKey, replyAction, fg, callbacks) { replying = false }
        } else if (actions.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in actions) {
                    PillButton(
                        a.title.ifBlank { "Action" }, fg,
                        onClick = {
                            if (a.acceptsReply) replying = true else callbacks.onAction(eventKey, a.index)
                        },
                    )
                }
            }
        }
    }
}

/** Inline reply field. Asks the host for window focus while open (Requirement 5.3). */
@Composable
private fun ReplyField(
    eventKey: String,
    action: ActionInfo,
    fg: Color,
    callbacks: CardCallbacks,
    onClose: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val onFocus by rememberUpdatedState(callbacks.onRequestFocus)

    DisposableEffect(Unit) {
        onFocus(true)
        onDispose { onFocus(false) }
    }
    LaunchedEffect(Unit) {
        delay(80) // let the window flags update before asking for focus
        try {
            focus.requestFocus()
        } catch (_: IllegalStateException) {
        }
    }
    fun send() {
        if (text.isNotBlank()) callbacks.onReply(eventKey, action.index, text)
        onClose()
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = TextStyle(color = fg, fontSize = 14.sp),
                cursorBrush = SolidColor(fg),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(fg.copy(alpha = 0.12f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .focusRequester(focus),
            )
        }
        RoundButton(R.drawable.ic_send, "Send reply", AccentBlue, Color.White, onClick = { send() }, size = 32.dp)
        RoundButton(R.drawable.ic_close, "Cancel reply", fg.copy(alpha = 0.16f), fg, onClick = onClose, size = 32.dp)
    }
}

// ---------------------------------------------------------------------------
// Timer (Requirement 8.2, 8.3, 8.5)
// ---------------------------------------------------------------------------

@Composable
internal fun TimerCard(c: CardContent.Timer, expanded: Boolean, fg: Color) {
    val now by rememberNowMs(active = true)
    val seconds = if (c.countDown) (c.baseTimeMs - now) / 1000 else (now - c.baseTimeMs) / 1000
    val text = DurationFormat.format(seconds)
    if (!expanded) {
        CompactRow {
            CardIcon(R.drawable.ic_timer_fill, AccentOrange)
            RollingNumber(text, fg, bold = true)
            Spacer(Modifier.weight(1f))
        }
        return
    }
    ExpandedColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CardIcon(R.drawable.ic_timer_fill, AccentOrange, size = 28.dp)
            Column {
                RollingNumber(text, fg, size = 26.sp, bold = true)
                CardText(if (c.countDown) "Remaining" else "Elapsed", fg.copy(alpha = 0.7f))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Transfer (Requirement 9.3, 9.4)
// ---------------------------------------------------------------------------

@Composable
internal fun TransferCard(c: CardContent.Transfer, expanded: Boolean, fg: Color) {
    val percent = ProgressMath.percent(c.progress, c.max)
    val fraction = percent / 100f
    val label = when {
        c.done -> "Done"
        c.indeterminate -> "Working"
        else -> "$percent%"
    }
    if (!expanded) {
        CompactRow {
            TransferRing(fraction, c.indeterminate && !c.done, c.done, AccentBlue)
            CardText(label, fg, bold = true)
            Spacer(Modifier.weight(1f))
        }
        return
    }
    ExpandedColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TransferRing(fraction, c.indeterminate && !c.done, c.done, AccentBlue, Modifier.size(40.dp))
            Column {
                CardText(label, fg, size = 20.sp, bold = true)
                CardText(if (c.done) "Transfer complete" else "Transfer in progress", fg.copy(alpha = 0.7f))
            }
        }
        if (!c.indeterminate && !c.done) LinearFill(fraction, AccentBlue)
    }
}

// ---------------------------------------------------------------------------
// Navigation (Requirement 10.2)
// ---------------------------------------------------------------------------

@Composable
internal fun NavigationCard(c: CardContent.Navigation, expanded: Boolean, fg: Color) {
    if (!expanded) {
        CompactRow {
            CardIcon(R.drawable.ic_navigation_fill, AccentBlue)
            CardText(c.title, fg, Modifier.weight(1f), bold = true)
        }
        return
    }
    ExpandedColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CardIcon(R.drawable.ic_navigation_fill, AccentBlue, size = 28.dp)
            Column {
                CardText(c.title, fg, size = 16.sp, bold = true, maxLines = 2)
                if (c.text.isNotBlank()) CardText(c.text, fg.copy(alpha = 0.7f), maxLines = 2)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Recording (Requirement 11.2)
// ---------------------------------------------------------------------------

@Composable
internal fun RecordingCard(c: CardContent.Recording, expanded: Boolean, fg: Color) {
    val now by rememberNowMs(active = true)
    val text = DurationFormat.format((now - c.startedAtMs) / 1000)
    if (!expanded) {
        CompactRow {
            RecordingPulse(AccentRed)
            CardIcon(R.drawable.ic_mic_fill, fg, size = 16.dp)
            RollingNumber(text, fg, bold = true)
            Spacer(Modifier.weight(1f))
        }
        return
    }
    ExpandedColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RecordingPulse(AccentRed, Modifier.size(32.dp))
            Column {
                CardText("Recording", fg, size = 16.sp, bold = true)
                RollingNumber(text, fg.copy(alpha = 0.7f))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Call (Requirements 12.2, 12.4, 12.5)
// ---------------------------------------------------------------------------

@Composable
private fun StatusText(text: String, rolling: Boolean, color: Color, size: androidx.compose.ui.unit.TextUnit) {
    if (rolling) RollingNumber(text, color, size = size) else CardText(text, color, size = size)
}

@Composable
internal fun CallCard(
    eventKey: String,
    c: CardContent.Call,
    expanded: Boolean,
    fg: Color,
    callbacks: CardCallbacks,
) {
    val connectedAt = c.connectedAtMs
    val now by rememberNowMs(active = !c.incoming && connectedAt != null)
    val status = when {
        c.incoming -> "Incoming call"
        connectedAt != null -> DurationFormat.format((now - connectedAt) / 1000)
        else -> "Calling"
    }

    val rolling = !c.incoming && connectedAt != null

    @Composable
    fun Buttons(size: androidx.compose.ui.unit.Dp) {
        if (c.incoming) {
            RoundButton(
                R.drawable.ic_call_end_fill, "Decline", AccentRed, Color.White,
                { callbacks.onCallAction(eventKey, CallButton.Decline) }, size = size,
            )
            RoundButton(
                R.drawable.ic_call_fill, "Answer", AccentGreen, Color.White,
                { callbacks.onCallAction(eventKey, CallButton.Answer) }, size = size,
            )
        } else {
            RoundButton(
                R.drawable.ic_call_end_fill, "Hang up", AccentRed, Color.White,
                { callbacks.onCallAction(eventKey, CallButton.HangUp) }, size = size,
            )
        }
    }

    if (!expanded) {
        CompactRow {
            CardIcon(R.drawable.ic_call_fill, AccentGreen)
            Column(Modifier.weight(1f)) {
                CardText(c.displayName, fg, bold = true)
                StatusText(status, rolling, fg.copy(alpha = 0.7f), 11.sp)
            }
            Buttons(28.dp)
        }
        return
    }
    ExpandedColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CardIcon(R.drawable.ic_call_fill, AccentGreen, size = 28.dp)
            Column(Modifier.weight(1f)) {
                CardText(c.displayName, fg, size = 16.sp, bold = true)
                StatusText(status, rolling, fg.copy(alpha = 0.7f), 13.sp)
            }
            Buttons(40.dp)
        }
    }
}

// ---------------------------------------------------------------------------
// System (Requirement 13.2)
// ---------------------------------------------------------------------------

internal fun systemIcon(kind: SystemKind, on: Boolean): Int = when (kind) {
    SystemKind.Wifi, SystemKind.Hotspot -> R.drawable.ic_wifi_fill
    SystemKind.Bluetooth -> R.drawable.ic_bluetooth_fill
    SystemKind.Vpn -> R.drawable.ic_vpn_key_fill
    SystemKind.Usb -> R.drawable.ic_usb_fill
    SystemKind.Airplane -> R.drawable.ic_airplanemode_active_fill
    SystemKind.Ringer -> if (on) R.drawable.ic_volume_up else R.drawable.ic_volume_off
    SystemKind.Dnd -> R.drawable.ic_do_not_disturb_on_fill
}

@Composable
internal fun SystemCard(c: CardContent.System, expanded: Boolean, fg: Color) {
    val tint = if (c.on) AccentBlue else fg.copy(alpha = 0.6f)
    if (!expanded) {
        CompactRow {
            CardIcon(systemIcon(c.kind, c.on), tint)
            CardText(c.label, fg, Modifier.weight(1f), bold = true)
        }
        return
    }
    ExpandedColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CardIcon(systemIcon(c.kind, c.on), tint, size = 28.dp)
            Column {
                CardText(c.label, fg, size = 16.sp, bold = true, maxLines = 2)
                CardText(if (c.on) "On" else "Off", fg.copy(alpha = 0.7f))
            }
        }
    }
}
