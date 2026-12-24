package com.floatingisland.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.floatingisland.core.Appearance
import com.floatingisland.core.CardSettings
import com.floatingisland.core.GestureMap
import com.floatingisland.core.HapticSettings
import com.floatingisland.core.LayoutSettings
import com.floatingisland.core.NotificationSettings
import com.floatingisland.core.Settings
import com.floatingisland.core.SettingsCodec
import com.floatingisland.core.SystemKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * DataStore wrapper. [Settings] is stored through [SettingsCodec]; nothing leaves the device.
 * A read failure with [IOException] yields default [Settings].
 */
class SettingsRepository private constructor(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.settingsStore)

    val settings: Flow<Settings> = store.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { decode(it) }
        .distinctUntilChanged()

    /** Applies [transform] to the current settings and writes the result in one transaction. */
    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { prefs ->
            val next = transform(decode(prefs))
            write(prefs, SettingsCodec.encode(next))
        }
    }

    suspend fun setMasterOn(on: Boolean) = update { it.copy(masterOn = on) }

    suspend fun setOnboardingDone(done: Boolean) = update { it.copy(onboardingDone = done) }

    suspend fun updatePortraitLayout(t: (LayoutSettings) -> LayoutSettings) =
        update { it.copy(layoutPortrait = t(it.layoutPortrait)) }

    suspend fun updateLandscapeLayout(t: (LayoutSettings) -> LayoutSettings) =
        update { it.copy(layoutLandscape = t(it.layoutLandscape)) }

    suspend fun updateAppearance(t: (Appearance) -> Appearance) =
        update { it.copy(appearance = t(it.appearance)) }

    suspend fun updateNotifications(t: (NotificationSettings) -> NotificationSettings) =
        update { it.copy(notifications = t(it.notifications)) }

    suspend fun updateCards(t: (CardSettings) -> CardSettings) =
        update { it.copy(cards = t(it.cards)) }

    suspend fun setGestures(gestures: GestureMap) = update { it.copy(gestures = gestures) }

    suspend fun updateHaptics(t: (HapticSettings) -> HapticSettings) =
        update { it.copy(haptics = t(it.haptics)) }

    suspend fun setSystemKinds(kinds: Set<SystemKind>) = update { it.copy(system = kinds) }

    suspend fun setShowOnLockScreen(show: Boolean) = update { it.copy(showOnLockScreen = show) }

    suspend fun setUnlockAnimation(on: Boolean) = update { it.copy(unlockAnimation = on) }

    suspend fun setHideWhileAppOpen(on: Boolean) = update { it.copy(hideWhileAppOpen = on) }

    suspend fun setExcludedApps(apps: Set<String>) = update { it.copy(excludedApps = apps) }

    suspend fun setLaunchPackage(pkg: String?) = update { it.copy(launchPackage = pkg) }

    /** Clears all stored settings. */
    suspend fun reset() {
        store.edit { it.clear() }
    }

    private fun decode(prefs: Preferences): Settings {
        val map = HashMap<String, Any>()
        for ((key, value) in prefs.asMap()) map[key.name] = value
        return SettingsCodec.decode(map)
    }

    private fun write(prefs: MutablePreferences, values: Map<String, Any>) {
        for ((name, value) in values) {
            when (value) {
                is Boolean -> prefs[booleanPreferencesKey(name)] = value
                is Int -> prefs[intPreferencesKey(name)] = value
                is Float -> prefs[floatPreferencesKey(name)] = value
                is String -> prefs[stringPreferencesKey(name)] = value
            }
        }
    }
}
