package com.example.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class NotificationHelper(private val context: Context) {

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_TRANSITIONS)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_TRANSITIONS,
                    context.getString(R.string.channel_transitions_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.channel_transitions_desc)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun postTransition(
        zoneId: Long,
        title: String,
        message: String,
        includeActiveActions: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel()
        val notificationId = (BASE_NOTIFICATION_ID + (zoneId % 500)).toInt()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            zoneId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_TRANSITIONS)
            .setSmallIcon(R.drawable.ic_quietzone_zen)
            .setContentTitle(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(contentIntent)

        if (includeActiveActions) {
            val snoozeIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_SNOOZE_30M
                putExtra(NotificationActionReceiver.EXTRA_ZONE_ID, zoneId)
                putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            }
            val snoozePending = PendingIntent.getBroadcast(
                context,
                (BASE_SNOOZE_REQ_CODE + (zoneId % 500)).toInt(),
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val turnOffIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_TURN_OFF
                putExtra(NotificationActionReceiver.EXTRA_ZONE_ID, zoneId)
                putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            }
            val turnOffPending = PendingIntent.getBroadcast(
                context,
                (BASE_OFF_REQ_CODE + (zoneId % 500)).toInt(),
                turnOffIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            builder
                .addAction(0, "Snooze 30m", snoozePending)
                .addAction(0, "Turn Off", turnOffPending)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(
                notificationId,
                builder.build()
            )
        }
    }

    companion object {
        const val CHANNEL_TRANSITIONS = "quietzone_transitions"
        private const val BASE_NOTIFICATION_ID = 4100L
        private const val BASE_SNOOZE_REQ_CODE = 5100L
        private const val BASE_OFF_REQ_CODE = 6100L
    }
}
