package com.floatingisland.ui.screens

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.floatingisland.AppGraph
import com.floatingisland.IslandAccessibilityService
import com.floatingisland.R
import com.floatingisland.core.CardType
import com.floatingisland.core.NotifStyle
import com.floatingisland.core.Settings
import com.floatingisland.ui.components.AppPicker
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val MIN_DURATION_SEC = 2
private const val MAX_DURATION_SEC = 30

@Composable
fun NotificationsScreen(
    graph: AppGraph,
    settings: Settings,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val n = settings.notifications

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Allow_List (Requirement 4.11, 23.5)
        SectionCard(stringResource(R.string.notif_allow_title)) {
            Text(
                stringResource(R.string.notif_allow_hint) + " " +
                    stringResource(R.string.notif_allow_count, n.allowList.size),
                style = MaterialTheme.typography.bodyMedium,
            )
            AppPicker(
                selected = n.allowList,
                onToggle = { pkg, checked ->
                    scope.launch {
                        graph.settings.updateNotifications {
                            it.copy(allowList = if (checked) it.allowList + pkg else it.allowList - pkg)
                        }
                    }
                },
            )
        }

        // Style
        SectionCard(stringResource(R.string.notif_style_title)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (style in NotifStyle.entries) {
                    FilterChip(
                        selected = n.style == style,
                        onClick = { scope.launch { graph.settings.updateNotifications { it.copy(style = style) } } },
                        label = {
                            Text(
                                stringResource(
                                    if (style == NotifStyle.Compact) R.string.notif_style_compact
                                    else R.string.notif_style_expanded,
                                ),
                            )
                        },
                    )
                }
            }
        }

        // Display duration, 2 to 30 seconds (Requirement 23.5)
        SectionCard(stringResource(R.string.notif_duration_title)) {
            var dragging by remember { mutableStateOf(false) }
            var draft by remember { mutableFloatStateOf(n.displaySec.toFloat()) }
            val shown = if (dragging) draft.roundToInt() else n.displaySec
            Text(stringResource(R.string.notif_duration_value, shown), style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = if (dragging) draft else n.displaySec.toFloat(),
                onValueChange = {
                    dragging = true
                    draft = it
                },
                onValueChangeFinished = {
                    val sec = draft.roundToInt().coerceIn(MIN_DURATION_SEC, MAX_DURATION_SEC)
                    scope.launch {
                        graph.settings.updateNotifications { it.copy(displaySec = sec) }
                        dragging = false
                    }
                },
                valueRange = MIN_DURATION_SEC.toFloat()..MAX_DURATION_SEC.toFloat(),
                steps = MAX_DURATION_SEC - MIN_DURATION_SEC - 1,
            )
        }

        // Filters
        SectionCard(stringResource(R.string.notif_filters_title)) {
            SwitchRow(stringResource(R.string.notif_filter_silent), n.filterSilent) { on ->
                scope.launch { graph.settings.updateNotifications { it.copy(filterSilent = on) } }
            }
            SwitchRow(stringResource(R.string.notif_filter_low_priority), n.filterLowPriority) { on ->
                scope.launch { graph.settings.updateNotifications { it.copy(filterLowPriority = on) } }
            }
        }

        // Send test (Requirement 18.1)
        SectionCard(stringResource(R.string.notif_send_test)) {
            Text(stringResource(R.string.notif_send_test_hint), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { graph.hub.injectSample(CardType.Notification) }) {
                Text(stringResource(R.string.notif_send_test))
            }
        }

        // Excluded_App_List (Requirement 23.9, 23.10)
        ExcludedAppsSection(graph, settings)
    }
}

@Composable
private fun ExcludedAppsSection(graph: AppGraph, settings: Settings) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val connected by IslandAccessibilityService.connected.collectAsState()
    val available = connected || IslandAccessibilityService.isEnabled()

    SectionCard(stringResource(R.string.notif_excluded_title)) {
        if (!available) {
            Text(stringResource(R.string.notif_excluded_unavailable), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.accessibility_service_description),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
            ) { Text(stringResource(R.string.notif_excluded_open_accessibility)) }
        } else {
            Text(stringResource(R.string.notif_excluded_hint), style = MaterialTheme.typography.bodyMedium)
            AppPicker(
                selected = settings.excludedApps,
                onToggle = { pkg, checked ->
                    val next = if (checked) settings.excludedApps + pkg else settings.excludedApps - pkg
                    scope.launch { graph.settings.setExcludedApps(next) }
                },
            )
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
