package com.example.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Responsive layout metrics adapting cleanly across compact phones, standard phones,
 * foldables, and tablets.
 */
data class ResponsiveMetrics(
    val gridColumns: Int,
    val horizontalPadding: Dp,
    val heroHeight: Dp,
    val cardImageHeight: Dp,
    val isCompactWidth: Boolean
)

@Composable
fun rememberResponsiveMetrics(): ResponsiveMetrics {
    val config = LocalConfiguration.current
    val widthDp = config.screenWidthDp
    return when {
        widthDp >= 840 -> ResponsiveMetrics(
            gridColumns = 4,
            horizontalPadding = 24.dp,
            heroHeight = 200.dp,
            cardImageHeight = 140.dp,
            isCompactWidth = false
        )
        widthDp >= 600 -> ResponsiveMetrics(
            gridColumns = 3,
            horizontalPadding = 20.dp,
            heroHeight = 190.dp,
            cardImageHeight = 135.dp,
            isCompactWidth = false
        )
        widthDp < 360 -> ResponsiveMetrics(
            gridColumns = 2,
            horizontalPadding = 12.dp,
            heroHeight = 160.dp,
            cardImageHeight = 110.dp,
            isCompactWidth = true
        )
        else -> ResponsiveMetrics(
            gridColumns = 2,
            horizontalPadding = 16.dp,
            heroHeight = 176.dp,
            cardImageHeight = 124.dp,
            isCompactWidth = false
        )
    }
}
