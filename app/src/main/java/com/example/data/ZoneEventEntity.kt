package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "zone_events")
data class ZoneEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val zoneId: Long? = null,
    val zoneName: String,
    val eventType: String,
    val detail: String,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun eventTypeEnum(): ZoneEventType =
        runCatching { ZoneEventType.valueOf(eventType) }.getOrDefault(ZoneEventType.GEOFENCES_SYNCED)
}
