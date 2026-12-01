package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.location.Location
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.example.data.CachedWildlifeSighting
import com.example.data.CapturedCreature
import com.example.ui.theme.*
import com.example.ui.viewmodel.NatureDexViewModel
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

// Unified Map Target representing either a real live sighting or a past capture
sealed class MapWildlifeTarget {
    data class Hotspot(val sighting: CachedWildlifeSighting) : MapWildlifeTarget()
    data class Captured(val creature: CapturedCreature) : MapWildlifeTarget()

    val id: String
        get() = when (this) {
            is Hotspot -> "hotspot_${sighting.id}"
            is Captured -> "captured_${creature.id}"
        }

    val name: String
        get() = when (this) {
            is Hotspot -> sighting.speciesName
            is Captured -> creature.name
        }

    val scientificName: String
        get() = when (this) {
            is Hotspot -> sighting.scientificName
            is Captured -> creature.scientificName
        }

    val category: String
        get() = when (this) {
            is Hotspot -> sighting.category
            is Captured -> creature.category
        }

    val rarity: String
        get() = when (this) {
            is Hotspot -> sighting.rarity
            is Captured -> creature.rarity
        }

    val imageUrl: String
        get() = when (this) {
            is Hotspot -> sighting.imageUrl
            is Captured -> creature.imageUrl
        }

    val latitude: Double
        get() = when (this) {
            is Hotspot -> sighting.latitude
            is Captured -> creature.latitude
        }

    val longitude: Double
        get() = when (this) {
            is Hotspot -> sighting.longitude
            is Captured -> creature.longitude
        }
}

