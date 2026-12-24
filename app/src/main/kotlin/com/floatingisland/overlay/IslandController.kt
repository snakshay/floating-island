package com.floatingisland.overlay

import android.app.Notification
import android.content.Context
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.floatingisland.AppGraph
import com.floatingisland.IslandNotificationListener
import com.floatingisland.core.Appearance
import com.floatingisland.core.AppearanceLimits
import com.floatingisland.core.AnimationScale
import com.floatingisland.core.CardType
import com.floatingisland.core.Gesture
import com.floatingisland.core.GestureDispatcher
import com.floatingisland.core.HapticSettings
import com.floatingisland.core.HideReason
import com.floatingisland.core.IntRect
import com.floatingisland.core.IslandEvent
import com.floatingisland.core.IslandState
import com.floatingisland.core.MachineInput
import com.floatingisland.core.MachineState
import com.floatingisland.core.RouterAction
import com.floatingisland.core.RouterConfig
import com.floatingisland.core.RouterState
import com.floatingisland.core.Settings
import com.floatingisland.core.forOrientation
import com.floatingisland.core.reduce
import com.floatingisland.overlay.cards.CallButton
import com.floatingisland.overlay.cards.CardCallbacks
import com.floatingisland.overlay.cards.ExpandedStackCard
import com.floatingisland.overlay.cards.IslandCards
import com.floatingisland.overlay.cards.SecondaryBubbleIcon
import com.floatingisland.overlay.cards.expandedCardHeightDp
import com.floatingisland.overlay.quick.QuickControls
import com.floatingisland.overlay.quick.QuickControlsPanel
import com.floatingisland.sources.MediaSessionSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The controller loop (design: `OverlayController` responsibilities). It combines [Settings],
 * [RouterState] and [MachineState], drives the Compose content and resizes the window.
 *
 * Flow of one change:
 * 1. A `RouterAction` from `IslandHub.actions` (or an expiry `Tick`) updates the router.
 * 2. When the displayed event changes, `EventSelected` goes to the machine (Requirement 2.2),
 *    followed by `Expand` if the event has `startExpanded` (Requirements 4.7, 4.8: the listener
 *    sets it from the notification style; incoming calls set it too). When nothing is
 *    displayed any more, `EventEndedQueueEmpty` goes to the machine (Requirement 2.6).
 * 3. Hide reasons from [HideReasonDetector] are diffed into `HideAdded` / `HideRemoved`.
 * 4. After every change the UI model is rebuilt, the window is resized and the two timers are
 *    re-armed: one expiry `delay` from `nextExpiryMs()` (Requirement 4.9) and one auto-collapse
 *    `delay` while Expanded (Requirements 2.5, 19.4).
 *
 * The window stays attached while Hidden, because fullscreen detection needs insets from it.
 * While Hidden the capsule is fully transparent and ignores gestures, but the window keeps its
 * Resting bounds, so it still takes touches over that small area at the top.
 *
 * Quick controls with no event: the machine only allows Resting to Compact through
 * `EventSelected`, so opening the panel from Resting sends `EventSelected` then `Expand` and
 * leaves the displayed event null. The panel closes whenever the island leaves Expanded, and
 * the machine then returns to Resting if no event is displayed.
 *
 * Threading: [start], [stop] and every callback run on the main thread. The service owns the
 * event sources and starts them after [start] so no hub action is missed.
 *
 * @param mediaSource the service-owned media source, used for transport callbacks.
 * @param onOverlayPermissionLost the service stops itself and clears the master toggle. The
 *   controller has already stopped when this runs.
 * @param launchPackage package for the launch-app gesture. Null for now.
 */
