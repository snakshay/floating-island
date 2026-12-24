package com.floatingisland.overlay

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.floatingisland.core.IslandEvent
import com.floatingisland.overlay.cards.expandedCardHeightDp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    fun fade(speed: Float, snapInstantly: Boolean): FiniteAnimationSpec<Float> =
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
 * @param stack up to three events in priority order. While Expanded and non-empty, [stackCard]
 *   draws one card per event (each with its own glass surface) and [content] is not used
 *   (Requirement 34.1). Empty keeps the old single-slot behavior, for quick controls and previews.
 * @param hiddenCount events beyond [stack]; shows a "+N more" label when above 0 (Requirement 34.2).
 * @param secondary event drawn as the Secondary_Bubble beside the Compact pill; a tap on it runs the
 *   tap gesture path (Requirement 34.7).
 * @param bubbleOnRight which side of the pill the bubble sits on.
 * @param onStackMeasured reports the measured height in px of the card stack, gaps and label.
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
    locked: Boolean = false,
    unlockToken: Long = 0L,
    stack: List<IslandEvent> = emptyList(),
    hiddenCount: Int = 0,
    secondary: IslandEvent? = null,
    bubbleOnRight: Boolean = true,
    onStackMeasured: (Int) -> Unit = {},
    stackCard: @Composable (IslandEvent) -> Unit = {},
    bubbleContent: @Composable (IslandEvent) -> Unit = {},
    content: @Composable (IslandState) -> Unit,
) {
    val snapInstantly = rememberSystemAnimationsOff()
    val style = appearance.animStyle
    val speed = appearance.animSpeed
    val unlock = rememberUnlockAnimation(locked, unlockToken, speed, snapInstantly)

    val target = sizeFor(state)
    val baseWidth by animateDpAsState(
        target.width,
        AnimationPresets.spec<Dp>(style, speed, snapInstantly),
        label = "islandWidth",
    )
    val width = baseWidth * unlock.widen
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
    // The pill is opaque black in Resting and Compact (Requirement 33.2); Expanded content
    // draws its own GlassCards.
    val fill = if (state == IslandState.Resting || state == IslandState.Compact) {
        Color.Black
    } else {
        Color.Black.copy(alpha = appearance.opacityPercent.coerceIn(0, 100) / 100f)
    }

    // Expanded with a stack: the cards draw their own glass, so the capsule has no fill, edge or clip.
    val stackMode = state == IslandState.Expanded && stack.isNotEmpty()

    // Press scale to 0.96 with a spring back (Requirement 36.2).
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        if (pressed && state != IslandState.Hidden) PRESS_SCALE else 1f,
        AnimationPresets.spec<Float>(AnimStyle.Bouncy, speed, snapInstantly),
        label = "islandPress",
    )

    // Content fades and scales in once the size spring is more than half done (Requirement 36.3).
    val sizeProgress = remember { Animatable(1f) }
    LaunchedEffect(state, snapInstantly) {
        if (snapInstantly) {
            sizeProgress.snapTo(1f)
        } else {
            sizeProgress.snapTo(0f)
            val s = AnimationScale.spring(style, speed)
            sizeProgress.animateTo(1f, spring(dampingRatio = s.dampingRatio, stiffness = s.stiffness))
        }
    }
    val reveal = ((sizeProgress.value - 0.5f) / 0.5f).coerceIn(0f, 1f)
    val revealScale = REVEAL_MIN_SCALE + (1f - REVEAL_MIN_SCALE) * reveal

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        var capsule = Modifier
            .width(width.coerceAtLeast(0.dp))
            .height(height.coerceAtLeast(0.dp))
            .alpha(alpha)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                transformOrigin = TransformOrigin(0.5f, 0f)
            }
        if (appearance.outlineDp > 0 && !stackMode) {
            capsule = capsule.border(appearance.outlineDp.dp, Color.White, shape)
        }
        if (!stackMode) capsule = capsule.clip(shape).background(fill)
        capsule = capsule
            .pointerInput(Unit) {
                // Observe presses without consuming them.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    pressed = true
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                    pressed = false
                }
            }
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
        val bubbleSize = if (state == IslandState.Compact) height.coerceAtLeast(0.dp) else target.height
        if (secondary != null && state == IslandState.Compact) {
            SecondaryBubble(
                event = secondary,
                diameter = bubbleSize,
                offsetX = (width / 2 + BUBBLE_GAP + bubbleSize / 2) * (if (bubbleOnRight) 1f else -1f),
                alpha = alpha,
                snapInstantly = snapInstantly,
                onTap = {
                    // Same path as a tap on the pill (design, "Secondary bubble placement").
                    currentHapticPlayer?.onGesture(currentHaptics)
                    currentHandler(Gesture.Tap)
                },
                content = bubbleContent,
            )
        }
        Box(capsule) {
            Box(
                Modifier.graphicsLayer {
                    this.alpha = reveal
                    scaleX = revealScale
                    scaleY = revealScale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
            ) {
                if (stackMode) {
                    CardStack(stack, hiddenCount, style, speed, snapInstantly, onStackMeasured, stackCard)
                } else {
                    content(state)
                }
            }
            if (unlock.glyphVisible && (state == IslandState.Resting || state == IslandState.Compact)) {
                val glyphSize = (height * 0.55f).coerceIn(8.dp, 16.dp)
                LockGlyph(
                    shackleLiftDp = unlock.shackleLiftDp,
                    shackleAngle = unlock.shackleAngle,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                        .size(glyphSize)
                        .alpha(unlock.glyphAlpha),
                )
            }
        }
    }
}

