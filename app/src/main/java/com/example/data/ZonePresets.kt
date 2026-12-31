package com.example.data

data class ZonePreset(
    val id: String,
    val label: String,
    val defaultName: String,
    val iconType: ZoneIconType,
    val radiusMeters: Int,
    val dndLevel: DndLevel,
    val scheduleEnabled: Boolean,
    val activeDaysMask: Int,
    val startMinutes: Int,
    val endMinutes: Int,
    val muteMediaVolume: Boolean,
    val vibrateMode: Boolean
)

val defaultZonePresets: List<ZonePreset> = listOf(
    ZonePreset(
        id = "office",
        label = "Office",
        defaultName = "Office",
        iconType = ZoneIconType.WORK,
        radiusMeters = 150,
        dndLevel = DndLevel.PRIORITY_ONLY,
        scheduleEnabled = true,
        activeDaysMask = QuietZoneEntity.WEEKDAYS_MASK,
        startMinutes = 9 * 60,
        endMinutes = 17 * 60,
        muteMediaVolume = true,
        vibrateMode = true
    ),
    ZonePreset(
        id = "library",
        label = "Library",
        defaultName = "Library",
        iconType = ZoneIconType.STUDY,
        radiusMeters = 100,
        dndLevel = DndLevel.TOTAL_SILENCE,
        scheduleEnabled = false,
        activeDaysMask = QuietZoneEntity.ALL_DAYS_MASK,
        startMinutes = 9 * 60,
        endMinutes = 20 * 60,
        muteMediaVolume = true,
        vibrateMode = false
    ),
    ZonePreset(
        id = "gym",
        label = "Gym",
        defaultName = "Gym",
        iconType = ZoneIconType.GYM,
        radiusMeters = 125,
        dndLevel = DndLevel.PRIORITY_ONLY,
        scheduleEnabled = false,
        activeDaysMask = QuietZoneEntity.ALL_DAYS_MASK,
        startMinutes = 6 * 60,
        endMinutes = 22 * 60,
        muteMediaVolume = false,
        vibrateMode = true
    ),
    ZonePreset(
        id = "sleep",
        label = "Sleep",
        defaultName = "Home Sleep",
        iconType = ZoneIconType.HOME,
        radiusMeters = 100,
        dndLevel = DndLevel.ALARMS_ONLY,
        scheduleEnabled = true,
        activeDaysMask = QuietZoneEntity.ALL_DAYS_MASK,
        startMinutes = 22 * 60 + 30,
        endMinutes = 7 * 60,
        muteMediaVolume = true,
        vibrateMode = false
    ),
    ZonePreset(
        id = "worship",
        label = "Worship",
        defaultName = "Place of Worship",
        iconType = ZoneIconType.WORSHIP,
        radiusMeters = 125,
        dndLevel = DndLevel.TOTAL_SILENCE,
        scheduleEnabled = false,
        activeDaysMask = QuietZoneEntity.ALL_DAYS_MASK,
        startMinutes = 8 * 60,
        endMinutes = 20 * 60,
        muteMediaVolume = true,
        vibrateMode = false
    ),
    ZonePreset(
        id = "cinema",
        label = "Cinema",
        defaultName = "Cinema",
        iconType = ZoneIconType.THEATER,
        radiusMeters = 100,
        dndLevel = DndLevel.TOTAL_SILENCE,
        scheduleEnabled = false,
        activeDaysMask = QuietZoneEntity.ALL_DAYS_MASK,
        startMinutes = 12 * 60,
        endMinutes = 23 * 60,
        muteMediaVolume = true,
        vibrateMode = false
    )
)
