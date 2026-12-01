package com.example

import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.NatureDexViewModel
import coil.Coil
import coil.ImageLoader
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre

sealed class NavTab(
    val label: String,
    val filledIcon: ImageVector,
    val outlinedIcon: ImageVector,
    val testTag: String
) {
    data object Index : NavTab("Index", Icons.Filled.GridView, Icons.Outlined.GridView, "nav_index")
    data object Capture : NavTab("Capture", Icons.Filled.Camera, Icons.Outlined.Camera, "nav_capture")
    data object Map : NavTab("Map", Icons.Filled.Map, Icons.Outlined.Map, "nav_map")
    data object Battle : NavTab("Battle", Icons.Filled.Bolt, Icons.Outlined.Bolt, "nav_battle")
    data object Profile : NavTab("Profile", Icons.Filled.Person, Icons.Outlined.Person, "nav_profile")
}

class MainActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val imageLoader = ImageLoader.Builder(this)
            .crossfade(true)
            .crossfade(200)
            .okHttpClient {
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        val url = request.url
                        val host = url.host
                        val isLocal = url.scheme == "file" || url.scheme == "content" || host.isEmpty()
                        val allowedHosts = listOf(
                            "images.unsplash.com",
                            "upload.wikimedia.org",
                            "inaturalist.org",
                            "static.inaturalist.org",
                            "inaturalist-open-data.s3.amazonaws.com",
                            "lh3.googleusercontent.com"
                        )
                        val isAllowed = isLocal || allowedHosts.any { allowed ->
                            host == allowed || host.endsWith(".$allowed")
                        }
                        if (!isAllowed) {
                            throw SecurityException("Access to domain $host is blocked for security reasons.")
                        }
                        val newRequest = request.newBuilder()
                            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) NatureDex/1.0")
                            .build()
                        chain.proceed(newRequest)
                    }
                    .build()
            }
            .build()
        Coil.setImageLoader(imageLoader)

        // Initialize MapLibre Native SDK once globally before any MapView is rendered
        MapLibre.getInstance(this)

        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                MainAppLayout()
            }
        }
    }
}

@Composable
fun MainAppLayout() {
    val viewModel: NatureDexViewModel = viewModel()
    val currentTab by viewModel.currentTab.collectAsState()
    val showDetail by viewModel.showDetail.collectAsState()
    val selectedSpecies by viewModel.selectedSpecies.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AnimatedContent(
            targetState = showDetail to selectedSpecies,
            transitionSpec = {
                if (targetState.first) {
                    (slideInVertically(tween(200, easing = FastOutSlowInEasing)) { it / 3 } +
                        fadeIn(tween(150))) togetherWith
                        fadeOut(tween(80))
                } else {
                    fadeIn(tween(100)) togetherWith
                        (slideOutVertically(tween(150, easing = FastOutSlowInEasing)) { it / 3 } +
                            fadeOut(tween(100)))
                }
            },
            label = "detailTransition",
            modifier = Modifier.fillMaxSize()
        ) { (show, species) ->
            if (show && species != null) {
                SpeciesDetailScreen(
                    species = species,
                    viewModel = viewModel,
                    onBack = { viewModel.closeSpeciesDetail() }
                )
            } else {
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        fadeIn(tween(120)) togetherWith fadeOut(tween(80))
                    },
                    label = "tabTransition",
                    modifier = Modifier.fillMaxSize()
                ) { tab ->
                    when (tab) {
                        is NavTab.Index -> IndexScreen(
                            viewModel = viewModel,
                            onSpeciesClick = { viewModel.showSpeciesDetail(it) }
                        )
                        is NavTab.Capture -> CaptureScreen(viewModel = viewModel)
                        is NavTab.Map -> MapScreen(
                            viewModel = viewModel,
                            onNavigateToCapture = { viewModel.selectTab(NavTab.Capture) }
                        )
                        is NavTab.Battle -> BattleScreen(viewModel = viewModel)
                        is NavTab.Profile -> ProfileScreen(viewModel = viewModel)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !showDetail,
            enter = slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(120)),
            exit = slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(80)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            NatureDexBottomBar(
                currentTab = currentTab,
                onTabSelected = { viewModel.selectTab(it) }
            )
        }
    }
}

@Composable
fun NatureDexBottomBar(
    currentTab: NavTab,
    onTabSelected: (NavTab) -> Unit
) {
    val tabs = listOf(NavTab.Index, NavTab.Capture, NavTab.Map, NavTab.Battle, NavTab.Profile)
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .shadow(10.dp, RoundedCornerShape(32.dp), ambientColor = Color.Black.copy(alpha = 0.25f))
                .clip(RoundedCornerShape(32.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(32.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val selected = currentTab == tab
                val bgColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                val fgColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(bgColor)
                        .clickable {
                            if (!selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                onTabSelected(tab)
                            }
                        }
                        .padding(horizontal = if (selected) 14.dp else 12.dp, vertical = 8.dp)
                        .testTag(tab.testTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (selected) tab.filledIcon else tab.outlinedIcon,
                        contentDescription = "${tab.label} Tab",
                        tint = fgColor,
                        modifier = Modifier.size(20.dp)
                    )
                    if (selected) {
                        Text(
                            text = tab.label,
                            color = fgColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