/** Press scale of the pill (Requirement 36.2). */
private const val PRESS_SCALE = 0.96f

/** Content starts at this scale and grows to 1 while it fades in (Requirement 36.3). */
private const val REVEAL_MIN_SCALE = 0.92f

/** Gap between the pill and the Secondary_Bubble, and between stacked cards. */
private val BUBBLE_GAP = 6.dp
private val CARD_GAP = 8.dp

/** Initial scale of a card or bubble that enters. */
private const val ENTER_SCALE = 0.9f

/**
 * Circle with the pill's height as diameter, [offsetX] from the pill centre. A tap runs [onTap],
 * which the caller maps to the tap Gesture_Action (Requirement 34.7).
 */
@Composable
private fun SecondaryBubble(
    event: IslandEvent,
    diameter: Dp,
    offsetX: Dp,
    alpha: Float,
    snapInstantly: Boolean,
    onTap: () -> Unit,
    content: @Composable (IslandEvent) -> Unit,
) {
    val currentTap by rememberUpdatedState(onTap)
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = visible,
        modifier = Modifier.offset(x = offsetX),
        enter = if (snapInstantly) EnterTransition.None else fadeIn() + scaleIn(initialScale = ENTER_SCALE),
        exit = ExitTransition.None,
    ) {
        Box(
            Modifier
                .size(diameter)
                .alpha(alpha)
                .clip(CircleShape)
                .background(Color.Black)
                .pointerInput(Unit) { detectTapGestures { currentTap() } },
            contentAlignment = Alignment.Center,
        ) {
            content(event)
        }
    }
}

/** One card of the Expanded stack, kept composed while its exit animation runs. */
private class StackEntry(initial: IslandEvent, startVisible: Boolean) {
    val key: String = initial.key
    var event by mutableStateOf(initial)
    val visible = MutableTransitionState(startVisible).apply { targetState = true }
}

/** Merges [stack] into [entries]: updates kept entries, adds new ones, and starts the exit of the rest. */
private fun syncEntries(entries: MutableList<StackEntry>, stack: List<IslandEvent>) {
    val old = entries.toList()
    val byKey = old.associateBy { it.key }
    val result = stack.map { e ->
        byKey[e.key]?.also {
            it.event = e
            it.visible.targetState = true
        } ?: StackEntry(e, startVisible = false)
    }.toMutableList()
    val keys = stack.mapTo(HashSet()) { it.key }
    old.forEachIndexed { index, entry ->
        if (entry.key !in keys) {
            entry.visible.targetState = false
            result.add(index.coerceAtMost(result.size), entry)
        }
    }
    if (result.map { it.key } != old.map { it.key }) {
        entries.clear()
        entries.addAll(result)
    }
}

