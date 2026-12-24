package com.floatingisland.sources

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.floatingisland.core.CardContent
import com.floatingisland.core.CardType
import com.floatingisland.core.ChargePower
import com.floatingisland.core.IslandEvent
import com.floatingisland.core.PlugType
import com.floatingisland.data.IslandHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Emits a Charging event while a charger is connected (Requirements 7.1, 7.3-7.5).
 * Level, plug type and voltage come from the battery broadcast. Current is polled every 2 s only
 * while [chargingVisible] is true and the screen is on (Requirements 7.6, 31.1-31.4).
 */
class ChargingSource(
    private val context: Context,
    private val hub: IslandHub,
    private val chargingVisible: StateFlow<Boolean>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var registered = false
    private var showing = false
    private var lastLevel = -1
    private var lastFull = false
    private var lastPlug = PlugType.Other
    private var lastVoltageMv: Int? = null
    private var submittedPowerW: Float? = null
    private var scope: CoroutineScope? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent != null) handle(intent)
        }
    }

    fun start() {
        if (registered) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch {
            chargingVisible.collectLatest { visible ->
                if (!visible) return@collectLatest
                while (true) {
                    delay(POLL_MS)
                    pollPower()
                }
            }
        }
        // The battery broadcast is sticky: registering delivers the current state at once.
        val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        registered = true
        if (sticky != null) handle(sticky)
    }

    fun stop() {
        scope?.cancel()
        scope = null
        if (registered) {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
            registered = false
        }
        if (showing) hub.end(KEY)
        reset()
    }

    private fun reset() {
        showing = false
        lastLevel = -1
        lastFull = false
        lastPlug = PlugType.Other
        lastVoltageMv = null
        submittedPowerW = null
    }

    private fun handle(intent: Intent) {
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        if (plugged == 0) {
            if (showing) {
                hub.end(KEY)
                reset()
            }
            return
        }
        val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (rawLevel < 0 || scale <= 0) return
        val level = (rawLevel * 100 / scale).coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val full = level >= 100 || status == BatteryManager.BATTERY_STATUS_FULL
        val plug = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> PlugType.Ac
            BatteryManager.BATTERY_PLUGGED_USB -> PlugType.Usb
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> PlugType.Wireless
            else -> PlugType.Other
        }
        lastVoltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0).takeIf { it > 0 }
        if (showing && level == lastLevel && full == lastFull && plug == lastPlug) return
        showing = true
        lastLevel = level
        lastFull = full
        lastPlug = plug
        submit(currentPowerW())
    }

    private fun batteryManager(): BatteryManager? =
        context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

    private fun currentPowerW(): Float? {
        val raw = batteryManager()?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        return ChargePower.watts(raw?.takeIf { it != Int.MIN_VALUE }, lastVoltageMv)
    }

    private fun timeToFullMs(): Long? {
        if (lastFull || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return batteryManager()?.computeChargeTimeRemaining()?.takeIf { it > 0 }
    }

    private fun pollPower() {
        if (!showing) return
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null && !pm.isInteractive) return
        val watts = currentPowerW()
        val prev = submittedPowerW
        val changed = when {
            watts == null && prev == null -> false
            watts == null || prev == null -> true
            else -> abs(watts - prev) > POWER_EPSILON_W
        }
        if (changed) submit(watts)
    }

    private fun submit(powerW: Float?) {
        submittedPowerW = powerW
        hub.submit(
            IslandEvent(
                key = KEY,
                type = CardType.Charging,
                content = CardContent.Charging(
                    levelPercent = lastLevel,
                    full = lastFull,
                    plug = lastPlug,
                    voltageMv = lastVoltageMv,
                    powerMw = powerW?.let { (it * 1000).roundToInt() },
                    timeToFullMs = timeToFullMs(),
                ),
                postedAtMs = clock(),
                durationMs = null,
            ),
        )
    }

    private companion object {
        const val KEY = "charging"
        const val POLL_MS = 2_000L
        const val POWER_EPSILON_W = 0.1f
    }
}
