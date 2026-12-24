package com.floatingisland.overlay.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal val AccentGreen = Color(0xFF34C759)
internal val AccentRed = Color(0xFFFF3B30)
internal val AccentBlue = Color(0xFF0A84FF)
internal val AccentOrange = Color(0xFFFF9F0A)

@Composable
internal fun CardText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    size: TextUnit = 13.sp,
    bold: Boolean = false,
    maxLines: Int = 1,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun CardIcon(res: Int, tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Icon(painterResource(res), contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/** Round button with an icon. Consumes its own taps so the capsule gesture detector ignores them. */
@Composable
internal fun RoundButton(
    iconRes: Int,
    description: String,
    background: Color,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(onClickLabel = description, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CardIcon(iconRes, tint, size = size * 0.55f)
    }
}

/** Text pill button, used for notification actions. */
@Composable
internal fun PillButton(label: String, fg: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .background(fg.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CardText(
            label, fg, size = 12.sp, bold = true,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/**
 * Wall-clock value that refreshes every [intervalMs] while [active]. Used for elapsed timers
 * and media position, so nothing ticks while the card is not composed or the source is paused.
 */
@Composable
internal fun rememberNowMs(active: Boolean, intervalMs: Long = 1000L): State<Long> {
    val now = remember { System.currentTimeMillis() }
    return produceState(initialValue = now, active, intervalMs) {
        value = System.currentTimeMillis()
        while (active) {
            delay(intervalMs)
            value = System.currentTimeMillis()
        }
    }
}
