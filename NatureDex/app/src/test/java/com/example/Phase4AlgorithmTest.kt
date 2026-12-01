package com.example

import com.example.data.CacheDecision
import com.example.data.Model3DCacheManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Phase 4 Algorithm Slices & Unit Tests:
 * 1. Strict 3-branch 3D model caching state machine:
 *    - Cached -> USE_CACHED (even offline)
 *    - Not cached & Online & exact model exists -> DOWNLOAD
 *    - Not cached & Offline -> SHOW_PHOTO_OFFLINE
 *    - Not cached & no exact model -> SHOW_PHOTO_NO_MODEL (never misleading generic 3D)
 * 2. Species key sanitization for local models_cache/ filenames.
 * 3. Verified model catalog lookup.
 */
class Phase4AlgorithmTest {

    @Test
    fun testCacheDecisionStateMachine() {
        // 1. Cached locally -> always use cached 3D (even if offline)
        assertEquals(
            CacheDecision.USE_CACHED,
            Model3DCacheManager.determineInitialAction(
                cachedFileExists = true,
                isOnline = false,
                hasRemoteModelUrl = true
            )
        )

        // 2. Not cached + online + verified model exists -> download
        assertEquals(
            CacheDecision.DOWNLOAD,
            Model3DCacheManager.determineInitialAction(
                cachedFileExists = false,
                isOnline = true,
                hasRemoteModelUrl = true
            )
        )

        // 3. Not cached + offline + verified model exists -> show real photo
        assertEquals(
            CacheDecision.SHOW_PHOTO_OFFLINE,
            Model3DCacheManager.determineInitialAction(
                cachedFileExists = false,
                isOnline = false,
                hasRemoteModelUrl = true
            )
        )

        // 4. Not cached + online + no exact verified model -> show real photo (never generic 3D)
        assertEquals(
            CacheDecision.SHOW_PHOTO_NO_MODEL,
            Model3DCacheManager.determineInitialAction(
                cachedFileExists = false,
                isOnline = true,
                hasRemoteModelUrl = false
            )
        )
    }

    @Test
    fun testSanitizeSpeciesKey() {
        assertEquals("red_fox", Model3DCacheManager.sanitizeSpeciesKey("Red Fox"))
        assertEquals("blue_jay", Model3DCacheManager.sanitizeSpeciesKey("  Blue-Jay! "))
        assertEquals("unknown_species", Model3DCacheManager.sanitizeSpeciesKey("   "))
    }

    @Test
    fun testVerifiedModelCatalogLookup() {
        assertNotNull(Model3DCacheManager.findVerifiedModelUrl("Red Fox", "Vulpes vulpes"))
        assertNotNull(Model3DCacheManager.findVerifiedModelUrl("Arctic Fox", "Vulpes lagopus"))
        // Species without a verified exact .glb must return null (no misleading placeholder)
        assertNull(Model3DCacheManager.findVerifiedModelUrl("Killer Whale", "Orcinus orca"))
    }
}
