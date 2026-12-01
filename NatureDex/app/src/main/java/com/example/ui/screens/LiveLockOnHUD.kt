package com.example.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ml.LiveOrganismTarget
import kotlin.math.roundToInt

/**
 * High-Density Tactical Lock-on HUD (Edge AI 30 FPS).
 * Renders animated corner reticle brackets, center target lock, and confidence telemetry.
 */
@Composable
fun LiveLockOnHUD(
    targets: List<LiveOrganismTarget>,
    viewWidth: Float,
    viewHeight: Float,
    onTargetTapped: ((LiveOrganismTarget) -> Unit)? = null
) {
    if (viewWidth <= 0f || viewHeight <= 0f) return

    val density = LocalDensity.current
    val infiniteTransition = rememberInfiniteTransition(label = "hud_pulse")

    // Pulsing reticle scale and glow
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    // Subtle continuous rotation for scanning reticle
    val scanRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scan_rotation"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // --- 1. AMBIENT SCANNING RETICLE (When no targets are in view) ---
        if (targets.isEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val reticleRadius = 45.dp.toPx()

                // Center crosshair ticks
                val tickLength = 14.dp.toPx()
                val tickColor = Color(0xFF52B788).copy(alpha = 0.45f)
                val strokeWidth = 2.dp.toPx()

                // Top, Bottom, Left, Right crosshairs
                drawLine(tickColor, Offset(cx, cy - reticleRadius - tickLength), Offset(cx, cy - reticleRadius + 4.dp.toPx()), strokeWidth)
                drawLine(tickColor, Offset(cx, cy + reticleRadius - 4.dp.toPx()), Offset(cx, cy + reticleRadius + tickLength), strokeWidth)
                drawLine(tickColor, Offset(cx - reticleRadius - tickLength, cy), Offset(cx - reticleRadius + 4.dp.toPx(), cy), strokeWidth)
                drawLine(tickColor, Offset(cx + reticleRadius - 4.dp.toPx(), cy), Offset(cx + reticleRadius + tickLength, cy), strokeWidth)

                // Rotating dashed outer tracker
                rotate(scanRotation, Offset(cx, cy)) {
                    drawCircle(
                        color = Color(0xFF52B788).copy(alpha = 0.35f),
                        radius = reticleRadius,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 16f))
                        )
                    )
                }

                // Center lock dot
                drawCircle(
                    color = Color(0xFF52B788).copy(alpha = 0.6f),
                    radius = 3.5.dp.toPx()
                )
            }

            // Status telemetry banner at top center of camera feed
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
                    .background(Color(0xCC0F1E16), RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0x6652B788), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.CenterFocusStrong,
                        contentDescription = "Scanning",
                        tint = Color(0xFF52B788),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "RADAR SCANNING: POINT AT WILDLIFE",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFE0E0E0),
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.8.sp
                    )
                }
            }
        }

        // --- 2. ACTIVE TARGET LOCK BRACKETS ---
        targets.forEach { target ->
            val (rectLeft, rectTop, rectRight, rectBottom) = target.toScreenCoords(viewWidth, viewHeight)
            val isPrimary = target.isPrimaryLock
            val targetColor = if (isPrimary) Color(0xFF52B788) else Color(0xFF457B9D)
            val cornerLength = with(density) { 20.dp.toPx() }
            val strokeWidthPx = with(density) { 3.dp.toPx() }

            // Render Tactical Corner Brackets via Canvas
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onTargetTapped?.invoke(target) }
            ) {
                val pad = with(density) { 8.dp.toPx() }
                val left = (rectLeft - pad).coerceAtLeast(4f)
                val top = (rectTop - pad).coerceAtLeast(4f)
                val right = (rectRight + pad).coerceAtMost(size.width - 4f)
                val bottom = (rectBottom + pad).coerceAtMost(size.height - 4f)

                val boxWidth = right - left
                val boxHeight = bottom - top
                val actualCorner = minOf(cornerLength, boxWidth / 3f, boxHeight / 3f)

                val path = Path().apply {
                    // Top-Left Corner ┌
                    moveTo(left, top + actualCorner)
                    lineTo(left, top)
                    lineTo(left + actualCorner, top)

                    // Top-Right Corner ┐
                    moveTo(right - actualCorner, top)
                    lineTo(right, top)
                    lineTo(right, top + actualCorner)

                    // Bottom-Right Corner ┘
                    moveTo(right, bottom - actualCorner)
                    lineTo(right, bottom)
                    lineTo(right - actualCorner, bottom)

                    // Bottom-Left Corner └
                    moveTo(left + actualCorner, bottom)
                    lineTo(left, bottom)
                    lineTo(left, bottom - actualCorner)
                }

                // Draw Corner Brackets
                drawPath(
                    path = path,
                    color = targetColor,
                    style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                )

                // If Primary Target: Draw Center Pulsing Aim Reticle
                if (isPrimary) {
                    val cx = left + boxWidth / 2f
                    val cy = top + boxHeight / 2f
                    val aimRadius = with(density) { 14.dp.toPx() } * pulseScale

                    drawCircle(
                        color = targetColor.copy(alpha = 0.5f),
                        radius = aimRadius,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.8.dp.toPx())
                    )
                    drawCircle(
                        color = targetColor,
                        radius = 2.5.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                }
            }

            // Target Telemetry Tag positioned right above the target box
            val tagLeftDp = with(density) { rectLeft.toDp() }
            val tagTopDp = with(density) { (rectTop - 34.dp.toPx()).coerceAtLeast(10f).toDp() }

            Box(
                modifier = Modifier
                    .offset(x = tagLeftDp, y = tagTopDp)
                    .background(Color(0xEE0A1810), RoundedCornerShape(8.dp))
                    .border(1.dp, targetColor.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(targetColor, androidx.compose.foundation.shape.CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    val confPercent = (target.confidence * 100).roundToInt()
                    Text(
                        text = if (isPrimary) "LOCKED: ${target.label.uppercase()} ($confPercent%)" else "${target.label.uppercase()} ($confPercent%)",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }
    }
}
