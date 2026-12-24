package com.floatingisland.ui.screens

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.floatingisland.AppGraph
import com.floatingisland.R
import com.floatingisland.core.Settings
import com.floatingisland.ui.permissions.AppPermission
import com.floatingisland.ui.permissions.rememberPermissionState

private enum class Step(
    val permission: AppPermission?,
    @DrawableRes val icon: Int,
    @StringRes val title: Int,
    @StringRes val body: Int,
    @StringRes val action: Int?,
) {
    Welcome(null, R.drawable.ic_apps, R.string.onboarding_welcome_title, R.string.onboarding_welcome_body, null),
    Overlay(
        AppPermission.Overlay, R.drawable.ic_phone_android,
        R.string.onboarding_overlay_title, R.string.onboarding_overlay_body, R.string.onboarding_overlay_action,
    ),
    Listener(
        AppPermission.NotificationListener, R.drawable.ic_notifications,
        R.string.onboarding_listener_title, R.string.onboarding_listener_body, R.string.onboarding_listener_action,
    ),
    PostNotifications(
        AppPermission.PostNotifications, R.drawable.ic_notifications,
        R.string.onboarding_post_title, R.string.onboarding_post_body, R.string.onboarding_post_action,
    ),
    Battery(
        AppPermission.BatteryOptimization, R.drawable.ic_battery_charging_full,
        R.string.onboarding_battery_title, R.string.onboarding_battery_body, R.string.onboarding_battery_action,
    ),
    Accessibility(
        AppPermission.Accessibility, R.drawable.ic_security,
        R.string.onboarding_accessibility_title, R.string.onboarding_accessibility_body,
        R.string.onboarding_accessibility_action,
    ),
    Done(null, R.drawable.ic_check, R.string.onboarding_done_title, R.string.onboarding_done_body, null),
}

/**
 * First-run flow (Requirements 22.1 to 22.5, 22.8). One step per permission. Each step explains why
 * the permission is needed before its button opens the system screen. Status refreshes when the user
 * returns (ON_RESUME, through [rememberPermissionState]). Every permission step can be skipped, so
 * features that do not need a denied permission keep working (22.7).
 *
 * - POST_NOTIFICATIONS is its own step and only appears on Android 13 and later, so it is requested
 *   before the service can first start (22.8). Home also checks it before starting the service.
 * - The accessibility step shows a disclosure and keeps its button disabled until the user ticks the
 *   consent box (22.5).
 * - The other optional permissions (contacts, phone state, Bluetooth, write settings, DND) are not
 *   asked here. Each is requested when the user turns on the feature that needs it (22.4).
 */
@Composable
fun OnboardingScreen(
    graph: AppGraph,
    settings: Settings,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val steps = remember {
        Step.entries.filter { it != Step.PostNotifications || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU }
    }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var postDenied by rememberSaveable { mutableStateOf(false) }
    var consent by rememberSaveable { mutableStateOf(false) }
    val perms = rememberPermissionState { name, granted ->
        if (name == android.Manifest.permission.POST_NOTIFICATIONS) postDenied = !granted
    }
    val step = steps[index.coerceIn(0, steps.lastIndex)]
    val granted = step.permission?.let { perms.isGranted(it) }
    val last = index >= steps.lastIndex

    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            stringResource(R.string.onboarding_step_counter, index + 1, steps.size),
            style = MaterialTheme.typography.labelMedium,
        )
        LinearProgressIndicator(progress = { (index + 1f) / steps.size }, modifier = Modifier.fillMaxWidth())

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(painterResource(step.icon), contentDescription = null, modifier = Modifier.size(48.dp))
            Text(stringResource(step.title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(step.body), style = MaterialTheme.typography.bodyLarge)

            if (step == Step.Accessibility) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.onboarding_accessibility_disclosure_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.onboarding_accessibility_disclosure_body),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().toggleable(
                        value = consent,
                        role = Role.Checkbox,
                        onValueChange = { consent = it },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = consent, onCheckedChange = null)
                    Text(
                        stringResource(R.string.onboarding_accessibility_consent),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            if (granted != null) {
                Text(
                    stringResource(if (granted) R.string.onboarding_granted else R.string.onboarding_not_granted),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val actionRes = step.action
                if (!granted && actionRes != null) {
                    val enabled = step != Step.Accessibility || consent
                    Button(
                        onClick = { perms.request(step.permission!!) },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(actionRes)) }
                }
                if (step == Step.PostNotifications && postDenied && !granted) {
                    Text(
                        stringResource(R.string.onboarding_post_denied_hint),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        onClick = { perms.open(AppPermission.PostNotifications) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.onboarding_post_open_settings)) }
                }
            }

            if (step == Step.Done && !perms.isGranted(AppPermission.Overlay)) {
                Text(
                    stringResource(R.string.onboarding_done_overlay_missing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Spacer(Modifier.height(0.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (index > 0) {
                TextButton(onClick = { index-- }) { Text(stringResource(R.string.onboarding_back)) }
            } else {
                Spacer(Modifier.size(1.dp))
            }
            val needsSkip = step.permission != null && granted == false
            Button(onClick = { if (last) onFinished() else index++ }) {
                Text(
                    stringResource(
                        when {
                            last -> R.string.onboarding_finish
                            needsSkip -> R.string.onboarding_skip
                            else -> R.string.onboarding_next
                        },
                    ),
                )
            }
        }
    }
}
