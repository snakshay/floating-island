package com.floatingisland.overlay

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import com.floatingisland.IslandAccessibilityService
import com.floatingisland.core.GestureAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Runs the Gesture_Action chosen by [com.floatingisland.core.GestureDispatcher] (15.3 to 15.6).
 *
 * Expand, dismiss and quick controls need controller state, so the controller (9.5) supplies them as callbacks.
 * [launchPackage] returns the package chosen for the launch-app action, or null when none is chosen.
 */
class GestureActions(
    context: Context,
    private val launchPackage: () -> String? = { null },
    private val onExpand: () -> Unit = {},
    private val onDismiss: () -> Unit = {},
    private val onQuickControls: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val torchId: String? = findTorchId()

    private val _torchOn = MutableStateFlow(false)

    /** Current torch state, kept in sync by a torch callback so external changes are seen too. */
    val torchOn: StateFlow<Boolean> = _torchOn.asStateFlow()

    val hasTorch: Boolean get() = torchId != null

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchId) _torchOn.value = enabled
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            if (cameraId == torchId) _torchOn.value = false
        }
    }
    private var registered = false

    /** Starts torch state tracking. Call from the service start. */
    fun start() {
        if (registered || torchId == null) return
        cameraManager?.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
        registered = true
    }

    fun stop() {
        if (!registered) return
        cameraManager?.unregisterTorchCallback(torchCallback)
        registered = false
    }

    /** Returns true when the action was carried out. */
    fun perform(action: GestureAction): Boolean = when (action) {
        GestureAction.None -> false
        GestureAction.Expand -> { onExpand(); true }
        GestureAction.Dismiss -> { onDismiss(); true }
        GestureAction.QuickControls -> { onQuickControls(); true }
        GestureAction.LaunchApp -> launchApp()
        GestureAction.Torch -> toggleTorch()
        GestureAction.Assistant -> startAssistant()
        GestureAction.Screenshot -> IslandAccessibilityService.screenshot()
    }

    private fun launchApp(): Boolean {
        val pkg = launchPackage() ?: return false
        val intent = appContext.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return startActivity(intent)
    }

    fun toggleTorch(): Boolean {
        val id = torchId ?: return false
        return try {
            cameraManager?.setTorchMode(id, !_torchOn.value)
            cameraManager != null
        } catch (_: CameraAccessException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun startAssistant(): Boolean =
        startActivity(Intent(Intent.ACTION_ASSIST))

    private fun startActivity(intent: Intent): Boolean = try {
        appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        // ActivityNotFoundException or a background-start restriction.
        false
    }

    private fun findTorchId(): String? = try {
        val manager = cameraManager
        manager?.cameraIdList?.firstOrNull { id ->
            val c = manager.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    } catch (_: CameraAccessException) {
        null
    }
}
