package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.GeoCoordinate
import com.example.data.PermissionSnapshot
import com.example.data.PlaceSuggestion
import com.example.data.QuietZoneEntity
import com.example.ui.MapSearchState
import com.example.ui.ZoneEditorDraft
import com.example.ui.components.formatRadius
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

/**
 * Converts standard light OpenStreetMap tiles into a calm nocturnal midnight-indigo palette
 * (keeps water cool slate-blue instead of inverting it to orange).
 */
private fun createNocturnalMapColorFilter(): ColorMatrixColorFilter {
    val matrix = floatArrayOf(
        -0.28f, -0.55f, -0.10f, 0f, 240f,
        -0.26f, -0.52f, -0.10f, 0f, 242f,
        -0.22f, -0.44f, -0.10f, 0f, 248f,
        0f,      0f,     0f,    1f,   0f
    )
    return ColorMatrixColorFilter(ColorMatrix(matrix))
}

@Composable
fun MapPickerScreen(
    zones: List<QuietZoneEntity>,
    editorDraft: ZoneEditorDraft?,
    searchState: MapSearchState,
    permissions: PermissionSnapshot,
    cameraTarget: Pair<GeoCoordinate, Float>?,
    userLocation: GeoCoordinate?,
    userLocationAccuracyMeters: Float?,
    isDarkTheme: Boolean,
    onCameraTargetConsumed: () -> Unit,
    onMapTap: (GeoCoordinate) -> Unit,
    onZoneMarkerTap: (QuietZoneEntity) -> Unit,
    onJumpToZone: (QuietZoneEntity) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSuggestionSelected: (PlaceSuggestion) -> Unit,
    onCenterOnUser: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentOnMapTap by rememberUpdatedState(onMapTap)
    val currentOnZoneMarkerTap by rememberUpdatedState(onZoneMarkerTap)
    val currentOnClearSearch by rememberUpdatedState(onClearSearch)

    val tealArgb = MaterialTheme.colorScheme.secondary.toArgb()
    val indigoArgb = MaterialTheme.colorScheme.primary.toArgb()
    val mutedArgb = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val canvasArgb = MaterialTheme.colorScheme.background.toArgb()

    val defaultCenter = userLocation
        ?: zones.firstOrNull()?.let { GeoCoordinate(it.latitude, it.longitude) }
        ?: GeoCoordinate(37.4220, -122.0841)

    val nocturnalFilter = remember { createNocturnalMapColorFilter() }
    val loadingLineArgb = MaterialTheme.colorScheme.surfaceContainerHigh.toArgb()

    val mapView = remember(context) {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setBackgroundColor(canvasArgb)
            overlayManager.tilesOverlay.apply {
                setColorFilter(if (isDarkTheme) nocturnalFilter else null)
                loadingBackgroundColor = canvasArgb
                loadingLineColor = loadingLineArgb
            }
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 3.0
            maxZoomLevel = 19.5
            controller.setZoom(14.5)
            controller.setCenter(GeoPoint(defaultCenter.latitude, defaultCenter.longitude))
        }
    }

    LaunchedEffect(isDarkTheme, canvasArgb, loadingLineArgb) {
        mapView.setBackgroundColor(canvasArgb)
        mapView.overlayManager.tilesOverlay.apply {
            setColorFilter(if (isDarkTheme) nocturnalFilter else null)
            loadingBackgroundColor = canvasArgb
            loadingLineColor = loadingLineArgb
        }
        mapView.invalidate()
    }

    DisposableEffect(lifecycleOwner, mapView) {
        mapView.onResume()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    LaunchedEffect(cameraTarget) {
        cameraTarget?.let { (target, zoom) ->
            mapView.controller.animateTo(
                GeoPoint(target.latitude, target.longitude),
                zoom.toDouble().coerceIn(3.0, 19.0),
                500L
            )
            onCameraTargetConsumed()
        }
    }

    val tapOverlay = remember {
        MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                currentOnClearSearch()
                currentOnMapTap(GeoCoordinate(p.latitude, p.longitude))
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                currentOnClearSearch()
                currentOnMapTap(GeoCoordinate(p.latitude, p.longitude))
                return true
            }
        })
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .testTag("osm_map_view"),
            factory = { mapView },
            update = { view ->
                view.overlays.clear()
                view.overlays.add(tapOverlay)

                // Saved quiet zone circles & markers
                zones.forEach { zone ->
                    val center = GeoPoint(zone.latitude, zone.longitude)
                    val isLive = zone.isEnabled && zone.isCurrentlyInside
                    val stroke = when {
                        isLive -> tealArgb
                        zone.isEnabled -> indigoArgb
                        else -> mutedArgb
                    }
                    val fillAlpha = if (isLive) 62 else 36

                    val circle = Polygon(view).apply {
                        points = Polygon.pointsAsCircle(center, zone.radiusMeters.toDouble())
                        fillPaint.color = withAlpha(stroke, fillAlpha)
                        outlinePaint.color = stroke
                        outlinePaint.strokeWidth = if (isLive) 5f else 3f
                        setOnClickListener { _, _, _ ->
                            currentOnZoneMarkerTap(zone)
                            true
                        }
                    }
                    view.overlays.add(circle)

                    val marker = Marker(view).apply {
                        position = center
                        title = zone.name
                        snippet = "${zone.dndLevelEnum().title} · ${formatRadius(zone.radiusMeters)}"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = createPinDrawable(context, stroke, isLive)
                        setOnMarkerClickListener { _, _ ->
                            currentOnZoneMarkerTap(zone)
                            true
                        }
                    }
                    view.overlays.add(marker)
                }

                // Live draft geofence preview while creating or editing
                editorDraft?.let { draft ->
                    val draftCenter = GeoPoint(draft.latitude, draft.longitude)
                    val draftCircle = Polygon(view).apply {
                        points = Polygon.pointsAsCircle(draftCenter, draft.radiusMeters.toDouble())
                        fillPaint.color = withAlpha(tealArgb, 58)
                        outlinePaint.color = tealArgb
                        outlinePaint.strokeWidth = 6f
                    }
                    view.overlays.add(draftCircle)

                    val draftMarker = Marker(view).apply {
                        position = draftCenter
                        title = draft.name.ifBlank { "New Quiet Zone" }
                        snippet = formatRadius(draft.radiusMeters)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = createPinDrawable(context, tealArgb, isHighlighted = true)
                    }
                    view.overlays.add(draftMarker)
                }

                // User current location GPS accuracy circle + dot
                if (permissions.foregroundLocationGranted && userLocation != null) {
                    val userPoint = GeoPoint(userLocation.latitude, userLocation.longitude)
                    val accuracy = userLocationAccuracyMeters
                    if (accuracy != null && accuracy > 5f) {
                        val accuracyCircle = Polygon(view).apply {
                            points = Polygon.pointsAsCircle(
                                userPoint,
                                accuracy.coerceAtMost(500f).toDouble()
                            )
                            fillPaint.color = withAlpha(indigoArgb, 34)
                            outlinePaint.color = withAlpha(indigoArgb, 130)
                            outlinePaint.strokeWidth = 2f
                        }
                        view.overlays.add(accuracyCircle)
                    }

                    val userMarker = Marker(view).apply {
                        position = userPoint
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = createUserDotDrawable(context, tealArgb)
                        infoWindow = null
                    }
                    view.overlays.add(userMarker)
                }

                view.invalidate()
            }
        )

        // Top floating search bar (powered by OpenStreetMap Nominatim + Geocoder fallback)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 4.dp,
                tonalElevation = 0.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = searchState.query,
                        onValueChange = onSearchQueryChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.map_search_hint),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search places",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            when {
                                searchState.isSearching -> {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                searchState.query.isNotEmpty() -> {
                                    IconButton(onClick = onClearSearch) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear search"
                                        )
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                            unfocusedBorderColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                            focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("map_search_input")
                    )

                    AnimatedVisibility(visible = searchState.suggestions.isNotEmpty()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height((searchState.suggestions.size.coerceAtMost(4) * 60).dp)
                            ) {
                                items(searchState.suggestions, key = { it.id }) { suggestion ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSuggestionSelected(suggestion) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.LocationOn,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = suggestion.primaryText,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (suggestion.secondaryText.isNotBlank()) {
                                                Text(
                                                    text = suggestion.secondaryText,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick jump chips for saved quiet zones
            if (zones.isNotEmpty() && searchState.suggestions.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    zones.forEach { zone ->
                        val isLive = zone.isEnabled && zone.isCurrentlyInside
                        val dotColor = when {
                            isLive -> MaterialTheme.colorScheme.secondary
                            zone.isEnabled -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onJumpToZone(zone) }
                                .testTag("map_jump_chip_${zone.id}"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            border = BorderStroke(
                                1.dp,
                                if (isLive) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.outline
                            ),
                            shadowElevation = 2.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Text(
                                    text = zone.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom hint & attribution
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = 16.dp, end = 88.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondary)
                    )
                    Text(
                        text = stringResource(R.string.map_tap_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = "© OpenStreetMap contributors",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        // Right floating controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.End
        ) {
            SmallFloatingActionButton(
                onClick = {
                    if (permissions.foregroundLocationGranted) {
                        onCenterOnUser()
                    } else {
                        onRequestLocationPermission()
                    }
                },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("map_my_location_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = "Center on my location"
                )
            }

            FloatingActionButton(
                onClick = {
                    val center = mapView.mapCenter
                    onMapTap(GeoCoordinate(center.latitude, center.longitude))
                },
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("map_add_zone_fab")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddLocationAlt,
                    contentDescription = "Create quiet zone at map center"
                )
            }
        }
    }
}

private fun withAlpha(color: Int, alpha: Int): Int {
    return AndroidColor.argb(
        alpha.coerceIn(0, 255),
        AndroidColor.red(color),
        AndroidColor.green(color),
        AndroidColor.blue(color)
    )
}

private fun createPinDrawable(context: Context, color: Int, isHighlighted: Boolean): Drawable {
    val density = context.resources.displayMetrics.density
    val sizePx = (if (isHighlighted) 34f else 28f) * density
    val bitmap = Bitmap.createBitmap(sizePx.toInt(), sizePx.toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = withAlpha(color, if (isHighlighted) 96 else 64)
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, sizePx * 0.48f, haloPaint)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = AndroidColor.WHITE
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, sizePx * 0.28f, ringPaint)

    val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, sizePx * 0.2f, corePaint)

    return BitmapDrawable(context.resources, bitmap)
}

private fun createUserDotDrawable(context: Context, color: Int): Drawable {
    val density = context.resources.displayMetrics.density
    val sizePx = 24f * density
    val bitmap = Bitmap.createBitmap(sizePx.toInt(), sizePx.toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = withAlpha(color, 80)
    }
    canvas.drawCircle(cx, cy, sizePx * 0.48f, glowPaint)

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = AndroidColor.WHITE
    }
    canvas.drawCircle(cx, cy, sizePx * 0.30f, borderPaint)

    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = AndroidColor.parseColor("#38BDF8")
    }
    canvas.drawCircle(cx, cy, sizePx * 0.20f, dotPaint)

    return BitmapDrawable(context.resources, bitmap)
}
