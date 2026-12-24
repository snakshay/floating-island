package com.floatingisland.overlay

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.floatingisland.IslandAccessibilityService
import com.floatingisland.core.HideReason
import com.floatingisland.core.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Computes the set of [HideReason]s that currently apply (Requirements 2.7, 2.8, 21.1).
 * The controller loop diffs [reasons] and sends `HideAdded` / `HideRemoved` to the state machine.
 *
 * - LockScreen: keyguard is locked and `showOnLockScreen` is off (21.1).
 * - ExcludedApp: the accessibility foreground package is in `excludedApps` (2.8). Without the
 *   Accessibility_Helper the package is null and this reason never applies.
 * - Fullscreen: the overlay's window insets report a hidden status bar (2.7). Fallback when the
 *   device never delivers insets to overlay windows ([statusBarVisible] stays null): Fullscreen
 *   is not reported, and only the accessibility-based ExcludedApp reason works. This needs a
 *   device test (design, Risks 3).
 *
 * [screenOn] lets the service pause animation and timer ticks while the screen is off (21.3).
 * Call [start] and [stop] from the main thread.
 *
 * @param settings the settings flow (only `showOnLockScreen` and `excludedApps` are read).
 * @param statusBarVisible `OverlayController.statusBarVisible`.
 * @param foregroundPackage defaults to the accessibility service's foreground package flow.
 */
class HideReasonDetector(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: Flow<Settings>,
    private val statusBarVisible: StateFlow<Boolean?>,
    private val foregroundPackage: StateFlow<String?> = IslandAccessibilityService.foregroundPackage,
) {
    private val appContext = context.applicationContext
    private val keyguardManager = appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager

    private val _keyguardLocked = MutableStateFlow(false)
    private val _screenOn = MutableStateFlow(true)
    private val _reasons = MutableStateFlow<Set<HideReason>>(emptySet())

    /** Current hide reasons. */
    val reasons: StateFlow<Set<HideReason>> = _reasons.asStateFlow()

    /** True while the keyguard is locked. The controller uses it to redact private content (21.2). */
    val keyguardLocked: StateFlow<Boolean> = _keyguardLocked.asStateFlow()

    /** False while the screen is off (Requirement 21.3). */
    val screenOn: StateFlow<Boolean> = _screenOn.asStateFlow()

    private val _unlocks = MutableSharedFlow<Long>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits `SystemClock.elapsedRealtime()` on every `ACTION_USER_PRESENT` (the user unlocked). */
    val unlocks: SharedFlow<Long> = _unlocks.asSharedFlow()

    private var job: Job? = null
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> _screenOn.value = false
                Intent.ACTION_SCREEN_ON -> _screenOn.value = true
            }
            // Screen on/off and unlock all can change the keyguard state.
            _keyguardLocked.value = keyguardManager.isKeyguardLocked
            if (intent?.action == Intent.ACTION_USER_PRESENT) {
                _unlocks.tryEmit(SystemClock.elapsedRealtime())
            }
        }
    }

    fun start() {
        if (job != null) return
        _screenOn.value = powerManager.isInteractive
        _keyguardLocked.value = keyguardManager.isKeyguardLocked
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        appContext.registerReceiver(receiver, filter)
        registered = true

        job = scope.launch {
            combine(
                settings,
                _keyguardLocked,
                statusBarVisible,
                foregroundPackage,
            ) { s, locked, barVisible, pkg ->
                buildSet {
                    if (locked && !s.showOnLockScreen) add(HideReason.LockScreen)
                    if (barVisible == false) add(HideReason.Fullscreen)
                    if (pkg != null && pkg in s.excludedApps) add(HideReason.ExcludedApp)
                }
            }.distinctUntilChanged().collect { _reasons.value = it }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        if (registered) {
            registered = false
            try {
                appContext.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered.
            }
        }
        _reasons.value = emptySet()
    }
}
