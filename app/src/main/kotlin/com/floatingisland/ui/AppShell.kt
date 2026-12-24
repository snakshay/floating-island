package com.floatingisland.ui

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.floatingisland.ui.components.ExpressiveNavBar
import com.floatingisland.ui.components.NavBarItem
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.floatingisland.AppGraph
import com.floatingisland.core.Settings
import com.floatingisland.core.ThemeMode
import com.floatingisland.ui.screens.AboutScreen
import com.floatingisland.ui.screens.AppearanceScreen
import com.floatingisland.ui.screens.GesturesScreen
import com.floatingisland.ui.screens.HomeScreen
import com.floatingisland.ui.screens.IntegrationsScreen
import com.floatingisland.ui.screens.NotificationsScreen
import com.floatingisland.ui.screens.OnboardingScreen
import kotlinx.coroutines.launch

/** Window width, in dp, from which the navigation rail replaces the bottom bar. */
private const val RAIL_MIN_WIDTH_DP = 600

private val ScreenSaver = Saver<Screen, String>(save = { it.route }, restore = { Screen.fromRoute(it) })

/**
 * Root of the settings UI: theme, onboarding gate, navigation and back handling.
 * Onboarding is shown first until [Settings.onboardingDone] is set (Requirement 22.1).
 */
@Composable
fun AppShell(graph: AppGraph) {
    // Null while the first DataStore read is pending.
    val loaded by graph.settings.settings.collectAsStateWithLifecycle<Settings?>(initialValue = null)
    val settings = loaded
    val scope = rememberCoroutineScope()

    IslandTheme(settings?.appearance) {
        val dark = isDarkFor(settings?.appearance?.theme ?: ThemeMode.System)
        SystemBarsEffect(dark)

        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when {
                settings == null -> Unit
                !settings.onboardingDone -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    OnboardingScreen(
                        graph = graph,
                        settings = settings,
                        onFinished = { scope.launch { graph.settings.setOnboardingDone(true) } },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                else -> MainContent(graph, settings)
            }
        }
    }
}

@Composable
private fun MainContent(graph: AppGraph, settings: Settings) {
    var current by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf<Screen>(Screen.Home) }
    // Back from any screen other than Home returns to Home; Home lets the system handle back.
    BackHandler(enabled = current != Screen.Home) { current = Screen.Home }

    val wide = LocalConfiguration.current.screenWidthDp >= RAIL_MIN_WIDTH_DP
    val onNavigate: (Screen) -> Unit = { current = it }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            NavigationRail {
                for (screen in Screen.rail) {
                    NavigationRailItem(
                        selected = current == screen,
                        onClick = { current = screen },
                        icon = { Icon(painterResource(screen.icon), contentDescription = null) },
                        label = { Text(stringResource(screen.label)) },
                    )
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End),
                    ),
            ) {
                ScreenContent(current, graph, settings, onNavigate)
            }
        }
    } else {
        val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val navItems = Screen.bottomBar.map { NavBarItem(stringResource(it.label), it.icon) }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                    // Keep the last rows of a scrolling screen clear of the floating bar.
                    .padding(bottom = FLOATING_BAR_HEIGHT + bottomInset),
            ) {
                ScreenContent(current, graph, settings, onNavigate)
            }
            ExpressiveNavBar(
                items = navItems,
                selectedIndex = Screen.bottomBar.indexOf(current).coerceAtLeast(0),
                onSelect = { current = Screen.bottomBar[it] },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp + bottomInset),
            )
        }
    }
}

private val FLOATING_BAR_HEIGHT = 88.dp

@Composable
private fun ScreenContent(
    screen: Screen,
    graph: AppGraph,
    settings: Settings,
    onNavigate: (Screen) -> Unit,
) {
    val modifier = Modifier.fillMaxSize()
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            // Slide toward the side the new destination sits on, like the bar order.
            val forward = Screen.rail.indexOf(targetState) >= Screen.rail.indexOf(initialState)
            val dir = if (forward) 1 else -1
            (fadeIn(tween(260)) + slideInHorizontally(tween(320)) { it / 8 * dir }) togetherWith
                (fadeOut(tween(160)) + slideOutHorizontally(tween(320)) { -it / 8 * dir })
        },
        label = "screen",
    ) { target ->
        when (target) {
            // Onboarding is gated by settings; it never appears as a navigation target.
            Screen.Onboarding, Screen.Home -> HomeScreen(graph, settings, onNavigate, modifier)
            Screen.Appearance -> AppearanceScreen(graph, settings, modifier)
            Screen.Notifications -> NotificationsScreen(graph, settings, modifier)
            Screen.Integrations -> IntegrationsScreen(graph, settings, modifier)
            Screen.Gestures -> GesturesScreen(graph, settings, modifier)
            Screen.About -> AboutScreen(graph, settings, modifier)
        }
    }
}

/** Keeps system bar icon contrast in step with the app's own theme choice. */
@Composable
private fun SystemBarsEffect(dark: Boolean) {
    val activity = LocalContext.current as? ComponentActivity ?: return
    DisposableEffect(dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
        )
        onDispose { }
    }
}
