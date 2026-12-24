package com.floatingisland.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.floatingisland.IslandAccessibilityService
import com.floatingisland.core.DisplayOrientation
import com.floatingisland.core.IntRect
import com.floatingisland.core.IntSize
import com.floatingisland.core.IslandLayout
import com.floatingisland.core.LayoutSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the overlay window is added: a window manager and the window type that goes with it. */
interface OverlayHost {
    /** Context the window's views are created with. It must own [windowManager]. */
    val context: Context
    val windowManager: WindowManager
    val windowType: Int
}

/** Default host: the service context and `TYPE_APPLICATION_OVERLAY`. */
class AppOverlayHost(override val context: Context) : OverlayHost {
    override val windowManager: WindowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    override val windowType: Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
}

/**
 * The connected Accessibility_Helper with `TYPE_ACCESSIBILITY_OVERLAY`. That layer sits above the
 * status bar icons and the keyguard. Views are created with the service's own context, as the
 * window token belongs to it.
 */
class AccessibilityOverlayHost private constructor(
    override val context: Context,
    override val windowManager: WindowManager,
) : OverlayHost {
    override val windowType: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY

    companion object {
        /** Null when the helper is not connected. */
        fun createOrNull(): AccessibilityOverlayHost? {
            val service = IslandAccessibilityService.instanceOrNull() ?: return null
            val wm = service.windowManagerOrNull() ?: return null
            return AccessibilityOverlayHost(service, wm)
        }
    }
}

/** Which window layer the island currently uses. Read by the Home screen status card. */
enum class OverlayLayer { None, App, Accessibility }

/**
 * Owns the overlay window: adds, updates and removes a `ComposeView` hosted in a
 * `TYPE_APPLICATION_OVERLAY` window. It holds no island state. The controller loop (task 9.5)
 * decides the bounds and calls [show] / [updateBounds] / [hide]. All methods must be called
 * on the main thread.
 *
 * @param context the service context that owns the window.
 * @param onOverlayPermissionLost called once when the system rejects the window because the
 *   overlay permission is gone. The caller stops the service and clears the master toggle
 *   (design, Error Handling). The controller has already dropped its view when this runs.
 * @param onOutsideTouch called for a touch that lands outside the window (Requirement 2.4).
 *   The caller sends `Collapse` when the island is Expanded.
 * @param onLayoutInputsChanged called when the cutout may have changed after the window was
 *   attached (API 29 reports it only through window insets). The caller recomputes bounds.
 */
