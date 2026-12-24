package com.floatingisland.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.floatingisland.core.Appearance
import com.floatingisland.core.ThemeMode

/** True when the app UI should be dark for [mode] (Requirement 19.2). */
@Composable
fun isDarkFor(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
    ThemeMode.System -> isSystemInDarkTheme()
}

/**
 * Material 3 theme for the settings UI. Light, dark or system, with dynamic color on
 * Android 12+ when [Appearance.dynamicColor] is on (Requirements 19.2, 19.3).
 * A null [appearance] (settings still loading) uses the system defaults.
 */
@Composable
fun IslandTheme(appearance: Appearance?, content: @Composable () -> Unit) {
    val dark = isDarkFor(appearance?.theme ?: ThemeMode.System)
    val dynamic = (appearance?.dynamicColor ?: true) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val context = LocalContext.current
    val colors = when {
        dynamic && dark -> dynamicDarkColorScheme(context)
        dynamic -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}
