package com.example.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.QuietZoneApplication
import com.example.data.ZoneEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles Snooze 30m and Turn Off action buttons tapped directly on arrival notifications.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val zoneId = intent.getLongExtra(EXTRA_ZONE_ID, -1L)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val app = context.applicationContext as? QuietZoneApplication ?: return

        if (notificationId != -1) {
            runCatching { NotificationManagerCompat.from(context).cancel(notificationId) }
        }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_SNOOZE_30M -> {
                        val until = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L
                        app.preferencesRepository.setSnoozeUntilMillis(until)
                        app.automationScheduler.scheduleSnoozeEnd(until)
                        val prefs = app.preferencesRepository.current()
                        app.dndController.reconcileActiveZones(prefs.isAutomationPaused, until)
                        app.repository.logEvent(
                            zoneId = zoneId.takeIf { it > 0L },
                            zoneName = "Quick Snooze",
                            eventType = ZoneEventType.SNOOZED,
                            detail = "Snoozed for $SNOOZE_MINUTES min from notification"
                        )
                    }
                    ACTION_TURN_OFF -> {
                        if (zoneId > 0L) {
                            app.automationScheduler.cancelExitGraceCheck(zoneId)
                            app.repository.setZoneInside(zoneId, false)
                        } else {
                            app.repository.getAllZones().forEach {
                                app.automationScheduler.cancelExitGraceCheck(it.id)
                                app.repository.setZoneInside(it.id, false)
                            }
                        }
                        val prefs = app.preferencesRepository.current()
                        app.dndController.reconcileActiveZones(prefs.isAutomationPaused, prefs.snoozeUntilMillis)
                        val zoneName = if (zoneId > 0L) {
                            app.repository.getZoneById(zoneId)?.name ?: "QuietZone"
                        } else {
                            "Do Not Disturb"
                        }
                        app.repository.logEvent(
                            zoneId = zoneId.takeIf { it > 0L },
                            zoneName = zoneName,
                            eventType = ZoneEventType.DND_DISABLED,
                            detail = "Turned off from notification alert"
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE_30M = "com.example.action.SNOOZE_30M"
        const val ACTION_TURN_OFF = "com.example.action.TURN_OFF"
        const val EXTRA_ZONE_ID = "extra_action_zone_id"
        const val EXTRA_NOTIFICATION_ID = "extra_action_notification_id"
        private const val SNOOZE_MINUTES = 30
    }
}
