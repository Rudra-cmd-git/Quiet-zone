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

class BootRestoreReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val app = context.applicationContext as? QuietZoneApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val prefs = app.preferencesRepository.current()
                val zones = app.repository.getAllZones()
                when (
                    val result = app.geofenceManager.syncAll(
                        zones = zones,
                        isPaused = prefs.isAutomationPaused,
                        dwellDelaySeconds = prefs.dwellDelaySeconds
                    )
                ) {
                    is GeofenceSyncResult.Success -> {
                        app.repository.logEvent(
                            zoneName = "System Restore",
                            eventType = ZoneEventType.GEOFENCES_SYNCED,
                            detail = "Re-registered ${result.count} quiet zone(s) after device event"
                        )
                    }
                    is GeofenceSyncResult.MissingPermission -> {
                        app.repository.logEvent(
                            zoneName = "System Restore",
                            eventType = ZoneEventType.ERROR,
                            detail = "Location permission missing during boot restore"
                        )
                    }
                    is GeofenceSyncResult.Failure -> {
                        app.repository.logEvent(
                            zoneName = "System Restore",
                            eventType = ZoneEventType.ERROR,
                            detail = result.message
                        )
                    }
                }
                if (prefs.snoozeUntilMillis > System.currentTimeMillis()) {
                    app.automationScheduler.scheduleSnoozeEnd(prefs.snoozeUntilMillis)
                }
                app.dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
