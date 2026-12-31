package com.example.data

import org.json.JSONArray
import org.json.JSONObject

data class ZoneBackupImportResult(
    val importedZones: List<QuietZoneEntity>,
    val skippedDuplicates: Int,
    val skippedInvalid: Int
)

/**
 * Serializes and parses saved quiet zones to/from a portable local JSON file
 * without requiring cloud services or storage permissions.
 */
object ZoneBackupManager {

    private const val BACKUP_VERSION = 1

    fun exportToJson(zones: List<QuietZoneEntity>): String {
        val array = JSONArray()
        for (zone in zones) {
            val obj = JSONObject().apply {
                put("name", zone.name)
                put("address", zone.address)
                put("latitude", zone.latitude)
                put("longitude", zone.longitude)
                put("radiusMeters", zone.radiusMeters)
                put("dndLevel", zone.dndLevel)
                put("iconType", zone.iconType)
                put("isEnabled", zone.isEnabled)
                put("notifyOnTransition", zone.notifyOnTransition)
                put("scheduleEnabled", zone.scheduleEnabled)
                put("activeDaysMask", zone.activeDaysMask)
                put("startMinutes", zone.startMinutes)
                put("endMinutes", zone.endMinutes)
                put("muteMediaVolume", zone.muteMediaVolume)
                put("vibrateMode", zone.vibrateMode)
            }
            array.put(obj)
        }
        return JSONObject().apply {
            put("app", "QuietZone")
            put("version", BACKUP_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("zones", array)
        }.toString(2)
    }

    fun parseFromJson(
        rawJson: String,
        existingZones: List<QuietZoneEntity>
    ): Result<ZoneBackupImportResult> = runCatching {
        val root = JSONObject(rawJson)
        val array = root.optJSONArray("zones")
            ?: throw IllegalArgumentException("Backup file is missing a zones list.")

        val imported = mutableListOf<QuietZoneEntity>()
        var skippedDuplicates = 0
        var skippedInvalid = 0

        val knownKeys = existingZones.mapTo(mutableSetOf()) { duplicateKey(it.name, it.latitude, it.longitude) }

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj == null) {
                skippedInvalid++
                continue
            }

            val name = obj.optString("name", "").trim()
            val lat = obj.optDouble("latitude", Double.NaN)
            val lon = obj.optDouble("longitude", Double.NaN)
            if (name.isEmpty() || lat.isNaN() || lon.isNaN() ||
                lat !in -90.0..90.0 || lon !in -180.0..180.0
            ) {
                skippedInvalid++
                continue
            }

            val key = duplicateKey(name, lat, lon)
            if (!knownKeys.add(key)) {
                skippedDuplicates++
                continue
            }

            val rawDnd = obj.optString("dndLevel", DndLevel.PRIORITY_ONLY.name)
            val safeDnd = runCatching { DndLevel.valueOf(rawDnd) }
                .getOrDefault(DndLevel.PRIORITY_ONLY).name

            val rawIcon = obj.optString("iconType", ZoneIconType.CUSTOM.name)
            val safeIcon = runCatching { ZoneIconType.valueOf(rawIcon) }
                .getOrDefault(ZoneIconType.CUSTOM).name

            val mask = obj.optInt("activeDaysMask", QuietZoneEntity.ALL_DAYS_MASK)
                .let { if (it in 1..127) it else QuietZoneEntity.ALL_DAYS_MASK }

            imported.add(
                QuietZoneEntity(
                    name = name,
                    address = obj.optString("address", "").trim(),
                    latitude = lat,
                    longitude = lon,
                    radiusMeters = obj.optInt("radiusMeters", 150).coerceIn(50, 2000),
                    dndLevel = safeDnd,
                    iconType = safeIcon,
                    isEnabled = obj.optBoolean("isEnabled", true),
                    isCurrentlyInside = false,
                    notifyOnTransition = obj.optBoolean("notifyOnTransition", true),
                    zenRuleId = null,
                    createdAt = System.currentTimeMillis(),
                    scheduleEnabled = obj.optBoolean("scheduleEnabled", false),
                    activeDaysMask = mask,
                    startMinutes = obj.optInt("startMinutes", QuietZoneEntity.DEFAULT_START_MINUTES)
                        .coerceIn(0, 23 * 60 + 59),
                    endMinutes = obj.optInt("endMinutes", QuietZoneEntity.DEFAULT_END_MINUTES)
                        .coerceIn(0, 23 * 60 + 59),
                    muteMediaVolume = obj.optBoolean("muteMediaVolume", false),
                    vibrateMode = obj.optBoolean("vibrateMode", false)
                )
            )
        }

        ZoneBackupImportResult(
            importedZones = imported,
            skippedDuplicates = skippedDuplicates,
            skippedInvalid = skippedInvalid
        )
    }

    private fun duplicateKey(name: String, lat: Double, lon: Double): String {
        val roundedLat = Math.round(lat * 10000.0)
        val roundedLon = Math.round(lon * 10000.0)
        return "${name.lowercase()}|$roundedLat|$roundedLon"
    }
}
