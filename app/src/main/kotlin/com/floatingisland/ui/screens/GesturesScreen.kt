package com.floatingisland.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.floatingisland.AppGraph
import com.floatingisland.IslandAccessibilityService
import com.floatingisland.R
import com.floatingisland.core.Gesture
import com.floatingisland.core.GestureAction
import com.floatingisland.core.GestureMap
import com.floatingisland.core.HapticPattern
import com.floatingisland.core.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Gestures screen (Requirements 15.1, 15.7, 16.2, 16.3, 16.4, 23.7).
 *
 * - Each gesture gets an action from a dropdown. Screenshot is shown but disabled while the
 *   accessibility service is off (15.7).
 * - Launch app needs a package, chosen from the launchable apps (stored as `launchPackage`).
 * - Haptic settings are not shown when the device has no vibrator (16.4). Picking a pattern plays it (16.3).
 */
@Composable
fun GesturesScreen(
    graph: AppGraph,
    settings: Settings,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val accessibilityConnected by IslandAccessibilityService.connected.collectAsState()
    val screenshotAvailable = accessibilityConnected || IslandAccessibilityService.isEnabled()
    val hasVibrator = remember(graph) { graph.haptics.hasVibrator() }
    var showAppPicker by remember { mutableStateOf(false) }

    fun setAction(gesture: Gesture, action: GestureAction) {
        val next = GestureMap(settings.gestures.actions + (gesture to action))
        scope.launch { graph.settings.setGestures(next) }
        if (action == GestureAction.LaunchApp && settings.launchPackage == null) showAppPicker = true
    }

    val gestureLabels = listOf(
        Gesture.Tap to R.string.gesture_tap,
        Gesture.LongPress to R.string.gesture_long_press,
        Gesture.SwipeLeft to R.string.gesture_swipe_left,
        Gesture.SwipeRight to R.string.gesture_swipe_right,
        Gesture.SwipeDown to R.string.gesture_swipe_down,
    )
    val assigned = Gesture.entries.map { settings.gestures.actionFor(it) }
    val launchAssigned = GestureAction.LaunchApp in assigned
    val screenshotAssigned = GestureAction.Screenshot in assigned

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.gestures_assign_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.gestures_assign_hint),
            style = MaterialTheme.typography.bodyMedium,
        )

        for ((gesture, labelRes) in gestureLabels) {
            GestureRow(
                label = stringResource(labelRes),
                action = settings.gestures.actionFor(gesture),
                screenshotAvailable = screenshotAvailable,
                onSelect = { setAction(gesture, it) },
            )
        }

        if (launchAssigned) {
            val appLabel = settings.launchPackage?.let { appLabel(context, it) }
                ?: stringResource(R.string.gesture_launch_app_none)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.gesture_launch_app_label, appLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAppPicker = true }) {
                    Text(stringResource(R.string.gesture_launch_app_choose))
                }
            }
            if (settings.launchPackage == null) {
                Text(
                    stringResource(R.string.gesture_launch_app_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (screenshotAssigned && !screenshotAvailable) {
            Text(
                stringResource(R.string.gesture_screenshot_needs_accessibility),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (hasVibrator) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                stringResource(R.string.haptics_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = settings.haptics.enabled,
                        role = Role.Switch,
                        onValueChange = { on ->
                            scope.launch { graph.settings.updateHaptics { it.copy(enabled = on) } }
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.haptics_toggle),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = settings.haptics.enabled, onCheckedChange = null)
            }

            Text(
                stringResource(R.string.haptics_pattern_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            for (pattern in HapticPattern.entries) {
                val name = stringResource(patternLabel(pattern))
                val selected = settings.haptics.pattern == pattern
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = {
                                scope.launch { graph.settings.updateHaptics { it.copy(pattern = pattern) } }
                                graph.haptics.preview(pattern)
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(
                        name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f),
                    )
                    val previewDescription = stringResource(R.string.haptics_preview_description, name)
                    TextButton(
                        onClick = { graph.haptics.preview(pattern) },
                        modifier = Modifier.semantics { contentDescription = previewDescription },
                    ) {
                        Text(stringResource(R.string.haptics_preview))
                    }
                }
            }
        }
    }

    if (showAppPicker) {
        AppPickerDialog(
            onDismiss = { showAppPicker = false },
            onPick = { pkg ->
                showAppPicker = false
                scope.launch { graph.settings.setLaunchPackage(pkg) }
            },
        )
    }
}

@Composable
private fun GestureRow(
    label: String,
    action: GestureAction,
    screenshotAvailable: Boolean,
    onSelect: (GestureAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val actionName = stringResource(actionLabel(action))
    val description = stringResource(R.string.gesture_action_picker_description, label, actionName)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.semantics { contentDescription = description },
            ) {
                Text(actionName)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (option in GestureAction.entries) {
                    val enabled = option != GestureAction.Screenshot || screenshotAvailable
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(stringResource(actionLabel(option)))
                                if (!enabled) {
                                    Text(
                                        stringResource(R.string.gesture_screenshot_unavailable),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        },
                        enabled = enabled,
                        onClick = {
                            expanded = false
                            onSelect(option)
                        },
                    )
                }
            }
        }
    }
}

private data class LaunchableApp(val packageName: String, val label: String)

@Composable
private fun AppPickerDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val apps by produceState<List<LaunchableApp>?>(initialValue = null, context) {
        value = withContext(Dispatchers.Default) { launchableApps(context) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gesture_launch_app_dialog_title)) },
        text = {
            val list = apps
            when {
                list == null -> Unit
                list.isEmpty() -> Text(stringResource(R.string.gesture_launch_app_dialog_empty))
                else -> LazyColumn {
                    items(list, key = { it.packageName }) { app ->
                        Text(
                            app.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onPick(app.packageName) }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.gesture_launch_app_dialog_cancel))
            }
        },
    )
}

/** Visibility comes from the `<queries>` launcher intent in the manifest, not QUERY_ALL_PACKAGES. */
private fun launchableApps(context: Context): List<LaunchableApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { LaunchableApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

private fun appLabel(context: Context, packageName: String): String = try {
    val pm = context.packageManager
    pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
} catch (_: Exception) {
    packageName
}

private fun actionLabel(action: GestureAction): Int = when (action) {
    GestureAction.None -> R.string.gesture_action_none
    GestureAction.Expand -> R.string.gesture_action_expand
    GestureAction.LaunchApp -> R.string.gesture_action_launch_app
    GestureAction.Screenshot -> R.string.gesture_action_screenshot
    GestureAction.Torch -> R.string.gesture_action_torch
    GestureAction.Assistant -> R.string.gesture_action_assistant
    GestureAction.Dismiss -> R.string.gesture_action_dismiss
    GestureAction.QuickControls -> R.string.gesture_action_quick_controls
}

private fun patternLabel(pattern: HapticPattern): Int = when (pattern) {
    HapticPattern.Tick -> R.string.haptic_pattern_tick
    HapticPattern.Click -> R.string.haptic_pattern_click
    HapticPattern.DoubleClick -> R.string.haptic_pattern_double_click
    HapticPattern.Heavy -> R.string.haptic_pattern_heavy
}
