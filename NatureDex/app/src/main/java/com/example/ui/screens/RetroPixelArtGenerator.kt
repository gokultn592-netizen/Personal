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
import kotlin.math.roundToInt

/**
 * Converts any real wildlife photo into a clean 76x76 GBA-style cel-shaded pixel sprite:
 * 1) Cuts out the foreground animal via on-device ML Kit Subject Segmentation (when available).
 * 2) Downsamples to 76x76 and applies smooth 8-level cel-shading with natural color pop.
 * 3) Adds a crisp dark-ink outline ONLY on the outer silhouette (never internal blotches).
 */
object RetroPixelArtGenerator {

    private const val SPRITE_GRID_SIZE = 76

    private val segmenter by lazy {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        SubjectSegmentation.getClient(options)
    }

    /**
     * Loads the image (local file or cached Coil URL), segments the foreground animal,
     * and converts it to a clean 76x76 cel-shaded pixel sprite.
     */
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
                    val fg = result.foregroundBitmap
                    if (cont.isActive) cont.resume(fg)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }

    /**
     * Downsamples to [gridSize x gridSize] and applies clean cel-shading + outer silhouette outline.
     */
    fun pixelateBitmap(source: Bitmap, gridSize: Int = SPRITE_GRID_SIZE): Bitmap {
        val safeSize = gridSize.coerceIn(24, 96)
        val small = Bitmap.createScaledBitmap(source, safeSize, safeSize, true)
        val pixels = IntArray(safeSize * safeSize)
        small.getPixels(pixels, 0, safeSize, 0, 0, safeSize, safeSize)

        val gbaPixels = quantizeGbaSpritePixels(pixels, safeSize, safeSize)
        val out = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        out.setPixels(gbaPixels, 0, safeSize, 0, 0, safeSize, safeSize)
        return out
    }

    /**
     * Pure Kotlin pixel-art pass:
     * - Smooth 8-level cel-shading (preserves natural markings like tiger stripes & eyes)
     * - Crisp dark-ink outline ONLY on outer alpha silhouette boundaries
     */
    fun quantizeGbaSpritePixels(pixels: IntArray, width: Int, height: Int): IntArray {
        val celPixels = IntArray(pixels.size)
        val opaque = BooleanArray(pixels.size)

        // Pass 1: Clean cel-shading + natural saturation pop
        for (i in pixels.indices) {
            val px = pixels[i]
            val a = (px ushr 24) and 0xFF
            if (a < 110) {
                celPixels[i] = 0
                opaque[i] = false
                continue
            }
            opaque[i] = true

            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            val hsv = FloatArray(3)
            AndroidColor.RGBToHSV(r, g, b, hsv)
            hsv[1] = (hsv[1] * 1.15f).coerceIn(0f, 1f)
            val popped = AndroidColor.HSVToColor(hsv)

            val qr = quantizeChannel((popped ushr 16) and 0xFF)
            val qg = quantizeChannel((popped ushr 8) and 0xFF)
            val qb = quantizeChannel(popped and 0xFF)

            celPixels[i] = (0xFF shl 24) or (qr shl 16) or (qg shl 8) or qb
        }

        // Pass 2: Outer silhouette outline ONLY (when bordering transparent background)
        val out = celPixels.copyOf()
        val outlineColor = (0xFF shl 24) or (0x18 shl 16) or (0x18 shl 8) or 0x24
        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * width + x
                if (!opaque[idx]) continue

                val bordersTransparent =
                    (x > 0 && !opaque[idx - 1]) ||
                        (x < width - 1 && !opaque[idx + 1]) ||
                        (y > 0 && !opaque[idx - width]) ||
                        (y < height - 1 && !opaque[idx + width])

                if (bordersTransparent) {
                    out[idx] = outlineColor
                }
            }
        }
        return out
    }

    /**
     * Snaps an 8-bit channel (0..255) to 8 clean cel-shaded levels (step = 36).
     */
    fun quantizeChannel(value: Int): Int {
        val clamped = value.coerceIn(0, 255)
        return ((clamped / 36f).roundToInt() * 36).coerceIn(0, 255)
    }
}
