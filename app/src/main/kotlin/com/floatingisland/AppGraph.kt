package com.floatingisland

import android.content.Context
import com.floatingisland.data.IslandHub
import com.floatingisland.haptics.Haptics
import com.floatingisland.data.SettingsRepository

/** Manual dependency container, created once by [IslandApp]. */
class AppGraph(context: Context) {
    val haptics = Haptics(context)
    val settings = SettingsRepository(context)
    val hub = IslandHub()
    val notificationActions = com.floatingisland.sources.NotificationActionsBridge(context.applicationContext, hub)
}
