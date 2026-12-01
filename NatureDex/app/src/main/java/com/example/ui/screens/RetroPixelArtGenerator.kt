package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Free, 100% offline GBA-style Pixel Art Generator:
 * 1) Optional ML Kit Subject Segmentation to isolate the foreground animal.
 * 2) Downsamples to 72x72 and applies a 3x3 Bilateral Filter (smooths noise, keeps sharp eyes/stripes).
 * 3) Extracts an Adaptive 16-Color K-Means Palette tailored to that exact specimen.
 */
object RetroPixelArtGenerator {

    private const val SPRITE_GRID_SIZE = 72
    private const val ADAPTIVE_PALETTE_COLORS = 16

    private val segmenter by lazy {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        SubjectSegmentation.getClient(options)
    }

    suspend fun generatePixelSprite(context: Context, imageModel: Any): Bitmap? = withContext(Dispatchers.Default) {
        try {
            val loader = Coil.imageLoader(context)
            val request = ImageRequest.Builder(context)
                .data(imageModel)
                .allowHardware(false)
                .size(320)
                .build()
            val result = loader.execute(request) as? SuccessResult ?: return@withContext null
            val sourceBitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@withContext null

            val segmented = segmentForegroundOrNull(sourceBitmap) ?: sourceBitmap
            pixelateBitmap(segmented, SPRITE_GRID_SIZE)
        } catch (e: Exception) {
            android.util.Log.e("NatureDex", "Pixel sprite generation failed: ${e.message}", e)
            null
        }
    }

    private suspend fun segmentForegroundOrNull(bitmap: Bitmap): Bitmap? = suspendCancellableCoroutine { cont ->
        try {
            val input = InputImage.fromBitmap(bitmap, 0)
            segmenter.process(input)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result.foregroundBitmap)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }

    fun pixelateBitmap(source: Bitmap, gridSize: Int = SPRITE_GRID_SIZE): Bitmap {
        val safeSize = gridSize.coerceIn(24, 96)
        val small = Bitmap.createScaledBitmap(source, safeSize, safeSize, true)
        val pixels = IntArray(safeSize * safeSize)
        small.getPixels(pixels, 0, safeSize, 0, 0, safeSize, safeSize)

        val cleaned = cleanCornerBackground(pixels, safeSize, safeSize)
        val smoothed = applyBilateralFilter(cleaned, safeSize, safeSize)
        val boosted = boostSaturation(smoothed)
        val paletted = quantizeAdaptivePalette(boosted, ADAPTIVE_PALETTE_COLORS, iterations = 6)

        val out = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        out.setPixels(paletted, 0, safeSize, 0, 0, safeSize, safeSize)
        return out
    }

    /**
     * Flood-fills residual flat background strips from the 4 corners (e.g. dark wall/sky
     * left behind on tight portrait crops) without eroding the subject.
     */
    private fun cleanCornerBackground(pixels: IntArray, width: Int, height: Int): IntArray {
        val result = pixels.copyOf()
        val visited = BooleanArray(pixels.size)
        val queue = ArrayDeque<Int>()
        val corners = listOf(0, width - 1, (height - 1) * width, height * width - 1)
        val maxCleared = (pixels.size * 0.38f).toInt()
        var cleared = 0

        for (cornerIdx in corners) {
            val c = result[cornerIdx]
            if (((c ushr 24) and 0xFF) < 110) continue

            val seedR = (c ushr 16) and 0xFF
            val seedG = (c ushr 8) and 0xFF
            val seedB = c and 0xFF

            if (!visited[cornerIdx]) {
                visited[cornerIdx] = true
                queue.addLast(cornerIdx)
            }

            while (queue.isNotEmpty() && cleared < maxCleared) {
                val idx = queue.removeFirst()
                val px = result[idx]
                val a = (px ushr 24) and 0xFF
                if (a < 110) continue

                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val distSq = (r - seedR) * (r - seedR) + (g - seedG) * (g - seedG) + (b - seedB) * (b - seedB)
                if (distSq > 44 * 44) continue

                result[idx] = 0x00000000
                cleared++

                val x = idx % width
                val y = idx / width
                if (x > 0 && !visited[idx - 1]) { visited[idx - 1] = true; queue.addLast(idx - 1) }
                if (x < width - 1 && !visited[idx + 1]) { visited[idx + 1] = true; queue.addLast(idx + 1) }
                if (y > 0 && !visited[idx - width]) { visited[idx - width] = true; queue.addLast(idx - width) }
                if (y < height - 1 && !visited[idx + width]) { visited[idx + width] = true; queue.addLast(idx + width) }
            }
            queue.clear()
        }
        return result
    }

