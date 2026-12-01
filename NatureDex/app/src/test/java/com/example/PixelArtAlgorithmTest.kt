package com.example

import com.example.ui.screens.RetroPixelArtGenerator
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Retro Pixel Art Algorithm Slice Tests:
 * 1. Channel quantization snaps 0..255 into 8 clean cel-shaded levels (step = 36).
 * 2. Out-of-bounds values clamp cleanly to [0, 255].
 */
class PixelArtAlgorithmTest {

    @Test
    fun testChannelQuantizationLevels() {
        assertEquals(0, RetroPixelArtGenerator.quantizeChannel(0))
        assertEquals(0, RetroPixelArtGenerator.quantizeChannel(15))
        assertEquals(36, RetroPixelArtGenerator.quantizeChannel(35))
        assertEquals(72, RetroPixelArtGenerator.quantizeChannel(70))
        assertEquals(144, RetroPixelArtGenerator.quantizeChannel(145))
        assertEquals(216, RetroPixelArtGenerator.quantizeChannel(215))
        assertEquals(252, RetroPixelArtGenerator.quantizeChannel(255))
    }

    @Test
    fun testChannelClampingBounds() {
        assertEquals(0, RetroPixelArtGenerator.quantizeChannel(-25))
        assertEquals(252, RetroPixelArtGenerator.quantizeChannel(290))
    }
}
