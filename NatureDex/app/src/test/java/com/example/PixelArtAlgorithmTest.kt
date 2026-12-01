package com.example

import com.example.ui.screens.RetroPixelArtGenerator
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Retro Pixel Art Algorithm Slice Tests:
 * 1. Channel quantization snaps 0..255 into 6 crisp retro palette levels (step = 51).
 * 2. Out-of-bounds dithered values clamp cleanly to [0, 255].
 */
class PixelArtAlgorithmTest {

    @Test
    fun testChannelQuantizationLevels() {
        assertEquals(0, RetroPixelArtGenerator.quantizeChannel(0))
        assertEquals(0, RetroPixelArtGenerator.quantizeChannel(20))
        assertEquals(51, RetroPixelArtGenerator.quantizeChannel(45))
        assertEquals(102, RetroPixelArtGenerator.quantizeChannel(100))
        assertEquals(153, RetroPixelArtGenerator.quantizeChannel(150))
        assertEquals(204, RetroPixelArtGenerator.quantizeChannel(200))
        assertEquals(255, RetroPixelArtGenerator.quantizeChannel(250))
    }

    @Test
    fun testChannelClampingBounds() {
        assertEquals(0, RetroPixelArtGenerator.quantizeChannel(-25))
        assertEquals(255, RetroPixelArtGenerator.quantizeChannel(290))
    }
}
