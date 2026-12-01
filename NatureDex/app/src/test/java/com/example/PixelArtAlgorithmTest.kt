package com.example

import com.example.ui.screens.RetroPixelArtGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Free Offline Pixel Art Algorithm Slice Tests:
 * 1. Adaptive K-Means reduces an image with many shades into <= k distinct palette colors.
 * 2. Bilateral filter preserves transparency and edge contrast.
 */
class PixelArtAlgorithmTest {

    @Test
    fun testAdaptiveKMeansReducesToKColors() {
        val pixels = IntArray(64) { i ->
            val shade = (i * 4).coerceIn(0, 255)
            (0xFF shl 24) or (shade shl 16) or ((255 - shade) shl 8) or 40
        }

        val quantized = RetroPixelArtGenerator.quantizeAdaptivePalette(pixels, k = 8, iterations = 5)
        val distinctColors = quantized.toSet()

        assertTrue("Distinct colors (${distinctColors.size}) must be <= 8", distinctColors.size <= 8)
        assertTrue("Must preserve at least 2 distinct colors", distinctColors.size >= 2)
    }

    @Test
    fun testBilateralFilterPreservesTransparency() {
        val transparent = 0x00000000
        val orange = (0xFF shl 24) or (240 shl 16) or (120 shl 8) or 20
        val pixels = intArrayOf(
            transparent, transparent, transparent,
            transparent, orange, transparent,
            transparent, transparent, transparent
        )

        val filtered = RetroPixelArtGenerator.applyBilateralFilter(pixels, 3, 3)
        assertEquals(0, filtered[0])
        assertEquals(orange, filtered[4])
    }
}
