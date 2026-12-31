package com.example.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.QuietZoneApplication
import com.example.data.ZoneEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Verifies whether the user actually left the zone after the exit grace delay,
 * filtering out brief GPS drift spikes before turning Do Not Disturb off.
 */
class ExitGraceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val zoneId = intent.getLongExtra(AutomationScheduler.EXTRA_ZONE_ID, -1L)
        if (zoneId <= 0L) return

        val app = context.applicationContext as? QuietZoneApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val zone = app.repository.getZoneById(zoneId) ?: return@launch
                if (!zone.isEnabled || !zone.isCurrentlyInside) return@launch

                val prefs = app.preferencesRepository.current()
                val freshLocation = app.geofenceManager.fetchFreshLocation()

                if (freshLocation != null) {
                    val distance = GeofenceManager.distanceMeters(
                        freshLocation.latitude,
                        freshLocation.longitude,
                        zone.latitude,
                        zone.longitude
                    )
                    if (distance <= zone.radiusMeters + GeofenceManager.DRIFT_HYSTERESIS_METERS) {
                        app.repository.logEvent(
                            zoneId = zone.id,
                            zoneName = zone.name,
                            eventType = ZoneEventType.LOCATION_CHECK,
                            detail = "GPS drift ignored (${distance.roundToInt()} m from center)"
                        )
                        return@launch
                    }
                }

                // Confirmed outside
                app.repository.setZoneInside(zone.id, false)
                app.repository.logEvent(
                    zoneId = zone.id,
                    zoneName = zone.name,
                    eventType = ZoneEventType.EXITED,
                    detail = "Confirmed exit after ${prefs.exitGraceSeconds}s grace check"
                )

                when (val result = app.dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)) {
                    is DndReconcileResult.Inactive -> {
                        app.repository.logEvent(
                            zoneName = "Do Not Disturb",
                            eventType = ZoneEventType.DND_DISABLED,
                            detail = "Restored normal notifications after exit"
                        )
                        if (prefs.showTransitionNotifications && zone.notifyOnTransition && !prefs.isAutomationPaused) {
                            app.notificationHelper.postTransition(
                                zone.id,
                                "Left ${zone.name}",
                                "Restoring normal notification settings."
                            )
                        }
                    }
                    is DndReconcileResult.Active -> {
                        app.repository.logEvent(
                            zoneId = result.zone.id,
                            zoneName = result.zone.name,
                            eventType = ZoneEventType.DND_ENABLED,
                            detail = "Switched to overlapping zone (${result.zone.dndLevelEnum().title})"
                        )
                    }
                    is DndReconcileResult.Error -> {
                        app.repository.logEvent(
                            zoneName = "Do Not Disturb",
                            eventType = ZoneEventType.ERROR,
                            detail = "Could not update DND on exit: ${result.message}"
                        )
                    }
                    else -> Unit
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
