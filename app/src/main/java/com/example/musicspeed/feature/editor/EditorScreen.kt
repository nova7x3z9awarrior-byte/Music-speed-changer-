package com.example.musicspeed.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicspeed.core.ui.PrecisionSlider
import com.example.musicspeed.core.ui.WaveformEditorPanel
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.data.local.BuiltInPresets
import com.example.musicspeed.domain.model.EditorLayoutPreset
import com.example.musicspeed.domain.model.RepeatMode
import com.example.musicspeed.feature.MainViewModel
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun EditorScreen(
    viewModel: MainViewModel,
    onNavigateToLibrary: () -> Unit,
    onNavigateToEffects: () -> Unit,
    onNavigateToAiStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val player by viewModel.playerState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val presets by viewModel.presets.collectAsState()
    val markers by viewModel.currentMarkers.collectAsState()
    val savedLoops by viewModel.currentSavedLoops.collectAsState()

    val dsp = player.dspState
    val visibility = remember(settings.activeEditorLayout, settings.customVisibility) {
        BuiltInPresets.visibilityForPreset(settings.activeEditorLayout, settings.customVisibility)
    }

    var showCustomizeSheet by remember { mutableStateOf(false) }
    var showPresetsDialog by remember { mutableStateOf(false) }
    var pitchPrecisionStep by remember { mutableFloatStateOf(settings.pitchIncrementSemitones) }
    var tempoPrecisionStep by remember { mutableFloatStateOf(settings.tempoIncrementPercent) }

    LaunchedEffect(settings.pitchIncrementSemitones, settings.tempoIncrementPercent) {
        pitchPrecisionStep = settings.pitchIncrementSemitones
        tempoPrecisionStep = settings.tempoIncrementPercent
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 104.dp)
    ) {
        // Editor Layout Switcher + Customize Button + Presets Button
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(EditorLayoutPreset.entries) { layout ->
                        FilterChip(
                            selected = settings.activeEditorLayout == layout,
                            onClick = { viewModel.setEditorLayout(layout) },
                            label = { Text(layout.displayName, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("layout_chip_${layout.name.lowercase()}")
                        )
                    }
                }
                FilledTonalIconButton(
                    onClick = { showPresetsDialog = true },
                    modifier = Modifier.size(48.dp).testTag("open_presets_button")
                ) {
                    Icon(Icons.Rounded.Bookmarks, contentDescription = "Presets")
                }
                FilledTonalIconButton(
                    onClick = { showCustomizeSheet = true },
                    modifier = Modifier.size(48.dp).testTag("customize_editor_button")
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Customize editor components")
                }
            }
        }

        // Main Audio Player Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (visibility.artwork && settings.showArtworkInPlayer) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(64.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    val bmp = player.albumArt
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Album artwork",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.AudioFile,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = player.currentTrack?.title ?: "No Track Loaded",
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = player.currentTrack?.artist ?: "Pick a track from Library",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            player.loadError?.let { err ->
                                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }

                        FilterChip(
                            selected = dsp.reverse,
                            onClick = { viewModel.updateDsp { it.copy(reverse = !it.reverse) } },
                            label = { Text("REV", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("reverse_toggle_chip")
                        )
                    }

                    if (player.isLoadingTrack) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    // Progress Seek Slider
                    val dur = player.durationMs.coerceAtLeast(1L)
                    Slider(
                        value = (player.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { frac -> viewModel.coordinator.seekToMs((frac * dur).toLong()) },
                        enabled = player.currentTrack != null,
                        modifier = Modifier.fillMaxWidth().testTag("player_seek_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = FormatUtils.formatTimeMs(player.positionMs),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "-${FormatUtils.formatTimeMs((player.durationMs - player.positionMs).coerceAtLeast(0L))}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Transport Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        IconButton(
                            onClick = viewModel.coordinator::toggleShuffle,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (player.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = viewModel.coordinator::skipToPrevious,
                            modifier = Modifier.size(48.dp).testTag("player_prev_button")
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous track")
                        }
                        IconButton(
                            onClick = { viewModel.coordinator.seekRelativeSeconds(-settings.seekJumpSeconds) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "Seek backward")
                        }
                        FilledIconButton(
                            onClick = {
                                if (player.currentTrack == null) onNavigateToLibrary()
                                else viewModel.coordinator.togglePlayPause()
                            },
                            shape = CircleShape,
                            modifier = Modifier.size(60.dp).testTag("player_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (player.isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.coordinator.seekRelativeSeconds(settings.seekJumpSeconds) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "Seek forward")
                        }
                        IconButton(
                            onClick = viewModel.coordinator::skipToNext,
                            modifier = Modifier.size(48.dp).testTag("player_next_button")
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Next track")
                        }
                        IconButton(
                            onClick = viewModel.coordinator::cycleRepeatMode,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (player.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = "Repeat mode",
                                tint = if (player.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Quick Shortcut Pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssistChip(
                            onClick = onNavigateToEffects,
                            label = { Text("EQ & FX", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.weight(1f)
                        )
                        AssistChip(
                            onClick = onNavigateToAiStudio,
                            label = { Text("AI Stems", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.weight(1f)
                        )
                        AssistChip(
                            onClick = viewModel::resetAllDsp,
                            label = { Text("Reset DSP", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Waveform Editor
        item {
            val baseBpm = player.currentTrack?.let { it.manualBpmOverride ?: it.originalBpm } ?: 0f
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WaveformEditorPanel(
                        peaks = player.waveformPeaks,
                        durationMs = player.durationMs,
                        positionMs = player.positionMs,
                        loopState = player.loopState,
                        selectionStartMs = player.selectionStartMs,
                        selectionEndMs = player.selectionEndMs,
                        markers = markers,
                        bpm = baseBpm,
                        beatOffsetSec = player.currentTrack?.beatOffsetSec ?: 0f,
                        waveformHeight = settings.waveformHeightDp.dp,
                        onSeekMs = viewModel.coordinator::seekToMs,
                        onUpdateLoopA = { ms -> viewModel.setLoopPointA(ms) },
                        onUpdateLoopB = { ms -> viewModel.setLoopPointB(ms) }
                    )
                    // Selection range buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.coordinator.updateSelection(player.positionMs, player.selectionEndMs) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Sel Start: ${FormatUtils.formatTimeMs(player.selectionStartMs)}", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { viewModel.coordinator.updateSelection(player.selectionStartMs, player.positionMs) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Sel End: ${FormatUtils.formatTimeMs(player.selectionEndMs)}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // Tempo / Rate Control Card
        if (visibility.tempoRate) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    if (dsp.linkTempoPitch) "Rate (Tempo + Pitch Linked)" else "Tempo / Speed",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    if (dsp.linkTempoPitch) "Vinyl-style coupled speed & pitch" else "Independent time-stretching (15%–500%)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Join", style = MaterialTheme.typography.labelSmall)
                                Switch(
                                    checked = dsp.linkTempoPitch,
                                    onCheckedChange = { linked -> viewModel.updateDsp { it.copy(linkTempoPitch = linked) } },
                                    modifier = Modifier.testTag("join_tempo_pitch_switch")
                                )
                            }
                        }

                        // Step increment selector (1%, 5%, 10%)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Step:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            listOf(1f to "1%", 5f to "5%", 10f to "10%").forEach { (stepVal, lbl) ->
                                FilterChip(
                                    selected = tempoPrecisionStep == stepVal,
                                    onClick = { tempoPrecisionStep = stepVal },
                                    label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        PrecisionSlider(
                            label = if (dsp.linkTempoPitch) "Rate" else "Tempo",
                            value = dsp.tempoPercent,
                            minValue = 15f,
                            maxValue = 500f,
                            defaultValue = 100f,
                            step = tempoPrecisionStep,
                            decimals = 0,
                            unitSuffix = "%",
                            pressHoldRepeat = settings.pressHoldRepeat,
                            testTagPrefix = "tempo",
                            onValueChange = { v -> viewModel.updateDsp { it.copy(tempoPercent = v) } }
                        )

                        // Speed presets strip
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val speedPresets = listOf(15f, 25f, 50f, 75f, 90f, 100f, 110f, 125f, 150f, 200f, 300f, 500f)
                            items(speedPresets) { sp ->
                                AssistChip(
                                    onClick = { viewModel.updateDsp { it.copy(tempoPercent = sp) } },
                                    label = { Text("${sp.toInt()}%", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("tempo_preset_${sp.toInt()}")
                                )
                            }
                        }
                    }
                }
            }
        }

        // Independent Pitch & Formant Control Card (hidden when Join Tempo and Pitch is enabled!)
        if (visibility.pitchFormant && !dsp.linkTempoPitch) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Pitch & Formant", style = MaterialTheme.typography.titleMedium)
                            FilterChip(
                                selected = settings.semitoneSnap,
                                onClick = { viewModel.updateSettings { it.copy(semitoneSnap = !it.semitoneSnap) } },
                                label = { Text("Snap Semitones", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("snap_semitones_chip")
                            )
                        }

                        // Fine / Normal / Coarse precision
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Mode:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            listOf(0.1f to "Fine (0.1)", 0.5f to "Normal (0.5)", 1.0f to "Coarse (1.0)").forEach { (st, lbl) ->
                                FilterChip(
                                    selected = pitchPrecisionStep == st,
                                    onClick = { pitchPrecisionStep = st },
                                    label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        PrecisionSlider(
                            label = "Pitch Shift",
                            value = dsp.pitchSemitones,
                            minValue = -24f,
                            maxValue = 24f,
                            defaultValue = 0f,
                            step = if (settings.semitoneSnap) 1f else pitchPrecisionStep,
                            decimals = settings.sliderPrecisionDecimals,
                            unitSuffix = " st",
                            showPlusSign = true,
                            snapToStep = settings.semitoneSnap,
                            pressHoldRepeat = settings.pressHoldRepeat,
                            testTagPrefix = "pitch",
                            onValueChange = { v -> viewModel.updateDsp { it.copy(pitchSemitones = v) } }
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Formant Correction", style = MaterialTheme.typography.titleSmall)
                                Text("Preserve natural vocal timbre", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = dsp.formantEnabled,
                                onCheckedChange = { en -> viewModel.updateDsp { it.copy(formantEnabled = en) } },
                                modifier = Modifier.testTag("formant_enable_switch")
                            )
                        }

                        if (dsp.formantEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = dsp.formantAuto,
                                    onClick = { viewModel.updateDsp { it.copy(formantAuto = true) } },
                                    label = { Text("Auto Formant") }
                                )
                                FilterChip(
                                    selected = !dsp.formantAuto,
                                    onClick = { viewModel.updateDsp { it.copy(formantAuto = false) } },
                                    label = { Text("Manual Shift") }
                                )
                            }
                            if (!dsp.formantAuto) {
                                PrecisionSlider(
                                    label = "Formant Shift",
                                    value = dsp.manualFormantSemitones,
                                    minValue = -12f,
                                    maxValue = 12f,
                                    defaultValue = 0f,
                                    step = 0.5f,
                                    decimals = 1,
                                    unitSuffix = " st",
                                    showPlusSign = true,
                                    pressHoldRepeat = settings.pressHoldRepeat,
                                    testTagPrefix = "formant",
                                    onValueChange = { v -> viewModel.updateDsp { it.copy(manualFormantSemitones = v) } }
                                )
                            }
                        }
                    }
                }
            }
        }

        // BPM & Musical Key Card
        if (visibility.bpm || visibility.musicalKey) {
            item {
                BpmAndKeyCard(
                    track = player.currentTrack,
                    tempoPercent = dsp.tempoPercent,
                    pitchSemitones = dsp.pitchSemitones,
                    isAnalyzing = player.isAnalyzing,
                    showBpm = visibility.bpm,
                    showKey = visibility.musicalKey,
                    onAnalyze = { viewModel.coordinator.runTrackAnalysis() },
                    onSetManualBpm = viewModel::setManualBpm
                )
            }
        }

        // Inline Track Isolation (when selected in layout)
        if (visibility.trackIsolation) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Track Isolation (Stems)", style = MaterialTheme.typography.titleMedium)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = onNavigateToAiStudio) { Text("AI Studio") }
                                Switch(
                                    checked = player.stemModeEnabled,
                                    onCheckedChange = viewModel.coordinator::setStemModeEnabled
                                )
                            }
                        }
                        player.stems.forEach { stem ->
                            PrecisionSlider(
                                label = stem.name,
                                value = stem.volume * 100f,
                                minValue = 0f,
                                maxValue = 150f,
                                defaultValue = 100f,
                                step = 5f,
                                decimals = 0,
                                unitSuffix = "%",
                                onValueChange = { v ->
                                    viewModel.coordinator.updateStemChannel(stem.index) { it.copy(volume = v / 100f) }
                                }
                            )
                        }
                    }
                }
            }
        }

        // A-B Loop Card
        if (visibility.abLoop) {
            item {
                AbLoopCard(
                    loopState = player.loopState,
                    durationMs = player.durationMs,
                    savedLoops = savedLoops,
                    onSetA = { viewModel.setLoopPointA() },
                    onSetB = { viewModel.setLoopPointB() },
                    onToggleLoop = viewModel::toggleLoopEnabled,
                    onResetLoop = viewModel::resetLoop,
                    onToggleBeatSnap = { viewModel.coordinator.updateLoop(player.loopState.copy(snapToBeats = !player.loopState.snapToBeats)) },
                    onShiftBeats = viewModel::shiftLoopByBeats,
                    onManualEdit = { a, b -> viewModel.coordinator.updateLoop(player.loopState.copy(startMs = a, endMs = b, enabled = true)) },
                    onSaveLoop = viewModel::saveCurrentLoop,
                    onApplySavedLoop = viewModel::applySavedLoop,
                    onDeleteSavedLoop = viewModel::deleteSavedLoop
                )
            }
        }

        // Markers Card
        if (visibility.markers) {
            item {
                MarkersCard(
                    markers = markers,
                    durationMs = player.durationMs,
                    onAddMarker = viewModel::addMarkerAtCurrentPos,
                    onJumpPrev = viewModel::jumpToPrevMarker,
                    onJumpNext = viewModel::jumpToNextMarker,
                    onSeekMs = viewModel.coordinator::seekToMs,
                    onUpdateMarker = viewModel::updateMarker,
                    onDeleteMarker = viewModel::deleteMarker,
                    onCreateLoopFromMarkers = viewModel::createLoopFromMarkers
                )
            }
        }

        // Metronome Card
        if (visibility.metronome) {
            item {
                MetronomeCard(
                    metronome = player.metronomeState,
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onUpdate = viewModel.coordinator::updateMetronome,
                    onTriggerCountIn = viewModel.coordinator::triggerCountIn
                )
            }
        }

        // Quick inline FX summary banner if Equalizer/Effects layout is selected
        if (visibility.equalizer || visibility.reverb || visibility.echo || visibility.flanger || visibility.compressor) {
            item {
                OutlinedButton(
                    onClick = onNavigateToEffects,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Rounded.Equalizer, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Open Full EQ & Effects Studio Console")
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

    if (showPresetsDialog) {
        PresetManagerDialog(
            presets = presets,
            onApply = viewModel::applyPreset,
            onSaveNew = viewModel::saveCustomPreset,
            onRename = viewModel::renamePreset,
            onDuplicate = viewModel::duplicatePreset,
            onDelete = viewModel::deletePreset,
            onResetAll = viewModel::resetAllDsp,
            onDismiss = { showPresetsDialog = false }
        )
    }
}
