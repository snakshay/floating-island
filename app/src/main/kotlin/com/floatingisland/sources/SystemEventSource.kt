package com.floatingisland.sources

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings as AndroidSettings
import com.floatingisland.core.CardContent
import com.floatingisland.core.CardType
import com.floatingisland.core.IslandEvent
import com.floatingisland.core.Settings
import com.floatingisland.core.SystemKind
import com.floatingisland.data.IslandHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Emits short System events for Wi-Fi, Bluetooth, hotspot, VPN, USB, airplane mode, ringer mode
 * and Do Not Disturb (Requirement 13.1). Broadcast receivers only, no polling (13.4).
 * Each kind is gated by the user's per-type switch in [Settings.system] (13.3).
 *
 * No network permission is used (Requirement 26.1): Wi-Fi uses [WifiManager] broadcasts, and
 * VPN is derived from the system VPN notification through [onVpnNotification], which
 * IslandNotificationListener calls when that notification is posted or removed.
 *
 * Bluetooth shows on/off without device names unless BLUETOOTH_CONNECT is granted (13.5, 13.6).
 * Device connect/disconnect events are only delivered, and named, with that grant on Android 12+.
 */
class SystemEventSource(
    private val context: Context,
    private val hub: IslandHub,
    private val settings: Flow<Settings>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var scope: CoroutineScope? = null
    private var settingsJob: Job? = null
    @Volatile private var enabled: Set<SystemKind> = emptySet()

    private var registered = false

    /** Last known on/off state per kind. A kind with no entry has no baseline yet. */
    private val last = HashMap<SystemKind, Boolean>()
    private var lastRingerMode = -1

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent != null) handle(intent, initial = false)
        }
    }

    fun start() {
        if (registered) return
        registered = true

        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        settingsJob = s.launch { settings.collect { enabled = it.system } }

        seedBaselines()

        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(ACTION_WIFI_AP_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(ACTION_USB_STATE)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        }
        // USB_STATE is sticky: the returned intent seeds the baseline without emitting.
        val sticky = context.registerReceiver(receiver, filter)
        if (sticky != null) handle(sticky, initial = true)
    }

    fun stop() {
        if (!registered) return
        registered = false
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
        }
        settingsJob?.cancel()
        scope?.cancel()
        scope = null
        settingsJob = null
        last.clear()
        lastRingerMode = -1
    }

    /**
     * Hook for IslandNotificationListener: call with true when the system VPN notification is
     * posted and false when it is removed. If the listener never calls this (a maker that does
     * not post the notification, or notification access not granted), no VPN event is emitted.
     */
    fun onVpnNotification(active: Boolean) {
        if (!registered) return
        change(SystemKind.Vpn, active, "VPN")
    }

    // Baselines so that registering does not announce the current state as a change.
    private fun seedBaselines() {
        try {
            val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
            if (wifi != null) last[SystemKind.Wifi] = wifi.isWifiEnabled
        } catch (_: SecurityException) {
        }
        try {
            val bt = context.getSystemService(BluetoothManager::class.java)?.adapter
            if (bt != null) last[SystemKind.Bluetooth] = bt.isEnabled
        } catch (_: SecurityException) {
        }
        last[SystemKind.Airplane] = AndroidSettings.Global.getInt(
            context.contentResolver, AndroidSettings.Global.AIRPLANE_MODE_ON, 0,
        ) != 0
        context.getSystemService(AudioManager::class.java)?.let { lastRingerMode = it.ringerMode }
        last[SystemKind.Ringer] = lastRingerMode == AudioManager.RINGER_MODE_NORMAL
        context.getSystemService(NotificationManager::class.java)?.let {
            last[SystemKind.Dnd] = it.currentInterruptionFilter.isDnd()
        }
        last[SystemKind.Hotspot] = false
        last[SystemKind.Vpn] = false
    }

    private fun handle(intent: Intent, initial: Boolean) {
        when (intent.action) {
            WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                when (intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN)) {
                    WifiManager.WIFI_STATE_ENABLED -> change(SystemKind.Wifi, true, "Wi-Fi")
                    WifiManager.WIFI_STATE_DISABLED -> change(SystemKind.Wifi, false, "Wi-Fi")
                }
            }
            ACTION_WIFI_AP_STATE_CHANGED -> {
                // Hidden constants: 11 = disabled, 13 = enabled. Other values are transitions.
                when (intent.getIntExtra(EXTRA_WIFI_AP_STATE, -1) % 10) {
                    AP_ENABLED -> change(SystemKind.Hotspot, true, "Hotspot")
                    AP_DISABLED -> change(SystemKind.Hotspot, false, "Hotspot")
                }
            }
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_ON -> change(SystemKind.Bluetooth, true, "Bluetooth")
                    BluetoothAdapter.STATE_OFF -> change(SystemKind.Bluetooth, false, "Bluetooth")
                }
            }
            BluetoothDevice.ACTION_ACL_CONNECTED -> bluetoothDevice(intent, true)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> bluetoothDevice(intent, false)
            ACTION_USB_STATE -> {
                val connected = intent.getBooleanExtra(EXTRA_USB_CONNECTED, false)
                if (initial) last[SystemKind.Usb] = connected
                else change(SystemKind.Usb, connected, "USB")
            }
            Intent.ACTION_AIRPLANE_MODE_CHANGED ->
                change(SystemKind.Airplane, intent.getBooleanExtra("state", false), "Airplane mode")
            AudioManager.RINGER_MODE_CHANGED_ACTION -> ringer(
                intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL),
            )
            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
                val filter = context.getSystemService(NotificationManager::class.java)
                    ?.currentInterruptionFilter ?: return
                change(SystemKind.Dnd, filter.isDnd(), "Do Not Disturb")
            }
        }
    }

    private fun bluetoothDevice(intent: Intent, connected: Boolean) {
        if (SystemKind.Bluetooth !in enabled) return
        val name = if (canReadBluetoothNames()) deviceName(intent) else null
        // Without a name this would only duplicate the on/off event, so show it only when named.
        if (name == null) return
        emit(SystemKind.Bluetooth, if (connected) name else "$name disconnected", connected)
    }

    @Suppress("DEPRECATION")
    private fun deviceName(intent: Intent): String? {
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        return try {
            device?.name?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            null
        }
    }

    private fun canReadBluetoothNames(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    private fun ringer(mode: Int) {
        if (mode == lastRingerMode) return
        lastRingerMode = mode
        val label = when (mode) {
            AudioManager.RINGER_MODE_SILENT -> "Silent"
            AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
            else -> "Ring"
        }
        last[SystemKind.Ringer] = mode == AudioManager.RINGER_MODE_NORMAL
        emit(SystemKind.Ringer, label, mode == AudioManager.RINGER_MODE_NORMAL)
    }

    /** Emits only when [on] differs from the last known state, and the kind is enabled. */
    private fun change(kind: SystemKind, on: Boolean, label: String) {
        val previous = last.put(kind, on)
        if (previous == on) return
        emit(kind, label, on)
    }

    private fun emit(kind: SystemKind, label: String, on: Boolean) {
        if (kind !in enabled) return
        val now = clock()
        hub.submit(
            IslandEvent(
                key = "system:${kind.name}",
                type = CardType.System,
                content = CardContent.System(kind = kind, label = label, on = on),
                postedAtMs = now,
                durationMs = DISPLAY_MS,
            ),
        )
    }

    private fun Int.isDnd(): Boolean =
        this != NotificationManager.INTERRUPTION_FILTER_ALL &&
            this != NotificationManager.INTERRUPTION_FILTER_UNKNOWN

    companion object {
        /** Compact System Card is shown for 2 seconds (Requirement 13.2). */
        const val DISPLAY_MS = 2_000L

        // Hidden-API broadcast names, stable since API 1x; no permission needed to receive.
        private const val ACTION_WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        private const val EXTRA_WIFI_AP_STATE = "wifi_state"
        private const val AP_DISABLED = 1 // 11 % 10
        private const val AP_ENABLED = 3 // 13 % 10
        private const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
        private const val EXTRA_USB_CONNECTED = "connected"
    }
}
