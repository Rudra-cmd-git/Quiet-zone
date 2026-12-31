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
 * Reconciles DND when a scheduled quiet zone's start or end time boundary arrives.
 */
class ScheduleBoundaryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? QuietZoneApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val prefs = app.preferencesRepository.current()
                when (val result = app.dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)) {
                    is DndReconcileResult.Active -> {
                        app.repository.logEvent(
                            zoneId = result.zone.id,
                            zoneName = result.zone.name,
                            eventType = ZoneEventType.DND_ENABLED,
                            detail = "Schedule window started (${result.zone.dndLevelEnum().title})"
                        )
                    }
                    is DndReconcileResult.Inactive -> {
                        app.repository.logEvent(
                            zoneName = "Schedule",
                            eventType = ZoneEventType.DND_DISABLED,
                            detail = "Scheduled quiet hours ended"
                        )
                    }
                    is DndReconcileResult.Error -> {
                        app.repository.logEvent(
                            zoneName = "Schedule",
                            eventType = ZoneEventType.ERROR,
                            detail = "Could not update DND on schedule change: ${result.message}"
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
