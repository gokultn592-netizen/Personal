package com.example

import com.example.ml.LiveOrganismTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Phase 2 Algorithm Slices & Unit Tests:
 * 1. Normalized Box Projection to View Screen Space.
 * 2. Viewfinder Center Distance Math.
 * 3. Primary Target Lock-on Selection (Closest to reticle center).
 * 4. Coordinate clamping and boundary safety.
 */
class Phase2AlgorithmTest {

    @Test
    fun testNormalizedToScreenProjection() {
        // Given a normalized box covering 20%..60% of width and 10%..50% of height
        val target = LiveOrganismTarget(
            trackingId = 101,
            leftNorm = 0.2f,
            topNorm = 0.1f,
            rightNorm = 0.6f,
            bottomNorm = 0.5f,
            label = "Bird",
            confidence = 0.92f
        )

        // Screen dimensions: 1080 x 2400
        val coords = target.toScreenCoords(1080f, 2400f)

        assertEquals(216f, coords[0], 0.01f) // left
        assertEquals(240f, coords[1], 0.01f) // top
        assertEquals(648f, coords[2], 0.01f) // right
        assertEquals(1200f, coords[3], 0.01f) // bottom
    }

    @Test
    fun testScreenCoordinateClamping() {
        // Given an out-of-bounds normalized box (-0.1f .. 1.2f)
        val target = LiveOrganismTarget(
            trackingId = 102,
            leftNorm = -0.1f,
            topNorm = -0.05f,
            rightNorm = 1.2f,
            bottomNorm = 1.5f,
            label = "Insect",
            confidence = 0.85f
        )

        val coords = target.toScreenCoords(1000f, 2000f)

        // Clamped inside view space (0 .. viewWidth, 0 .. viewHeight)
        assertEquals(0f, coords[0], 0.001f)
        assertEquals(0f, coords[1], 0.001f)
        assertEquals(1000f, coords[2], 0.001f)
        assertEquals(2000f, coords[3], 0.001f)
    }

    @Test
    fun testDistanceFromScreenCenter() {
        // Target precisely in center (0.4 .. 0.6 => center is 0.5, 0.5)
        val centerTarget = LiveOrganismTarget(
            trackingId = 201,
            leftNorm = 0.4f,
            topNorm = 0.4f,
            rightNorm = 0.6f,
            bottomNorm = 0.6f
        )
        assertEquals(0f, centerTarget.distanceFromScreenCenter(), 0.001f)

        // Target in top-left (0.0 .. 0.2 => center is 0.1, 0.1)
        // dx = 0.1 - 0.5 = -0.4, dy = 0.1 - 0.5 = -0.4
        // dist = sqrt(0.16 + 0.16) = sqrt(0.32) approx 0.565685
        val cornerTarget = LiveOrganismTarget(
            trackingId = 202,
            leftNorm = 0.0f,
            topNorm = 0.0f,
            rightNorm = 0.2f,
            bottomNorm = 0.2f
        )
        val expectedDist = kotlin.math.sqrt(0.32f)
        assertEquals(expectedDist, cornerTarget.distanceFromScreenCenter(), 0.001f)
    }

    @Test
    fun testPrimaryTargetSelectionAlgorithm() {
        // Multiple detected organisms in frame
        val targetNearEdge = LiveOrganismTarget(
            trackingId = 1,
            leftNorm = 0.05f,
            topNorm = 0.05f,
            rightNorm = 0.25f,
            bottomNorm = 0.25f, // Center: (0.15, 0.15)
            label = "Plant"
        )
        val targetNearCenter = LiveOrganismTarget(
            trackingId = 2,
            leftNorm = 0.45f,
            topNorm = 0.45f,
            rightNorm = 0.55f,
            bottomNorm = 0.55f, // Center: (0.50, 0.50)
            label = "Tiger"
        )
        val targetMidway = LiveOrganismTarget(
            trackingId = 3,
            leftNorm = 0.6f,
            topNorm = 0.6f,
            rightNorm = 0.8f,
            bottomNorm = 0.8f, // Center: (0.70, 0.70)
            label = "Bird"
        )

        val detectedList = listOf(targetNearEdge, targetNearCenter, targetMidway)

        // Algorithm slice: Sort by distanceFromScreenCenter and mark index 0 as isPrimaryLock
        val sortedByDistance = detectedList.sortedBy { it.distanceFromScreenCenter() }
        val evaluated = sortedByDistance.mapIndexed { idx, t -> t.copy(isPrimaryLock = idx == 0) }

        // Must lock onto targetNearCenter (Tiger)
        assertEquals(2, evaluated[0].trackingId)
        assertTrue(evaluated[0].isPrimaryLock)
        assertEquals("Tiger", evaluated[0].label)

        // Other targets should NOT have primary lock
        assertFalse(evaluated[1].isPrimaryLock)
        assertFalse(evaluated[2].isPrimaryLock)
    }
}
