package com.floatingisland.core

enum class HapticPattern { Tick, Click, DoubleClick, Heavy }

data class LayoutSettings(
    val offsetX: Int = 0,
    val offsetY: Int = 0,
    val width: Int = 0,   // 0 = derive from the cutout
    val height: Int = 0,  // 0 = derive from the cutout
    val alignment: Alignment = Alignment.Center,
)

data class Appearance(
    val opacityPercent: Int = 100,
    val outlineDp: Int = 0,
    val cornerRadiusDp: Int = 20,
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val animStyle: AnimStyle = AnimStyle.Smooth,
    val animSpeed: Float = 1f,
    val autoCollapse: Boolean = true,
    val autoCollapseSec: Int = 6,
)

data class NotificationSettings(
    val allowList: Set<String> = emptySet(),
    val style: NotifStyle = NotifStyle.Compact,
    val displaySec: Int = 5,
    val filterSilent: Boolean = true,
    val filterLowPriority: Boolean = true,
)

data class CardSettings(
    val order: List<CardType> = CardType.defaultOrder,
    val enabled: Set<CardType> = CardType.entries.toSet(),
)

data class GestureMap(val actions: Map<Gesture, GestureAction>) {
    fun actionFor(gesture: Gesture): GestureAction = actions[gesture] ?: GestureAction.None

    companion object {
        val Default = GestureMap(
            mapOf(
                Gesture.Tap to GestureAction.Expand,
                Gesture.LongPress to GestureAction.QuickControls,
                Gesture.SwipeLeft to GestureAction.None,
                Gesture.SwipeRight to GestureAction.None,
                Gesture.SwipeDown to GestureAction.Expand,
            ),
        )
    }
}

data class HapticSettings(
    val enabled: Boolean = false,
    val pattern: HapticPattern = HapticPattern.Tick,
)

data class Settings(
    val masterOn: Boolean = false,
    val onboardingDone: Boolean = false,
    val layoutPortrait: LayoutSettings = LayoutSettings(),
    val layoutLandscape: LayoutSettings = LayoutSettings(),
    val appearance: Appearance = Appearance(),
    val notifications: NotificationSettings = NotificationSettings(),
    val cards: CardSettings = CardSettings(),
    val gestures: GestureMap = GestureMap.Default,
    val haptics: HapticSettings = HapticSettings(),
    val system: Set<SystemKind> = SystemKind.entries.toSet(),
    val showOnLockScreen: Boolean = false,
    val unlockAnimation: Boolean = true,
    val hideWhileAppOpen: Boolean = true,
    val excludedApps: Set<String> = emptySet(),
    /** Package opened by the LaunchApp gesture action. Null when none is chosen. */
    val launchPackage: String? = null,
)
