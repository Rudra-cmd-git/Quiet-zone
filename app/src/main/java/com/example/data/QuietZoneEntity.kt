package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Calendar
import java.util.Locale

@Entity(tableName = "quiet_zones")
data class QuietZoneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val address: String = "",
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int = 150,
    val dndLevel: String = DndLevel.PRIORITY_ONLY.name,
    val iconType: String = ZoneIconType.WORK.name,
    val isEnabled: Boolean = true,
    val isCurrentlyInside: Boolean = false,
    val notifyOnTransition: Boolean = true,
    val zenRuleId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val scheduleEnabled: Boolean = false,
    val activeDaysMask: Int = ALL_DAYS_MASK,
    val startMinutes: Int = DEFAULT_START_MINUTES,
    val endMinutes: Int = DEFAULT_END_MINUTES,
    val muteMediaVolume: Boolean = false,
    val vibrateMode: Boolean = false
) {
    fun dndLevelEnum(): DndLevel =
        runCatching { DndLevel.valueOf(dndLevel) }.getOrDefault(DndLevel.PRIORITY_ONLY)

    fun iconTypeEnum(): ZoneIconType =
        runCatching { ZoneIconType.valueOf(iconType) }.getOrDefault(ZoneIconType.CUSTOM)

    fun geofenceRequestId(): String = "quietzone_$id"

    fun isActiveAt(calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!scheduleEnabled) return true
        val mask = if (activeDaysMask == 0) ALL_DAYS_MASK else activeDaysMask
        val currentMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val todayBit = calendarDayToBitIndex(calendar.get(Calendar.DAY_OF_WEEK))
        val yesterdayBit = (todayBit + 6) % 7

        return if (startMinutes == endMinutes) {
            // Same start & end means full 24h on active days
            isDayBitSet(mask, todayBit)
        } else if (startMinutes < endMinutes) {
            isDayBitSet(mask, todayBit) && currentMinutes in startMinutes until endMinutes
        } else {
            // Overnight window (e.g. 22:00 -> 07:00)
            (isDayBitSet(mask, todayBit) && currentMinutes >= startMinutes) ||
                (isDayBitSet(mask, yesterdayBit) && currentMinutes < endMinutes)
        }
    }

    fun scheduleSummary(): String {
        if (!scheduleEnabled) return "Always active"
        val daysText = formatDaysMask(activeDaysMask)
        return "$daysText · ${formatMinutesOfDay(startMinutes)}–${formatMinutesOfDay(endMinutes)}"
    }

    companion object {
        const val ALL_DAYS_MASK = 0b1111111
        const val WEEKDAYS_MASK = 0b0011111
        const val WEEKENDS_MASK = 0b1100000
        const val DEFAULT_START_MINUTES = 9 * 60
        const val DEFAULT_END_MINUTES = 17 * 60

        fun calendarDayToBitIndex(calendarDayOfWeek: Int): Int = when (calendarDayOfWeek) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }

        fun isDayBitSet(mask: Int, bitIndex: Int): Boolean = ((mask shr bitIndex) and 1) == 1

        fun toggleDayBit(mask: Int, bitIndex: Int): Int {
            val toggled = mask xor (1 shl bitIndex)
            return if (toggled == 0) mask else toggled
        }

        fun formatMinutesOfDay(totalMinutes: Int): String {
            val clamped = totalMinutes.coerceIn(0, 23 * 60 + 59)
            val hour24 = clamped / 60
            val minute = clamped % 60
            val period = if (hour24 >= 12) "PM" else "AM"
            val hour12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            return String.format(Locale.US, "%d:%02d %s", hour12, minute, period)
        }

        fun formatDaysMask(mask: Int): String {
            return when (mask) {
                ALL_DAYS_MASK, 0 -> "Every day"
                WEEKDAYS_MASK -> "Mon–Fri"
                WEEKENDS_MASK -> "Sat–Sun"
                else -> {
                    val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                    labels.filterIndexed { index, _ -> isDayBitSet(mask, index) }.joinToString(", ")
                }
            }
        }
    }
}
