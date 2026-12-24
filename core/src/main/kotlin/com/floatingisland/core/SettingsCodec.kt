package com.floatingisland.core

/**
 * Converts [Settings] to and from a flat key-value map (the DataStore form).
 * Values are Int, Boolean, Float or String. Sets and lists use a \u001F-delimited string.
 * A missing or unparseable key takes its default.
 */
object SettingsCodec {
    const val DELIM = '\u001F'

    fun encode(s: Settings): Map<String, Any> {
        val m = LinkedHashMap<String, Any>()
        m["masterOn"] = s.masterOn
        m["onboardingDone"] = s.onboardingDone
        encodeLayout(m, "layoutP.", s.layoutPortrait)
        encodeLayout(m, "layoutL.", s.layoutLandscape)
        val a = s.appearance
        m["app.opacity"] = a.opacityPercent
        m["app.outlineDp"] = a.outlineDp
        m["app.corner"] = a.cornerRadiusDp
        m["app.theme"] = a.theme.name
        m["app.dynamic"] = a.dynamicColor
        m["app.animStyle"] = a.animStyle.name
        m["app.animSpeed"] = a.animSpeed
        m["app.autoCollapse"] = a.autoCollapse
        m["app.autoCollapseSec"] = a.autoCollapseSec
        val n = s.notifications
        m["notif.allowList"] = joinStrings(n.allowList)
        m["notif.style"] = n.style.name
        m["notif.displaySec"] = n.displaySec
        m["notif.filterSilent"] = n.filterSilent
        m["notif.filterLow"] = n.filterLowPriority
        m["cards.order"] = joinStrings(s.cards.order.map { it.name })
        m["cards.enabled"] = joinStrings(s.cards.enabled.map { it.name })
        for (g in Gesture.entries) m["gesture.${g.name}"] = s.gestures.actionFor(g).name
        m["haptic.enabled"] = s.haptics.enabled
        m["haptic.pattern"] = s.haptics.pattern.name
        m["system"] = joinStrings(s.system.map { it.name })
        m["showOnLockScreen"] = s.showOnLockScreen
        m["unlockAnimation"] = s.unlockAnimation
        m["hideWhileAppOpen"] = s.hideWhileAppOpen
        m["excludedApps"] = joinStrings(s.excludedApps)
        m["launchPackage"] = s.launchPackage ?: ""
        return m
    }

    fun decode(m: Map<String, Any>): Settings {
        val d = Settings()
        val da = d.appearance
        val dn = d.notifications
        val appearance = Appearance(
            opacityPercent = m.int("app.opacity", da.opacityPercent),
            outlineDp = m.int("app.outlineDp", da.outlineDp),
            cornerRadiusDp = m.int("app.corner", da.cornerRadiusDp),
            theme = m.enum("app.theme", da.theme),
            dynamicColor = m.bool("app.dynamic", da.dynamicColor),
            animStyle = m.enum("app.animStyle", da.animStyle),
            animSpeed = m.float("app.animSpeed", da.animSpeed),
            autoCollapse = m.bool("app.autoCollapse", da.autoCollapse),
            autoCollapseSec = m.int("app.autoCollapseSec", da.autoCollapseSec),
        )
        val notifications = NotificationSettings(
            allowList = m.strings("notif.allowList")?.toSet() ?: dn.allowList,
            style = m.enum("notif.style", dn.style),
            displaySec = m.int("notif.displaySec", dn.displaySec),
            filterSilent = m.bool("notif.filterSilent", dn.filterSilent),
            filterLowPriority = m.bool("notif.filterLow", dn.filterLowPriority),
        )
        val cards = CardSettings(
            order = m.enumList<CardType>("cards.order")?.distinct() ?: d.cards.order,
            enabled = m.enumList<CardType>("cards.enabled")?.toSet() ?: d.cards.enabled,
        )
        val gestures = GestureMap(
            Gesture.entries.associateWith { g ->
                m.enum("gesture.${g.name}", d.gestures.actionFor(g))
            },
        )
        val haptics = HapticSettings(
            enabled = m.bool("haptic.enabled", d.haptics.enabled),
            pattern = m.enum("haptic.pattern", d.haptics.pattern),
        )
        return Settings(
            masterOn = m.bool("masterOn", d.masterOn),
            onboardingDone = m.bool("onboardingDone", d.onboardingDone),
            layoutPortrait = decodeLayout(m, "layoutP.", d.layoutPortrait),
            layoutLandscape = decodeLayout(m, "layoutL.", d.layoutLandscape),
            appearance = appearance,
            notifications = notifications,
            cards = cards,
            gestures = gestures,
            haptics = haptics,
            system = m.enumList<SystemKind>("system")?.toSet() ?: d.system,
            showOnLockScreen = m.bool(
                "showOnLockScreen",
                // Legacy key: hideOnLockScreen is the inverse of showOnLockScreen.
                if (m.containsKey("hideOnLockScreen")) !m.bool("hideOnLockScreen", !d.showOnLockScreen)
                else d.showOnLockScreen,
            ),
            unlockAnimation = m.bool("unlockAnimation", d.unlockAnimation),
            hideWhileAppOpen = m.bool("hideWhileAppOpen", d.hideWhileAppOpen),
            excludedApps = m.strings("excludedApps")?.toSet() ?: d.excludedApps,
            launchPackage = (m["launchPackage"] as? String)?.takeIf { it.isNotEmpty() },
        )
    }

