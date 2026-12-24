package com.floatingisland.ui.screens

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.floatingisland.AppGraph
import com.floatingisland.R
import com.floatingisland.core.CardType
import com.floatingisland.core.ListReorder
import com.floatingisland.core.Settings
import com.floatingisland.core.SystemKind
import com.floatingisland.ui.permissions.AppPermission
import com.floatingisland.ui.permissions.PermissionState
import com.floatingisland.ui.permissions.rememberPermissionState
import kotlinx.coroutines.launch

private val ROW_SPACING = 8.dp

/** Integrations: card switches, order, previews, system events and the lock-screen option. */
@Composable
fun IntegrationsScreen(
    graph: AppGraph,
    settings: Settings,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val perms = rememberPermissionState()
    val density = LocalDensity.current
    val spacingPx = with(density) { ROW_SPACING.toPx() }

    // Permission explanation shown before asking (Requirement 22.2).
    var explain by remember { mutableStateOf<AppPermission?>(null) }

    // Drag state. localOrder follows the saved order except while a drag is in progress.
    val savedOrder = remember(settings.cards.order) { completeOrder(settings.cards.order) }
    var localOrder by remember { mutableStateOf(savedOrder) }
    var dragging by remember { mutableStateOf<CardType?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(savedOrder) { if (dragging == null) localOrder = savedOrder }

    fun commitOrder(order: List<CardType>) {
        scope.launch { graph.settings.updateCards { it.copy(order = order) } }
    }

    fun moveCard(type: CardType, delta: Int) {
        val from = localOrder.indexOf(type)
        val next = ListReorder.move(localOrder, from, from + delta)
        if (next != localOrder) {
            localOrder = next
            commitOrder(next)
        }
    }

    fun setCardEnabled(type: CardType, on: Boolean) {
        scope.launch {
            graph.settings.updateCards {
                it.copy(enabled = if (on) it.enabled + type else it.enabled - type)
            }
        }
        if (on) {
            val missing = permissionsFor(type).firstOrNull { !perms.isGranted(it) }
            if (missing != null) explain = missing
        }
    }

    fun setSystemKind(kind: SystemKind, on: Boolean) {
        scope.launch {
            graph.settings.setSystemKinds(if (on) settings.system + kind else settings.system - kind)
        }
        if (on && kind == SystemKind.Bluetooth && !perms.isGranted(AppPermission.BluetoothConnect)) {
            explain = AppPermission.BluetoothConnect
        }
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.int_cards_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.int_cards_hint), style = MaterialTheme.typography.bodyMedium)

        Column(verticalArrangement = Arrangement.spacedBy(ROW_SPACING)) {
            localOrder.forEachIndexed { index, type ->
                val isDragged = dragging == type
                CardRow(
                    type = type,
                    enabled = type in settings.cards.enabled,
                    canMoveUp = index > 0,
                    canMoveDown = index < localOrder.lastIndex,
                    perms = perms,
                    onEnabledChange = { setCardEnabled(type, it) },
                    onMove = { moveCard(type, it) },
                    onPreview = { graph.hub.injectSample(type) },
                    onGrant = { explain = it },
                    modifier = Modifier
                        .onSizeChanged { if (!isDragged) rowHeightPx = it.height }
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragged) dragOffset else 0f }
                        .then(if (isDragged) Modifier.shadow(8.dp, MaterialTheme.shapes.medium) else Modifier),
                    handleModifier = Modifier.pointerInput(type) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                dragging = type
                                dragOffset = 0f
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val step = rowHeightPx + spacingPx
                                val i = localOrder.indexOf(type)
                                if (step > 0f) {
                                    if (dragOffset > step / 2 && i < localOrder.lastIndex) {
                                        localOrder = ListReorder.move(localOrder, i, i + 1)
                                        dragOffset -= step
                                    } else if (dragOffset < -step / 2 && i > 0) {
                                        localOrder = ListReorder.move(localOrder, i, i - 1)
                                        dragOffset += step
                                    }
                                }
                            },
                            onDragEnd = {
                                dragging = null
                                dragOffset = 0f
                                commitOrder(localOrder)
                            },
                            onDragCancel = {
                                dragging = null
                                dragOffset = 0f
                                localOrder = savedOrder
                            },
                        )
                    },
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.int_system_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.int_system_hint), style = MaterialTheme.typography.bodyMedium)
                SystemKind.entries.forEach { kind ->
                    IntegrationSwitchRow(
                        label = stringResource(systemKindLabel(kind)),
                        checked = kind in settings.system,
                        onChange = { setSystemKind(kind, it) },
                    )
                    if (kind == SystemKind.Bluetooth && kind in settings.system &&
                        !perms.isGranted(AppPermission.BluetoothConnect)
                    ) {
                        MissingPermissionRow(AppPermission.BluetoothConnect) { explain = it }
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.int_lock_title), style = MaterialTheme.typography.titleMedium)
                IntegrationSwitchRow(
                    label = stringResource(R.string.int_lock_hide),
                    checked = settings.hideOnLockScreen,
                    onChange = { on -> scope.launch { graph.settings.setHideOnLockScreen(on) } },
                )
                Text(stringResource(R.string.int_lock_hint), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    explain?.let { permission ->
        PermissionExplainDialog(
            permission = permission,
            perms = perms,
            onDismiss = { explain = null },
        )
    }
}

