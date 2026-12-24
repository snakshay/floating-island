package com.floatingisland.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.floatingisland.core.HapticPattern
import com.floatingisland.core.HapticSettings

/**
 * Plays [HapticPattern]s through [VibrationEffect].
 *
 * Predefined effects (API 29) are used first. If the device rejects one, a short waveform
 * with similar feel is played instead.
 */
class Haptics(context: Context) {
    private val vibrator: Vibrator? = run {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            app.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    /** True when the device has a vibrator. The Settings UI hides haptic settings otherwise (16.4). */
    fun hasVibrator(): Boolean = vibrator?.hasVibrator() == true

    /** Plays the configured pattern for a gesture, only when haptics are enabled (16.1). */
    fun onGesture(settings: HapticSettings) {
        if (settings.enabled) play(settings.pattern)
    }

    /** Plays [pattern] regardless of the enabled flag, used when the user picks a pattern (16.3). */
    fun preview(pattern: HapticPattern) = play(pattern)

    fun play(pattern: HapticPattern) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        try {
            v.vibrate(predefined(pattern))
        } catch (_: RuntimeException) {
            try {
                v.vibrate(fallback(pattern))
            } catch (_: RuntimeException) {
                // Vibration is best effort.
            }
        }
    }

    internal companion object {
        fun predefined(pattern: HapticPattern): VibrationEffect = VibrationEffect.createPredefined(
            when (pattern) {
                HapticPattern.Tick -> VibrationEffect.EFFECT_TICK
                HapticPattern.Click -> VibrationEffect.EFFECT_CLICK
                HapticPattern.DoubleClick -> VibrationEffect.EFFECT_DOUBLE_CLICK
                HapticPattern.Heavy -> VibrationEffect.EFFECT_HEAVY_CLICK
            },
        )

        fun fallback(pattern: HapticPattern): VibrationEffect = when (pattern) {
            HapticPattern.Tick -> VibrationEffect.createOneShot(10, VibrationEffect.DEFAULT_AMPLITUDE)
            HapticPattern.Click -> VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE)
            HapticPattern.DoubleClick ->
                VibrationEffect.createWaveform(longArrayOf(0, 20, 60, 20), -1)
            HapticPattern.Heavy -> VibrationEffect.createOneShot(40, 255)
        }
    }
}
