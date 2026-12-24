package com.floatingisland.sources

import android.content.Context
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper
import com.floatingisland.core.CardContent
import com.floatingisland.core.CardType
import com.floatingisland.core.IslandEvent
import com.floatingisland.data.IslandHub

/**
 * Emits a Recording event when the first recording becomes active and ends it when none remain
 * (Requirements 11.1, 11.3). Uses the AudioManager callback and never polls (11.4).
 */
class RecordingSource(
    context: Context,
    private val hub: IslandHub,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var started = false
    private var active = false

    private val callback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            update(configs.isNotEmpty())
        }
    }

    fun start() {
        if (started) return
        started = true
        audioManager.registerAudioRecordingCallback(callback, handler)
        // The callback only fires on changes, so pick up a recording already in progress.
        update(audioManager.activeRecordingConfigurations.isNotEmpty())
    }

    fun stop() {
        if (!started) return
        started = false
        audioManager.unregisterAudioRecordingCallback(callback)
        update(false)
    }

    private fun update(anyActive: Boolean) {
        if (anyActive == active) return
        active = anyActive
        if (anyActive) {
            hub.submit(
                IslandEvent(
                    key = KEY,
                    type = CardType.Recording,
                    content = CardContent.Recording(startedAtMs = clock()),
                    postedAtMs = clock(),
                    durationMs = null,
                ),
            )
        } else {
            hub.end(KEY)
        }
    }

    companion object {
        const val KEY = "recording"
    }
}