class IslandController(
    private val context: Context,
    private val graph: AppGraph,
    private val mediaSource: MediaSessionSource,
    private val onOverlayPermissionLost: () -> Unit,
    launchPackage: () -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val density = context.resources.displayMetrics.density

    private val overlay = OverlayController(
        context = context,
        onOverlayPermissionLost = {
            stop()
            onOverlayPermissionLost()
        },
        onOutsideTouch = ::onOutsideTouch,
        onLayoutInputsChanged = { relayout() },
    )

    private val appHost = AppOverlayHost(context)

    private val gestureActions = GestureActions(
        context = context,
        launchPackage = launchPackage,
        onExpand = ::onExpandGesture,
        onDismiss = ::onDismissGesture,
        onQuickControls = ::onQuickControlsGesture,
    )
    private val quickControls = QuickControls(context, gestureActions)

    private var scope: CoroutineScope? = null

    /** Created on [start]. The service reads `screenOn` from it. */
    var hideReasons: HideReasonDetector? = null
        private set

    // ---- State ---------------------------------------------------------------------------

    private var settings: Settings = Settings()
    private var router = RouterState()
    private var machine = MachineState()
    private var helperConnected = false
    private var foregroundPackage: String? = null
    private var config = buildConfig()
    private var stackSignature: List<String> = emptyList()
    private var measuredStackPx = 0
    private var measuredSignature: List<String>? = null
    private val _chargingVisible = MutableStateFlow(false)

    /**
     * True while a Charging card is on screen (Compact or Expanded). `ChargingSource` polls the
     * charge current only while this is true (Requirements 31.2, 25.2).
     */
    val chargingVisible: StateFlow<Boolean> = _chargingVisible
    private var lastDisplayedKey: String? = null
    private var previousReasons: Set<HideReason> = emptySet()
    private var quickOpen = false
    private var focusRequested = false
    private var keyguardLocked = false
    private var unlockToken = 0L

    private var baseRect: IntRect? = null
    private var baseKey: Pair<IntRect, com.floatingisland.core.IntSize>? = null
    private var windowRect: IntRect? = null

    private var expiryJob: Job? = null
    private var autoCollapseJob: Job? = null
    private var shrinkJob: Job? = null

    /** What the Compose content shows. Snapshot state, so writes recompose the overlay. */
    private data class UiModel(
        val state: IslandState = IslandState.Resting,
        val event: IslandEvent? = null,
        /** Up to [STACK_LIMIT] visible events in priority order; first equals [event] (Requirement 34.1). */
        val stack: List<IslandEvent> = emptyList(),
        /** Visible events beyond the stack (Requirement 34.2). */
        val hiddenCount: Int = 0,
        /** stack[1] while Compact, drawn as the secondary bubble (Requirement 34.7). */
        val secondary: IslandEvent? = null,
        /** The bubble sits to the right of the pill when true, else to the left. */
        val bubbleOnRight: Boolean = true,
        val appearance: Appearance = Appearance(),
        val haptics: HapticSettings = HapticSettings(),
        val keyguard: Boolean = false,
        /** Keyguard is locked and the island is allowed on the lock screen: show the lock glyph. */
        val locked: Boolean = false,
        /** Changes on every unlock when `unlockAnimation` is on; 0 means none yet. */
        val unlockToken: Long = 0L,
        val quickOpen: Boolean = false,
        val sizes: Map<IslandState, DpSize> = emptyMap(),
    )

    private var ui by mutableStateOf(UiModel())

    private val callbacks = CardCallbacks(
        onOpenContent = { key -> interacted(); graph.notificationActions.openContent(key) },
        onAction = { key, index -> interacted(); graph.notificationActions.sendAction(key, index) },
        onReply = { key, index, text -> interacted(); graph.notificationActions.reply(key, index, text) },
        onDismiss = { key -> interacted(); graph.notificationActions.dismiss(key) },
        onRequestFocus = { enabled ->
            focusRequested = enabled
            overlay.setFocusable(enabled)
            interacted()
        },
        onCallAction = { key, button -> interacted(); onCallAction(key, button) },
        onPlayPause = { interacted(); mediaSource.playPause() },
        onNext = { interacted(); mediaSource.next() },
        onPrevious = { interacted(); mediaSource.previous() },
        onSeekTo = { ms -> interacted(); mediaSource.seekTo(ms) },
    )

    val isStarted: Boolean get() = scope != null

    // ---- Lifecycle -----------------------------------------------------------------------

    fun start() {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s

        router = RouterState()
        machine = MachineState()
        lastDisplayedKey = null
        previousReasons = emptySet()
        quickOpen = false
        focusRequested = false
        baseRect = null
        baseKey = null
        windowRect = null

        val detector = HideReasonDetector(
            context = context,
            scope = s,
            settings = graph.settings.settings,
            statusBarVisible = overlay.statusBarVisible,
        )
        hideReasons = detector
        detector.start()
        gestureActions.start()

        s.launch {
            com.floatingisland.IslandAccessibilityService.connected.collect { connected ->
                val target = if (connected) AccessibilityOverlayHost.createOrNull() else null
                overlay.switchHost(target ?: appHost)
            }
        }

        overlay.setContent {
            val m = ui
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                IslandOverlay(
                    state = m.state,
                    appearance = m.appearance,
                    sizeFor = { st -> m.sizes[st] ?: DpSize(0.dp, 0.dp) },
                    onGesture = ::onGesture,
                    haptics = graph.haptics,
                    hapticSettings = m.haptics,
                    locked = m.locked,
                    unlockToken = m.unlockToken,
                    stack = if (m.quickOpen) emptyList() else m.stack,
                    hiddenCount = m.hiddenCount,
                    secondary = m.secondary,
                    bubbleOnRight = m.bubbleOnRight,
                    onStackMeasured = ::onStackMeasured,
                    stackCard = { e -> ExpandedStackCard(e, m.appearance, m.keyguard, callbacks) },
                    bubbleContent = { e -> SecondaryBubbleIcon(e) },
                ) { st ->
                    if (st == IslandState.Expanded && m.quickOpen) {
                        QuickControlsPanel(quickControls)
                    } else {
                        IslandCards(m.event, st, m.appearance, m.keyguard, callbacks)
                    }
                }
            }
        }

        // The hub has no replay, so collect it first. Defaults apply until settings arrive.
        s.launch { graph.hub.actions.collect { applyRouter(it) } }
        s.launch { detector.reasons.collect { onReasons(it) } }
        s.launch {
            detector.keyguardLocked.collect {
                keyguardLocked = it
                updateUi()
            }
        }
        s.launch {
            detector.unlocks.collect { token ->
                // Token 0 is reserved for "none", so bump a zero timestamp.
                if (settings.unlockAnimation) {
                    unlockToken = token.coerceAtLeast(1L)
                    updateUi()
                }
            }
        }
        s.launch { graph.settings.settings.collect { applySettings(it) } }
        s.launch {
            com.floatingisland.IslandAccessibilityService.connected.collect {
                helperConnected = it
                onSuppressionInputsChanged()
            }
        }
        s.launch {
            com.floatingisland.IslandAccessibilityService.foregroundPackage.collect {
                foregroundPackage = it
                onSuppressionInputsChanged()
            }
        }
    }

    /** Cancels all work and removes the window. Safe to call twice. */
    fun stop() {
        val s = scope ?: return
        scope = null
        s.cancel()
        expiryJob = null
        autoCollapseJob = null
        shrinkJob = null
        hideReasons?.stop()
        hideReasons = null
        _chargingVisible.value = false
        stackSignature = emptyList()
        measuredStackPx = 0
        measuredSignature = null
        gestureActions.stop()
        if (focusRequested) overlay.setFocusable(false)
        focusRequested = false
        overlay.hide()
        windowRect = null
        baseRect = null
        baseKey = null
    }

    // ---- Settings ------------------------------------------------------------------------

    private fun applySettings(raw: Settings) {
        if (scope == null) return
        settings = AppearanceLimits.coerce(raw)
        config = buildConfig()

        // Requirement 3.7 also applies to events already queued when a card type is disabled.
        for (e in router.active.values.filter { it.type !in config.enabled }) {
            router = reduce(router, RouterAction.End(e.key), config)
        }

        if (!overlay.isShown) {
            baseRect = null
            baseKey = null
            computeBase()
            overlay.show(rectFor(IslandState.Resting, false))
            if (scope == null) return // Permission lost during show().
            windowRect = rectFor(IslandState.Resting, false)
        }
        relayout(force = true)
        afterRouter()
        rearmAutoCollapse()
    }

    /** Suppression applies only with the helper connected and `hideWhileAppOpen` on (Requirements 35.2 to 35.4). */
    private fun buildConfig() = RouterConfig(
        cardOrder = settings.cards.order,
        enabled = settings.cards.enabled,
        suppressedPackage = if (settings.hideWhileAppOpen && helperConnected) foregroundPackage else null,
    )

    private fun onSuppressionInputsChanged() {
        if (scope == null) return
        val next = buildConfig()
        if (next == config) return
        config = next
        afterRouter()
    }

    /** Suppression applies only with the helper connected and `hideWhileAppOpen` on (Requirements 35.2 to 35.4). */
    private fun buildConfig() = RouterConfig(
        cardOrder = settings.cards.order,
        enabled = settings.cards.enabled,
        suppressedPackage = if (settings.hideWhileAppOpen && helperConnected) foregroundPackage else null,
    )

    private fun onSuppressionInputsChanged() {
        if (scope == null) return
        val next = buildConfig()
        if (next == config) return
        config = next
        afterRouter()
    }

    /** Recomputes the base rectangle. Window bounds follow within one frame (Requirement 1.4). */
    private fun relayout(force: Boolean = false) {
        if (scope == null || !overlay.isShown) return
        val changed = computeBase()
        if (!changed && !force) return
        updateUi()
        applyWindow(immediate = true)
    }

    /** Returns true when the base rectangle or the screen size changed. */
    private fun computeBase(): Boolean {
        val screen = overlay.screenSize()
        val layout = settings.forOrientation(overlay.orientation())
        val base = overlay.computeBounds(layout)
        val key = base to screen
        val changed = key != baseKey
        baseRect = base
        baseKey = key
        return changed
    }

    // ---- Router --------------------------------------------------------------------------

    private fun applyRouter(action: RouterAction) {
        if (scope == null) return
        router = reduce(router, action, config)
        afterRouter()
    }

    private fun afterRouter() {
        rearmExpiry()
        val displayed = router.displayed(config)
        if (displayed?.key != lastDisplayedKey) {
            lastDisplayedKey = displayed?.key
            if (displayed == null) {
                if (!quickOpen) dispatch(MachineInput.EventEndedQueueEmpty)
            } else {
                dispatch(MachineInput.EventSelected)
                if (displayed.startExpanded) dispatch(MachineInput.Expand)
            }
        }
        updateUi()
        val sig = router.stack(config, STACK_LIMIT).map { it.key }
        if (sig != stackSignature) {
            stackSignature = sig
            applyWindow(immediate = false)
        }
    }

    /**
     * Compose reports the measured height in px of the Expanded stack (cards and gaps). It
     * replaces the fixed height table for the current stack and is capped at 60% of the screen.
     */
    fun onStackMeasured(px: Int) {
        if (scope == null || px <= 0) return
        val sig = router.stack(config, STACK_LIMIT).map { it.key }
        if (px == measuredStackPx && sig == measuredSignature) return
        measuredStackPx = px
        measuredSignature = sig
        updateUi()
        applyWindow(immediate = false)
    }

    /** One `delay` until the earliest expiry, re-armed after every router change (design). */
    private fun rearmExpiry() {
        expiryJob?.cancel()
        expiryJob = null
        val at = router.nextExpiryMs() ?: return
        expiryJob = scope?.launch {
            delay((at - clock()).coerceAtLeast(1L))
            applyRouter(RouterAction.Tick(clock()))
        }
    }

    // ---- Machine -------------------------------------------------------------------------

    private fun dispatch(input: MachineInput) {
        if (scope == null) return
        val next = reduce(machine, input)
        if (next == machine) return
        machine = next
        afterMachine()
    }

    private fun afterMachine() {
        if (machine.underlying != IslandState.Expanded) {
            if (focusRequested) {
                focusRequested = false
                overlay.setFocusable(false)
            }
            if (quickOpen) {
                quickOpen = false
                if (machine.underlying == IslandState.Compact && router.displayed(config) == null) {
                    dispatch(MachineInput.EventEndedQueueEmpty)
                }
            }
        }
        updateUi()
        applyWindow(immediate = false)
        rearmAutoCollapse()
    }

    private fun onReasons(now: Set<HideReason>) {
        val before = previousReasons
        previousReasons = now
        (now - before).forEach { dispatch(MachineInput.HideAdded(it)) }
        (before - now).forEach { dispatch(MachineInput.HideRemoved(it)) }
    }

    private fun onOutsideTouch() {
        if (machine.underlying == IslandState.Expanded && machine.hide.isEmpty()) {
            dispatch(MachineInput.Collapse)
        }
    }

    /** Re-arms the auto-collapse delay. It runs only while the island is visibly Expanded. */
    private fun rearmAutoCollapse() {
        autoCollapseJob?.cancel()
        autoCollapseJob = null
        val a = settings.appearance
        if (!a.autoCollapse || machine.effective != IslandState.Expanded) return
        val ms = a.autoCollapseSec * 1000L
        autoCollapseJob = scope?.launch {
            delay(ms)
            // Do not collapse under a reply field the user is typing in.
            if (focusRequested) rearmAutoCollapse() else dispatch(MachineInput.AutoCollapse)
        }
    }

    /** Any user interaction restarts the auto-collapse delay (Requirement 2.5, "without interaction"). */
    private fun interacted() = rearmAutoCollapse()

    // ---- Gestures ------------------------------------------------------------------------

    private fun onGesture(gesture: Gesture) {
        interacted()
        gestureActions.perform(GestureDispatcher.actionFor(settings.gestures, gesture))
    }

    private fun onExpandGesture() {
        if (quickOpen) {
            // Back from the quick controls to the event card.
            quickOpen = false
            updateUi()
            applyWindow(immediate = false)
            return
        }
        dispatch(MachineInput.Expand)
    }

    private fun onDismissGesture() {
        val key = router.displayed(config)?.key ?: return
        applyRouter(RouterAction.End(key))
    }

    private fun onQuickControlsGesture() {
        if (machine.effective == IslandState.Hidden) return
        quickControls.refresh()
        if (machine.underlying == IslandState.Resting) dispatch(MachineInput.EventSelected)
        if (machine.underlying == IslandState.Compact) dispatch(MachineInput.Expand)
        if (machine.underlying == IslandState.Expanded) {
            quickOpen = true
            updateUi()
            applyWindow(immediate = false)
        }
    }

    // ---- Call buttons --------------------------------------------------------------------

    /**
     * Maps a Call card button to a notification action index, then sends it like any action.
     *
     * Heuristic, in order:
     * 1. Match the action title (case-insensitive, English keywords). Answer: "answer",
     *    "accept", "pick up". Decline: "decline", "reject", "ignore". Hang up: "hang up",
     *    "hangup", "end call", "disconnect".
     * 2. Otherwise use `Notification.CallStyle` order, which lists decline first and answer
     *    second for an incoming call and only the hang-up action for an ongoing call.
     *    Decline and HangUp use index 0. Answer uses index 1, and does nothing when the
     *    notification has a single action.
     * Android has no semantic action constant for answer or decline, so titles and order are
     * all there is. A missing notification ends the event inside the bridge.
     */
    private fun onCallAction(eventKey: String, button: CallButton) {
        val sbn = IslandNotificationListener.find(IslandNotificationListener.sbnKeyOf(eventKey))
        val actions = sbn?.notification?.actions
        val index = if (actions.isNullOrEmpty()) 0 else callActionIndex(actions, button)
        if (index != null) graph.notificationActions.sendAction(eventKey, index)
    }

    private fun callActionIndex(actions: Array<Notification.Action>, button: CallButton): Int? {
        val keywords = when (button) {
            CallButton.Answer -> listOf("answer", "accept", "pick up")
            CallButton.Decline -> listOf("decline", "reject", "ignore")
            CallButton.HangUp -> listOf("hang up", "hangup", "end call", "disconnect")
        }
        val byTitle = actions.indexOfFirst { a ->
            val t = a.title?.toString()?.lowercase().orEmpty()
            keywords.any { it in t }
        }
        if (byTitle >= 0) return byTitle
        return when (button) {
            CallButton.Decline, CallButton.HangUp -> 0
            CallButton.Answer -> if (actions.size >= 2) 1 else null
        }
    }

    // ---- UI model and window -------------------------------------------------------------

    private fun updateUi() {
        if (scope == null) return
        val stack = router.stack(config, STACK_LIMIT)
        val effective = machine.effective
        _chargingVisible.value = (effective == IslandState.Compact || effective == IslandState.Expanded) &&
            stack.any { it.type == CardType.Charging }
        ui = UiModel(
            state = effective,
            event = router.displayed(config),
            stack = stack,
            hiddenCount = router.hiddenCount(config, STACK_LIMIT),
            secondary = if (effective == IslandState.Compact) stack.getOrNull(1) else null,
            bubbleOnRight = bubbleOnRight(),
            appearance = settings.appearance,
            haptics = settings.haptics,
            keyguard = keyguardLocked,
            locked = keyguardLocked && settings.showOnLockScreen,
            unlockToken = unlockToken,
            quickOpen = quickOpen,
            sizes = IslandState.entries.associateWith { st ->
                val r = rectFor(st, quickOpen)
                DpSize((r.width / density).dp, (r.height / density).dp)
            },
        )
    }

    /**
     * Window rectangle for [state]. Resting and Hidden use the base rectangle. Compact and
     * Expanded are centred on it, anchored at its top, and clamped to the screen.
     */
    private fun rectFor(state: IslandState, quick: Boolean): IntRect {
        val base = baseRect ?: return IntRect(0, 0, 1, 1)
        if (state == IslandState.Resting || state == IslandState.Hidden) return base
        val screen = overlay.screenSize()
        val margin = (SCREEN_MARGIN_DP * density).toInt()
        val maxW = (screen.width - 2 * margin).coerceAtLeast(1)
        val stack = router.stack(config, STACK_LIMIT)
        val wDp: Int
        val hPx: Int
        when {
            state == IslandState.Compact -> {
                // Pill, a 6 dp gap and the bubble. The window stays symmetric about the pill, which is
                // centred in it, so the bubble side (see bubbleOnRight) has room.
                val bubble = if (stack.size >= 2) 2 * (BUBBLE_GAP_DP + BUBBLE_SIZE_DP) else 0
                wDp = COMPACT_WIDTH_DP + bubble
                hPx = (COMPACT_HEIGHT_DP * density).toInt()
            }
            quick || stack.isEmpty() -> {
                wDp = minOf(EXPANDED_WIDTH_DP, STACK_MAX_WIDTH_DP)
                hPx = ((if (quick) QUICK_HEIGHT_DP else EXPANDED_HEIGHT_DP) * density).toInt()
            }
            else -> {
                wDp = minOf(EXPANDED_WIDTH_DP, STACK_MAX_WIDTH_DP)
                val table = ((stack.sumOf { expandedHeightDp(it.type) } + (stack.size - 1) * STACK_GAP_DP) * density).toInt()
                val measured = if (measuredSignature == stack.map { it.key }) measuredStackPx else 0
                hPx = (if (measured > 0) measured else table).coerceAtMost((screen.height * STACK_MAX_FRACTION).toInt())
            }
        }
        val w = maxOf(base.width, (wDp * density).toInt()).coerceAtMost(maxOf(maxW, base.width))
        val h = maxOf(base.height, hPx).coerceAtMost(screen.height.coerceAtLeast(1))
        val cx = (base.left + base.right) / 2
        val left = (cx - w / 2).coerceIn(0, (screen.width - w).coerceAtLeast(0))
        val top = base.top.coerceIn(0, (screen.height - h).coerceAtLeast(0))
        return IntRect(left, top, left + w, top + h)
    }

    private fun expandedHeightDp(type: CardType): Int = expandedCardHeightDp(type)

    /** The bubble goes on the side of the pill with more room (Requirement 34.7). */
    private fun bubbleOnRight(): Boolean {
        val base = baseRect ?: return true
        val screen = overlay.screenSize()
        val cx = (base.left + base.right) / 2
        return screen.width - cx >= cx
    }

    /**
     * Grows the window before the capsule animates and shrinks it after the animation ends
     * (design). While shrinking, the window first covers both the old and the new rectangle.
     * [immediate] skips that, for position and size settings.
     */
    private fun applyWindow(immediate: Boolean) {
        if (scope == null || !overlay.isShown) return
        val target = rectFor(machine.effective, quickOpen)
        shrinkJob?.cancel()
        shrinkJob = null
        val current = windowRect
        if (immediate || current == null) {
            setWindow(target)
            return
        }
        val union = IntRect(
            minOf(current.left, target.left), minOf(current.top, target.top),
            maxOf(current.right, target.right), maxOf(current.bottom, target.bottom),
        )
        setWindow(union)
        if (union != target) {
            val wait = AnimationScale.scaledMs(SHRINK_DELAY_BASE_MS, settings.appearance.animSpeed)
            shrinkJob = scope?.launch {
                delay(wait)
                setWindow(rectFor(machine.effective, quickOpen))
            }
        }
    }

    private fun setWindow(rect: IntRect) {
        windowRect = rect
        overlay.updateBounds(rect)
    }

    private companion object {
        const val COMPACT_WIDTH_DP = 220
        const val COMPACT_HEIGHT_DP = 40
        const val EXPANDED_WIDTH_DP = 360
        const val EXPANDED_HEIGHT_DP = 180
        const val QUICK_HEIGHT_DP = 260
        const val STACK_LIMIT = 3
        const val STACK_GAP_DP = 8
        const val STACK_MAX_WIDTH_DP = 420
        const val STACK_MAX_FRACTION = 0.6f
        const val BUBBLE_GAP_DP = 6
        const val BUBBLE_SIZE_DP = 40
        const val SCREEN_MARGIN_DP = 12

        /** Covers the longest spring settle time at speed 1x. */
        const val SHRINK_DELAY_BASE_MS = 500L
    }
}
