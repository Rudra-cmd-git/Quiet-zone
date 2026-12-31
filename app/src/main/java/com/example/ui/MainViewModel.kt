package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.QuietZoneApplication
import com.example.data.AppPreferences
import com.example.data.AppThemeMode
import com.example.data.DndDiagnosticsSnapshot
import com.example.data.DndLevel
import com.example.data.GeoCoordinate
import com.example.data.PermissionSnapshot
import com.example.data.PlaceSuggestion
import com.example.data.QuietZoneEntity
import com.example.data.ZoneBackupManager
import com.example.data.ZoneEventEntity
import com.example.data.ZoneEventType
import com.example.data.ZoneIconType
import com.example.system.DndReconcileResult
import com.example.system.GeofenceManager
import com.example.system.GeofenceSyncResult
import com.example.system.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class AppDestination(val route: String) {
    ZONES("zones"),
    MAP("map"),
    ACTIVITY("activity"),
    SETTINGS("settings")
}

data class ZoneEditorDraft(
    val existingId: Long = 0L,
    val name: String = "",
    val address: String = "",
    val latitude: Double = 37.4220,
    val longitude: Double = -122.0841,
    val radiusMeters: Int = 150,
    val dndLevel: DndLevel = DndLevel.PRIORITY_ONLY,
    val iconType: ZoneIconType = ZoneIconType.WORK,
    val notifyOnTransition: Boolean = true,
    val isEnabled: Boolean = true,
    val isCurrentlyInside: Boolean = false,
    val zenRuleId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val scheduleEnabled: Boolean = false,
    val activeDaysMask: Int = QuietZoneEntity.ALL_DAYS_MASK,
    val startMinutes: Int = QuietZoneEntity.DEFAULT_START_MINUTES,
    val endMinutes: Int = QuietZoneEntity.DEFAULT_END_MINUTES,
    val muteMediaVolume: Boolean = false,
    val vibrateMode: Boolean = false,
    val isResolvingAddress: Boolean = false,
    val nameError: String? = null
) {
    val isEditing: Boolean get() = existingId != 0L
}

