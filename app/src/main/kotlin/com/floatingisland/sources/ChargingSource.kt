package com.floatingisland.sources

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.floatingisland.core.CardContent
import com.floatingisland.core.CardType
import com.floatingisland.core.IslandEvent
import com.floatingisland.data.IslandHub

/**
 * Emits a Charging event while a charger is connected (Requirements 7.1, 7.3-7.5).
 * Uses only the battery broadcast; never polls (Requirement 7.6).
 */
class ChargingSource(
    private val context: Context,
    private val hub: IslandHub,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var registered = false
    private var showing = false
    private var lastLevel = -1
    private var lastFull = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent != null) handle(intent)
        }
    }

    fun start() {
        if (registered) return
        // The battery broadcast is sticky: registering delivers the current state at once,
        // so an already-plugged charger is shown without any polling.
        val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        registered = true
        if (sticky != null) handle(sticky)
    }

    fun stop() {
        if (registered) {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
            registered = false
        }
        if (showing) hub.end(KEY)
        showing = false
        lastLevel = -1
        lastFull = false
    }

    private fun handle(intent: Intent) {
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (!plugged) {
            if (showing) {
                hub.end(KEY)
                showing = false
                lastLevel = -1
                lastFull = false
            }
            return
        }
        val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (rawLevel < 0 || scale <= 0) return
        val level = (rawLevel * 100 / scale).coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val full = level >= 100 || status == BatteryManager.BATTERY_STATUS_FULL
        if (showing && level == lastLevel && full == lastFull) return
        showing = true
        lastLevel = level
        lastFull = full
        hub.submit(
            IslandEvent(
                key = KEY,
                type = CardType.Charging,
                content = CardContent.Charging(levelPercent = level, full = full),
                postedAtMs = clock(),
                durationMs = null,
            ),
        )
    }

    private companion object {
        const val KEY = "charging"
    }
}
