package com.floatingisland.overlay

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.floatingisland.core.Appearance
import com.floatingisland.core.AnimationScale
import com.floatingisland.core.AnimStyle
import com.floatingisland.core.Gesture
import com.floatingisland.core.HapticSettings
import com.floatingisland.core.IslandState
import com.floatingisland.haptics.Haptics
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** Distance in dp a finger must travel to count as a swipe. */
private const val SWIPE_THRESHOLD_DP = 32

/** Base duration in ms of the alpha fade before the speed factor is applied. */
private const val FADE_BASE_MS = 200L

/** Extra corner radius in dp for the Expanded state, capped at half the height. */
private const val EXPANDED_CORNER_EXTRA_DP = 8

/**
 * Animation presets (Requirement 20.2). Each style maps to a damping and stiffness pair from
 * [AnimationScale]; the speed setting scales the stiffness (Requirement 20.3).
 */
internal object AnimationPresets {
    fun <T> spec(style: AnimStyle, speed: Float, snapInstantly: Boolean): FiniteAnimationSpec<T> =
        if (snapInstantly) {
            snap()
        } else {
            val s = AnimationScale.spring(style, speed)
            spring(dampingRatio = s.dampingRatio, stiffness = s.stiffness)
        }

    /** Alpha uses a tween so a bouncy spring cannot overshoot past 0..1. */
    fun fade(speed: Float, snapInstantly: Boolean): AnimationSpec<Float> =
        if (snapInstantly) snap() else tween(AnimationScale.scaledMs(FADE_BASE_MS, speed).toInt())
}

/**
 * True while the system "remove animations" setting is on, that is, when
 * `ANIMATOR_DURATION_SCALE` is 0 (Requirement 20.4). Observes the setting so a change applies
 * without recreating the overlay.
 */
@Composable
internal fun rememberSystemAnimationsOff(): Boolean {
    val context = LocalContext.current
    var off by remember { mutableStateOf(readAnimationsOff(context)) }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                off = readAnimationsOff(context)
            }
        }
        resolver.registerContentObserver(
            AndroidSettings.Global.getUriFor(AndroidSettings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        off = readAnimationsOff(context)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return off
}

private fun readAnimationsOff(context: Context): Boolean =
    AndroidSettings.Global.getFloat(
        context.contentResolver,
        AndroidSettings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f

/**
 * The island capsule. It has no WindowManager dependency, so the Home screen can use it as a
 * live preview (Requirement 14.3 in the Home screen task) by passing `haptics = null`.
 *
 * The capsule is top-centred inside the available space. Its width and height animate with a
 * spring to [sizeFor] for the current [state]; corner radius animates with the same spring and
 * alpha fades for Hidden. With system animations off every change is instant.
 *
 * @param state current [IslandState].
 * @param appearance colors, corner radius, outline, animation style and speed.
 * @param sizeFor capsule size for each state. The controller passes the window bounds; a
 *   preview passes its own sizes.
 * @param haptics plays the haptic pattern when a gesture is recognized (Requirement 16.1).
 *   Null disables haptics, for previews.
 * @param hapticSettings haptic enable flag and pattern.
 * @param onGesture called after the haptic call with the recognized [Gesture]. The caller maps
 *   it to the assigned Gesture_Action (Requirement 15.2).
 * @param content slot for the Card renderers (task 9.3). Receives the current state.
 */
@Composable
fun IslandOverlay(
    state: IslandState,
    appearance: Appearance,
    sizeFor: (IslandState) -> DpSize,
    onGesture: (Gesture) -> Unit,
    modifier: Modifier = Modifier,
    haptics: Haptics? = null,
    hapticSettings: HapticSettings = HapticSettings(),
    content: @Composable (IslandState) -> Unit,
) {
    val snapInstantly = rememberSystemAnimationsOff()
    val style = appearance.animStyle
    val speed = appearance.animSpeed

    val target = sizeFor(state)
    val width by animateDpAsState(
        target.width,
        AnimationPresets.spec<Dp>(style, speed, snapInstantly),
        label = "islandWidth",
    )
    val height by animateDpAsState(
        target.height,
        AnimationPresets.spec<Dp>(style, speed, snapInstantly),
        label = "islandHeight",
    )

    val cornerTarget = cornerFor(state, appearance.cornerRadiusDp, target.height.value)
    val corner by animateDpAsState(
        cornerTarget.dp,
        AnimationPresets.spec<Dp>(style, speed, snapInstantly),
        label = "islandCorner",
    )
    val alpha by animateFloatAsState(
        if (state == IslandState.Hidden) 0f else 1f,
        AnimationPresets.fade(speed, snapInstantly),
        label = "islandAlpha",
    )

    val currentState by rememberUpdatedState(state)
    val currentHaptics by rememberUpdatedState(hapticSettings)
    val currentHandler by rememberUpdatedState(onGesture)
    val currentHapticPlayer by rememberUpdatedState(haptics)
    val swipeThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        SWIPE_THRESHOLD_DP.dp.toPx()
    }
    val longPressMs = LocalViewConfiguration.current.longPressTimeoutMillis

    val shape = RoundedCornerShape(corner.coerceAtLeast(0.dp))
    val fill = Color(appearance.background).copy(
        alpha = appearance.opacityPercent.coerceIn(0, 100) / 100f,
    )

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        var capsule = Modifier
            .width(width.coerceAtLeast(0.dp))
            .height(height.coerceAtLeast(0.dp))
            .alpha(alpha)
        if (appearance.outlineDp > 0) {
            capsule = capsule.border(appearance.outlineDp.dp, Color(appearance.outlineColor), shape)
        }
        capsule = capsule
            .clip(shape)
            .background(fill)
            .pointerInput(swipeThresholdPx, longPressMs) {
                detectIslandGestures(
                    enabled = { currentState != IslandState.Hidden },
                    longPressMs = longPressMs,
                    swipeThresholdPx = swipeThresholdPx,
                    touchSlop = viewConfiguration.touchSlop,
                ) { gesture ->
                    // Haptic first (Requirement 16.1), then the action.
                    currentHapticPlayer?.onGesture(currentHaptics)
                    currentHandler(gesture)
                }
            }
        Box(capsule) { content(state) }
    }
}

