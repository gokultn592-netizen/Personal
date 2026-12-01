package com.example.ml

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions

/**
 * High-performance 30 FPS CameraX ImageAnalysis Analyzer powered by Google ML Kit.
 * Operates 100% on-device (offline Edge AI) with zero cloud network overhead.
 */
class ObjectDetectionAnalyzer(
    private val onTargetsDetected: (List<LiveOrganismTarget>) -> Unit
) : ImageAnalysis.Analyzer {

    // Configure Stream Mode for continuous real-time video tracking
    private val options = ObjectDetectorOptions.Builder()
        .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
        .enableMultipleObjects()
        .enableClassification()
        .build()

    private val detector = ObjectDetection.getClient(options)

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
        val inputImage = InputImage.fromMediaImage(mediaImage, rotationDegrees)

        // Calculate oriented dimensions (ML Kit accounts for rotation internally)
        val isRotated = rotationDegrees == 90 || rotationDegrees == 270
        val orientedWidth = if (isRotated) imageProxy.height.toFloat() else imageProxy.width.toFloat()
        val orientedHeight = if (isRotated) imageProxy.width.toFloat() else imageProxy.height.toFloat()

        detector.process(inputImage)
            .addOnSuccessListener { detectedObjects ->
                if (detectedObjects.isEmpty()) {
                    onTargetsDetected(emptyList())
                    return@addOnSuccessListener
                }

                // Map detected bounding boxes into normalized targets
                val targets = detectedObjects.map { obj ->
                    val box = obj.boundingBox
                    val normLeft = (box.left.toFloat() / orientedWidth).coerceIn(0f, 1f)
                    val normTop = (box.top.toFloat() / orientedHeight).coerceIn(0f, 1f)
                    val normRight = (box.right.toFloat() / orientedWidth).coerceIn(0f, 1f)
                    val normBottom = (box.bottom.toFloat() / orientedHeight).coerceIn(0f, 1f)

                    val label = obj.labels.firstOrNull()?.text ?: "Wild Organism"
                    val confidence = obj.labels.firstOrNull()?.confidence ?: 0.82f

                    LiveOrganismTarget(
                        trackingId = obj.trackingId ?: obj.hashCode(),
                        leftNorm = normLeft,
                        topNorm = normTop,
                        rightNorm = normRight,
                        bottomNorm = normBottom,
                        label = label,
                        confidence = confidence
                    )
                }

                // Identify primary target: closest to the center crosshair
                val sortedByCenter = targets.sortedBy { it.distanceFromScreenCenter() }
                val identifiedTargets = sortedByCenter.mapIndexed { index, target ->
                    target.copy(isPrimaryLock = index == 0)
                }

                onTargetsDetected(identifiedTargets)
            }
            .addOnFailureListener {
                onTargetsDetected(emptyList())
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }
}
