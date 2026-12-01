package com.example.ml

/**
 * Represents a live detected organism target in the camera viewfinder.
 * Coordinates are normalized (0f..1f) relative to the sensor frame.
 * Pure Kotlin data structure for zero-allocation performance and standard JVM testability.
 */
data class LiveOrganismTarget(
    val trackingId: Int,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float,
    val label: String = "Organism",
    val confidence: Float = 0.85f,
    val isPrimaryLock: Boolean = false
) {
    /**
     * Map normalized coordinates to screen pixel coordinates [left, top, right, bottom].
     */
    fun toScreenCoords(viewWidth: Float, viewHeight: Float): FloatArray {
        val left = (leftNorm * viewWidth).coerceIn(0f, viewWidth)
        val top = (topNorm * viewHeight).coerceIn(0f, viewHeight)
        val right = (rightNorm * viewWidth).coerceIn(0f, viewWidth)
        val bottom = (bottomNorm * viewHeight).coerceIn(0f, viewHeight)
        return floatArrayOf(left, top, right, bottom)
    }

    /**
     * Distance from center of this target to the center of the screen (0.5, 0.5 in normalized space).
     */
    fun distanceFromScreenCenter(): Float {
        val centerX = (leftNorm + rightNorm) / 2f
        val centerY = (topNorm + bottomNorm) / 2f
        val dx = centerX - 0.5f
        val dy = centerY - 0.5f
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}