private fun cornerFor(state: IslandState, cornerDp: Int, heightDp: Float): Float {
    val extra = if (state == IslandState.Expanded) EXPANDED_CORNER_EXTRA_DP else 0
    val wanted = (cornerDp.coerceAtLeast(0) + extra).toFloat()
    val cap = if (heightDp > 0f) heightDp / 2f else wanted
    return wanted.coerceAtMost(cap)
}

/**
 * Recognizes tap, long-press, swipe-left, swipe-right and swipe-down on the capsule.
 *
 * Runs on the Main pass, so child buttons that consume the down event keep their own clicks
 * (`requireUnconsumed = true`). Upward swipes are not a [Gesture]; the Notification Card
 * handles swipe-up itself and this detector ignores them.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectIslandGestures(
    enabled: () -> Boolean,
    longPressMs: Long,
    swipeThresholdPx: Float,
    touchSlop: Float,
    onGesture: (Gesture) -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
        if (!enabled()) return@awaitEachGesture

        var total = Offset.Zero
        var moved = false
        var released = false

        // Phase 1: wait for release, movement beyond slop, or the long-press timeout.
        val timedOut = withTimeoutOrNull(longPressMs) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull Unit
                if (change.isConsumed) return@withTimeoutOrNull Unit
                if (!change.pressed) {
                    released = true
                    return@withTimeoutOrNull Unit
                }
                total += change.position - change.previousPosition
                if (total.getDistance() > touchSlop) {
                    moved = true
                    return@withTimeoutOrNull Unit
                }
            }
            @Suppress("UNREACHABLE_CODE")
            Unit
        } == null
        // withTimeoutOrNull yields null only on timeout; every early exit above returns Unit.

        if (timedOut) {
            onGesture(Gesture.LongPress)
            // Swallow the rest of the touch so it cannot also count as a swipe or tap.
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
            }
            return@awaitEachGesture
        }

        if (released) {
            onGesture(Gesture.Tap)
            return@awaitEachGesture
        }
        if (!moved) return@awaitEachGesture // Pointer vanished or a child consumed it.

        // Phase 2: track the drag until release, then classify by the dominant axis.
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (change.isConsumed) return@awaitEachGesture
            total += change.position - change.previousPosition
            if (!change.pressed) break
        }
        classifySwipe(total, swipeThresholdPx)?.let(onGesture)
    }
}

/** Maps a total drag to a swipe [Gesture], or null for short drags and upward swipes. */
internal fun classifySwipe(total: Offset, thresholdPx: Float): Gesture? {
    val dx = total.x
    val dy = total.y
    return if (abs(dx) >= abs(dy)) {
        when {
            dx <= -thresholdPx -> Gesture.SwipeLeft
            dx >= thresholdPx -> Gesture.SwipeRight
            else -> null
        }
    } else {
        if (dy >= thresholdPx) Gesture.SwipeDown else null
    }
}
