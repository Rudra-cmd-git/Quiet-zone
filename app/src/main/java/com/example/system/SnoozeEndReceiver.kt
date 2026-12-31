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

/**
 * Re-activates QuietZone DND automatically when a user's quick snooze expires.
 */
class SnoozeEndReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? QuietZoneApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.preferencesRepository.setSnoozeUntilMillis(0L)
                val prefs = app.preferencesRepository.current()
                when (val result = app.dndController.reconcileActiveZones(prefs.isAutomationPaused, 0L)) {
                    is DndReconcileResult.Active -> {
                        app.repository.logEvent(
                            zoneId = result.zone.id,
                            zoneName = result.zone.name,
                            eventType = ZoneEventType.DND_ENABLED,
                            detail = "Snooze ended · ${result.zone.dndLevelEnum().title} resumed"
                        )
                        if (prefs.showTransitionNotifications && result.zone.notifyOnTransition) {
                            app.notificationHelper.postTransition(
                                result.zone.id,
                                "Snooze ended: ${result.zone.name}",
                                "Do Not Disturb (${result.zone.dndLevelEnum().title}) is back on."
                            )
                        }
                    }
                    is DndReconcileResult.Error -> {
                        app.repository.logEvent(
                            zoneName = "Quick Snooze",
                            eventType = ZoneEventType.ERROR,
                            detail = "Could not resume DND: ${result.message}"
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
