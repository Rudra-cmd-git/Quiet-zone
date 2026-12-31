package com.example.system

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.QuietZoneApplication
import com.example.R
import com.example.data.ZoneEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Notification shade Quick Settings tile letting users see QuietZone status
 * and quickly pause, resume, or end a snooze without opening the app.
 */
class QuietZoneTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        serviceScope.launch { refreshTileState() }
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? QuietZoneApplication ?: return
        val action = {
            serviceScope.launch {
                val prefs = app.preferencesRepository.current()
                val allZones = app.repository.getAllZones()
                val now = System.currentTimeMillis()
                val isSnoozed = prefs.snoozeUntilMillis > now

                when {
                    isSnoozed -> {
                        app.automationScheduler.cancelSnoozeEnd()
                        app.preferencesRepository.setSnoozeUntilMillis(0L)
                        app.dndController.reconcileActiveZones(prefs.isAutomationPaused, 0L)
                        app.repository.logEvent(
                            zoneName = "Quick Tile",
                            eventType = ZoneEventType.GEOFENCES_SYNCED,
                            detail = "Snooze ended from Quick Settings tile"
                        )
                    }
                    prefs.isAutomationPaused -> {
                        app.preferencesRepository.setAutomationPaused(false)
                        app.geofenceManager.syncAll(allZones, isPaused = false, prefs.dwellDelaySeconds)
                        app.dndController.reconcileActiveZones(isAutomationPaused = false, snoozeUntilMillis = 0L)
                        app.repository.logEvent(
                            zoneName = "Quick Tile",
                            eventType = ZoneEventType.GEOFENCES_SYNCED,
                            detail = "Automation resumed from Quick Settings tile"
                        )
                    }
                    else -> {
                        app.preferencesRepository.setAutomationPaused(true)
                        allZones.forEach { app.automationScheduler.cancelExitGraceCheck(it.id) }
                        app.geofenceManager.removeAll()
                        app.dndController.reconcileActiveZones(isAutomationPaused = true, snoozeUntilMillis = 0L)
                        app.repository.logEvent(
                            zoneName = "Quick Tile",
                            eventType = ZoneEventType.DND_DISABLED,
                            detail = "Automation paused from Quick Settings tile"
                        )
                    }
                }
                refreshTileState()
            }
        }
        if (isLocked) {
            unlockAndRun { action() }
        } else {
            action()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private suspend fun refreshTileState() {
        val tile = qsTile ?: return
        val app = applicationContext as? QuietZoneApplication ?: return
        val prefs = app.preferencesRepository.current()
        val zones = app.repository.getAllZones()
        val enabledZones = zones.filter { it.isEnabled }
        val isSnoozed = prefs.isSnoozed()
        val activeZone = if (!prefs.isAutomationPaused && !isSnoozed) {
            enabledZones.firstOrNull { it.isCurrentlyInside && it.isActiveAt() }
        } else {
            null
        }

        tile.icon = Icon.createWithResource(this, R.drawable.ic_quietzone_zen)

        when {
            prefs.isAutomationPaused -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = getString(R.string.qs_tile_label)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Paused"
                }
            }
            isSnoozed -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = getString(R.string.qs_tile_label)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Snoozed"
                }
            }
            activeZone != null -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = activeZone.name
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = activeZone.dndLevelEnum().shortLabel
                }
            }
            enabledZones.isNotEmpty() -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = getString(R.string.qs_tile_label)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val count = enabledZones.size
                    tile.subtitle = if (count == 1) "Watching 1 zone" else "Watching $count zones"
                }
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = getString(R.string.qs_tile_label)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "No active zones"
                }
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, QuietZoneTileService::class.java)
                )
            }
        }
    }
}
