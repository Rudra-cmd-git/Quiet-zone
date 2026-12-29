package com.example.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.data.QuietZoneEntity
import java.util.Calendar

class AutomationScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun scheduleExitGraceCheck(zoneId: Long, delaySeconds: Int) {
        if (delaySeconds <= 0) return
        val triggerAt = System.currentTimeMillis() + delaySeconds * 1000L
        val pendingIntent = exitGracePendingIntent(zoneId)
        alarmManager.cancel(pendingIntent)
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
    }

    fun cancelExitGraceCheck(zoneId: Long) {
        alarmManager.cancel(exitGracePendingIntent(zoneId))
    }

    fun scheduleSnoozeEnd(snoozeUntilMillis: Long) {
        val pendingIntent = snoozeEndPendingIntent()
        alarmManager.cancel(pendingIntent)
        if (snoozeUntilMillis > System.currentTimeMillis()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, snoozeUntilMillis, pendingIntent)
        }
    }

    fun cancelSnoozeEnd() {
        alarmManager.cancel(snoozeEndPendingIntent())
    }

    fun scheduleNextBoundaryCheck(zones: List<QuietZoneEntity>) {
        val pendingIntent = scheduleBoundaryPendingIntent()
        alarmManager.cancel(pendingIntent)

        val scheduledInside = zones.filter { it.isEnabled && it.isCurrentlyInside && it.scheduleEnabled }
        if (scheduledInside.isEmpty()) return

        val nowMillis = System.currentTimeMillis()
        var nextTrigger: Long? = null

        for (zone in scheduledInside) {
            val candidate = findNextBoundaryMillis(zone, nowMillis) ?: continue
            if (nextTrigger == null || candidate < nextTrigger) {
                nextTrigger = candidate
            }
        }

        nextTrigger?.let { triggerAt ->
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt + 1000L, pendingIntent)
        }
    }

    private fun findNextBoundaryMillis(zone: QuietZoneEntity, nowMillis: Long): Long? {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val candidates = mutableListOf<Long>()
        for (dayOffset in 0..7) {
            val dayCal = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            for (minuteOfDay in listOf(zone.startMinutes, zone.endMinutes)) {
                val target = (dayCal.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
                    set(Calendar.MINUTE, minuteOfDay % 60)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                if (target > nowMillis) {
                    candidates.add(target)
                }
            }
        }
        return candidates.minOrNull()
    }

    private fun exitGracePendingIntent(zoneId: Long): PendingIntent {
        val intent = Intent(context.applicationContext, ExitGraceReceiver::class.java).apply {
            putExtra(EXTRA_ZONE_ID, zoneId)
        }
        val reqCode = EXIT_GRACE_BASE_CODE + (zoneId % 10000).toInt()
        return PendingIntent.getBroadcast(
            context.applicationContext,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun snoozeEndPendingIntent(): PendingIntent {
        val intent = Intent(context.applicationContext, SnoozeEndReceiver::class.java)
        return PendingIntent.getBroadcast(
            context.applicationContext,
            SNOOZE_END_REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleBoundaryPendingIntent(): PendingIntent {
        val intent = Intent(context.applicationContext, ScheduleBoundaryReceiver::class.java)
        return PendingIntent.getBroadcast(
            context.applicationContext,
            SCHEDULE_BOUNDARY_REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val EXTRA_ZONE_ID = "extra_zone_id"
        private const val EXIT_GRACE_BASE_CODE = 8100
        private const val SNOOZE_END_REQ_CODE = 8201
        private const val SCHEDULE_BOUNDARY_REQ_CODE = 8202
    }
}
