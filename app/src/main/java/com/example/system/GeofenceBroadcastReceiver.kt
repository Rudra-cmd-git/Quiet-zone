package com.example.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.QuietZoneApplication
import com.example.data.ZoneEventType
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GeofenceBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        val app = context.applicationContext as? QuietZoneApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (event.hasError()) {
                    val msg = GeofenceStatusCodes.getStatusCodeString(event.errorCode)
                    app.repository.logEvent(
                        zoneName = "Geofence Service",
                        eventType = ZoneEventType.ERROR,
                        detail = "Transition error: $msg"
                    )
                    return@launch
                }

                val transition = event.geofenceTransition
                val isArrival = transition == Geofence.GEOFENCE_TRANSITION_ENTER ||
                    transition == Geofence.GEOFENCE_TRANSITION_DWELL
                val isExit = transition == Geofence.GEOFENCE_TRANSITION_EXIT

                if (!isArrival && !isExit) return@launch

                val prefs = app.preferencesRepository.current()
                val triggering = event.triggeringGeofences.orEmpty()
                var shouldReconcileNow = false

                for (geofence in triggering) {
                    val zoneId = geofence.requestId.removePrefix("quietzone_").toLongOrNull() ?: continue
                    val zone = app.repository.getZoneById(zoneId) ?: continue

                    if (isArrival) {
                        // Cancel any pending exit grace timer if GPS drifted back in
                        app.automationScheduler.cancelExitGraceCheck(zone.id)

                        val wasAlreadyInside = zone.isCurrentlyInside
                        app.repository.setZoneInside(zone.id, true)
                        shouldReconcileNow = true

                        if (!wasAlreadyInside) {
                            val arrivalNote = if (transition == Geofence.GEOFENCE_TRANSITION_DWELL) {
                                "Dwell confirmed inside ${zone.radiusMeters} m radius"
                            } else {
                                "Arrived within ${zone.radiusMeters} m radius"
                            }
                            app.repository.logEvent(
                                zoneId = zone.id,
                                zoneName = zone.name,
                                eventType = ZoneEventType.ENTERED,
                                detail = arrivalNote
                            )
                        }
                    } else if (isExit) {
                        if (prefs.exitGraceSeconds > 0 && zone.isCurrentlyInside && !prefs.isAutomationPaused) {
                            // Delay confirming exit so brief GPS drift can settle
                            app.automationScheduler.scheduleExitGraceCheck(zone.id, prefs.exitGraceSeconds)
                        } else {
                            app.repository.setZoneInside(zone.id, false)
                            shouldReconcileNow = true
                            app.repository.logEvent(
                                zoneId = zone.id,
                                zoneName = zone.name,
                                eventType = ZoneEventType.EXITED,
                                detail = "Moved outside ${zone.radiusMeters} m radius"
                            )
                            if (prefs.showTransitionNotifications && zone.notifyOnTransition && !prefs.isAutomationPaused) {
                                app.notificationHelper.postTransition(
                                    zone.id,
                                    "Left ${zone.name}",
                                    "Restoring normal notification settings."
                                )
                            }
                        }
                    }
                }

                if (!shouldReconcileNow) return@launch

                when (val result = app.dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)) {
                    is DndReconcileResult.Active -> {
                        val suffix = if (result.usedDirectFallback) " (direct DND)" else ""
                        app.repository.logEvent(
                            zoneId = result.zone.id,
                            zoneName = result.zone.name,
                            eventType = ZoneEventType.DND_ENABLED,
                            detail = "${result.zone.dndLevelEnum().title} enabled$suffix"
                        )
                        if (prefs.showTransitionNotifications && result.zone.notifyOnTransition && isArrival) {
                            val mediaNote = if (result.zone.muteMediaVolume) " Media muted." else ""
                            app.notificationHelper.postTransition(
                                zoneId = result.zone.id,
                                title = "QuietZone active: ${result.zone.name}",
                                message = "Switched Do Not Disturb to ${result.zone.dndLevelEnum().title}.$mediaNote",
                                includeActiveActions = true
                            )
                        }
                    }
                    is DndReconcileResult.Snoozed -> {
                        app.repository.logEvent(
                            zoneName = "Do Not Disturb",
                            eventType = ZoneEventType.SNOOZED,
                            detail = "Inside zone while snooze is active"
                        )
                    }
                    is DndReconcileResult.Inactive -> {
                        if (isExit) {
                            app.repository.logEvent(
                                zoneName = "Do Not Disturb",
                                eventType = ZoneEventType.DND_DISABLED,
                                detail = "No active scheduled quiet zones remaining"
                            )
                        }
                    }
                    is DndReconcileResult.MissingPermission -> {
                        app.repository.logEvent(
                            zoneName = "Do Not Disturb",
                            eventType = ZoneEventType.ERROR,
                            detail = "DND policy access not granted"
                        )
                    }
                    is DndReconcileResult.Error -> {
                        app.repository.logEvent(
                            zoneName = "Do Not Disturb",
                            eventType = ZoneEventType.ERROR,
                            detail = "Could not toggle DND: ${result.message}"
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
