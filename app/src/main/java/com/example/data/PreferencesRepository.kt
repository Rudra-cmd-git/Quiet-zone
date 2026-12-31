package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.quietZoneDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "quietzone_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val IS_AUTOMATION_PAUSED = booleanPreferencesKey("is_automation_paused")
        val DEFAULT_RADIUS_METERS = intPreferencesKey("default_radius_meters")
        val DEFAULT_DND_LEVEL = stringPreferencesKey("default_dnd_level")
        val SHOW_TRANSITION_NOTIFICATIONS = booleanPreferencesKey("show_transition_notifications")
        val DWELL_DELAY_SECONDS = intPreferencesKey("dwell_delay_seconds")
        val EXIT_GRACE_SECONDS = intPreferencesKey("exit_grace_seconds")
        val SNOOZE_UNTIL_MILLIS = longPreferencesKey("snooze_until_millis")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DND_ACTIVATED_DIRECTLY = booleanPreferencesKey("dnd_activated_directly")
        val SAVED_MEDIA_VOLUME = intPreferencesKey("saved_media_volume")
        val SAVED_RINGER_MODE = intPreferencesKey("saved_ringer_mode")
    }

    val preferences: Flow<AppPreferences> = context.quietZoneDataStore.data.map { prefs ->
        val rawDnd = prefs[Keys.DEFAULT_DND_LEVEL] ?: DndLevel.PRIORITY_ONLY.name
        val dndLevel = runCatching { DndLevel.valueOf(rawDnd) }.getOrDefault(DndLevel.PRIORITY_ONLY)
        val rawTheme = prefs[Keys.THEME_MODE] ?: AppThemeMode.LIGHT.name
        val themeMode = runCatching { AppThemeMode.valueOf(rawTheme) }.getOrDefault(AppThemeMode.LIGHT)
        AppPreferences(
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
            isAutomationPaused = prefs[Keys.IS_AUTOMATION_PAUSED] ?: false,
            defaultRadiusMeters = (prefs[Keys.DEFAULT_RADIUS_METERS] ?: 150).coerceIn(50, 2000),
            defaultDndLevel = dndLevel,
            showTransitionNotifications = prefs[Keys.SHOW_TRANSITION_NOTIFICATIONS] ?: true,
            dwellDelaySeconds = (prefs[Keys.DWELL_DELAY_SECONDS] ?: 45).coerceIn(0, 300),
            exitGraceSeconds = (prefs[Keys.EXIT_GRACE_SECONDS] ?: 45).coerceIn(0, 120),
            snoozeUntilMillis = prefs[Keys.SNOOZE_UNTIL_MILLIS] ?: 0L,
            themeMode = themeMode
        )
    }

    suspend fun current(): AppPreferences = preferences.first()

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.quietZoneDataStore.edit { it[Keys.HAS_COMPLETED_ONBOARDING] = completed }
    }

    suspend fun setAutomationPaused(paused: Boolean) {
        context.quietZoneDataStore.edit { it[Keys.IS_AUTOMATION_PAUSED] = paused }
    }

    suspend fun setDefaultRadiusMeters(radius: Int) {
        context.quietZoneDataStore.edit { it[Keys.DEFAULT_RADIUS_METERS] = radius.coerceIn(50, 2000) }
    }

    suspend fun setDefaultDndLevel(level: DndLevel) {
        context.quietZoneDataStore.edit { it[Keys.DEFAULT_DND_LEVEL] = level.name }
    }

    suspend fun setShowTransitionNotifications(show: Boolean) {
        context.quietZoneDataStore.edit { it[Keys.SHOW_TRANSITION_NOTIFICATIONS] = show }
    }

    suspend fun setDwellDelaySeconds(seconds: Int) {
        context.quietZoneDataStore.edit { it[Keys.DWELL_DELAY_SECONDS] = seconds.coerceIn(0, 300) }
    }

    suspend fun setExitGraceSeconds(seconds: Int) {
        context.quietZoneDataStore.edit { it[Keys.EXIT_GRACE_SECONDS] = seconds.coerceIn(0, 120) }
    }

    suspend fun setSnoozeUntilMillis(timestampMillis: Long) {
        context.quietZoneDataStore.edit { it[Keys.SNOOZE_UNTIL_MILLIS] = timestampMillis.coerceAtLeast(0L) }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.quietZoneDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun isDndActivatedDirectly(): Boolean =
        context.quietZoneDataStore.data.first()[Keys.DND_ACTIVATED_DIRECTLY] ?: false

    suspend fun setDndActivatedDirectly(active: Boolean) {
        context.quietZoneDataStore.edit { it[Keys.DND_ACTIVATED_DIRECTLY] = active }
    }

    suspend fun savedMediaVolume(): Int =
        context.quietZoneDataStore.data.first()[Keys.SAVED_MEDIA_VOLUME] ?: -1

    suspend fun setSavedMediaVolume(volume: Int) {
        context.quietZoneDataStore.edit { it[Keys.SAVED_MEDIA_VOLUME] = volume }
    }

    suspend fun savedRingerMode(): Int =
        context.quietZoneDataStore.data.first()[Keys.SAVED_RINGER_MODE] ?: -1

    suspend fun setSavedRingerMode(mode: Int) {
        context.quietZoneDataStore.edit { it[Keys.SAVED_RINGER_MODE] = mode }
    }
}
