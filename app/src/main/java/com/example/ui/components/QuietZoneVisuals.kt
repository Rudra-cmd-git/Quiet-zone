package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.data.DndLevel
import com.example.data.ZoneIconType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun ZoneIconType.vectorIcon(): ImageVector = when (this) {
    ZoneIconType.WORK -> Icons.Rounded.Work
    ZoneIconType.STUDY -> Icons.Rounded.AutoStories
    ZoneIconType.HOME -> Icons.Rounded.Home
    ZoneIconType.GYM -> Icons.Rounded.FitnessCenter
    ZoneIconType.WORSHIP -> Icons.Rounded.SelfImprovement
    ZoneIconType.THEATER -> Icons.Rounded.Theaters
    ZoneIconType.CUSTOM -> Icons.Rounded.LocationOn
}

fun DndLevel.vectorIcon(): ImageVector = when (this) {
    DndLevel.PRIORITY_ONLY -> Icons.Rounded.NotificationsPaused
    DndLevel.ALARMS_ONLY -> Icons.Rounded.Alarm
    DndLevel.TOTAL_SILENCE -> Icons.Rounded.DoNotDisturbOn
}

fun formatRadius(meters: Int): String =
    if (meters >= 1000) String.format(Locale.US, "%.1f km", meters / 1000f) else "$meters m"

fun formatTimestamp(epochMillis: Long): String {
    val formatter = SimpleDateFormat("MMM d · h:mm a", Locale.getDefault())
    return formatter.format(Date(epochMillis))
}

@Composable
fun DndLevelChip(
    level: DndLevel,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val container = if (isActive) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (isActive) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .border(
                width = 1.dp,
                color = content.copy(alpha = if (isActive) 0.4f else 0.14f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = level.vectorIcon(),
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = level.shortLabel,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            maxLines = 1
        )
    }
}

@Composable
fun PulsingStatusHalo(
    color: Color,
    isPulsing: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "halo_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Box(
        modifier = modifier.size(56.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val baseRadius = size.minDimension / 2f
            if (isPulsing) {
                drawCircle(
                    color = color.copy(alpha = pulseAlpha),
                    radius = baseRadius * pulseScale
                )
            }
            drawCircle(
                color = color.copy(alpha = if (isPulsing) 0.24f else 0.14f),
                radius = baseRadius * 0.68f
            )
        }
        Icon(
            imageVector = Icons.Rounded.Bedtime,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(24.dp)
        )
    }
}
