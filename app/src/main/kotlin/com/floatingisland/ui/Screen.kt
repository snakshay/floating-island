package com.floatingisland.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.floatingisland.R

/** Destinations of the settings UI. State-based navigation, no navigation library. */
sealed interface Screen {
    /** Stable key used to save and restore the current screen. */
    val route: String

    @get:StringRes
    val label: Int

    @get:DrawableRes
    val icon: Int

    data object Onboarding : Screen {
        override val route = "onboarding"
        override val label = R.string.nav_onboarding
        override val icon = R.drawable.ic_security
    }

    data object Home : Screen {
        override val route = "home"
        override val label = R.string.nav_home
        override val icon = R.drawable.ic_phone_android
    }

    data object Appearance : Screen {
        override val route = "appearance"
        override val label = R.string.nav_appearance
        override val icon = R.drawable.ic_palette
    }

    data object Notifications : Screen {
        override val route = "notifications"
        override val label = R.string.nav_notifications
        override val icon = R.drawable.ic_notifications
    }

    data object Integrations : Screen {
        override val route = "integrations"
        override val label = R.string.nav_integrations
        override val icon = R.drawable.ic_extension
    }

    data object Gestures : Screen {
        override val route = "gestures"
        override val label = R.string.nav_gestures
        override val icon = R.drawable.ic_gesture
    }

    data object About : Screen {
        override val route = "about"
        override val label = R.string.nav_about
        override val icon = R.drawable.ic_info
    }

    companion object {
        /** Screens shown in the bottom bar (at most five). */
        val bottomBar: List<Screen> = listOf(Home, Appearance, Notifications, Integrations, Gestures)

        /** Screens shown in the navigation rail on wide windows. */
        val rail: List<Screen> = bottomBar + About

        private val all = listOf(Onboarding, Home, Appearance, Notifications, Integrations, Gestures, About)

        fun fromRoute(route: String?): Screen = all.firstOrNull { it.route == route } ?: Home
    }
}
