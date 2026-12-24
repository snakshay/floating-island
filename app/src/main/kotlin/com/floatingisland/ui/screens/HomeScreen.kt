package com.floatingisland.ui.screens

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.floatingisland.AppGraph
import com.floatingisland.IslandService
import com.floatingisland.R
import com.floatingisland.core.BackgroundHelp
import com.floatingisland.core.CardType
import com.floatingisland.core.Gesture
import com.floatingisland.core.IslandState
import com.floatingisland.core.MakerKey
import com.floatingisland.core.Settings
import com.floatingisland.data.IslandHub
import com.floatingisland.overlay.IslandOverlay
import com.floatingisland.overlay.cards.CardCallbacks
import com.floatingisland.overlay.cards.IslandCards
import com.floatingisland.ui.Screen
import com.floatingisland.ui.permissions.AppPermission
import com.floatingisland.ui.permissions.PermissionState
import com.floatingisland.ui.permissions.rememberPermissionState
import kotlinx.coroutines.launch

/**
 * Home screen (Requirements 18.4, 22.6, 23.1, 23.2, 23.3, 24.6, 24.7).
 *
 * Master toggle (disabled without the overlay permission), live preview using the real
 * [IslandOverlay], permission status rows, battery optimization button, maker-specific
 * background instructions and a link to About.
 */
@Composable
fun HomeScreen(
    graph: AppGraph,
    settings: Settings,
    onNavigate: (Screen) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingEnable by remember { mutableStateOf(false) }

    fun enable() {
        scope.launch { graph.settings.setMasterOn(true) }
        IslandService.start(context)
    }

    // Requirement 22.8: ask for POST_NOTIFICATIONS before the first service start. The service
    // starts whatever the answer is, because the island itself does not need that permission.
    val perms = rememberPermissionState { name, _ ->
        if (name == Manifest.permission.POST_NOTIFICATIONS && pendingEnable) {
            pendingEnable = false
            enable()
        }
    }

    val overlayOk = perms.isGranted(AppPermission.Overlay)

    fun setMaster(on: Boolean) {
        if (!on) {
            pendingEnable = false
            scope.launch { graph.settings.setMasterOn(false) }
            IslandService.stop(context)
        } else if (!perms.isGranted(AppPermission.PostNotifications)) {
            pendingEnable = true
            perms.request(AppPermission.PostNotifications)
        } else {
            enable()
        }
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MasterCard(
            masterOn = settings.masterOn,
            overlayOk = overlayOk,
            onToggle = ::setMaster,
            onGrantOverlay = { perms.request(AppPermission.Overlay) },
        )
        PreviewCard(settings)
        PermissionsCard(perms)
        BatteryCard(perms)
        MakerCard(context)
        TextButton(onClick = { onNavigate(Screen.About) }) {
            Text(stringResource(R.string.home_about_link))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun MasterCard(
    masterOn: Boolean,
    overlayOk: Boolean,
    onToggle: (Boolean) -> Unit,
    onGrantOverlay: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val enabled = overlayOk || masterOn
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = masterOn,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = onToggle,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.home_master_title), style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(if (masterOn) R.string.home_master_on else R.string.home_master_off),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Switch(checked = masterOn, onCheckedChange = null, enabled = enabled)
            }
            if (!overlayOk) {
                Text(stringResource(R.string.home_master_needs_overlay), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onGrantOverlay) { Text(stringResource(R.string.home_grant_overlay)) }
            }
        }
    }
}

@Composable
private fun PreviewCard(settings: Settings) {
    val description = stringResource(R.string.home_preview_description)
    var state by remember { mutableStateOf(IslandState.Compact) }
    val event = remember { IslandHub.sampleEvent(CardType.Notification, SystemClock.elapsedRealtime()) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(stringResource(R.string.home_preview_title))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF263238))
                    .padding(top = 8.dp)
                    .semantics { contentDescription = description },
            ) {
                IslandOverlay(
                    state = state,
                    appearance = settings.appearance,
                    sizeFor = ::previewSize,
                    onGesture = { gesture ->
                        if (gesture == Gesture.Tap) {
                            state = if (state == IslandState.Expanded) IslandState.Compact else IslandState.Expanded
                        }
                    },
                    haptics = null,
                ) { s ->
                    IslandCards(event, s, settings.appearance, keyguardShowing = false, callbacks = CardCallbacks.None)
                }
            }
            Text(stringResource(R.string.home_preview_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun previewSize(state: IslandState): DpSize = when (state) {
    IslandState.Expanded -> DpSize(300.dp, 120.dp)
    IslandState.Compact -> DpSize(200.dp, 40.dp)
    IslandState.Resting -> DpSize(100.dp, 28.dp)
    IslandState.Hidden -> DpSize(100.dp, 28.dp)
}

@Composable
private fun PermissionsCard(perms: PermissionState) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(stringResource(R.string.home_permissions_title))
            PermissionRow(R.string.home_perm_overlay, true, perms, AppPermission.Overlay)
            PermissionRow(R.string.home_perm_listener, true, perms, AppPermission.NotificationListener)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionRow(R.string.home_perm_post, false, perms, AppPermission.PostNotifications)
            }
            PermissionRow(R.string.home_perm_battery, false, perms, AppPermission.BatteryOptimization)
        }
    }
}

@Composable
private fun PermissionRow(label: Int, required: Boolean, perms: PermissionState, permission: AppPermission) {
    val granted = perms.isGranted(permission)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            val kind = stringResource(if (required) R.string.home_perm_required else R.string.home_perm_optional)
            val status = stringResource(if (granted) R.string.home_perm_granted else R.string.home_perm_not_granted)
            Text("$kind, $status", style = MaterialTheme.typography.bodySmall)
        }
        if (!granted) {
            OutlinedButton(onClick = { perms.request(permission) }) { Text(stringResource(R.string.home_perm_grant)) }
        }
    }
}

@Composable
private fun BatteryCard(perms: PermissionState) {
    val exempt = perms.isGranted(AppPermission.BatteryOptimization)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(stringResource(R.string.home_battery_title))
            if (exempt) {
                Text(stringResource(R.string.home_battery_done), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(stringResource(R.string.home_battery_body), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { perms.request(AppPermission.BatteryOptimization) }) {
                    Text(stringResource(R.string.home_battery_button))
                }
            }
        }
    }
}

@Composable
private fun MakerCard(context: Context) {
    val text = when (BackgroundHelp.keyFor(Build.MANUFACTURER)) {
        MakerKey.Samsung -> R.string.home_maker_samsung
        MakerKey.Xiaomi -> R.string.home_maker_xiaomi
        MakerKey.OnePlus -> R.string.home_maker_oneplus
        MakerKey.Huawei -> R.string.home_maker_huawei
        MakerKey.Generic -> R.string.home_maker_generic
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(stringResource(R.string.home_maker_title))
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(com.floatingisland.ui.permissions.Permissions.appDetailsIntent(context))
                }
            }) { Text(stringResource(R.string.home_maker_open_settings)) }
        }
    }
}