    /**
     * Edge-preserving 3x3 Bilateral Filter: smooths fur/leaf micro-noise while keeping
     * high-contrast features (eyes, stripes, beaks) sharp.
     */
    fun applyBilateralFilter(
        pixels: IntArray,
        width: Int,
        height: Int,
        sigmaColor: Float = 38f
    ): IntArray {
        val out = IntArray(pixels.size)
        val twoSigmaSq = 2f * sigmaColor * sigmaColor

        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * width + x
                val center = pixels[idx]
                val ca = (center ushr 24) and 0xFF
                if (ca < 110) {
                    out[idx] = 0
                    continue
                }
                val cr = (center ushr 16) and 0xFF
                val cg = (center ushr 8) and 0xFF
                val cb = center and 0xFF

                var sumR = 0f
                var sumG = 0f
                var sumB = 0f
                var weightSum = 0f

                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until height) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until width) continue
                        val npx = pixels[ny * width + nx]
                        if (((npx ushr 24) and 0xFF) < 110) continue

                        val nr = (npx ushr 16) and 0xFF
                        val ng = (npx ushr 8) and 0xFF
                        val nb = npx and 0xFF

                        val dr = (nr - cr).toFloat()
                        val dg = (ng - cg).toFloat()
                        val db = (nb - cb).toFloat()
                        val colorDistSq = dr * dr + dg * dg + db * db
                        val spatialWeight = if (dx == 0 && dy == 0) 1.0f else 0.7f
                        val w = spatialWeight * exp(-colorDistSq / twoSigmaSq)

                        sumR += nr * w
                        sumG += ng * w
                        sumB += nb * w
                        weightSum += w
                    }
                }

                if (weightSum > 0f) {
                    val fr = (sumR / weightSum).roundToInt().coerceIn(0, 255)
                    val fg = (sumG / weightSum).roundToInt().coerceIn(0, 255)
                    val fb = (sumB / weightSum).roundToInt().coerceIn(0, 255)
                    out[idx] = (0xFF shl 24) or (fr shl 16) or (fg shl 8) or fb
                } else {
                    out[idx] = center
                }
            }
        }
        return out
    }

    private fun boostSaturation(pixels: IntArray): IntArray {
        val out = IntArray(pixels.size)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val px = pixels[i]
            if (((px ushr 24) and 0xFF) < 110) {
                out[i] = 0
                continue
            }
            AndroidColor.RGBToHSV((px ushr 16) and 0xFF, (px ushr 8) and 0xFF, px and 0xFF, hsv)
            hsv[1] = (hsv[1] * 1.15f).coerceIn(0f, 1f)
            out[i] = AndroidColor.HSVToColor(hsv)
        }
        return out
    }

    /**
     * Pure Kotlin Adaptive K-Means Palette Quantization:
     * Extracts [k] dominant colors from the image itself and maps every opaque pixel
     * to its nearest palette entry.
     */
    fun quantizeAdaptivePalette(
        pixels: IntArray,
        k: Int = ADAPTIVE_PALETTE_COLORS,
        iterations: Int = 6
    ): IntArray {
        val opaqueIndices = ArrayList<Int>(pixels.size)
        for (i in pixels.indices) {
            if (((pixels[i] ushr 24) and 0xFF) >= 110) {
                opaqueIndices.add(i)
            }
        }
        if (opaqueIndices.isEmpty()) return pixels.copyOf()

        val numClusters = k.coerceIn(2, opaqueIndices.size)
        val centR = IntArray(numClusters)
        val centG = IntArray(numClusters)
        val centB = IntArray(numClusters)

        // Deterministic evenly-spaced centroid initialization
        val step = opaqueIndices.size.toFloat() / numClusters
        for (c in 0 until numClusters) {
            val px = pixels[opaqueIndices[(c * step).toInt().coerceIn(0, opaqueIndices.lastIndex)]]
            centR[c] = (px ushr 16) and 0xFF
            centG[c] = (px ushr 8) and 0xFF
            centB[c] = px and 0xFF
        }

        val assignments = IntArray(opaqueIndices.size)
        val sumR = LongArray(numClusters)
        val sumG = LongArray(numClusters)
        val sumB = LongArray(numClusters)
        val counts = IntArray(numClusters)

        repeat(iterations) {
            sumR.fill(0L)
            sumG.fill(0L)
            sumB.fill(0L)
            counts.fill(0)

            for (idxPos in opaqueIndices.indices) {
                val px = pixels[opaqueIndices[idxPos]]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF

                var bestC = 0
                var bestDist = Int.MAX_VALUE
                for (c in 0 until numClusters) {
                    val dr = r - centR[c]
                    val dg = g - centG[c]
                    val db = b - centB[c]
                    val dist = dr * dr + dg * dg + db * db
                    if (dist < bestDist) {
                        bestDist = dist
                        bestC = c
                    }
                }
                assignments[idxPos] = bestC
                sumR[bestC] += r.toLong()
                sumG[bestC] += g.toLong()
                sumB[bestC] += b.toLong()
                counts[bestC]++
            }

            for (c in 0 until numClusters) {
                if (counts[c] > 0) {
                    centR[c] = (sumR[c] / counts[c]).toInt()
                    centG[c] = (sumG[c] / counts[c]).toInt()
                    centB[c] = (sumB[c] / counts[c]).toInt()
                }
            }
        }

        val out = IntArray(pixels.size)
        for (idxPos in opaqueIndices.indices) {
            val c = assignments[idxPos]
            out[opaqueIndices[idxPos]] =
                (0xFF shl 24) or (centR[c] shl 16) or (centG[c] shl 8) or centB[c]
        }
        return out
    }
}
