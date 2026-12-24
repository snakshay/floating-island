package com.floatingisland

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/**
 * Starts [IslandService] after boot and after an app update when the master toggle is on
 * (Requirements 24.2, 24.3). The receiver is exported, so the action is checked explicitly.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val appContext = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val masterOn = appContext.appGraph.settings.settings.first().masterOn
                if (masterOn && Settings.canDrawOverlays(appContext)) {
                    IslandService.start(appContext)
                }
            } catch (_: Exception) {
                // Never crash the boot broadcast; the user can start the island from the app.
            } finally {
                pending.finish()
            }
        }
    }
}
