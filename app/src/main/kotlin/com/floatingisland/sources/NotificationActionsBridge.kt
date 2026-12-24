package com.floatingisland.sources

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.app.RemoteInput
import com.floatingisland.IslandNotificationListener
import com.floatingisland.data.IslandHub

/**
 * Performs card interactions on the live notification behind an island event
 * (Requirements 5.2 to 5.6 and 12.3). All functions are keyed by the island event key.
 * Answer, decline and hang-up on call cards use [sendAction] like any other action.
 * A missing notification or a cancelled PendingIntent ends the event and returns false.
 * Notification content is never logged (Requirement 26.3).
 */
class NotificationActionsBridge(
    private val context: Context,
    private val hub: IslandHub,
) {

    /** Requirement 5.2 and 12.3: send the action's PendingIntent. */
    fun sendAction(eventKey: String, index: Int): Boolean {
        val action = actionAt(eventKey, index) ?: return fail(eventKey)
        val pi = action.actionIntent ?: return fail(eventKey)
        return send(eventKey, pi, null)
    }

    /** Requirement 5.3 and 5.4: deliver [text] through the action's free-form RemoteInput. */
    fun reply(eventKey: String, index: Int, text: String): Boolean {
        if (text.isBlank()) return false
        val action = actionAt(eventKey, index) ?: return fail(eventKey)
        val pi = action.actionIntent ?: return fail(eventKey)
        val inputs = action.remoteInputs?.takeIf { it.isNotEmpty() } ?: return false
        val target = inputs.firstOrNull { it.allowFreeFormInput } ?: return false
        val results = Bundle().apply { putCharSequence(target.resultKey, text) }
        val fill = Intent()
        RemoteInput.addResultsToIntent(arrayOf(target), fill, results)
        return send(eventKey, pi, fill)
    }

    /** Requirement 5.5: dismiss (swipe-up) the notification through the listener. */
    fun dismiss(eventKey: String) {
        val sbnKey = IslandNotificationListener.sbnKeyOf(eventKey)
        try {
            IslandNotificationListener.instance?.cancelNotification(sbnKey)
        } catch (_: Exception) {
            // Listener disconnected; the event is ended below regardless.
        }
        hub.end(eventKey)
    }

    /** Requirement 5.6: body tap sends the notification's content intent. */
    fun openContent(eventKey: String): Boolean {
        val sbn = IslandNotificationListener.find(IslandNotificationListener.sbnKeyOf(eventKey))
            ?: return fail(eventKey)
        val pi = sbn.notification.contentIntent ?: return false
        val ok = send(eventKey, pi, null)
        if (ok) hub.end(eventKey)
        return ok
    }

    private fun actionAt(eventKey: String, index: Int): Notification.Action? {
        val sbn = IslandNotificationListener.find(IslandNotificationListener.sbnKeyOf(eventKey)) ?: return null
        return sbn.notification.actions?.getOrNull(index)
    }

    private fun send(eventKey: String, pi: PendingIntent, fill: Intent?): Boolean = try {
        pi.send(context, 0, fill, null, null, null, sendOptions())
        true
    } catch (_: PendingIntent.CanceledException) {
        fail(eventKey)
    } catch (_: Exception) {
        fail(eventKey)
    }

    /** Android 14 and later block background activity starts unless the sender opts in. */
    private fun sendOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < 34) return null
        return ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            .toBundle()
    }

    private fun fail(eventKey: String): Boolean {
        hub.end(eventKey)
        return false
    }
}