class OverlayController(
    private val context: Context,
    private val onOverlayPermissionLost: () -> Unit,
    private val onOutsideTouch: () -> Unit,
    private val onLayoutInputsChanged: () -> Unit = {},
) {
    private var host: OverlayHost = AppOverlayHost(context)
    private val windowManager: WindowManager get() = host.windowManager

    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var root: OverlayRoot? = null
    private var composeView: ComposeView? = null
    private var params: WindowManager.LayoutParams? = null
    private var focusable = false

    /**
     * Hook for task 9.2. Set it before [show]; the `IslandOverlay` composable goes here.
     * Setting it while the window is shown replaces the content.
     */
    private var content: @Composable () -> Unit = {}

    val isShown: Boolean get() = root != null

    private val _statusBarVisible = MutableStateFlow<Boolean?>(null)

    /**
     * Whether the status bar is visible, read from the overlay's window insets (design, Risks 3).
     * Null until the first insets arrive. It keeps the last value when the window is removed, so
     * the controller loop should keep the window attached (invisible) while the island is Hidden;
     * a removed window gets no updates.
     */
    val statusBarVisible: StateFlow<Boolean?> = _statusBarVisible.asStateFlow()

    fun setContent(content: @Composable () -> Unit) {
        this.content = content
        composeView?.setContent(content)
    }

    // ---- Layout inputs -------------------------------------------------------------------

    /** Full screen size in pixels, including system bars and the cutout. */
    fun screenSize(): IntSize {
        val bounds: Rect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
        return IntSize(bounds.width(), bounds.height())
    }

    fun orientation(): DisplayOrientation {
        val s = screenSize()
        return if (s.width > s.height) DisplayOrientation.Landscape else DisplayOrientation.Portrait
    }

    /**
     * The cutout rectangle nearest the top edge, or null when there is no cutout.
     *
     * API 30+: `currentWindowMetrics.windowInsets.displayCutout`. API 29: `Display.getCutout()`
     * does not exist before API 31, so the cutout comes from the attached overlay view's root
     * window insets. Before the first [show] on API 29 this returns null, and
     * [onLayoutInputsChanged] fires once the insets arrive.
     */
    fun cutoutRect(): IntRect? {
        val insets: WindowInsets? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.windowInsets
        } else {
            root?.takeIf { it.isAttachedToWindow }?.rootWindowInsets
        }
        val rects = insets?.displayCutout?.boundingRects.orEmpty()
        val top = rects.filter { !it.isEmpty }.minByOrNull { it.top } ?: return null
        return IntRect(top.left, top.top, top.right, top.bottom)
    }

    /** Island rectangle in screen pixels for [settings], using the current screen and cutout. */
    fun computeBounds(settings: LayoutSettings): IntRect =
        IslandLayout.compute(screenSize(), cutoutRect(), settings)

    // ---- Window handling -----------------------------------------------------------------

    /** Adds the window at [bounds]. If it is already shown this only updates the bounds. */
    fun show(bounds: IntRect) {
        if (root != null) {
            updateBounds(bounds)
            return
        }
        val owner = OverlayLifecycleOwner()
        val viewContext = host.context
        val view = ComposeView(viewContext).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent(content)
        }
        val container = OverlayRoot(viewContext) { onOutsideTouch() }.apply {
            // Insets must reach the controller on API 29, where the cutout is only known here.
            setOnApplyWindowInsetsListener { v, insets ->
                _statusBarVisible.value = isStatusBarVisible(insets)
                onLayoutInputsChanged()
                v.onApplyWindowInsets(insets)
            }
            addView(view, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
        }
        owner.attachTo(container)

        val lp = buildLayoutParams(bounds)
        try {
            windowManager.addView(container, lp)
        } catch (e: RuntimeException) {
            // BadTokenException, SecurityException, or an OEM-specific rejection.
            owner.destroy()
            if (host is AccessibilityOverlayHost) return // switchHost falls back to the app layer.
            handlePermissionLost()
            return
        }
        owner.start()
        lifecycleOwner = owner
        root = container
        composeView = view
        params = lp
        _layer.value = if (host is AccessibilityOverlayHost) OverlayLayer.Accessibility else OverlayLayer.App
    }

    /** Moves and resizes the window. No-op when it is not shown or the bounds are unchanged. */
    fun updateBounds(bounds: IntRect) {
        val lp = params ?: return
        if (lp.x == bounds.left && lp.y == bounds.top &&
            lp.width == bounds.width && lp.height == bounds.height
        ) return
        lp.x = bounds.left
        lp.y = bounds.top
        lp.width = bounds.width
        lp.height = bounds.height
        applyParams()
    }

    /**
     * Allows or blocks keyboard focus for inline reply. Clears `FLAG_NOT_FOCUSABLE` while the
     * text field is active and restores it afterward. Everything else keeps the window
     * non-focusable so it never steals focus from the app below.
     */
    fun setFocusable(enabled: Boolean) {
        if (focusable == enabled) return
        focusable = enabled
        val lp = params ?: return
        lp.flags = if (enabled) {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        applyParams()
    }

    /** Removes the window. Safe to call when not shown. The content can be shown again later. */
    fun hide() {
        val view = root ?: return
        root = null
        composeView = null
        params = null
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // The window was already gone.
        }
        lifecycleOwner?.destroy()
        lifecycleOwner = null
        _layer.value = OverlayLayer.None
    }

    /**
     * Moves the window to [newHost], reusing the `ComposeView` and the lifecycle owner. If adding
     * to the new host fails, the window goes back to the old host and [host] stays unchanged.
     * Returns true when the host changed.
     */
    fun switchHost(newHost: OverlayHost): Boolean {
        val old = host
        if (newHost === old) return false
        val lp = params
        if (root == null || lp == null) {
            host = newHost
            return true
        }
        // Rebuild the window so its views use the new host's context and window token.
        // Moving the same view between window managers fails on some devices.
        val bounds = IntRect(lp.x, lp.y, lp.x + lp.width, lp.y + lp.height)
        val wasFocusable = focusable
        removeWindowQuietly()
        host = newHost
        if (tryAdd(bounds)) {
            if (wasFocusable) setFocusable(true)
            return true
        }
        host = old
        if (!tryAdd(bounds)) handlePermissionLost()
        return false
    }

    /** Adds the window at [bounds] on the current host. False when the system rejects it. */
    private fun tryAdd(bounds: IntRect): Boolean {
        show(bounds)
        return root != null
    }

    private fun removeWindowQuietly() {
        val view = root ?: return
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: RuntimeException) {
            // Already gone, for example when the accessibility service was killed.
        }
        lifecycleOwner?.destroy()
        lifecycleOwner = null
        root = null
        composeView = null
        params = null
    }

    /** Alias for [hide] for the service shutdown path. */
    fun release() = hide()

    private fun applyParams() {
        val view = root ?: return
        val lp = params ?: return
        try {
            windowManager.updateViewLayout(view, lp)
        } catch (e: WindowManager.BadTokenException) {
            handlePermissionLost()
        } catch (e: IllegalArgumentException) {
            // The view is no longer attached; treat it as removed.
            hide()
        }
    }

    private fun handlePermissionLost() {
        hide()
        onOverlayPermissionLost()
    }

    private fun buildLayoutParams(bounds: IntRect): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            (if (focusable) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        return WindowManager.LayoutParams(
            bounds.width,
            bounds.height,
            host.windowType,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = bounds.left
            y = bounds.top
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "FloatingIsland"
        }
    }

    @Suppress("DEPRECATION")
    private fun isStatusBarVisible(insets: WindowInsets): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.isVisible(WindowInsets.Type.statusBars())
        } else {
            // Stable inset stays set when the bar is hidden; the system inset drops to 0.
            insets.stableInsetTop == 0 || insets.systemWindowInsetTop > 0
        }

    companion object {
        private val _layer = MutableStateFlow(OverlayLayer.None)

        /** The layer of the shown window, or None when no window is shown. */
        val layer: StateFlow<OverlayLayer> = _layer.asStateFlow()
    }

    /** Root view that reports `ACTION_OUTSIDE` touches (Requirements 2.4, 25.4). */
    private class OverlayRoot(
        context: Context,
        private val onOutside: () -> Unit,
    ) : FrameLayout(context) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                onOutside()
                return false
            }
            return super.dispatchTouchEvent(ev)
        }
    }
}
