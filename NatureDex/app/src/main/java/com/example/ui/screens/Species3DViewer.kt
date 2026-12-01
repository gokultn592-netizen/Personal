package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.FallbackReason
import com.example.data.Model3DCacheManager
import com.example.data.Model3DState
import io.github.sceneview.Scene
import io.github.sceneview.math.Position
import io.github.sceneview.node.ModelNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelLoader
import kotlinx.coroutines.launch
import java.io.File

/**
 * Phase 4: Interactive 3D Specimen Viewer (Google Sceneview) with swipe toggle:
 * - Cached -> 3D Model (swipe left/right to toggle between 3D and real Photo)
 * - Not cached & Online -> Download .glb to models_cache/ -> 3D Model
 * - Not cached & Offline (or no exact .glb) -> Real Specimen Photo (no misleading generic 3D)
 */
@Composable
fun SpeciesHeroMedia(
    speciesName: String,
    scientificName: String,
    imageUrl: String,
    isCaptured: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var modelState by remember(speciesName, scientificName, isCaptured) {
        mutableStateOf<Model3DState>(Model3DState.PhotoFallback(FallbackReason.NO_EXACT_MODEL_AVAILABLE))
    }

    LaunchedEffect(speciesName, scientificName, isCaptured) {
        if (!isCaptured) {
            modelState = Model3DState.PhotoFallback(FallbackReason.NO_EXACT_MODEL_AVAILABLE)
            return@LaunchedEffect
        }
        Model3DCacheManager.resolveOrDownloadModel(
            context = context,
            commonName = speciesName,
            scientificName = scientificName,
            onStateChange = { newState -> modelState = newState }
        )
    }

    Box(modifier = modifier.background(Color(0xFF0A1810))) {
        val readyState = modelState as? Model3DState.Ready
        if (readyState != null) {
            val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                if (page == 0) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = speciesName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    SceneView3DContainer(
                        modelFile = readyState.modelFile,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Minimal clickable dot indicator (no instructional text)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x66000000))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(2) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .size(if (selected) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (selected) Color(0xFF52B788) else Color.White.copy(alpha = 0.45f))
                            .clickable {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(index)
                                }
                            }
                    )
                }
            }
        } else {
            AsyncImage(
                model = imageUrl,
                contentDescription = speciesName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Subtle status indicator only when downloading or offline retryable
            when (val state = modelState) {
                is Model3DState.Downloading -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 50.dp)
                            .clip(CircleShape)
                            .background(Color(0xAA0F1E16))
                            .border(1.dp, Color(0xFF52B788), CircleShape)
                            .padding(8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Color(0xFF52B788),
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                is Model3DState.PhotoFallback -> {
                    if (state.reason == FallbackReason.OFFLINE_NOT_CACHED ||
                        state.reason == FallbackReason.DOWNLOAD_FAILED
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 50.dp)
                                .clip(CircleShape)
                                .background(Color(0xAA1E1E1E))
                                .border(1.dp, Color(0xFFFFB703), CircleShape)
                                .clickable {
                                    coroutineScope.launch {
                                        Model3DCacheManager.resolveOrDownloadModel(
                                            context = context,
                                            commonName = speciesName,
                                            scientificName = scientificName,
                                            onStateChange = { newState -> modelState = newState }
                                        )
                                    }
                                }
                                .padding(8.dp)
                        ) {
                            Icon(
                                imageVector = if (state.reason == FallbackReason.OFFLINE_NOT_CACHED) {
                                    Icons.Default.WifiOff
                                } else {
                                    Icons.Default.Refresh
                                },
                                contentDescription = "Retry 3D",
                                tint = Color(0xFFFFB703),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun SceneView3DContainer(
    modelFile: File,
    modifier: Modifier = Modifier
) {
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val cameraNode = rememberCameraNode(engine).apply {
        position = Position(z = 2.6f)
    }
    val cameraManipulator = rememberCameraManipulator(
        orbitHomePosition = Position(z = 2.6f)
    )

    val modelNode = remember(modelFile.absolutePath) {
        try {
            val instance = modelLoader.createModelInstance(modelFile)
            ModelNode(
                modelInstance = instance,
                scaleToUnits = 1.5f
            )
        } catch (e: Exception) {
            android.util.Log.e("NatureDex", "Failed to load cached GLB model", e)
            null
        }
    }

    if (modelNode != null) {
        Scene(
            modifier = modifier,
            engine = engine,
            modelLoader = modelLoader,
            cameraNode = cameraNode,
            cameraManipulator = cameraManipulator,
            childNodes = listOf(modelNode)
        )
    }
}
