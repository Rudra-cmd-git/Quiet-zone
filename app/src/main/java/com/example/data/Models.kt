package com.example.data

enum class AppThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System")
}

enum class DndLevel(val title: String, val shortLabel: String, val description: String) {
    PRIORITY_ONLY(
        title = "Priority Only",
        shortLabel = "Priority",
        description = "Starred contacts & alarms"
    ),
    ALARMS_ONLY(
        title = "Alarms Only",
        shortLabel = "Alarms",
        description = "Only alarms break through"
    ),
    TOTAL_SILENCE(
        title = "Total Silence",
        shortLabel = "Total Silence",
        description = "Mute everything"
    )
}

enum class ZoneIconType(val label: String) {
    WORK("Work"),
    STUDY("Study"),
    HOME("Home"),
    GYM("Gym"),
    WORSHIP("Worship"),
    THEATER("Theater"),
    CUSTOM("Custom")
}

enum class ZoneEventType(val label: String) {
    ENTERED("Entered zone"),
    EXITED("Left zone"),
    DND_ENABLED("DND turned on"),
    DND_DISABLED("DND turned off"),
    SNOOZED("DND snoozed"),
    LOCATION_CHECK("Location checked"),
    GEOFENCES_SYNCED("Geofences synced"),
    ERROR("Automation warning")
}

data class GeoCoordinate(
    val latitude: Double,
    val longitude: Double
)

data class PermissionSnapshot(
    val coarseLocationGranted: Boolean = false,
    val fineLocationGranted: Boolean = false,
    val backgroundLocationGranted: Boolean = false,
    val dndPolicyGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val batteryUnrestricted: Boolean = true
) {
    val foregroundLocationGranted: Boolean
        get() = fineLocationGranted || coarseLocationGranted

    val isFullyReady: Boolean
        get() = fineLocationGranted && backgroundLocationGranted && dndPolicyGranted

    val missingCoreCount: Int
        get() = listOf(fineLocationGranted, backgroundLocationGranted, dndPolicyGranted).count { !it }
}

data class AppPreferences(
    val hasCompletedOnboarding: Boolean = false,
    val isAutomationPaused: Boolean = false,
    val defaultRadiusMeters: Int = 150,
    val defaultDndLevel: DndLevel = DndLevel.PRIORITY_ONLY,
    val showTransitionNotifications: Boolean = true,
    val dwellDelaySeconds: Int = 45,
    val exitGraceSeconds: Int = 45,
    val snoozeUntilMillis: Long = 0L,
    val themeMode: AppThemeMode = AppThemeMode.LIGHT
) {
    fun isSnoozed(nowMillis: Long = System.currentTimeMillis()): Boolean =
        snoozeUntilMillis > nowMillis
}

data class PlaceSuggestion(
    val id: String,
    val primaryText: String,
    val secondaryText: String,
    val latitude: Double,
    val longitude: Double
)

data class DndDiagnosticsSnapshot(
    val policyAccessGranted: Boolean = false,
    val currentFilterLabel: String = "Unknown",
    val registeredRulesCount: Int = 0,
    val enabledRulesCount: Int = 0,
    val activatedDirectly: Boolean = false,
    val isTesting: Boolean = false,
    val lastTestResult: String? = null,
    val lastTestSucceeded: Boolean? = null
)

