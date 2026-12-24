package com.floatingisland

import android.app.Notification
import android.app.Person
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.floatingisland.core.AccentColor
import com.floatingisland.core.ActionInfo
import com.floatingisland.core.CardContent
import com.floatingisland.core.CardType
import com.floatingisland.core.Decision
import com.floatingisland.core.IslandEvent
import com.floatingisland.core.NotificationClassifier
import com.floatingisland.core.NotificationFilters
import com.floatingisland.core.NotificationInfo
import com.floatingisland.core.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Maps status-bar notifications to island events (Requirements 4, 8, 9, 10, 12).
 * Notification content is only held in memory and never logged (Requirement 26.3).
 */
class IslandNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var settingsJob: Job? = null

    @Volatile
    private var settings: Settings = Settings()

    /** Event key to decision for every notification that currently has an island event. */
    private val tracked = ConcurrentHashMap<String, Decision>()

    /** Transfer keys that already showed their completion state. */
    private val completed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        settingsJob?.cancel()
        val repo = applicationContext.appGraph.settings
        settingsJob = scope.launch {
            settings = repo.settings.first()
            processActive()
            repo.settings.onEach { settings = it }.collect { }
        }
    }

    override fun onListenerDisconnected() {
        settingsJob?.cancel()
        settingsJob = null
        val hub = applicationContext.appGraph.hub
        for (key in tracked.keys) hub.end(key)
        tracked.clear()
        completed.clear()
        active.clear()
        try {
            requestRebind(ComponentName(this, IslandNotificationListener::class.java))
        } catch (_: Exception) {
            // Rebind is best effort; the system also rebinds on its own.
        }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        handlePosted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (isVpnNotification(sbn)) IslandService.activeSystemEvents?.onVpnNotification(false)
        handleRemoved(sbn.key)
    }

    private fun processActive() {
        val list = try {
            activeNotifications
        } catch (_: Exception) {
            null
        } ?: return
        for (sbn in list) handlePosted(sbn)
    }

    private fun handlePosted(sbn: StatusBarNotification) {
        try {
            val eventKey = eventKey(sbn.key)
            val n = sbn.notification
            val hub = applicationContext.appGraph.hub
            if (isVpnNotification(sbn)) IslandService.activeSystemEvents?.onVpnNotification(true)

            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
                dropIfTracked(sbn.key)
                return
            }
            val extras = n.extras
            var title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            var text = (extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
            if (n.category == Notification.CATEGORY_NAVIGATION && title.isBlank() && text.isBlank()) {
                // Navigation apps often draw a custom view and leave the standard extras empty.
                title = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
                    ?: n.tickerText?.toString()
                    ?: appLabel(sbn.packageName)
            }
            if (title.isBlank() && text.isBlank()) {
                dropIfTracked(sbn.key)
                return
            }

            val current = settings
            val info = toInfo(sbn, title, text)
            val decision = NotificationClassifier.classify(
                info,
                NotificationFilters(
                    filterSilent = current.notifications.filterSilent,
                    filterLowPriority = current.notifications.filterLowPriority,
                ),
                current.notifications.allowList,
            )
            if (decision == Decision.Ignore) {
                dropIfTracked(sbn.key)
                return
            }
            if (decision == Decision.Transfer && eventKey in completed) return

            val event = buildEvent(sbn, info, decision, current, eventKey) ?: run {
                dropIfTracked(sbn.key)
                return
            }
            active[sbn.key] = sbn
            tracked[eventKey] = decision
            if (decision == Decision.Transfer && (event.content as CardContent.Transfer).done) {
                completed.add(eventKey)
            }
            hub.submit(event)
        } catch (_: Exception) {
            // One bad notification must not stop the listener. Content is never logged.
        }
    }

    /** The system's VPN-active notification: posted by the "android" package on the "VPN" channel. */
    private fun isVpnNotification(sbn: StatusBarNotification): Boolean =
        sbn.packageName == "android" && sbn.notification.channelId == VPN_CHANNEL_ID

    private fun handleRemoved(sbnKey: String) {
        try {

            val eventKey = eventKey(sbnKey)
            val sbn = active.remove(sbnKey)
            val decision = tracked.remove(eventKey)
            val wasCompleted = completed.remove(eventKey)
            val hub = applicationContext.appGraph.hub
            if (decision == Decision.Transfer && !wasCompleted && sbn != null) {
                // Requirement 9.4: show completion for 2 seconds, then end.
                val last = sbn.notification.extras
                val max = last.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
                hub.submit(
                    IslandEvent(
                        key = eventKey,
                        type = CardType.Transfer,
                        content = CardContent.Transfer(progress = max, max = max, indeterminate = false, done = true),
                        postedAtMs = System.currentTimeMillis(),
                        durationMs = COMPLETION_MS,
                        sourcePackage = sbn.packageName,
                    ),
                )
            } else if (decision != null && !wasCompleted) {
                hub.end(eventKey)
            }
            // A completed transfer keeps its running 2 second expiry.
        } catch (_: Exception) {
        }
    }

    private fun dropIfTracked(sbnKey: String) {
        val eventKey = eventKey(sbnKey)
        active.remove(sbnKey)
        completed.remove(eventKey)
        if (tracked.remove(eventKey) != null) applicationContext.appGraph.hub.end(eventKey)
    }

    private fun toInfo(sbn: StatusBarNotification, title: String, text: String): NotificationInfo {
        val n = sbn.notification
        val extras = n.extras
        val template = extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        val category = n.category

        var importance = NotificationInfo.IMPORTANCE_DEFAULT
        var silent = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ranking = NotificationListenerService.Ranking()
            if (currentRanking?.getRanking(sbn.key, ranking) == true) {
                importance = ranking.importance
                val channel = ranking.channel
                if (channel != null) {
                    silent = channel.sound == null && !channel.shouldVibrate()
                }
            }
        }

        val actions = n.actions.orEmpty().mapIndexed { index, a ->
            ActionInfo(
                title = a.title?.toString().orEmpty(),
                index = index,
                acceptsReply = a.remoteInputs?.any { it.allowFreeFormInput } == true,
            )
        }

        return NotificationInfo(
            key = sbn.key,
            packageName = sbn.packageName,
            title = title,
            text = text,
            importance = importance,
            isSilent = silent,
            isOngoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
            isMediaStyle = template == MEDIA_STYLE || extras.containsKey(Notification.EXTRA_MEDIA_SESSION),
            isCall = category == Notification.CATEGORY_CALL || template == CALL_STYLE,
            isNavigation = category == Notification.CATEGORY_NAVIGATION,
            hasChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false),
            progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0),
            progress = extras.getInt(Notification.EXTRA_PROGRESS, 0),
            progressIndeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
            actions = actions,
        )
    }

    private fun buildEvent(
        sbn: StatusBarNotification,
        info: NotificationInfo,
        decision: Decision,
        current: Settings,
        eventKey: String,
    ): IslandEvent? {
        val n = sbn.notification
        val extras = n.extras
        val now = System.currentTimeMillis()
        val event = when (decision) {
            Decision.Ignore -> null
            Decision.Notification -> IslandEvent(
                key = eventKey,
                type = CardType.Notification,
                content = CardContent.Notification(
                    appPackage = info.packageName,
                    title = info.title,
                    text = info.text,
                    isPrivate = n.visibility != Notification.VISIBILITY_PUBLIC,
                    actions = info.actions,
                    hasImage = extras.containsKey(Notification.EXTRA_PICTURE),
                    accentColor = accentFor(info.packageName),
                ),
                postedAtMs = now,
                durationMs = current.notifications.displaySec * 1000L,
                startExpanded = current.notifications.style == com.floatingisland.core.NotifStyle.Expanded,
            )
            Decision.Timer -> IslandEvent(
                key = eventKey,
                type = CardType.Timer,
                content = CardContent.Timer(
                    baseTimeMs = if (n.`when` > 0) n.`when` else sbn.postTime,
                    countDown = extras.getBoolean(EXTRA_CHRONOMETER_COUNT_DOWN, false),
                ),
                postedAtMs = now,
                durationMs = null,
            )
            Decision.Transfer -> {
                val done = !info.progressIndeterminate && info.progressMax > 0 && info.progress >= info.progressMax
                IslandEvent(
                    key = eventKey,
                    type = CardType.Transfer,
                    content = CardContent.Transfer(
                        progress = info.progress,
                        max = info.progressMax,
                        indeterminate = info.progressIndeterminate,
                        done = done,
                    ),
                    postedAtMs = now,
                    durationMs = if (done) COMPLETION_MS else null,
                )
            }
            Decision.Navigation -> IslandEvent(
                key = eventKey,
                type = CardType.Navigation,
                content = CardContent.Navigation(title = info.title, text = info.text),
                postedAtMs = now,
                durationMs = null,
            )
            Decision.Call -> {
                val callType = extras.getInt(EXTRA_CALL_TYPE, 0)
                val incoming = when (callType) {
                    CALL_TYPE_INCOMING, CALL_TYPE_SCREENING -> true
                    CALL_TYPE_ONGOING -> false
                    else -> !info.hasChronometer
                }
                IslandEvent(
                    key = eventKey,
                    type = CardType.Call,
                    content = CardContent.Call(
                        displayName = callName(extras, info),
                        incoming = incoming,
                        connectedAtMs = if (incoming) null
                        else if (info.hasChronometer && n.`when` > 0) n.`when` else sbn.postTime,
                    ),
                    postedAtMs = now,
                    durationMs = null,
                    startExpanded = incoming,
                )
            }
        }
        return event?.copy(sourcePackage = sbn.packageName)
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg
    }

    /** Requirement 33.5: accent from a 24 x 24 render of the app icon, or null on failure. */
    private fun accentFor(pkg: String): Int? {
        synchronized(accentCache) {
            if (accentCache.containsKey(pkg)) return accentCache[pkg]
        }
        return try {
            val drawable = packageManager.getApplicationIcon(pkg)
            val bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(ICON_SIZE * ICON_SIZE)
            try {
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, ICON_SIZE, ICON_SIZE)
                drawable.draw(canvas)
                bitmap.getPixels(pixels, 0, ICON_SIZE, 0, 0, ICON_SIZE, ICON_SIZE)
            } finally {
                bitmap.recycle()
            }
            val accent = AccentColor.from(pixels)
            synchronized(accentCache) { accentCache[pkg] = accent }
            accent
        } catch (_: Exception) {
            null
        }
    }

    /** Requirement 12.8: use the name or number the call notification provides. */
    @Suppress("DEPRECATION")
    private fun callName(extras: android.os.Bundle, info: NotificationInfo): String {
        val person = extras.getParcelable<Person>(EXTRA_CALL_PERSON)
        val fromPerson = person?.name?.toString().orEmpty()
        return when {
            fromPerson.isNotBlank() -> fromPerson
            info.title.isNotBlank() -> info.title
            info.text.isNotBlank() -> info.text
            else -> UNKNOWN_CALLER
        }
    }

    companion object {
        const val COMPLETION_MS = 2_000L
        private const val VPN_CHANNEL_ID = "VPN"
        private const val ICON_SIZE = 24
        private const val ACCENT_CACHE_SIZE = 32

        /** Access-ordered LRU of package to accent. Guard with synchronized. */
        private val accentCache = object : LinkedHashMap<String, Int?>(ACCENT_CACHE_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int?>?): Boolean =
                size > ACCENT_CACHE_SIZE
        }
        private const val UNKNOWN_CALLER = "Unknown"

        private const val MEDIA_STYLE = "android.app.Notification\$MediaStyle"
        private const val CALL_STYLE = "android.app.Notification\$CallStyle"
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val EXTRA_CALL_PERSON = "android.callPerson"
        private const val EXTRA_CHRONOMETER_COUNT_DOWN = "android.chronometerCountDown"
        private const val CALL_TYPE_INCOMING = 1
        private const val CALL_TYPE_ONGOING = 2
        private const val CALL_TYPE_SCREENING = 3

        /** Active notifications that produced an island event, by status-bar key. Used by task 11.2. */
        private val active = ConcurrentHashMap<String, StatusBarNotification>()

        @Volatile
        var instance: IslandNotificationListener? = null
            private set

        fun eventKey(sbnKey: String): String = "notif:$sbnKey"

        fun sbnKeyOf(eventKey: String): String = eventKey.removePrefix("notif:")

        /** The live notification behind [sbnKey], or null when it is gone. */
        fun find(sbnKey: String): StatusBarNotification? = active[sbnKey]
    }
}