data class MapSearchState(
    val query: String = "",
    val suggestions: List<PlaceSuggestion> = emptyList(),
    val isSearching: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as QuietZoneApplication
    private val repository = app.repository
    private val prefsRepository = app.preferencesRepository
    private val searchRepository = app.placeSearchRepository
    private val geofenceManager = app.geofenceManager
    private val dndController = app.dndController
    private val scheduler = app.automationScheduler

    val zones: StateFlow<List<QuietZoneEntity>> = repository.zones
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentEvents: StateFlow<List<ZoneEventEntity>> = repository.recentEvents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<AppPreferences> = prefsRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferences())

    private val _preferencesLoaded = MutableStateFlow(false)
    val preferencesLoaded: StateFlow<Boolean> = _preferencesLoaded.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionHelper.snapshot(application))
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _editorDraft = MutableStateFlow<ZoneEditorDraft?>(null)
    val editorDraft: StateFlow<ZoneEditorDraft?> = _editorDraft.asStateFlow()

    private val _mapSearch = MutableStateFlow(MapSearchState())
    val mapSearch: StateFlow<MapSearchState> = _mapSearch.asStateFlow()

    private val _mapCameraTarget = MutableStateFlow<Pair<GeoCoordinate, Float>?>(null)
    val mapCameraTarget: StateFlow<Pair<GeoCoordinate, Float>?> = _mapCameraTarget.asStateFlow()

    private val _userLocation = MutableStateFlow<GeoCoordinate?>(null)
    val userLocation: StateFlow<GeoCoordinate?> = _userLocation.asStateFlow()

    private val _userLocationAccuracyMeters = MutableStateFlow<Float?>(null)
    val userLocationAccuracyMeters: StateFlow<Float?> = _userLocationAccuracyMeters.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isCheckingLocation = MutableStateFlow(false)
    val isCheckingLocation: StateFlow<Boolean> = _isCheckingLocation.asStateFlow()

    private val _dndDiagnostics = MutableStateFlow(DndDiagnosticsSnapshot())
    val dndDiagnostics: StateFlow<DndDiagnosticsSnapshot> = _dndDiagnostics.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            val prefs = prefsRepository.current()
            if (prefs.snoozeUntilMillis > 0L && prefs.snoozeUntilMillis <= System.currentTimeMillis()) {
                prefsRepository.setSnoozeUntilMillis(0L)
            }
            _preferencesLoaded.value = true
            refreshPermissions()
            refreshUserLocation()
        }
    }

    fun refreshPermissions() {
        _permissions.value = PermissionHelper.snapshot(app)
        viewModelScope.launch {
            val prefs = prefsRepository.current()
            if (prefs.snoozeUntilMillis > 0L && prefs.snoozeUntilMillis <= System.currentTimeMillis()) {
                prefsRepository.setSnoozeUntilMillis(0L)
                dndController.reconcileActiveZones(prefs.isAutomationPaused, 0L)
            }
            refreshDndDiagnosticsInternal()
        }
    }

    fun refreshDndDiagnostics() {
        viewModelScope.launch { refreshDndDiagnosticsInternal() }
    }

    private suspend fun refreshDndDiagnosticsInternal() {
        val current = _dndDiagnostics.value
        val fresh = dndController.diagnosticsSnapshot()
        _dndDiagnostics.value = fresh.copy(
            isTesting = current.isTesting,
            lastTestResult = current.lastTestResult,
            lastTestSucceeded = current.lastTestSucceeded
        )
    }

    fun runDndSelfTest() {
        viewModelScope.launch {
            if (_dndDiagnostics.value.isTesting) return@launch
            _dndDiagnostics.update { it.copy(isTesting = true) }
            val (passed, message) = dndController.runSelfTest()
            val fresh = dndController.diagnosticsSnapshot()
            _dndDiagnostics.value = fresh.copy(
                isTesting = false,
                lastTestResult = message,
                lastTestSucceeded = passed
            )
            repository.logEvent(
                zoneName = "DND Self-Test",
                eventType = if (passed) ZoneEventType.LOCATION_CHECK else ZoneEventType.ERROR,
                detail = message
            )
            _messages.emit(message)
        }
    }

    fun refreshUserLocation(moveCamera: Boolean = false) {
        viewModelScope.launch {
            val location = geofenceManager.fetchCurrentLocation() ?: return@launch
            val coord = GeoCoordinate(location.latitude, location.longitude)
            _userLocation.value = coord
            _userLocationAccuracyMeters.value = if (location.hasAccuracy()) location.accuracy else null
            if (moveCamera || _mapCameraTarget.value == null) {
                _mapCameraTarget.value = coord to 15.5f
            }
        }
    }

    fun consumeCameraTarget() {
        _mapCameraTarget.value = null
    }

    fun focusZoneOnMap(zone: QuietZoneEntity) {
        _mapCameraTarget.value = GeoCoordinate(zone.latitude, zone.longitude) to 16f
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            prefsRepository.setOnboardingCompleted(true)
            refreshPermissions()
            refreshUserLocation(moveCamera = true)
        }
    }

    fun openNewZoneEditor(coord: GeoCoordinate, presetName: String = "", presetAddress: String = "") {
        val prefs = preferences.value
        _editorDraft.value = ZoneEditorDraft(
            name = presetName,
            address = presetAddress,
            latitude = coord.latitude,
            longitude = coord.longitude,
            radiusMeters = prefs.defaultRadiusMeters,
            dndLevel = prefs.defaultDndLevel,
            notifyOnTransition = prefs.showTransitionNotifications,
            isResolvingAddress = presetAddress.isBlank()
        )
        _mapCameraTarget.value = coord to 16f

        if (presetAddress.isBlank()) {
            viewModelScope.launch {
                val resolved = searchRepository.reverseGeocode(coord.latitude, coord.longitude)
                _editorDraft.update { current ->
                    if (current != null &&
                        current.latitude == coord.latitude &&
                        current.longitude == coord.longitude
                    ) {
                        current.copy(address = resolved, isResolvingAddress = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun openEditZoneEditor(zone: QuietZoneEntity) {
        _editorDraft.value = ZoneEditorDraft(
            existingId = zone.id,
            name = zone.name,
            address = zone.address,
            latitude = zone.latitude,
            longitude = zone.longitude,
            radiusMeters = zone.radiusMeters,
            dndLevel = zone.dndLevelEnum(),
            iconType = zone.iconTypeEnum(),
            notifyOnTransition = zone.notifyOnTransition,
            isEnabled = zone.isEnabled,
            isCurrentlyInside = zone.isCurrentlyInside,
            zenRuleId = zone.zenRuleId,
            createdAt = zone.createdAt,
            scheduleEnabled = zone.scheduleEnabled,
            activeDaysMask = zone.activeDaysMask,
            startMinutes = zone.startMinutes,
            endMinutes = zone.endMinutes,
            muteMediaVolume = zone.muteMediaVolume,
            vibrateMode = zone.vibrateMode
        )
        _mapCameraTarget.value = GeoCoordinate(zone.latitude, zone.longitude) to 16f
    }

    fun updateEditorDraft(transform: (ZoneEditorDraft) -> ZoneEditorDraft) {
        _editorDraft.update { it?.let(transform) }
    }

    fun dismissEditor() {
        _editorDraft.value = null
    }

    fun saveEditorDraft() {
        val draft = _editorDraft.value ?: return
        val cleanName = draft.name.trim()
        if (cleanName.isEmpty()) {
            _editorDraft.update { it?.copy(nameError = "Please give this quiet zone a name") }
            return
        }

        viewModelScope.launch {
            val entity = QuietZoneEntity(
                id = draft.existingId,
                name = cleanName,
                address = draft.address.trim(),
                latitude = draft.latitude,
                longitude = draft.longitude,
                radiusMeters = draft.radiusMeters.coerceIn(50, 2000),
                dndLevel = draft.dndLevel.name,
                iconType = draft.iconType.name,
                isEnabled = draft.isEnabled,
                isCurrentlyInside = draft.isCurrentlyInside,
                notifyOnTransition = draft.notifyOnTransition,
                zenRuleId = draft.zenRuleId,
                createdAt = draft.createdAt,
                scheduleEnabled = draft.scheduleEnabled,
                activeDaysMask = if (draft.activeDaysMask == 0) QuietZoneEntity.ALL_DAYS_MASK else draft.activeDaysMask,
                startMinutes = draft.startMinutes,
                endMinutes = draft.endMinutes,
                muteMediaVolume = draft.muteMediaVolume,
                vibrateMode = draft.vibrateMode
            )
            val savedId = repository.saveZone(entity)
            val savedZone = repository.getZoneById(savedId) ?: entity.copy(id = savedId)

            val ruleId = dndController.ensureRuleForZone(savedZone)
            val updatedZone = savedZone.copy(zenRuleId = ruleId)

            val prefs = prefsRepository.current()
            val syncMessage = if (prefs.isAutomationPaused) {
                "Saved \"$cleanName\" (automation is paused)"
            } else if (!updatedZone.isEnabled) {
                scheduler.cancelExitGraceCheck(updatedZone.id)
                geofenceManager.removeZone(updatedZone)
                "Saved \"$cleanName\" (paused)"
            } else {
                when (val result = geofenceManager.registerZone(updatedZone, prefs.dwellDelaySeconds)) {
                    is GeofenceSyncResult.Success -> {
                        if (!dndController.hasPolicyAccess()) {
                            "Saved \"$cleanName\". Grant Do Not Disturb access in Settings."
                        } else if (prefs.dwellDelaySeconds > 0) {
                            "Saved \"$cleanName\" · DND turns on after ${prefs.dwellDelaySeconds}s inside"
                        } else {
                            "Saved \"$cleanName\" and activated geofence"
                        }
                    }
                    is GeofenceSyncResult.MissingPermission -> "Saved \"$cleanName\". Grant Location to activate."
                    is GeofenceSyncResult.Failure -> "Saved \"$cleanName\", but geofence failed: ${result.message}"
                }
            }

            dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)
            _editorDraft.value = null
            _messages.emit(syncMessage)
        }
    }

    fun toggleZoneEnabled(zone: QuietZoneEntity, enabled: Boolean) {
        viewModelScope.launch {
            val updated = zone.copy(
                isEnabled = enabled,
                isCurrentlyInside = if (!enabled) false else zone.isCurrentlyInside
            )
            repository.saveZone(updated)
            val prefs = prefsRepository.current()

            if (!enabled) {
                scheduler.cancelExitGraceCheck(zone.id)
                geofenceManager.removeZone(updated)
                dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)
                _messages.emit("\"${zone.name}\" paused")
            } else if (!prefs.isAutomationPaused) {
                when (geofenceManager.registerZone(updated, prefs.dwellDelaySeconds)) {
                    is GeofenceSyncResult.Success -> {
                        dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)
                        _messages.emit("\"${zone.name}\" active")
                    }
                    is GeofenceSyncResult.MissingPermission ->
                        _messages.emit("Grant Location permission to watch \"${zone.name}\"")
                    is GeofenceSyncResult.Failure ->
                        _messages.emit("Could not activate geofence for \"${zone.name}\"")
                }
            } else {
                _messages.emit("\"${zone.name}\" enabled (resume automation to start)")
            }
        }
    }

    fun deleteZone(zone: QuietZoneEntity) {
        viewModelScope.launch {
            scheduler.cancelExitGraceCheck(zone.id)
            geofenceManager.removeZone(zone)
            dndController.removeRule(zone.zenRuleId)
            repository.deleteZone(zone)
            repository.logEvent(
                zoneName = zone.name,
                eventType = ZoneEventType.GEOFENCES_SYNCED,
                detail = "Removed quiet zone and its geofence"
            )
            val prefs = prefsRepository.current()
            dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)
            if (_editorDraft.value?.existingId == zone.id) {
                _editorDraft.value = null
            }
            _messages.emit("Deleted \"${zone.name}\"")
        }
    }

    fun checkCurrentLocationNow() {
        viewModelScope.launch {
            if (_isCheckingLocation.value) return@launch
            _isCheckingLocation.value = true
            try {
                val snapshot = PermissionHelper.snapshot(app)
                if (!snapshot.foregroundLocationGranted) {
                    _messages.emit("Grant Location permission to check your position")
                    return@launch
                }

                val location = geofenceManager.fetchFreshLocation()
                if (location == null) {
                    _messages.emit("Could not get a GPS fix right now")
                    return@launch
                }

                _userLocation.value = GeoCoordinate(location.latitude, location.longitude)
                _userLocationAccuracyMeters.value = if (location.hasAccuracy()) location.accuracy else null

                val allZones = repository.getAllZones()
                val enabledZones = allZones.filter { it.isEnabled }
                val insideMatches = mutableListOf<Pair<QuietZoneEntity, Int>>()

                for (zone in enabledZones) {
                    val distance = GeofenceManager.distanceMeters(
                        location.latitude,
                        location.longitude,
                        zone.latitude,
                        zone.longitude
                    )
                    val isInsideNow = distance <= zone.radiusMeters
                    if (isInsideNow) {
                        scheduler.cancelExitGraceCheck(zone.id)
                        insideMatches.add(zone to distance.roundToInt())
                    }
                    if (zone.isCurrentlyInside != isInsideNow) {
                        repository.setZoneInside(zone.id, isInsideNow)
                    }
                }

                val prefs = prefsRepository.current()
                val result = dndController.reconcileActiveZones(
                    prefs.isAutomationPaused,
                    prefs.snoozeUntilMillis
                )

                val summary = when {
                    insideMatches.isEmpty() -> "Outside all ${enabledZones.size} quiet zone(s)"
                    else -> {
                        val (nearest, dist) = insideMatches.minBy { it.second }
                        when (result) {
                            is DndReconcileResult.Active -> {
                                val modeNote = if (result.usedDirectFallback) " (direct)" else ""
                                "Inside ${nearest.name} ($dist m) · ${result.zone.dndLevelEnum().shortLabel} on$modeNote"
                            }
                            is DndReconcileResult.Snoozed ->
                                "Inside ${nearest.name} ($dist m) · DND snoozed"
                            is DndReconcileResult.MissingPermission ->
                                "Inside ${nearest.name} ($dist m) · Grant DND access"
                            is DndReconcileResult.Error ->
                                "Inside ${nearest.name} ($dist m) · DND failed: ${result.message}"
                            is DndReconcileResult.Inactive ->
                                if (prefs.isAutomationPaused) {
                                    "Inside ${nearest.name} ($dist m) · Automation paused"
                                } else {
                                    "Inside ${nearest.name} ($dist m) · Outside schedule"
                                }
                        }
                    }
                }

                repository.logEvent(
                    zoneName = insideMatches.firstOrNull()?.first?.name ?: "Live Check",
                    eventType = ZoneEventType.LOCATION_CHECK,
                    detail = summary
                )
                _messages.emit(summary)
            } finally {
                _isCheckingLocation.value = false
            }
        }
    }

    fun snoozeDnd(minutes: Int) {
        viewModelScope.launch {
            val until = System.currentTimeMillis() + minutes * 60_000L
            prefsRepository.setSnoozeUntilMillis(until)
            scheduler.scheduleSnoozeEnd(until)
            val prefs = prefsRepository.current()
            dndController.reconcileActiveZones(prefs.isAutomationPaused, until)
            repository.logEvent(
                zoneName = "Quick Snooze",
                eventType = ZoneEventType.SNOOZED,
                detail = "Paused Do Not Disturb for $minutes min"
            )
            _messages.emit("Do Not Disturb snoozed for $minutes min")
        }
    }

    fun cancelSnooze() {
        viewModelScope.launch {
            scheduler.cancelSnoozeEnd()
            prefsRepository.setSnoozeUntilMillis(0L)
            val prefs = prefsRepository.current()
            val result = dndController.reconcileActiveZones(prefs.isAutomationPaused, 0L)
            when (result) {
                is DndReconcileResult.Active -> {
                    repository.logEvent(
                        zoneId = result.zone.id,
                        zoneName = result.zone.name,
                        eventType = ZoneEventType.DND_ENABLED,
                        detail = "Snooze canceled · ${result.zone.dndLevelEnum().title} resumed"
                    )
                    _messages.emit("Resumed ${result.zone.dndLevelEnum().shortLabel} for \"${result.zone.name}\"")
                }
                is DndReconcileResult.Error -> {
                    repository.logEvent(
                        zoneName = "Quick Snooze",
                        eventType = ZoneEventType.ERROR,
                        detail = "Could not resume DND: ${result.message}"
                    )
                    _messages.emit("Could not resume DND: ${result.message}")
                }
                else -> _messages.emit("Snooze cleared")
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _mapSearch.update { it.copy(query = query, isSearching = query.trim().length >= 2) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _mapSearch.update { it.copy(suggestions = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(280)
            val results = searchRepository.search(query)
            _mapSearch.update { it.copy(suggestions = results, isSearching = false) }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _mapSearch.value = MapSearchState()
    }

    fun selectSearchSuggestion(suggestion: PlaceSuggestion) {
        viewModelScope.launch {
            _mapSearch.update { it.copy(isSearching = true) }
            val resolved = searchRepository.resolveSuggestion(suggestion)
            _mapSearch.value = MapSearchState()
            openNewZoneEditor(
                coord = GeoCoordinate(resolved.latitude, resolved.longitude),
                presetName = resolved.name,
                presetAddress = resolved.address
            )
        }
    }

    fun setAutomationPaused(paused: Boolean) {
        viewModelScope.launch {
            prefsRepository.setAutomationPaused(paused)
            val prefs = prefsRepository.current()
            val allZones = repository.getAllZones()
            if (paused) {
                allZones.forEach { scheduler.cancelExitGraceCheck(it.id) }
                geofenceManager.removeAll()
                dndController.reconcileActiveZones(isAutomationPaused = true, prefs.snoozeUntilMillis)
                repository.logEvent(
                    zoneName = "Automation",
                    eventType = ZoneEventType.DND_DISABLED,
                    detail = "All quiet zones temporarily paused"
                )
                _messages.emit("Automation paused")
            } else {
                when (val result = geofenceManager.syncAll(allZones, isPaused = false, prefs.dwellDelaySeconds)) {
                    is GeofenceSyncResult.Success -> {
                        repository.logEvent(
                            zoneName = "Automation",
                            eventType = ZoneEventType.GEOFENCES_SYNCED,
                            detail = "Resumed ${result.count} quiet zone(s)"
                        )
                        _messages.emit("Watching ${result.count} quiet zone(s)")
                    }
                    is GeofenceSyncResult.MissingPermission ->
                        _messages.emit("Grant Location permission to resume geofencing")
                    is GeofenceSyncResult.Failure ->
                        _messages.emit("Geofence sync failed: ${result.message}")
                }
                dndController.reconcileActiveZones(isAutomationPaused = false, prefs.snoozeUntilMillis)
            }
        }
    }

    fun setDefaultRadiusMeters(radius: Int) {
        viewModelScope.launch {
            prefsRepository.setDefaultRadiusMeters(radius)
        }
    }

    fun setDefaultDndLevel(level: DndLevel) {
        viewModelScope.launch {
            prefsRepository.setDefaultDndLevel(level)
        }
    }

    fun setShowTransitionNotifications(show: Boolean) {
        viewModelScope.launch {
            prefsRepository.setShowTransitionNotifications(show)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            prefsRepository.setThemeMode(mode)
        }
    }

    fun toggleLightDarkTheme(isCurrentlyDark: Boolean) {
        setThemeMode(if (isCurrentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK)
    }

    fun setDwellDelaySeconds(seconds: Int) {
        viewModelScope.launch {
            prefsRepository.setDwellDelaySeconds(seconds)
            val prefs = prefsRepository.current()
            if (!prefs.isAutomationPaused) {
                val allZones = repository.getAllZones()
                geofenceManager.syncAll(allZones, isPaused = false, dwellDelaySeconds = seconds)
            }
            _messages.emit(
                if (seconds == 0) "Entry dwell set to instant"
                else "Entry dwell set to ${formatSecondsLabel(seconds)}"
            )
        }
    }

    fun setExitGraceSeconds(seconds: Int) {
        viewModelScope.launch {
            prefsRepository.setExitGraceSeconds(seconds)
            _messages.emit(
                if (seconds == 0) "Exit grace set to instant"
                else "Exit grace set to ${formatSecondsLabel(seconds)}"
            )
        }
    }

    fun resyncAllGeofences() {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                refreshPermissions()
                val prefs = prefsRepository.current()
                val allZones = repository.getAllZones()
                for (zone in allZones) {
                    dndController.ensureRuleForZone(zone)
                }
                when (val result = geofenceManager.syncAll(allZones, prefs.isAutomationPaused, prefs.dwellDelaySeconds)) {
                    is GeofenceSyncResult.Success -> {
                        repository.logEvent(
                            zoneName = "Geofence Sync",
                            eventType = ZoneEventType.GEOFENCES_SYNCED,
                            detail = "Synced ${result.count} active geofence(s)"
                        )
                        _messages.emit("Synced ${result.count} active quiet zone(s)")
                    }
                    is GeofenceSyncResult.MissingPermission ->
                        _messages.emit("Grant Location permission first")
                    is GeofenceSyncResult.Failure ->
                        _messages.emit("Sync error: ${result.message}")
                }
                dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)
                refreshDndDiagnosticsInternal()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun clearActivityHistory() {
        viewModelScope.launch {
            repository.clearEvents()
            _messages.emit("Activity history cleared")
        }
    }

    fun exportZonesToUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val allZones = repository.getAllZones()
                    val json = ZoneBackupManager.exportToJson(allZones)
                    app.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open file for writing")
                    allZones.size
                }
            }
            result.onSuccess { count ->
                repository.logEvent(
                    zoneName = "Backup",
                    eventType = ZoneEventType.GEOFENCES_SYNCED,
                    detail = "Exported $count quiet zone(s) to JSON backup"
                )
                _messages.emit("Exported $count quiet zone(s)")
            }.onFailure { exc ->
                _messages.emit("Export failed: ${exc.localizedMessage ?: "unknown error"}")
            }
        }
    }

    fun importZonesFromUri(uri: Uri) {
        viewModelScope.launch {
            val parsedResult = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Could not read selected file")
                    val existing = repository.getAllZones()
                    ZoneBackupManager.parseFromJson(raw, existing).getOrThrow()
                }
            }

            parsedResult.onSuccess { imported ->
                val prefs = prefsRepository.current()
                for (zone in imported.importedZones) {
                    val id = repository.saveZone(zone)
                    val saved = repository.getZoneById(id) ?: zone.copy(id = id)
                    dndController.ensureRuleForZone(saved)
                }
                val allZones = repository.getAllZones()
                if (!prefs.isAutomationPaused && allZones.any { it.isEnabled }) {
                    geofenceManager.syncAll(allZones, isPaused = false, prefs.dwellDelaySeconds)
                }
                dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)
                refreshDndDiagnosticsInternal()

                val summary = buildString {
                    append("Imported ${imported.importedZones.size} zone(s)")
                    if (imported.skippedDuplicates > 0) append(" · ${imported.skippedDuplicates} duplicate(s) skipped")
                    if (imported.skippedInvalid > 0) append(" · ${imported.skippedInvalid} invalid skipped")
                }
                repository.logEvent(
                    zoneName = "Backup",
                    eventType = ZoneEventType.GEOFENCES_SYNCED,
                    detail = summary
                )
                _messages.emit(summary)
            }.onFailure { exc ->
                _messages.emit("Import failed: ${exc.localizedMessage ?: "invalid backup file"}")
            }
        }
    }

    private fun formatSecondsLabel(seconds: Int): String =
        if (seconds >= 60 && seconds % 60 == 0) "${seconds / 60} min" else "${seconds}s"
}