    private fun encodeLayout(m: MutableMap<String, Any>, p: String, l: LayoutSettings) {
        m[p + "offsetX"] = l.offsetX
        m[p + "offsetY"] = l.offsetY
        m[p + "width"] = l.width
        m[p + "height"] = l.height
        m[p + "alignment"] = l.alignment.name
    }

    private fun decodeLayout(m: Map<String, Any>, p: String, d: LayoutSettings) = LayoutSettings(
        offsetX = m.int(p + "offsetX", d.offsetX),
        offsetY = m.int(p + "offsetY", d.offsetY),
        width = m.int(p + "width", d.width),
        height = m.int(p + "height", d.height),
        alignment = m.enum(p + "alignment", d.alignment),
    )

    /** Joins strings with the delimiter. An empty collection encodes as "". */
    private fun joinStrings(items: Collection<String>): String = items.joinToString(DELIM.toString())

    private fun Map<String, Any>.strings(key: String): List<String>? {
        val v = this[key] as? String ?: return null
        return if (v.isEmpty()) emptyList() else v.split(DELIM)
    }

    private inline fun <reified E : Enum<E>> Map<String, Any>.enumList(key: String): List<E>? {
        val raw = strings(key) ?: return null
        // Unknown names (for example from a newer version) are dropped.
        return raw.mapNotNull { n -> enumValues<E>().firstOrNull { it.name == n } }
    }

    private inline fun <reified E : Enum<E>> Map<String, Any>.enum(key: String, default: E): E {
        val v = this[key] as? String ?: return default
        return enumValues<E>().firstOrNull { it.name == v } ?: default
    }

    private fun Map<String, Any>.int(key: String, default: Int): Int = when (val v = this[key]) {
        is Int -> v
        is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else default
        is String -> v.toIntOrNull() ?: default
        else -> default
    }

    private fun Map<String, Any>.bool(key: String, default: Boolean): Boolean = when (val v = this[key]) {
        is Boolean -> v
        is String -> when (v) {
            "true" -> true
            "false" -> false
            else -> default
        }
        else -> default
    }

    private fun Map<String, Any>.float(key: String, default: Float): Float {
        val f = when (val v = this[key]) {
            is Float -> v
            is Double -> v.toFloat()
            is Int -> v.toFloat()
            is String -> v.toFloatOrNull()
            else -> null
        }
        return if (f == null || f.isNaN() || f.isInfinite()) default else f
    }
}
