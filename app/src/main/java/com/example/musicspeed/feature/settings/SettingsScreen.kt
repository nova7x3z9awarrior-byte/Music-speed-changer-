package com.example.musicspeed.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.musicspeed.core.ui.PrecisionSlider
import com.example.musicspeed.domain.model.AccentPalette
import com.example.musicspeed.domain.model.LayoutDensity
import com.example.musicspeed.domain.model.ThemeMode
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.editor.CustomizeEditorSheet

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsState()
    val savedFolders by viewModel.savedFolders.collectAsState()
    var showCustomizeSheet by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 104.dp)
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
        }

        // UI & Appearance
        item {
            SettingsCard("Appearance & Layout") {
                Text("Theme", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.updateSettings { it.copy(themeMode = mode) } },
                            label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            modifier = Modifier.testTag("theme_${mode.name.lowercase()}")
                        )
                    }
                }

                Text("Accent Color", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AccentPalette.entries.forEach { acc ->
                        FilterChip(
                            selected = settings.accentPalette == acc,
                            onClick = { viewModel.updateSettings { it.copy(accentPalette = acc) } },
                            label = { Text(acc.name.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text("Control Layout Density", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LayoutDensity.entries.forEach { den ->
                        FilterChip(
                            selected = settings.layoutDensity == den,
                            onClick = { viewModel.updateSettings { it.copy(layoutDensity = den) } },
                            label = { Text(den.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }

                PrecisionSlider(
                    label = "Waveform Height",
                    value = settings.waveformHeightDp.toFloat(),
                    minValue = 90f,
                    maxValue = 240f,
                    defaultValue = 140f,
                    step = 10f,
                    decimals = 0,
                    unitSuffix = " dp",
                    onValueChange = { h -> viewModel.updateSettings { it.copy(waveformHeightDp = h.toInt()) } }
                )

                SettingsToggle("Show Album Artwork in Player", settings.showArtworkInPlayer) { v ->
                    viewModel.updateSettings { it.copy(showArtworkInPlayer = v) }
                }

                OutlinedButton(
                    onClick = { showCustomizeSheet = true },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Customize Visible Editor Components")
                }
            }
        }

        // Slider & Precision Behavior
        item {
            SettingsCard("Slider & Control Precision") {
                Text("Default Tempo Button Step", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1f, 5f, 10f).forEach { inc ->
                        FilterChip(
                            selected = settings.tempoIncrementPercent == inc,
                            onClick = { viewModel.updateSettings { it.copy(tempoIncrementPercent = inc) } },
                            label = { Text("${inc.toInt()}%") }
                        )
                    }
                }

                Text("Default Pitch Button Step", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.1f to "0.1 st", 0.5f to "0.5 st", 1.0f to "1.0 st").forEach { (inc, lbl) ->
                        FilterChip(
                            selected = settings.pitchIncrementSemitones == inc,
                            onClick = { viewModel.updateSettings { it.copy(pitchIncrementSemitones = inc) } },
                            label = { Text(lbl) }
                        )
                    }
                }

                SettingsToggle("Snap Pitch to Semitones", settings.semitoneSnap) { v ->
                    viewModel.updateSettings { it.copy(semitoneSnap = v) }
                }
                SettingsToggle("Press-and-Hold Button Auto-Repeat", settings.pressHoldRepeat) { v ->
                    viewModel.updateSettings { it.copy(pressHoldRepeat = v) }
                }
            }
        }

        // Playback Defaults
        item {
            SettingsCard("Playback Settings") {
                PrecisionSlider(
                    label = "Default Tempo",
                    value = settings.defaultTempoPercent,
                    minValue = 50f,
                    maxValue = 200f,
                    defaultValue = 100f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    onValueChange = { v -> viewModel.updateSettings { it.copy(defaultTempoPercent = v) } }
                )
                PrecisionSlider(
                    label = "Seek Jump Duration",
                    value = settings.seekJumpSeconds.toFloat(),
                    minValue = 5f,
                    maxValue = 30f,
                    defaultValue = 10f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = " sec",
                    onValueChange = { v -> viewModel.updateSettings { it.copy(seekJumpSeconds = v.toInt()) } }
                )
                SettingsToggle("Remember Last Playback Position", settings.rememberLastPosition) { v ->
                    viewModel.updateSettings { it.copy(rememberLastPosition = v) }
                }
                SettingsToggle("Remember Per-Track Speed & FX", settings.rememberPerTrackSettings) { v ->
                    viewModel.updateSettings { it.copy(rememberPerTrackSettings = v) }
                }
                SettingsToggle("Automatically Play Next Track", settings.autoNextTrack) { v ->
                    viewModel.updateSettings { it.copy(autoNextTrack = v) }
                }
            }
        }

        // Audio & Storage
        item {
            SettingsCard("Audio Engine & Storage") {
                Text("Preferred Sample Rate", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(44100, 48000).forEach { sr ->
                        FilterChip(
                            selected = settings.preferredSampleRate == sr,
                            onClick = { viewModel.updateSettings { it.copy(preferredSampleRate = sr) } },
                            label = { Text("$sr Hz") }
                        )
                    }
                }
                SettingsToggle("Low-Latency Oboe Output", settings.lowLatencyBuffer) { v ->
                    viewModel.updateSettings { it.copy(lowLatencyBuffer = v) }
                }
                SettingsToggle("Low-Memory AI Separation Mode", settings.lowMemoryAiMode) { v ->
                    viewModel.updateSettings { it.copy(lowMemoryAiMode = v) }
                }

                if (savedFolders.isNotEmpty()) {
                    Text("Imported Music Folders (${savedFolders.size})", style = MaterialTheme.typography.labelLarge)
                    savedFolders.forEach { folder ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(folder.takeLast(32), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { viewModel.removeFolder(folder) }) { Text("Remove") }
                        }
                    }
                }

                OutlinedButton(
                    onClick = viewModel::clearWaveformAndTempCache,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Clear Waveform & Temp Cache")
                }
            }
        }
    }

    if (showCustomizeSheet) {
        CustomizeEditorSheet(
            visibility = settings.customVisibility,
            onUpdateVisibility = viewModel::updateComponentVisibility,
            onRestoreDefault = viewModel::restoreDefaultEditorLayout,
            onDismiss = { showCustomizeSheet = false }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun SettingsToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
