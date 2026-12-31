package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BedtimeOff
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.QuietZoneEntity
import com.example.data.ZoneEventEntity
import com.example.data.ZoneEventType
import com.example.ui.components.formatTimestamp
import java.util.concurrent.TimeUnit

private const val FILTER_ALL = "__all__"
private const val FILTER_WARNINGS = "__warnings__"

private data class WeeklyQuietStats(
    val totalQuietMinutes: Long,
    val totalSwitches: Int,
    val topZoneName: String?
)

@Composable
fun ActivityScreen(
    events: List<ZoneEventEntity>,
    zones: List<QuietZoneEntity>,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showClearDialog by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(FILTER_ALL) }

    val weeklyStats = remember(events) { computeWeeklyStats(events) }

    val zoneFilterNames = remember(events, zones) {
        val fromZones = zones.map { it.name }
        val fromEvents = events.mapNotNull { event ->
            val type = event.eventTypeEnum()
            if (type == ZoneEventType.ENTERED || type == ZoneEventType.EXITED ||
                type == ZoneEventType.DND_ENABLED || event.zoneId != null
            ) {
                event.zoneName
            } else {
                null
            }
        }
        (fromZones + fromEvents)
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
    }

    val effectiveFilter = remember(selectedFilter, zoneFilterNames) {
        if (selectedFilter == FILTER_ALL || selectedFilter == FILTER_WARNINGS ||
            zoneFilterNames.contains(selectedFilter)
        ) {
            selectedFilter
        } else {
            FILTER_ALL
        }
    }

    val warningCount = remember(events) {
        events.count { it.eventTypeEnum() == ZoneEventType.ERROR }
    }

    val filteredEvents = remember(events, effectiveFilter) {
        when (effectiveFilter) {
            FILTER_ALL -> events
            FILTER_WARNINGS -> events.filter { it.eventTypeEnum() == ZoneEventType.ERROR }
            else -> events.filter { it.zoneName == effectiveFilter }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.nav_activity),
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        val countLabel = if (effectiveFilter == FILTER_ALL) {
                            "${events.size} recorded event(s)"
                        } else {
                            "Showing ${filteredEvents.size} of ${events.size} event(s)"
                        }
                        Text(
                            text = countLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (events.isNotEmpty()) {
                        TextButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier.testTag("activity_clear_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(stringResource(R.string.action_clear_history))
                        }
                    }
                }
            }

            // Weekly quiet-time stats strip
            item {
                WeeklyStatsCard(stats = weeklyStats)
            }

            // Filter chips row
            if (events.isNotEmpty() || zoneFilterNames.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ActivityFilterChip(
                            label = "All",
                            selected = effectiveFilter == FILTER_ALL,
                            onClick = { selectedFilter = FILTER_ALL },
                            tag = "activity_filter_all"
                        )
                        if (warningCount > 0 || effectiveFilter == FILTER_WARNINGS) {
                            ActivityFilterChip(
                                label = "Warnings ($warningCount)",
                                selected = effectiveFilter == FILTER_WARNINGS,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onClick = { selectedFilter = FILTER_WARNINGS },
                                tag = "activity_filter_warnings"
                            )
                        }
                        zoneFilterNames.forEach { zoneName ->
                            ActivityFilterChip(
                                label = zoneName,
                                selected = effectiveFilter == zoneName,
                                onClick = { selectedFilter = zoneName },
                                tag = "activity_filter_zone_${zoneName.lowercase().replace(" ", "_")}"
                            )
                        }
                    }
                }
            }

            if (filteredEvents.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (effectiveFilter == FILTER_ALL) {
                                        Icons.Rounded.History
                                    } else {
                                        Icons.Rounded.FilterList
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Text(
                                text = if (effectiveFilter == FILTER_ALL) {
                                    stringResource(R.string.activity_empty_title)
                                } else {
                                    "No events for this filter"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (effectiveFilter == FILTER_ALL) {
                                    stringResource(R.string.activity_empty_subtitle)
                                } else {
                                    "Select another zone chip or tap All to view full history."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(items = filteredEvents, key = { it.id }) { event ->
                    ActivityEventRow(event = event)
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.dialog_clear_title)) },
            text = {
                Text(
                    stringResource(R.string.dialog_clear_body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearHistory()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_clear_activity_button")
                ) {
                    Text(stringResource(R.string.action_clear_history))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun WeeklyStatsCard(stats: WeeklyQuietStats) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("activity_weekly_stats"),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StatMetricTile(
            label = "Quiet (7d)",
            value = formatQuietDuration(stats.totalQuietMinutes),
            dotColor = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f)
        )
        StatMetricTile(
            label = "Switches",
            value = "${stats.totalSwitches}",
            dotColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        StatMetricTile(
            label = "Top zone",
            value = stats.topZoneName ?: "—",
            dotColor = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1.25f)
        )
    }
}

@Composable
private fun StatMetricTile(
    label: String,
    value: String,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ActivityFilterChip(
    label: String,
    selected: Boolean,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accentColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accentColor else MaterialTheme.colorScheme.outline
        )
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ActivityEventRow(event: ZoneEventEntity) {
    val type = event.eventTypeEnum()
    val (icon, tint) = when (type) {
        ZoneEventType.ENTERED -> Icons.AutoMirrored.Rounded.Login to MaterialTheme.colorScheme.secondary
        ZoneEventType.EXITED -> Icons.AutoMirrored.Rounded.Logout to MaterialTheme.colorScheme.primary
        ZoneEventType.DND_ENABLED -> Icons.Rounded.DoNotDisturbOn to MaterialTheme.colorScheme.secondary
        ZoneEventType.DND_DISABLED -> Icons.Rounded.NotificationsActive to MaterialTheme.colorScheme.onSurfaceVariant
        ZoneEventType.SNOOZED -> Icons.Rounded.BedtimeOff to MaterialTheme.colorScheme.tertiary
        ZoneEventType.LOCATION_CHECK -> Icons.Rounded.MyLocation to MaterialTheme.colorScheme.primary
        ZoneEventType.GEOFENCES_SYNCED -> Icons.Rounded.Sync to MaterialTheme.colorScheme.primary
        ZoneEventType.ERROR -> Icons.Rounded.WarningAmber to MaterialTheme.colorScheme.tertiary
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = type.label,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.zoneName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${type.label} · ${event.detail}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formatTimestamp(event.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
            }
        }
    }
}

private fun computeWeeklyStats(events: List<ZoneEventEntity>): WeeklyQuietStats {
    val now = System.currentTimeMillis()
    val weekStart = now - TimeUnit.DAYS.toMillis(7)
    val recent = events.filter { it.timestamp >= weekStart }.sortedBy { it.timestamp }

    var totalQuietMs = 0L
    var activeStartMillis: Long? = null
    var activeZoneName: String? = null
    val durationByZone = mutableMapOf<String, Long>()
    val switchesByZone = mutableMapOf<String, Int>()
    var totalSwitches = 0

    for (event in recent) {
        when (event.eventTypeEnum()) {
            ZoneEventType.DND_ENABLED -> {
                totalSwitches++
                switchesByZone[event.zoneName] = (switchesByZone[event.zoneName] ?: 0) + 1
                if (activeStartMillis != null && activeZoneName != null) {
                    val elapsed = (event.timestamp - activeStartMillis).coerceAtLeast(0L)
                    totalQuietMs += elapsed
                    durationByZone[activeZoneName] = (durationByZone[activeZoneName] ?: 0L) + elapsed
                }
                activeStartMillis = event.timestamp
                activeZoneName = event.zoneName
            }
            ZoneEventType.DND_DISABLED, ZoneEventType.SNOOZED -> {
                if (event.eventTypeEnum() == ZoneEventType.DND_DISABLED) {
                    totalSwitches++
                }
                if (activeStartMillis != null && activeZoneName != null) {
                    val elapsed = (event.timestamp - activeStartMillis).coerceAtLeast(0L)
                    totalQuietMs += elapsed
                    durationByZone[activeZoneName] = (durationByZone[activeZoneName] ?: 0L) + elapsed
                    activeStartMillis = null
                    activeZoneName = null
                }
            }
            else -> Unit
        }
    }

    // If still inside an active DND session, count elapsed time up to now (capped reasonably at 24h)
    if (activeStartMillis != null && activeZoneName != null) {
        val elapsed = (now - activeStartMillis).coerceIn(0L, TimeUnit.HOURS.toMillis(24))
        totalQuietMs += elapsed
        durationByZone[activeZoneName] = (durationByZone[activeZoneName] ?: 0L) + elapsed
    }

    val topZone = durationByZone.maxByOrNull { it.value }?.key
        ?: switchesByZone.maxByOrNull { it.value }?.key

    return WeeklyQuietStats(
        totalQuietMinutes = TimeUnit.MILLISECONDS.toMinutes(totalQuietMs),
        totalSwitches = totalSwitches,
        topZoneName = topZone
    )
}

private fun formatQuietDuration(totalMinutes: Long): String {
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return when {
        hours > 0 && mins > 0 -> "${hours}h ${mins}m"
        hours > 0 -> "${hours}h"
        else -> "${mins}m"
    }
}