/**
 * Up to three glass cards in priority order (Requirement 34.1), a "+N more" label when events are
 * hidden (Requirement 34.2) and a vertical scroll when the stack is taller than the window, which
 * the controller caps at 60% of the screen (Requirement 34.5). The measured height goes to
 * [onStackMeasured]. Cards fade and scale in and out; the column resizes with a spring.
 */
@Composable
private fun CardStack(
    stack: List<IslandEvent>,
    hiddenCount: Int,
    style: AnimStyle,
    speed: Float,
    snapInstantly: Boolean,
    onStackMeasured: (Int) -> Unit,
    card: @Composable (IslandEvent) -> Unit,
) {
    val entries = remember {
        mutableStateListOf<StackEntry>().apply { stack.forEach { add(StackEntry(it, startVisible = true)) } }
    }
    LaunchedEffect(stack) { syncEntries(entries, stack) }
    val currentMeasured by rememberUpdatedState(onStackMeasured)
    val enter = if (snapInstantly) {
        EnterTransition.None
    } else {
        fadeIn(AnimationPresets.fade(speed, false)) +
            scaleIn(AnimationPresets.spec<Float>(style, speed, false), initialScale = ENTER_SCALE)
    }
    val exit = if (snapInstantly) {
        ExitTransition.None
    } else {
        fadeOut(AnimationPresets.fade(speed, false)) +
            scaleOut(AnimationPresets.spec<Float>(style, speed, false), targetScale = ENTER_SCALE)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
            Modifier
                .fillMaxWidth()
                .animateContentSize(AnimationPresets.spec<IntSize>(style, speed, snapInstantly))
                .onSizeChanged { currentMeasured(it.height) },
            verticalArrangement = Arrangement.spacedBy(CARD_GAP),
        ) {
            for (entry in entries) {
                key(entry.key) {
                    AnimatedVisibility(visibleState = entry.visible, enter = enter, exit = exit) {
                        Box(Modifier.fillMaxWidth().height(expandedCardHeightDp(entry.event.type).dp)) {
                            card(entry.event)
                        }
                    }
                    if (!entry.visible.currentState && !entry.visible.targetState) {
                        LaunchedEffect(entry) { entries.remove(entry) }
                    }
                }
            }
            if (hiddenCount > 0) {
                Text(
                    "+$hiddenCount more",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Base durations in ms of the Unlock_Animation steps, before dividing by the speed. */
private const val UNLOCK_LIFT_END_MS = 300f
private const val UNLOCK_WIDEN_START_MS = 200L
private const val UNLOCK_WIDEN_UP_MS = 150L
private const val UNLOCK_FADE_START_MS = 600f
private const val UNLOCK_TOTAL_MS = 900f
private const val UNLOCK_WIDEN_FACTOR = 1.3f
private const val SHACKLE_LIFT_DP = 2f
private const val SHACKLE_ANGLE_DEG = -25f

/** Derived values of the Unlock_Animation for one frame. */
internal class UnlockAnimationState(
    private val progress: State<Float>,
    private val widenFactor: State<Float>,
    private val shown: State<Boolean>,
) {
    /** Base-time position in 0..900 ms. */
    private val p: Float get() = progress.value
    private val liftT: Float get() = (p / UNLOCK_LIFT_END_MS).coerceIn(0f, 1f)

    val shackleLiftDp: Float get() = SHACKLE_LIFT_DP * liftT
    val shackleAngle: Float get() = SHACKLE_ANGLE_DEG * liftT
    val widen: Float get() = widenFactor.value
    val glyphAlpha: Float
        get() = 1f - ((p - UNLOCK_FADE_START_MS) / (UNLOCK_TOTAL_MS - UNLOCK_FADE_START_MS)).coerceIn(0f, 1f)
    val glyphVisible: Boolean get() = shown.value
}

/**
 * Drives the Unlock_Animation (Requirements 30.5, 30.7, 30.8). While [locked] the glyph shows
 * closed. A new [unlockToken] runs three steps once: shackle lift (0 to 300 ms), pill widens by
 * 30% and springs back (200 to 700 ms), glyph fades (600 to 900 ms). All times are divided by
 * [speed]. With system animations off the glyph just disappears on unlock.
 */
@Composable
internal fun rememberUnlockAnimation(
    locked: Boolean,
    unlockToken: Long,
    speed: Float,
    snapInstantly: Boolean,
): UnlockAnimationState {
    val progress = remember { Animatable(0f) }
    val widen = remember { Animatable(1f) }
    var shown by remember { mutableStateOf(locked) }
    var animating by remember { mutableStateOf(false) }
    val currentSpeed by rememberUpdatedState(speed)
    val firstToken = remember { unlockToken }

    // Declared before the locked effect so `animating` is set before that effect reads it.
    LaunchedEffect(unlockToken) {
        if (unlockToken == 0L || unlockToken == firstToken || snapInstantly) return@LaunchedEffect
        animating = true
        shown = true
        progress.snapTo(0f)
        widen.snapTo(1f)
        try {
            coroutineScope {
                launch {
                    progress.animateTo(
                        UNLOCK_TOTAL_MS,
                        tween(AnimationScale.scaledMs(UNLOCK_TOTAL_MS.toLong(), currentSpeed).toInt(), easing = LinearEasing),
                    )
                }
                launch {
                    delay(AnimationScale.scaledMs(UNLOCK_WIDEN_START_MS, currentSpeed))
                    widen.animateTo(
                        UNLOCK_WIDEN_FACTOR,
                        tween(AnimationScale.scaledMs(UNLOCK_WIDEN_UP_MS, currentSpeed).toInt()),
                    )
                    // Bouncy preset, 700 ms end mark.
                    val s = AnimationScale.spring(AnimStyle.Bouncy, currentSpeed)
                    widen.animateTo(1f, spring(dampingRatio = s.dampingRatio, stiffness = s.stiffness))
                }
            }
        } finally {
            widen.snapTo(1f)
            animating = false
            shown = false
        }
    }
    LaunchedEffect(locked) {
        if (locked) {
            progress.snapTo(0f)
            shown = true
        } else if (!animating) {
            shown = false
        }
    }

    return remember {
        UnlockAnimationState(progress.asState(), widen.asState(), derivedStateOf { shown })
    }
}

/**
 * Padlock drawn with two Canvas paths: the body and the shackle. [shackleLiftDp] raises the
 * shackle and [shackleAngle] rotates it in degrees around its right leg.
 */
@Composable
internal fun LockGlyph(
    shackleLiftDp: Float,
    shackleAngle: Float,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bodyTop = h * 0.45f
        val body = Path().apply {
            addRoundRect(
                RoundRect(
                    left = w * 0.1f, top = bodyTop, right = w * 0.9f, bottom = h * 0.98f,
                    cornerRadius = CornerRadius(w * 0.15f, w * 0.15f),
                ),
            )
        }
        val legL = w * 0.28f
        val legR = w * 0.72f
        val shackle = Path().apply {
            moveTo(legL, bodyTop)
            lineTo(legL, h * 0.30f)
            arcTo(Rect(legL, h * 0.02f, legR, h * 0.58f), 180f, 180f, false)
            lineTo(legR, bodyTop)
        }
        drawPath(body, color)
        val lift = shackleLiftDp.dp.toPx()
        translate(top = -lift) {
            rotate(shackleAngle, pivot = Offset(legR, bodyTop)) {
                drawPath(shackle, color, style = Stroke(width = w * 0.12f, cap = StrokeCap.Round))
            }
        }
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