@Composable
fun MapScreen(
    viewModel: NatureDexViewModel,
    onNavigateToCapture: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Observe State
    val capturedList by viewModel.capturedList.collectAsState()
    val cachedSightings by viewModel.cachedSightings.collectAsState()
    val currentLocation by viewModel.currentLocation.collectAsState()
    val currentEnvironmentalWeather by viewModel.currentEnvironmentalWeather.collectAsState()

    var selectedCategory by remember { mutableStateOf("All") }
    var selectedTarget by remember { mutableStateOf<MapWildlifeTarget?>(null) }
    var maplibreMapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var isMapStyleLoaded by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()

    // Location Tracking Lifecycle
    DisposableEffect(Unit) {
        viewModel.startTrackingLocation()
        onDispose {
            viewModel.stopTrackingLocation()
        }
    }

    // Ensure MapLibre is initialized
    remember {
        MapLibre.getInstance(context)
    }

    val categories = listOf("All", "Animals", "Birds", "Fish", "Insects", "Reptiles", "Plants")

    // Filtered targets (Combining live real sightings with player captures)
    val combinedTargets = remember(capturedList, cachedSightings, selectedCategory) {
        val hotspots = cachedSightings.map { MapWildlifeTarget.Hotspot(it) }
        val captured = capturedList.map { MapWildlifeTarget.Captured(it) }
        val all = hotspots + captured
        if (selectedCategory == "All") {
            all
        } else {
            all.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }
    }

    // MapView instance with lifecycle synchronization
    val mapView = remember {
        MapView(context).apply {
            getMapAsync { map ->
                maplibreMapRef = map
                // High-performance OpenFreeMap Liberty Vector Tile Style (colorful + 3D buildings, 100% Free)
                map.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")) { style ->
                    isMapStyleLoaded = true
                    enableLocationComponent(context, map, style)
                }
            }
        }
    }

    // Forward Android Lifecycle events to MapLibre MapView to prevent memory leaks
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            try {
                maplibreMapRef?.locationComponent?.let { lc ->
                    if (lc.isLocationComponentActivated) {
                        lc.isLocationComponentEnabled = false
                    }
                }
            } catch (_: Exception) {
            }
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // Update Markers when targets or style change
    LaunchedEffect(combinedTargets, isMapStyleLoaded) {
        val map = maplibreMapRef
        if (map != null && isMapStyleLoaded) {
            map.clear()

            val iconFactory = IconFactory.getInstance(context)
            val markersMap = mutableMapOf<Marker, MapWildlifeTarget>()

            combinedTargets.forEach { target ->
                val markerBitmap = createMarkerBitmap(target.rarity, target is MapWildlifeTarget.Hotspot)
                val icon = iconFactory.fromBitmap(markerBitmap)

                val marker = map.addMarker(
                    MarkerOptions()
                        .position(LatLng(target.latitude, target.longitude))
                        .title(target.name)
                        .snippet(target.scientificName)
                        .icon(icon)
                )
                markersMap[marker] = target
            }

            map.setOnMarkerClickListener { clickedMarker ->
                val target = markersMap[clickedMarker]
                if (target != null) {
                    selectedTarget = target
                    true
                } else {
                    false
                }
            }
        }
    }

    // Smoothly pan camera to current location on initial location lock
    var hasCenteredInitial by remember { mutableStateOf(false) }
    LaunchedEffect(currentLocation, isMapStyleLoaded) {
        val loc = currentLocation
        val map = maplibreMapRef
        if (loc != null && map != null && isMapStyleLoaded && !hasCenteredInitial) {
            hasCenteredInitial = true
            map.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(loc.latitude, loc.longitude))
                        .zoom(15.2)
                        .tilt(45.0) // 3D perspective tilt showing 3D buildings like Pokémon GO!
                        .build()
                ),
                1200
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFE8F0E4))
    ) {
        // --- 1. FULL-BLEED HARDWARE-ACCELERATED MAPLIBRE 3D MAP ---
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )

        // --- 2. FLOATING FROSTED CATEGORY FILTER PILLS ---
        androidx.compose.foundation.lazy.LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(categories.size) { index ->
                val cat = categories[index]
                val isSelected = selectedCategory == cat
                val count = if (cat == "All") {
                    cachedSightings.size + capturedList.size
                } else {
                    (cachedSightings.count { it.category.equals(cat, ignoreCase = true) } +
                        capturedList.count { it.category.equals(cat, ignoreCase = true) })
                }

                Surface(
                    shape = CircleShape,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.surface
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
                    },
                    border = androidx.compose.foundation.BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    shadowElevation = 4.dp,
                    modifier = Modifier.clickable { selectedCategory = cat }
                ) {
                    Text(
                        text = if (count > 0 && cat != "All") "$cat · $count" else cat,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // --- 3. FLOATING RIGHT CONTROLS (REFRESH + CENTER GPS) ---
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 60.dp, end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 4.dp,
                modifier = Modifier.size(40.dp)
            ) {
                IconButton(
                    onClick = {
                        viewModel.refreshNearbySightings(force = true)
                        Toast.makeText(context, "Scanning local biodiversity hotspots...", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh Hotspots",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 4.dp,
                modifier = Modifier.size(40.dp)
            ) {
                IconButton(
                    onClick = {
                        val loc = currentLocation
                        val map = maplibreMapRef
                        if (loc != null && map != null) {
                            map.animateCamera(
                                CameraUpdateFactory.newCameraPosition(
                                    CameraPosition.Builder()
                                        .target(LatLng(loc.latitude, loc.longitude))
                                        .zoom(15.8)
                                        .tilt(45.0)
                                        .build()
                                ),
                                1000
                            )
                        } else {
                            Toast.makeText(context, "Acquiring GPS lock...", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = "Center on player location",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // --- 4. SELECTED CREATURE ROUNDED BOTTOM SHEET ---
        AnimatedVisibility(
            visible = selectedTarget != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 14.dp, end = 14.dp, bottom = 84.dp)
        ) {
            selectedTarget?.let { target ->
                val playerLoc = currentLocation
                val targetLoc = remember(target.latitude, target.longitude) {
                    Location("").apply {
                        latitude = target.latitude
                        longitude = target.longitude
                    }
                }
                val distanceMeters = remember(playerLoc, targetLoc) {
                    playerLoc?.distanceTo(targetLoc)?.roundToInt()
                }
                val isWithinEncounterRange = (distanceMeters != null && distanceMeters <= 60)

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = 8.dp
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = target.imageUrl,
                                contentDescription = target.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                            )

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append(if (target is MapWildlifeTarget.Hotspot) "WILD SIGHTING" else "CAPTURED")
                                        if (distanceMeters != null) append(" · ${distanceMeters}m AWAY")
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isWithinEncounterRange) VibrantAccentMint else MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = target.name,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Text(
                                    text = target.scientificName,
                                    fontSize = 11.sp,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }

                            IconButton(
                                onClick = { selectedTarget = null },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close details",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        if (target is MapWildlifeTarget.Hotspot) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        maplibreMapRef?.animateCamera(
                                            CameraUpdateFactory.newCameraPosition(
                                                CameraPosition.Builder()
                                                    .target(LatLng(target.latitude, target.longitude))
                                                    .zoom(16.5)
                                                    .tilt(35.0)
                                                    .build()
                                            ),
                                            800
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                ) {
                                    Text("Focus", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }

                                Button(
                                    onClick = {
                                        if (isWithinEncounterRange) {
                                            onNavigateToCapture?.invoke()
                                        } else {
                                            Toast.makeText(context, "Move within 60 meters to start encounter!", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1.4f),
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isWithinEncounterRange) VibrantAccentMint else MaterialTheme.colorScheme.primary
                                    )
                                ) {
                                    Text(
                                        text = if (isWithinEncounterRange) "Start Encounter" else "Out of Range",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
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

// Enable User Location Puck with Compass orientation
private fun enableLocationComponent(context: Context, map: MapLibreMap, style: Style) {
    try {
        val locationComponent = map.locationComponent
        val options = LocationComponentActivationOptions.builder(context, style)
            .useDefaultLocationEngine(true)
            .build()
        locationComponent.activateLocationComponent(options)
        locationComponent.isLocationComponentEnabled = true
        locationComponent.cameraMode = CameraMode.NONE
        locationComponent.renderMode = RenderMode.NORMAL
    } catch (e: SecurityException) {
        android.util.Log.e("NatureDexMap", "Location permission missing for location component", e)
    } catch (e: Exception) {
        android.util.Log.e("NatureDexMap", "Error activating location component", e)
    }
}

// Generate clean high-resolution colored marker bitmaps
private fun createMarkerBitmap(rarity: String, isHotspot: Boolean): Bitmap {
    val size = 56
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val color = when (rarity) {
        "Legendary" -> 0xFF9D4EDD.toInt()
        "Rare" -> 0xFFFFB703.toInt()
        "Uncommon" -> 0xFF457B9D.toInt()
        else -> 0xFF52B788.toInt()
    }

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    val center = size / 2f
    val radius = size / 2.8f

    // Draw outer circle
    canvas.drawCircle(center, center, radius, paint)
    canvas.drawCircle(center, center, radius, borderPaint)

    // Inner dot
    val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = if (isHotspot) 0xFFFFFFFF.toInt() else 0xFF0F1E16.toInt()
        style = Paint.Style.FILL
    }
    canvas.drawCircle(center, center, radius / 2.2f, innerPaint)

    return bitmap
}
