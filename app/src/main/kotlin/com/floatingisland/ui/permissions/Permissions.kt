package com.floatingisland.ui.permissions

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.floatingisland.IslandAccessibilityService
import com.floatingisland.IslandNotificationListener

/** Every permission or special access the app can ask for. */
enum class AppPermission {
    /** Draw over other apps (SYSTEM_ALERT_WINDOW). Required. */
    Overlay,

    /** Notification access for the notification listener. Required for notification cards. */
    NotificationListener,

    /** POST_NOTIFICATIONS runtime permission. Always granted below Android 13. */
    PostNotifications,

    /** Modify system settings (brightness quick control). Optional. */
    WriteSettings,

    /** Do Not Disturb access (DND quick control). Optional. */
    DndAccess,

    /** Exemption from battery optimization. Recommended. */
    BatteryOptimization,

    /** The optional accessibility helper service. */
    Accessibility,

    /** READ_CONTACTS runtime permission (caller names). Optional. */
    ReadContacts,

    /** READ_PHONE_STATE runtime permission (call state). Optional. */
    ReadPhoneState,

    /** BLUETOOTH_CONNECT runtime permission (Bluetooth device cards). Optional. Always granted below Android 12. */
    BluetoothConnect,
}

/**
 * Stateless permission checks and system-screen intents.
 *
 * - `isGranted(context, permission)` returns the current status of any [AppPermission].
 * - `intentFor(context, permission)` returns the system settings intent for permissions that are
 *   granted on a settings screen, or null for runtime permissions (use [runtimePermissionName]).
 * - `open(context, permission)` starts that intent and returns false if no activity can handle it.
 *
 * Compose code should normally use [rememberPermissionState] instead, which also refreshes on resume.
 */
object Permissions {

    /** The Manifest permission string for runtime permissions, or null for special-access ones. */
    fun runtimePermissionName(permission: AppPermission): String? = when (permission) {
        AppPermission.PostNotifications -> Manifest.permission.POST_NOTIFICATIONS
        AppPermission.ReadContacts -> Manifest.permission.READ_CONTACTS
        AppPermission.ReadPhoneState -> Manifest.permission.READ_PHONE_STATE
        AppPermission.BluetoothConnect -> Manifest.permission.BLUETOOTH_CONNECT
        else -> null
    }

    /** True when [permission] needs the platform to prompt with a runtime-permission dialog and the OS has that prompt. */
    fun needsRuntimeRequest(permission: AppPermission): Boolean = when (permission) {
        AppPermission.PostNotifications -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        AppPermission.BluetoothConnect -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        AppPermission.ReadContacts, AppPermission.ReadPhoneState -> true
        else -> false
    }

    /** Current status of [permission]. */
    fun isGranted(context: Context, permission: AppPermission): Boolean = when (permission) {
        AppPermission.Overlay -> Settings.canDrawOverlays(context)
        AppPermission.NotificationListener -> isNotificationListenerEnabled(context)
        AppPermission.WriteSettings -> Settings.System.canWrite(context)
        AppPermission.DndAccess -> context.getSystemService(NotificationManager::class.java)
            ?.isNotificationPolicyAccessGranted == true
        AppPermission.BatteryOptimization -> context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
        AppPermission.Accessibility -> isAccessibilityEnabled(context)
        AppPermission.PostNotifications,
        AppPermission.ReadContacts,
        AppPermission.ReadPhoneState,
        AppPermission.BluetoothConnect,
        -> !needsRuntimeRequest(permission) || ContextCompat.checkSelfPermission(
            context,
            runtimePermissionName(permission)!!,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** True when the app's notification listener is enabled in system settings. */
    fun isNotificationListenerEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        val mine = ComponentName(context, IslandNotificationListener::class.java)
        return flat.componentList().any { it == mine }
    }

    /** True when the app's accessibility service is enabled in system settings. */
    fun isAccessibilityEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val mine = ComponentName(context, IslandAccessibilityService::class.java)
        return flat.componentList().any { it == mine }
    }

    private fun String?.componentList(): List<ComponentName> =
        this.orEmpty().split(':').mapNotNull { if (it.isBlank()) null else ComponentName.unflattenFromString(it) }

