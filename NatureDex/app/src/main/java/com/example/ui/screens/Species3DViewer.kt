package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * Species Hero Media:
 * - Page 0: Real high-res specimen photo
 * - Page 1 (for captured specimens): Retro Pokemon-style 16-bit Pixel Art sprite
 *   generated on-device from the specimen's real photo (works offline for 100% of species!).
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
    var pixelBitmap by remember(speciesName, imageUrl, isCaptured) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(speciesName, imageUrl, isCaptured) {
        if (isCaptured && imageUrl.isNotBlank()) {
            pixelBitmap = RetroPixelArtGenerator.generatePixelSprite(context, imageUrl)
        } else {
            pixelBitmap = null
        }
    }

    Box(modifier = modifier.background(Color(0xFF0A1810))) {
        val sprite = pixelBitmap
        if (isCaptured && sprite != null) {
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
                    RetroPixelSpriteStage(
                        pixelBitmap = sprite,
                        speciesName = speciesName,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Minimal clickable dot indicators (no instructional text)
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
        }
    }
}

@Composable
private fun RetroPixelSpriteStage(
    pixelBitmap: Bitmap,
    speciesName: String,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(pixelBitmap) { pixelBitmap.asImageBitmap() }

    Box(
        modifier = modifier.background(Color(0xFF0A1810)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "$speciesName Pixel Art",
            filterQuality = FilterQuality.None,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}
