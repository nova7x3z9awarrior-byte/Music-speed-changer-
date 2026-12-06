package com.example.musicspeed.feature

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.musicspeed.feature.editor.EditorScreen
import com.example.musicspeed.feature.eqeffects.EqAndEffectsScreen
import com.example.musicspeed.feature.library.LibraryScreen
import com.example.musicspeed.feature.settings.SettingsScreen
import com.example.musicspeed.feature.studio.AiAndToolsScreen
import kotlinx.serialization.Serializable

@Serializable object RouteLibrary
@Serializable object RouteEditor
@Serializable object RouteEffects
@Serializable object RouteStudio
@Serializable object RouteSettings

private data class NavDestinationItem(
    val route: Any,
    val routeName: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun MusicSpeedAppShell(
    viewModel: MainViewModel
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ""

    val playerState by viewModel.playerState.collectAsState()
    val statusMsg by viewModel.statusMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            viewModel.clearStatusMessage()
        }
    }

    val destinations = remember {
        listOf(
            NavDestinationItem(RouteLibrary, RouteLibrary::class.qualifiedName ?: "library", "Library", Icons.Rounded.LibraryMusic),
            NavDestinationItem(RouteEditor, RouteEditor::class.qualifiedName ?: "editor", "Editor", Icons.Rounded.GraphicEq),
            NavDestinationItem(RouteEffects, RouteEffects::class.qualifiedName ?: "effects", "EQ & FX", Icons.Rounded.Equalizer),
            NavDestinationItem(RouteStudio, RouteStudio::class.qualifiedName ?: "studio", "Studio", Icons.Rounded.AutoAwesome),
            NavDestinationItem(RouteSettings, RouteSettings::class.qualifiedName ?: "settings", "Settings", Icons.Rounded.Settings)
        )
    }

    fun navigateTo(route: Any) {
        navController.navigate(route) {
            popUpTo(RouteLibrary) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 700.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!isWide) {
                    Column {
                        if (playerState.currentTrack != null && !currentRoute.contains("RouteEditor")) {
                            MiniPlayerBar(
                                title = playerState.currentTrack!!.title,
                                artist = playerState.currentTrack!!.artist,
                                tempoPercent = playerState.dspState.tempoPercent,
                                pitchSemitones = playerState.dspState.pitchSemitones,
                                isPlaying = playerState.isPlaying,
                                onTogglePlay = viewModel.coordinator::togglePlayPause,
                                onOpenEditor = { navigateTo(RouteEditor) }
                            )
                        }
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            destinations.forEach { dest ->
                                val selected = currentRoute.contains(dest.routeName.substringAfterLast('.'))
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label, maxLines = 1) },
                                    modifier = Modifier.testTag("nav_${dest.label.lowercase().replace(" ", "_")}")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWide) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        Spacer(Modifier.height(12.dp))
                        destinations.forEach { dest ->
                            val selected = currentRoute.contains(dest.routeName.substringAfterLast('.'))
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    NavHost(
                        navController = navController,
                        startDestination = RouteLibrary,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        composable<RouteLibrary> {
                            LibraryScreen(
                                viewModel = viewModel,
                                onOpenEditor = { navigateTo(RouteEditor) }
                            )
                        }
                        composable<RouteEditor> {
                            BackHandler { navigateTo(RouteLibrary) }
                            EditorScreen(
                                viewModel = viewModel,
                                onNavigateToLibrary = { navigateTo(RouteLibrary) },
                                onNavigateToEffects = { navigateTo(RouteEffects) },
                                onNavigateToAiStudio = { navigateTo(RouteStudio) }
                            )
                        }
                        composable<RouteEffects> {
                            BackHandler { navigateTo(RouteEditor) }
                            EqAndEffectsScreen(viewModel = viewModel)
                        }
                        composable<RouteStudio> {
                            BackHandler { navigateTo(RouteEditor) }
                            AiAndToolsScreen(viewModel = viewModel)
                        }
                        composable<RouteSettings> {
                            BackHandler { navigateTo(RouteLibrary) }
                            SettingsScreen(viewModel = viewModel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerBar(
    title: String,
    artist: String,
    tempoPercent: Float,
    pitchSemitones: Float,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onOpenEditor: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenEditor)
            .testTag("mini_player_bar")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "$artist • ${tempoPercent.toInt()}% • ${String.format("%+.1f", pitchSemitones)} st",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier.size(48.dp).testTag("mini_player_play_pause")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play"
                )
            }
        }
    }
}
