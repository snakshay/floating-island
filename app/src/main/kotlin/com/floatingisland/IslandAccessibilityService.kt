package com.floatingisland

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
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
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        _foregroundPackage.value = pkg
    }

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

        /** Returns false when the service is not enabled or the system rejected the action. */
        fun screenshot(): Boolean = instance?.takeScreenshot() ?: false
    }
}
