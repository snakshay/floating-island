package com.floatingisland

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.floatingisland.core.ForegroundFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional helper, off until the user enables it in system settings (15.6, 2.8).
 * Only provides the screenshot global action and foreground-package events.
 * Window content is never read: the config sets canRetrieveWindowContent to false.
 */
class IslandAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Any exception here kills the process and Android marks the service as malfunctioning.
        try {
            handleEvent(event)
        } catch (e: RuntimeException) {
            android.util.Log.w("FloatingIsland", "Accessibility event failed", e)
        }
    }

    private fun handleEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (!ForegroundFilter.accept(pkg, packageName, enabledInputMethodPackages())) return
        // Debounce so toasts and the shade do not flicker the stack (Requirement 35.7).
        handler.removeCallbacks(publish)
        pending = pkg
        handler.postDelayed(publish, FOREGROUND_DEBOUNCE_MS)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var pending: String? = null
    private val publish = Runnable { pending?.let { _foregroundPackage.value = it } }

    private fun enabledInputMethodPackages(): Set<String> {
        val flat = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_INPUT_METHODS)
            ?: return emptySet()
        return flat.split(':').map { it.substringBefore('/') }.filter { it.isNotEmpty() }.toSet()
    }

    /** The service's window manager, used for `TYPE_ACCESSIBILITY_OVERLAY` windows. */
    fun windowManagerOrNull(): WindowManager? =
        getSystemService(WINDOW_SERVICE) as? WindowManager

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        clear()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clear()
        super.onDestroy()
    }

    private fun clear() {
        handler.removeCallbacks(publish)
        pending = null
        if (instance === this) instance = null
        _connected.value = false
        _foregroundPackage.value = null
    }

    /** Takes a screenshot through the system action (API 28+, minSdk is 29). */
    fun takeScreenshot(): Boolean = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)

    companion object {
        @Volatile
        private var instance: IslandAccessibilityService? = null

        private val _connected = MutableStateFlow(false)
        private val _foregroundPackage = MutableStateFlow<String?>(null)

        /** True while the service is enabled and connected. */
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        /** Package of the latest window that came to the foreground, or null when the service is off. */
        val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()

        fun isEnabled(): Boolean = instance != null

        /** The connected service, used as the context for accessibility overlay windows. */
        fun instanceOrNull(): IslandAccessibilityService? = instance

        private const val FOREGROUND_DEBOUNCE_MS = 250L

        /** Window manager of the connected service, or null when the helper is off. */
        fun windowManagerOrNull(): WindowManager? = instance?.windowManagerOrNull()

        /** Returns false when the service is not enabled or the system rejected the action. */
        fun screenshot(): Boolean = instance?.takeScreenshot() ?: false
    }
}