@Composable
private fun CardRow(
    type: CardType,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    perms: PermissionState,
    onEnabledChange: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
    onPreview: () -> Unit,
    onGrant: (AppPermission) -> Unit,
    modifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
) {
    val name = stringResource(cardLabel(type))
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val handleDescription = stringResource(R.string.int_drag_handle, name)
                Icon(
                    painterResource(R.drawable.ic_drag_handle),
                    contentDescription = null,
                    modifier = Modifier
                        .size(48.dp)
                        .padding(12.dp)
                        .semantics { contentDescription = handleDescription }
                        .then(handleModifier),
                )
                Icon(painterResource(cardIcon(type)), contentDescription = null, Modifier.size(24.dp))
                Text(
                    name,
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                val enableDescription = stringResource(R.string.int_enable_card, name)
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .semantics { contentDescription = enableDescription },
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onMove(-1) }, enabled = canMoveUp) {
                    Icon(
                        painterResource(R.drawable.ic_expand_more),
                        contentDescription = stringResource(R.string.int_move_up, name),
                        modifier = Modifier.rotate(180f),
                    )
                }
                IconButton(onClick = { onMove(1) }, enabled = canMoveDown) {
                    Icon(
                        painterResource(R.drawable.ic_expand_more),
                        contentDescription = stringResource(R.string.int_move_down, name),
                    )
                }
                IconButton(onClick = onPreview) {
                    Icon(
                        painterResource(R.drawable.ic_play_arrow),
                        contentDescription = stringResource(R.string.int_preview, name),
                    )
                }
            }
            if (enabled) {
                permissionsFor(type).filter { !perms.isGranted(it) }.forEach { permission ->
                    MissingPermissionRow(permission, onGrant)
                }
            }
        }
    }
}

@Composable
private fun MissingPermissionRow(permission: AppPermission, onGrant: (AppPermission) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.int_perm_missing) + ": " + stringResource(permissionLabel(permission)),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = { onGrant(permission) }) { Text(stringResource(R.string.int_perm_grant)) }
    }
}

@Composable
private fun PermissionExplainDialog(
    permission: AppPermission,
    perms: PermissionState,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.int_perm_dialog_title)) },
        text = { Text(stringResource(permissionExplanation(permission))) },
        confirmButton = {
            TextButton(onClick = {
                perms.request(permission)
                onDismiss()
            }) {
                Text(stringResource(R.string.int_perm_grant))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.int_perm_later)) }
        },
    )
}

@Composable
private fun IntegrationSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics { })
    }
}

/** The saved order, with any missing card types appended so every card stays listed. */
private fun completeOrder(order: List<CardType>): List<CardType> {
    val distinct = order.distinct()
    return distinct + CardType.defaultOrder.filter { it !in distinct }
}

/** Permissions a card uses, required first. Recording and the others need none. */
private fun permissionsFor(type: CardType): List<AppPermission> = when (type) {
    CardType.Call -> listOf(AppPermission.ReadPhoneState, AppPermission.ReadContacts)
    CardType.Media -> listOf(AppPermission.NotificationListener)
    else -> emptyList()
}

private fun permissionLabel(p: AppPermission): Int = when (p) {
    AppPermission.ReadPhoneState -> R.string.int_perm_label_phone_state
    AppPermission.ReadContacts -> R.string.int_perm_label_contacts
    AppPermission.NotificationListener -> R.string.int_perm_label_listener
    else -> R.string.int_perm_label_bluetooth
}

private fun permissionExplanation(p: AppPermission): Int = when (p) {
    AppPermission.ReadPhoneState -> R.string.int_perm_phone_state
    AppPermission.ReadContacts -> R.string.int_perm_contacts
    AppPermission.NotificationListener -> R.string.int_perm_listener
    else -> R.string.int_perm_bluetooth
}

private fun cardLabel(t: CardType): Int = when (t) {
    CardType.Call -> R.string.int_card_call
    CardType.Navigation -> R.string.int_card_navigation
    CardType.Media -> R.string.int_card_media
    CardType.Timer -> R.string.int_card_timer
    CardType.Recording -> R.string.int_card_recording
    CardType.Transfer -> R.string.int_card_transfer
    CardType.Charging -> R.string.int_card_charging
    CardType.Notification -> R.string.int_card_notification
    CardType.System -> R.string.int_card_system
}

private fun cardIcon(t: CardType): Int = when (t) {
    CardType.Call -> R.drawable.ic_call
    CardType.Navigation -> R.drawable.ic_navigation
    CardType.Media -> R.drawable.ic_music_note
    CardType.Timer -> R.drawable.ic_timer
    CardType.Recording -> R.drawable.ic_fiber_manual_record
    CardType.Transfer -> R.drawable.ic_download
    CardType.Charging -> R.drawable.ic_battery_charging_full
    CardType.Notification -> R.drawable.ic_notifications
    CardType.System -> R.drawable.ic_settings
}

private fun systemKindLabel(k: SystemKind): Int = when (k) {
    SystemKind.Wifi -> R.string.int_system_wifi
    SystemKind.Bluetooth -> R.string.int_system_bluetooth
    SystemKind.Hotspot -> R.string.int_system_hotspot
    SystemKind.Vpn -> R.string.int_system_vpn
    SystemKind.Usb -> R.string.int_system_usb
    SystemKind.Airplane -> R.string.int_system_airplane
    SystemKind.Ringer -> R.string.int_system_ringer
    SystemKind.Dnd -> R.string.int_system_dnd
}
