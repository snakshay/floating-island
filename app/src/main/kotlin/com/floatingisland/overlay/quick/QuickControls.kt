package com.floatingisland.overlay.quick

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import com.floatingisland.core.ProgressMath
import com.floatingisland.core.RingerCycle
import com.floatingisland.core.RingerMode
import com.floatingisland.overlay.GestureActions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Snapshot of everything the quick controls panel shows. Fractions are 0f..1f. */
data class QuickState(
    val volume: Float = 0f,
    val brightness: Float = 0f,
    val canWriteSettings: Boolean = false,
    val ringer: RingerMode = RingerMode.Normal,
    val dndGranted: Boolean = false,
    val hasTorch: Boolean = false,
    /** True after a ringer cycle skipped silent for lack of DND access (14.6). */
    val showDndHint: Boolean = false,
)

/**
 * System access for the quick controls (Requirement 14). Torch is delegated to [GestureActions]
 * so there is one torch callback. Call [refresh] when the panel opens.
 */
class QuickControls(context: Context, private val gestureActions: GestureActions) {
    private val appContext = context.applicationContext
    private val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notifications = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val _state = MutableStateFlow(readState(showDndHint = false))
    val state: StateFlow<QuickState> = _state.asStateFlow()

    val torchOn: StateFlow<Boolean> get() = gestureActions.torchOn

    fun refresh() {
        _state.value = readState(showDndHint = _state.value.showDndHint && !notifications.isNotificationPolicyAccessGranted)
    }

    /** 14.2: sets the media stream volume from a slider fraction. */
    fun setVolume(fraction: Float) {
        val min = audio.getStreamMinVolume(AudioManager.STREAM_MUSIC)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val index = ProgressMath.volumeIndex(fraction, min, max)
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0)
        } catch (_: SecurityException) {
            // Some devices block volume changes while Do Not Disturb is active.
        }
        refresh()
    }

    /** 14.3: sets system brightness. Returns false when WRITE_SETTINGS is missing (14.4). */
    fun setBrightness(fraction: Float): Boolean {
        if (!Settings.System.canWrite(appContext)) return false
        val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
        // Value 0 can turn the screen unreadable on some devices, so keep a minimum of 1.
        val value = (f * 255f).toInt().coerceIn(1, 255)
        return try {
            val resolver = appContext.contentResolver
            Settings.System.putInt(
                resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value)
            refresh()
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** 14.5, 14.6: cycles normal, vibrate, silent. Silent is skipped without DND access and a hint is shown. */
    fun cycleRinger() {
        val dnd = notifications.isNotificationPolicyAccessGranted
        val current = currentRinger()
        val next = RingerCycle.next(current, dnd)
        val skippedSilent = !dnd && current == RingerMode.Vibrate
        try {
            audio.ringerMode = when (next) {
                RingerMode.Normal -> AudioManager.RINGER_MODE_NORMAL
                RingerMode.Vibrate -> AudioManager.RINGER_MODE_VIBRATE
                RingerMode.Silent -> AudioManager.RINGER_MODE_SILENT
            }
        } catch (_: SecurityException) {
            _state.value = readState(showDndHint = true)
            return
        }
        _state.value = readState(showDndHint = skippedSilent)
    }

    /** 14.7: toggles the torch. */
    fun toggleTorch(): Boolean = gestureActions.toggleTorch()

    /** 14.4: opens the WRITE_SETTINGS screen for this app. */
    fun openWriteSettings() = launch(
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${appContext.packageName}")),
    )

    /** 14.6: opens the Do Not Disturb access screen. */
    fun openDndAccess() = launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

    private fun launch(intent: Intent) {
        try {
            appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // No handler for the settings screen, or a background-start restriction.
        }
    }

    private fun currentRinger(): RingerMode = when (audio.ringerMode) {
        AudioManager.RINGER_MODE_VIBRATE -> RingerMode.Vibrate
        AudioManager.RINGER_MODE_SILENT -> RingerMode.Silent
        else -> RingerMode.Normal
    }

    private fun readState(showDndHint: Boolean): QuickState {
        val min = audio.getStreamMinVolume(AudioManager.STREAM_MUSIC)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val canWrite = Settings.System.canWrite(appContext)
        val brightness = try {
            Settings.System.getInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (_: Settings.SettingNotFoundException) {
            0.5f
        }
        return QuickState(
            volume = if (max > min) ((vol - min).toFloat() / (max - min)).coerceIn(0f, 1f) else 0f,
            brightness = brightness.coerceIn(0f, 1f),
            canWriteSettings = canWrite,
            ringer = currentRinger(),
            dndGranted = notifications.isNotificationPolicyAccessGranted,
            hasTorch = gestureActions.hasTorch,
            showDndHint = showDndHint,
        )
    }
}
