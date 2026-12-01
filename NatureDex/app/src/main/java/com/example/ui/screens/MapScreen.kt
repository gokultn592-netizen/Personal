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
                // High-performance OpenFreeMap Dark Vector Tile Style (100% Free & Fast)
                map.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/dark")) { style ->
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
                        .zoom(14.5)
                        .tilt(25.0) // 3D perspective tilt like Pokémon GO!
                        .build()
                ),
                1200
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1E16))
    ) {
        // --- 1. HEADER BANNER ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(VibrantHeaderGreen, ForestGreen)
                    )
                )
                .padding(top = 16.dp, bottom = 12.dp, start = 20.dp, end = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "DISCOVERY MAP",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Weather: $currentEnvironmentalWeather | Hotspots: ${cachedSightings.size} | Captures: ${capturedList.size}",
                        fontSize = 11.sp,
                        color = VibrantLightMintLabel,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Refresh Button
                IconButton(
                    onClick = {
                        viewModel.refreshNearbySightings(force = true)
                        Toast.makeText(context, "Scanning local biodiversity hotspots...", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.15f), CircleShape)
                        .size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh Hotspots",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // --- 2. CATEGORIES FILTER BAR ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            categories.forEach { cat ->
                val isSelected = selectedCategory == cat
                Box(
                    modifier = Modifier
                        .background(
                            color = if (isSelected) VibrantAccentMint else Color(0xFF1E3A2F),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { selectedCategory = cat }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = cat,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) Color.White else VibrantLightMintLabel
                    )
                }
            }
        }

        // --- 3. HARDWARE-ACCELERATED MAPLIBRE MAP VIEW ---
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 12.dp, top = 0.dp, end = 12.dp, bottom = 12.dp)
                .clip(RoundedCornerShape(24.dp))
                .border(2.dp, PaleGreen, RoundedCornerShape(24.dp))
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { mapView },
                modifier = Modifier.fillMaxSize()
            )

            // --- 4. FLOATING RARITY & HOTSPOT LEGEND ---
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                    .padding(8.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Radar Hotspots:", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(7.dp).background(Color(0xFF52B788), CircleShape))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Common", fontSize = 8.sp, color = Color.LightGray)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(7.dp).background(Color(0xFF457B9D), CircleShape))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Uncommon", fontSize = 8.sp, color = Color.LightGray)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(7.dp).background(Color(0xFFFFB703), CircleShape))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Rare", fontSize = 8.sp, color = Color.LightGray)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(7.dp).background(Color(0xFF9D4EDD), CircleShape))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Legendary", fontSize = 8.sp, color = Color.LightGray)
                    }
                }
            }

            // --- 5. FLOATING CENTER LOCATION BUTTON ---
            IconButton(
                onClick = {
                    val loc = currentLocation
                    val map = maplibreMapRef
                    if (loc != null && map != null) {
                        map.animateCamera(
                            CameraUpdateFactory.newCameraPosition(
                                CameraPosition.Builder()
                                    .target(LatLng(loc.latitude, loc.longitude))
                                    .zoom(15.5)
                                    .tilt(30.0)
                                    .build()
                            ),
                            1000
                        )
                    } else {
                        Toast.makeText(context, "Acquiring GPS lock...", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .background(Color(0xFF0F1E16).copy(alpha = 0.85f), CircleShape)
                    .border(1.dp, PaleGreen, CircleShape)
                    .size(42.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = "Center on player location",
                    tint = VibrantAccentMint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // --- 6. SELECTED CREATURE POPUP DETAIL CARD ---
        AnimatedVisibility(
            visible = selectedTarget != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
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

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 0.dp, end = 16.dp, bottom = 16.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, PaleGreen)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Creature Image with Coil Cache
                            AsyncImage(
                                model = target.imageUrl,
                                contentDescription = target.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(80.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(1.dp, PaleGreen, RoundedCornerShape(16.dp))
                            )

                            Spacer(modifier = Modifier.width(14.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = target.name,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = VibrantHeaderGreen
                                    )

                                    Box(
                                        modifier = Modifier
                                            .background(VibrantSoftGreenHighlight, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (target is MapWildlifeTarget.Hotspot) "WILD SIGHTING" else "REGISTERED",
                                            fontSize = 7.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = VibrantHeaderGreen
                                        )
                                    }
                                }

                                Text(
                                    text = target.scientificName,
                                    fontSize = 11.sp,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = "Rarity: ${target.rarity} | Category: ${target.category}",
                                    fontSize = 10.sp,
                                    color = Color(0xFF2D6A4F),
                                    fontWeight = FontWeight.Bold
                                )

                                if (distanceMeters != null) {
                                    Text(
                                        text = "📍 $distanceMeters meters away",
                                        fontSize = 10.sp,
                                        color = if (isWithinEncounterRange) VibrantAccentMint else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            // Close Button
                            IconButton(
                                onClick = { selectedTarget = null },
                                modifier = Modifier
                                    .background(Color.LightGray.copy(alpha = 0.2f), CircleShape)
                                    .size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close details",
                                    tint = Color.Gray,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        // Action Buttons: Track or Start Encounter
                        if (target is MapWildlifeTarget.Hotspot) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Track / Focus Button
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
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Track", fontSize = 12.sp)
                                }

                                // Encounter Button (Ready when in range)
                                Button(
                                    onClick = {
                                        if (isWithinEncounterRange) {
                                            onNavigateToCapture?.invoke()
                                        } else {
                                            Toast.makeText(context, "Move within 60 meters to start encounter!", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isWithinEncounterRange) VibrantAccentMint else Color(0xFF2D6A4F).copy(alpha = 0.6f)
                                    )
                                ) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isWithinEncounterRange) "Encounter!" else "Out of Range",
                                        fontSize = 12.sp,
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
