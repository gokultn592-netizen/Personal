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
    val infiniteTransition = rememberInfiniteTransition(label = "sprite_bob")
    val bobOffset by infiniteTransition.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bob_y"
    )

    val imageBitmap = remember(pixelBitmap) { pixelBitmap.asImageBitmap() }

    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                colors = listOf(Color(0xFF132A1F), Color(0xFF0A1810))
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        // Subtle retro Pokedex pixel grid
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 28.dp.toPx()
            val lineColor = Color(0xFF52B788).copy(alpha = 0.08f)
            var x = 0f
            while (x < size.width) {
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }

            // Soft ground shadow under sprite
            drawOval(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = Offset(size.width / 2f - 78.dp.toPx(), size.height / 2f + 76.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(156.dp.toPx(), 24.dp.toPx())
            )
        }

        // Crisp nearest-neighbor pixel sprite with idle breathing bob
        Image(
            bitmap = imageBitmap,
            contentDescription = "$speciesName Pixel Sprite",
            filterQuality = FilterQuality.None,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(200.dp)
                .offset(y = bobOffset.dp)
                .clip(RoundedCornerShape(20.dp))
                .border(3.dp, Color(0xFF52B788).copy(alpha = 0.65f), RoundedCornerShape(20.dp))
        )
    }
}
