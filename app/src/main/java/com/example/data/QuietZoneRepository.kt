package com.example.data

import kotlinx.coroutines.flow.Flow

class QuietZoneRepository(
    private val zoneDao: QuietZoneDao,
    private val eventDao: ZoneEventDao
) {
    val zones: Flow<List<QuietZoneEntity>> = zoneDao.observeAll()
    val recentEvents: Flow<List<ZoneEventEntity>> = eventDao.observeRecent()

    suspend fun getAllZones(): List<QuietZoneEntity> = zoneDao.getAll()

    suspend fun getZoneById(id: Long): QuietZoneEntity? = zoneDao.getById(id)

    suspend fun saveZone(zone: QuietZoneEntity): Long {
        return if (zone.id == 0L) {
            zoneDao.insert(zone)
        } else {
            zoneDao.update(zone)
            zone.id
        }
    }

    suspend fun deleteZone(zone: QuietZoneEntity) = zoneDao.delete(zone)

    suspend fun setZoneInside(id: Long, inside: Boolean) = zoneDao.setInside(id, inside)

    suspend fun clearAllInside() = zoneDao.clearAllInside()

    suspend fun updateZenRuleId(id: Long, ruleId: String?) = zoneDao.updateZenRuleId(id, ruleId)

    suspend fun logEvent(
        zoneId: Long? = null,
        zoneName: String,
        eventType: ZoneEventType,
        detail: String
    ) {
        eventDao.insert(
            ZoneEventEntity(
                zoneId = zoneId,
                zoneName = zoneName,
                eventType = eventType.name,
                detail = detail,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearEvents() = eventDao.clearAll()
}
