package com.example.system

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Build
import com.example.data.QuietZoneEntity
import com.example.data.awaitResult
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource

sealed interface GeofenceSyncResult {
    data class Success(val count: Int) : GeofenceSyncResult
    data object MissingPermission : GeofenceSyncResult
    data class Failure(val message: String) : GeofenceSyncResult
}

class GeofenceManager(private val context: Context) {

    private val geofencingClient: GeofencingClient =
        LocationServices.getGeofencingClient(context.applicationContext)

    private val fusedLocationClient =
        LocationServices.getFusedLocationProviderClient(context.applicationContext)

    private val geofencePendingIntent: PendingIntent by lazy {
        val intent = Intent(context.applicationContext, GeofenceBroadcastReceiver::class.java)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        PendingIntent.getBroadcast(context.applicationContext, GEOFENCE_REQ_CODE, intent, flags)
    }

    @SuppressLint("MissingPermission")
    suspend fun registerZone(zone: QuietZoneEntity, dwellDelaySeconds: Int): GeofenceSyncResult {
        val snapshot = PermissionHelper.snapshot(context)
        if (!snapshot.foregroundLocationGranted) return GeofenceSyncResult.MissingPermission
        if (!zone.isEnabled) {
            removeZone(zone)
            return GeofenceSyncResult.Success(0)
        }

        val geofence = buildGeofence(zone, dwellDelaySeconds)
        val initialTrigger = if (dwellDelaySeconds > 0) {
            GeofencingRequest.INITIAL_TRIGGER_DWELL
        } else {
            GeofencingRequest.INITIAL_TRIGGER_ENTER
        }
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(initialTrigger)
            .addGeofence(geofence)
            .build()

        return runCatching {
            geofencingClient.addGeofences(request, geofencePendingIntent).awaitResult()
            GeofenceSyncResult.Success(1)
        }.getOrElse { exc ->
            GeofenceSyncResult.Failure(exc.localizedMessage ?: "Failed to register geofence")
        }
    }

    suspend fun removeZone(zone: QuietZoneEntity): Boolean {
        return runCatching {
            geofencingClient.removeGeofences(listOf(zone.geofenceRequestId())).awaitResult()
            true
        }.getOrDefault(false)
    }

    suspend fun removeAll(): Boolean {
        return runCatching {
            geofencingClient.removeGeofences(geofencePendingIntent).awaitResult()
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    suspend fun syncAll(
        zones: List<QuietZoneEntity>,
        isPaused: Boolean,
        dwellDelaySeconds: Int
    ): GeofenceSyncResult {
        removeAll()
        if (isPaused) return GeofenceSyncResult.Success(0)

        val enabled = zones.filter { it.isEnabled }
        if (enabled.isEmpty()) return GeofenceSyncResult.Success(0)

        val snapshot = PermissionHelper.snapshot(context)
        if (!snapshot.foregroundLocationGranted) return GeofenceSyncResult.MissingPermission

        val geofences = enabled.map { buildGeofence(it, dwellDelaySeconds) }
        val initialTrigger = if (dwellDelaySeconds > 0) {
            GeofencingRequest.INITIAL_TRIGGER_DWELL
        } else {
            GeofencingRequest.INITIAL_TRIGGER_ENTER
        }
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(initialTrigger)
            .addGeofences(geofences)
            .build()

        return runCatching {
            geofencingClient.addGeofences(request, geofencePendingIntent).awaitResult()
            GeofenceSyncResult.Success(geofences.size)
        }.getOrElse { exc ->
            GeofenceSyncResult.Failure(exc.localizedMessage ?: "Failed to sync geofences")
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(): Location? {
        val snapshot = PermissionHelper.snapshot(context)
        if (!snapshot.foregroundLocationGranted) return null

        val last = runCatching { fusedLocationClient.lastLocation.awaitResult() }.getOrNull()
        if (last != null) return last

        val cts = CancellationTokenSource()
        return runCatching {
            fusedLocationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                .awaitResult()
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchFreshLocation(): Location? {
        val snapshot = PermissionHelper.snapshot(context)
        if (!snapshot.foregroundLocationGranted) return null

        val cts = CancellationTokenSource()
        val fresh = runCatching {
            fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .awaitResult()
        }.getOrNull()
        if (fresh != null) return fresh

        return runCatching { fusedLocationClient.lastLocation.awaitResult() }.getOrNull()
    }

    private fun buildGeofence(zone: QuietZoneEntity, dwellDelaySeconds: Int): Geofence {
        val safeDwellMs = (dwellDelaySeconds.coerceIn(0, 300)) * 1000
        val transitionTypes = if (safeDwellMs > 0) {
            Geofence.GEOFENCE_TRANSITION_DWELL or Geofence.GEOFENCE_TRANSITION_EXIT
        } else {
            Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT
        }

        return Geofence.Builder()
            .setRequestId(zone.geofenceRequestId())
            .setCircularRegion(
                zone.latitude,
                zone.longitude,
                zone.radiusMeters.coerceIn(50, 2000).toFloat()
            )
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(transitionTypes)
            .setLoiteringDelay(safeDwellMs)
            .setNotificationResponsiveness(NOTIFICATION_RESPONSIVENESS_MS)
            .build()
    }

    companion object {
        private const val GEOFENCE_REQ_CODE = 7021
        private const val NOTIFICATION_RESPONSIVENESS_MS = 5_000
        const val DRIFT_HYSTERESIS_METERS = 15f

        fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
            val results = FloatArray(1)
            Location.distanceBetween(lat1, lon1, lat2, lon2, results)
            return results[0]
        }
    }
}