    /**
     * The settings intent that lets the user grant [permission], or null for runtime permissions.
     * Battery optimization uses the direct exemption dialog (REQUEST_IGNORE_BATTERY_OPTIMIZATIONS is declared).
     */
    fun intentFor(context: Context, permission: AppPermission): Intent? {
        val pkg = Uri.parse("package:${context.packageName}")
        val intent = when (permission) {
            AppPermission.Overlay -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            AppPermission.NotificationListener -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            AppPermission.WriteSettings -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)
            AppPermission.DndAccess -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            AppPermission.BatteryOptimization -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            AppPermission.Accessibility -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            else -> return null
        }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Intent for the general battery optimization list, used as a fallback. */
    fun batteryOptimizationListIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Intent for this app's details screen, the fallback when a runtime permission was denied permanently. */
    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Opens the system screen for [permission]. Falls back to the app details screen if the specific
     * screen does not exist on this device. Returns false if nothing could be opened.
     */
    fun open(context: Context, permission: AppPermission): Boolean {
        val primary = intentFor(context, permission) ?: appDetailsIntent(context)
        return try {
            context.startActivity(primary)
            true
        } catch (_: ActivityNotFoundException) {
            val fallback = if (permission == AppPermission.BatteryOptimization) {
                batteryOptimizationListIntent()
            } else {
                appDetailsIntent(context)
            }
            try {
                context.startActivity(fallback)
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }
}

/**
 * Observable permission statuses plus launchers, created by [rememberPermissionState].
 *
 * - [isGranted] reads the last known status. Reading it in composition recomposes after [refresh].
 * - [refresh] re-checks every permission. It runs automatically on every ON_RESUME, so the status is
 *   current when the user returns from a system screen (Requirement 22.3).
 * - [request] asks for [AppPermission]: runtime permissions show the system dialog, the others open
 *   their settings screen. Call it only after the user was told why (Requirements 22.2, 22.4).
 * - [open] always opens the settings screen (used for permanently denied runtime permissions).
 */
@Stable
class PermissionState internal constructor(
    private val context: Context,
    private val launchRuntime: (String) -> Unit,
) {
    private var version by mutableIntStateOf(0)

    /** Last known status of [permission]. */
    fun isGranted(permission: AppPermission): Boolean {
        version // read to subscribe
        return Permissions.isGranted(context, permission)
    }

    /** Re-checks every permission and recomposes readers. */
    fun refresh() {
        version++
    }

    /** Requests [permission]: runtime dialog or system settings screen. Returns false if no screen could be opened. */
    fun request(permission: AppPermission): Boolean {
        val name = Permissions.runtimePermissionName(permission)
        if (name != null) {
            if (!Permissions.needsRuntimeRequest(permission)) return true
            launchRuntime(name)
            return true
        }
        return Permissions.open(context, permission)
    }

    /** Opens the settings screen for [permission] (the app details screen for runtime permissions). */
    fun open(permission: AppPermission): Boolean =
        if (Permissions.runtimePermissionName(permission) != null) {
            runCatching { context.startActivity(Permissions.appDetailsIntent(context)) }.isSuccess
        } else {
            Permissions.open(context, permission)
        }
}

/**
 * Remembers a [PermissionState] bound to the current lifecycle. It refreshes on ON_RESUME and after
 * a runtime permission dialog returns, whatever the answer.
 *
 * ```
 * val perms = rememberPermissionState()
 * val overlayOk = perms.isGranted(AppPermission.Overlay)
 * Button(onClick = { perms.request(AppPermission.Overlay) }) { ... }
 * ```
 *
 * @param onRuntimeResult called with the permission name and the result after a runtime dialog.
 */
@Composable
fun rememberPermissionState(onRuntimeResult: (String, Boolean) -> Unit = { _, _ -> }): PermissionState {
    val context = LocalContext.current
    val currentCallback by rememberUpdatedState(onRuntimeResult)
    val requested = remember { arrayOf("") }
    val stateRef = remember { arrayOfNulls<PermissionState>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        stateRef[0]?.refresh()
        currentCallback(requested[0], granted)
    }
    val state = remember(context, launcher) {
        PermissionState(context) { name ->
            requested[0] = name
            launcher.launch(name)
        }.also { stateRef[0] = it }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state.refresh() }
    return state
}