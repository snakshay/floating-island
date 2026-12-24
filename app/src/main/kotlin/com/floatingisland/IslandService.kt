package com.floatingisland

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.floatingisland.overlay.IslandController
import com.floatingisland.sources.ChargingSource
import com.floatingisland.sources.MediaSessionSource
import com.floatingisland.sources.RecordingSource
import com.floatingisland.sources.SystemEventSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the overlay controller and the event sources
 * (Requirements 23.2, 23.3, 24.1, 24.4).
 *
 * - `specialUse` foreground type with a low-importance channel notification (24.1).
 * - [START_STICKY] so the system restarts it after a kill (24.4).
 * - While the screen is off the controller and all sources are stopped, so nothing runs and
 *   no timer ticks (21.3, 25.2). They restart on screen on. The service tracks the screen
 *   itself, because the controller's own detector stops with the controller.
 * - [onDestroy] stops the controller, which removes the overlay window (23.3).
 * - When the overlay permission is lost the service stops and clears the master toggle (23.2).
 *
 * Start order matters: the controller starts before the sources because the hub has no replay.
 * All callbacks run on the main thread.
 */
class IslandService : Service() {

    private lateinit var graph: AppGraph
    private lateinit var mediaSource: MediaSessionSource
    private lateinit var charging: ChargingSource
    private lateinit var recording: RecordingSource
    private lateinit var systemEvents: SystemEventSource
    private lateinit var controller: IslandController

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var launchPackage: String? = null

    private var working = false
    private var destroyed = false
    private var screenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> stopWork()
                Intent.ACTION_SCREEN_ON -> startWork()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        graph = appGraph
        val hub = graph.hub
        mediaSource = MediaSessionSource(this, hub)
        recording = RecordingSource(this, hub)
        systemEvents = SystemEventSource(this, hub, graph.settings.settings)
        controller = IslandController(
            context = this,
            graph = graph,
            mediaSource = mediaSource,
            onOverlayPermissionLost = ::onOverlayPermissionLost,
            launchPackage = { launchPackage },
        )
        charging = ChargingSource(this, hub, controller.chargingVisible)
        scope.launch { graph.settings.settings.collect { launchPackage = it.launchPackage } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)

        if (!AndroidSettings.canDrawOverlays(this)) {
            onOverlayPermissionLost()
            return START_NOT_STICKY
        }

        if (!screenReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            // Screen broadcasts are protected system broadcasts, so a non-exported receiver works.
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive) startWork() else stopWork()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        destroyed = true
        if (screenReceiverRegistered) {
            screenReceiverRegistered = false
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: IllegalArgumentException) {
            }
        }
        scope.cancel()
        stopWork()
        if (activeSystemEvents === systemEvents) activeSystemEvents = null
        super.onDestroy()
    }

    /** Controller first, then sources (the hub has no replay). Idempotent. */
    private fun startWork() {
        if (working || destroyed) return
        working = true
        controller.start()
        if (!working) return // Overlay permission was lost while starting.
        charging.start()
        recording.start()
        systemEvents.start()
        mediaSource.start()
        activeSystemEvents = systemEvents
    }

    /** Stops every source and the controller, which removes the overlay. Idempotent. */
    private fun stopWork() {
        if (!working) return
        working = false
        if (activeSystemEvents === systemEvents) activeSystemEvents = null
        mediaSource.stop()
        systemEvents.stop()
        recording.stop()
        charging.stop()
        controller.stop()
    }

    private fun onOverlayPermissionLost() {
        stopWork()
        // Not tied to the service lifetime, so the write survives stopSelf().
        val repo = graph.settings
        CoroutineScope(Dispatchers.IO).launch { repo.setMasterOn(false) }
        stopSelf()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_service_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.channel_service_description)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val launch = android.content.Intent(this, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_phone_android)
            .setContentTitle(getString(R.string.service_notification_title))
            .setContentText(getString(R.string.service_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "island_service"
        private const val NOTIFICATION_ID = 1

        /** The running system event source, for [IslandNotificationListener]'s VPN hook. Null when idle. */
        @Volatile
        var activeSystemEvents: SystemEventSource? = null
            private set

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, IslandService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, IslandService::class.java))
        }
    }
}
