package com.floatingisland.overlay.cards

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.floatingisland.R
import com.floatingisland.core.CardType
import com.floatingisland.core.Appearance
import com.floatingisland.core.AnimationScale
import com.floatingisland.core.CardContent
import com.floatingisland.core.IslandEvent
import com.floatingisland.core.IslandState
import com.floatingisland.core.LockScreenRedaction
import com.floatingisland.overlay.rememberSystemAnimationsOff

/** What the card slot shows: one event in one layout. Equality on the key drives the transition. */
private data class CardFrame(val event: IslandEvent, val expanded: Boolean)

/**
 * Content slot for `IslandOverlay` (task 9.3). Pass it as the `content` lambda:
 *
 * ```
 * IslandOverlay(...) { state -> IslandCards(event, state, appearance, keyguardShowing, callbacks) }
 * ```
 *
 * Renders nothing for Resting and Hidden, the Compact layout for Compact and the Expanded layout
 * for Expanded. Switching to another event or layout cross-fades; an update to the same event
 * (same key and layout) recomposes in place without a transition (Requirement 3.5).
 * Private notification text is redacted while the keyguard shows (Requirement 21.2).
 */
@Composable
fun IslandCards(
    event: IslandEvent?,
    state: IslandState,
    appearance: Appearance,
    keyguardShowing: Boolean,
    callbacks: CardCallbacks,
) {
    if (event == null || state == IslandState.Resting || state == IslandState.Hidden) return
    val animationsOff = rememberSystemAnimationsOff()
    val fg = Color.White
    val frame = CardFrame(event, expanded = state == IslandState.Expanded)

    AnimatedContent(
        targetState = frame,
        transitionSpec = {
            if (animationsOff) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val ms = AnimationScale.scaledMs(180L, appearance.animSpeed).toInt()
                fadeIn(tween(ms)) togetherWith fadeOut(tween(ms))
            }
        },
        contentKey = { "${it.event.key}/${it.expanded}" },
        label = "islandCard",
    ) { f ->
        CardFor(f.event, f.expanded, fg, keyguardShowing, callbacks, appearance)
    }
}

/** Expanded height in dp of one stacked card (design, "Expanded heights"). */
fun expandedCardHeightDp(type: CardType): Int = when (type) {
    CardType.Media -> 176
    CardType.Charging -> 104
    CardType.Call, CardType.Notification -> 120
    else -> 88
}

/**
 * One Expanded card in the stack (Requirement 34.1). Media draws its own [GlassCard] with the
 * artwork underlay, so it is not wrapped again; every other type gets a neutral [GlassCard].
 */
@Composable
fun ExpandedStackCard(
    event: IslandEvent,
    appearance: Appearance,
    keyguardShowing: Boolean,
    callbacks: CardCallbacks,
) {
    if (event.content is CardContent.Media) {
        CardFor(event, true, Color.White, keyguardShowing, callbacks, appearance)
    } else {
        GlassCard(
            accent = null,
            opacityPercent = appearance.opacityPercent,
            cornerRadius = appearance.cornerRadiusDp.dp,
            modifier = Modifier.fillMaxSize(),
            outlineDp = appearance.outlineDp,
        ) {
            CardFor(event, true, LocalGlassContentColor.current, keyguardShowing, callbacks, appearance)
        }
    }
}

/** Icon drawn inside the Secondary_Bubble for [event] (Requirement 34.7). */
@Composable
fun SecondaryBubbleIcon(event: IslandEvent) {
    val res = when (val c = event.content) {
        is CardContent.Notification -> R.drawable.ic_notifications_fill
        is CardContent.Media -> R.drawable.ic_music_note_fill
        is CardContent.Charging -> R.drawable.ic_bolt_fill
        is CardContent.Timer -> R.drawable.ic_timer_fill
        is CardContent.Transfer -> R.drawable.ic_download_fill
        is CardContent.Navigation -> R.drawable.ic_navigation_fill
        is CardContent.Recording -> R.drawable.ic_mic_fill
        is CardContent.Call -> R.drawable.ic_call_fill
        is CardContent.System -> systemIcon(c.kind, c.on)
    }
    CardIcon(res, Color.White, size = 18.dp)
}

@Composable
private fun CardFor(
    event: IslandEvent,
    expanded: Boolean,
    fg: Color,
    keyguardShowing: Boolean,
    callbacks: CardCallbacks,
    appearance: Appearance,
) {
    when (val c = event.content) {
        is CardContent.Notification -> {
            val shown = LockScreenRedaction.apply(c, keyguardShowing)
            NotificationCard(event.key, shown, expanded, redacted = shown != c, fg, callbacks)
        }
        is CardContent.Media -> MediaCard(
            c, expanded, fg, callbacks,
            opacityPercent = appearance.opacityPercent,
            cornerRadius = appearance.cornerRadiusDp.dp,
            outlineDp = appearance.outlineDp,
        )
        is CardContent.Charging -> ChargingCard(c, expanded, fg)
        is CardContent.Timer -> TimerCard(c, expanded, fg)
        is CardContent.Transfer -> TransferCard(c, expanded, fg)
        is CardContent.Navigation -> NavigationCard(c, expanded, fg)
        is CardContent.Recording -> RecordingCard(c, expanded, fg)
        is CardContent.Call -> CallCard(event.key, c, expanded, fg, callbacks)
        is CardContent.System -> SystemCard(c, expanded, fg)
    }
}
