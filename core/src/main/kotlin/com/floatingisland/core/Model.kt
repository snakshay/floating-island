package com.floatingisland.core

enum class CardType {
    Call, Navigation, Media, Timer, Recording, Transfer, Charging, Notification, System;

    companion object {
        /** Highest priority first (Requirement 3.6). */
        val defaultOrder: List<CardType> = listOf(
            Call, Navigation, Media, Timer, Recording, Transfer, Charging, Notification, System,
        )
    }
}

data class IslandEvent(
    val key: String,              // stable id: "notif:<sbn key>", "media", "charging", ...
    val type: CardType,
    val content: CardContent,
    val postedAtMs: Long,
    val durationMs: Long?,        // null = lives until ended by its source
    val startExpanded: Boolean = false,
    val sourcePackage: String? = null,
)

/** One notification action button. Android types are mapped to this before reaching :core. */
data class ActionInfo(
    val title: String,
    val index: Int = 0,
    val acceptsReply: Boolean = false,
)

enum class PlugType { Ac, Usb, Wireless, Other }

enum class ChargeSpeed {
    Slow, Normal, Fast;

    companion object {
        /** Slow below 5 W, Normal below 18 W, Fast from 18 W. */
        fun of(watts: Float): ChargeSpeed = when {
            watts < 5f -> Slow
            watts < 18f -> Normal
            else -> Fast
        }
    }
}

enum class SystemKind { Wifi, Bluetooth, Hotspot, Vpn, Usb, Airplane, Ringer, Dnd }

sealed interface CardContent {
    data class Notification(
        val appPackage: String,
        val title: String,
        val text: String,
        val isPrivate: Boolean,
        val actions: List<ActionInfo>,
        val hasImage: Boolean,
        val accentColor: Int? = null,
    ) : CardContent

    data class Media(
        val title: String,
        val artist: String,
        val playing: Boolean,
        val positionMs: Long,
        val positionUpdatedAtMs: Long,
        val speed: Float,
        val durationMs: Long,
        val artworkKey: String? = null,
        val accentColor: Int? = null,
        val canSeek: Boolean = false,
    ) : CardContent

    data class Charging(
        val levelPercent: Int,
        val full: Boolean,
        val plug: PlugType = PlugType.Other,
        val voltageMv: Int? = null,
        val powerMw: Int? = null,
        val timeToFullMs: Long? = null,
    ) : CardContent
    data class Timer(val baseTimeMs: Long, val countDown: Boolean) : CardContent
    data class Transfer(val progress: Int, val max: Int, val indeterminate: Boolean, val done: Boolean) : CardContent
    data class Navigation(val title: String, val text: String) : CardContent
    data class Recording(val startedAtMs: Long) : CardContent
    data class Call(val displayName: String, val incoming: Boolean, val connectedAtMs: Long?) : CardContent
    data class System(val kind: SystemKind, val label: String, val on: Boolean) : CardContent
}

enum class Alignment { Left, Center, Right }

enum class ThemeMode { System, Light, Dark }

enum class AnimStyle { Smooth, Bouncy, Snappy }

enum class NotifStyle { Compact, Expanded }

enum class Gesture { Tap, LongPress, SwipeLeft, SwipeRight, SwipeDown }

/** Quick controls share this enum so Requirement 14.1 uses the same path as every other action. */
enum class GestureAction { None, Expand, LaunchApp, Screenshot, Torch, Assistant, Dismiss, QuickControls }
