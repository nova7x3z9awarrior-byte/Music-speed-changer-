package com.example.musicspeed.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.musicspeed.core.ui.PrecisionSlider
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.data.local.entity.AudioPresetEntity
import com.example.musicspeed.data.local.entity.LoopPointEntity
import com.example.musicspeed.data.local.entity.MarkerEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.*
import com.example.ui.theme.AccentAmber
import com.example.ui.theme.AccentEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun BpmAndKeyCard(
    track: TrackEntity?,
    tempoPercent: Float,
    pitchSemitones: Float,
    isAnalyzing: Boolean,
    showBpm: Boolean,
    showKey: Boolean,
    onAnalyze: () -> Unit,
    onSetManualBpm: (Float?) -> Unit
) {
    var showManualBpmDialog by remember { mutableStateOf(false) }

    val baseBpm = track?.manualBpmOverride ?: track?.originalBpm ?: 0f
    val adjBpm = if (baseBpm > 0f) baseBpm * (tempoPercent / 100f) else 0f
    val origKey = MusicalKeyUtils.formatKey(track?.detectedKeyIndex ?: -1, track?.detectedKeyIsMinor ?: false, 0f)
    val adjKey = MusicalKeyUtils.formatKey(track?.detectedKeyIndex ?: -1, track?.detectedKeyIsMinor ?: false, pitchSemitones)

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
                Text("BPM & Musical Key Analysis", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isAnalyzing) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(
                            onClick = onAnalyze,
                            enabled = track != null,
                            modifier = Modifier.testTag("analyze_track_button")
                        ) {
                            Icon(Icons.Rounded.Analytics, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Analyze")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (showBpm) {
                    Surface(
                        onClick = { if (track != null) showManualBpmDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f).testTag("bpm_info_card")
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("BPM (Tap to edit)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = if (adjBpm > 0f) String.format("%.1f", adjBpm) else if (isAnalyzing) "Analyzing..." else "--",
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (baseBpm > 0f) "Orig: ${String.format("%.1f", baseBpm)}" else "Not detected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (track != null && track.originalBpm > 0f && track.bpmConfidence < 0.45f && track.manualBpmOverride == null) {
                                Text(
                                    text = "Low confidence",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentAmber
                                )
                            }
                        }
                    }
                }

                if (showKey) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f).testTag("key_info_card")
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Musical Key", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = if (isAnalyzing) "Analyzing..." else adjKey,
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Orig: $origKey • A4=${String.format("%.0f", track?.a4TuningHz ?: 440f)}Hz",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (track != null && track.detectedKeyIndex >= 0 && track.keyConfidence < 0.45f) {
                                Text(
                                    text = "Low confidence",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentAmber
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showManualBpmDialog) {
        var bpmInput by remember { mutableStateOf(if (baseBpm > 0f) String.format("%.1f", baseBpm) else "120.0") }
        AlertDialog(
            onDismissRequest = { showManualBpmDialog = false },
            title = { Text("Manual BPM Correction") },
            text = {
                OutlinedTextField(
                    value = bpmInput,
                    onValueChange = { bpmInput = it },
                    label = { Text("Original track BPM") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val v = bpmInput.toFloatOrNull()?.coerceIn(20f, 350f)
                    onSetManualBpm(v)
                    showManualBpmDialog = false
                }) { Text("Apply") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        onSetManualBpm(null)
                        showManualBpmDialog = false
                    }) { Text("Auto") }
                    TextButton(onClick = { showManualBpmDialog = false }) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable
fun AbLoopCard(
    loopState: LoopState,
    durationMs: Long,
    savedLoops: List<LoopPointEntity>,
    onSetA: () -> Unit,
    onSetB: () -> Unit,
    onToggleLoop: () -> Unit,
    onResetLoop: () -> Unit,
    onToggleBeatSnap: () -> Unit,
    onShiftBeats: (Int) -> Unit,
    onManualEdit: (Long, Long) -> Unit,
    onSaveLoop: (String) -> Unit,
    onApplySavedLoop: (LoopPointEntity) -> Unit,
    onDeleteSavedLoop: (Long) -> Unit
) {
    var showEditTimestamps by remember { mutableStateOf(false) }
    var showSaveLoopDialog by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (loopState.enabled) AccentEmerald else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Loop, contentDescription = null, tint = if (loopState.enabled) AccentEmerald else MaterialTheme.colorScheme.primary)
                    Text("A-B Loop", style = MaterialTheme.typography.titleMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { showEditTimestamps = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit loop timestamps", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { showSaveLoopDialog = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Save loop", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onResetLoop, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset loop", modifier = Modifier.size(18.dp))
                    }
                    Switch(
                        checked = loopState.enabled,
                        onCheckedChange = { onToggleLoop() },
                        modifier = Modifier.testTag("ab_loop_switch")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onSetA,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("loop_set_a_button")
                ) {
                    Text("Set A (${FormatUtils.formatTimePreciseMs(loopState.startMs)})", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onSetB,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("loop_set_b_button")
                ) {
                    Text("Set B (${FormatUtils.formatTimePreciseMs(loopState.endMs)})", maxLines = 1)
                }
            }

            // Beat/Measure shift & beat snap
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onShiftBeats(-4) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp)
                ) { Text("< Bar", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = { onShiftBeats(-1) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp)
                ) { Text("< Beat", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = { onShiftBeats(1) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp)
                ) { Text("Beat >", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = { onShiftBeats(4) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp)
                ) { Text("Bar >", style = MaterialTheme.typography.labelSmall) }
            }

            FilterChip(
                selected = loopState.snapToBeats,
                onClick = onToggleBeatSnap,
                label = { Text("Snap Loop Points to Beats") },
                leadingIcon = { Icon(Icons.Rounded.GridOn, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )

            if (savedLoops.isNotEmpty()) {
                Text("Saved Loops", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                savedLoops.forEach { lp ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = { onApplySavedLoop(lp) }) {
                            Text("${lp.name} (${FormatUtils.formatTimePreciseMs(lp.startMs)} - ${FormatUtils.formatTimePreciseMs(lp.endMs)})")
                        }
                        IconButton(onClick = { onDeleteSavedLoop(lp.id) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete saved loop", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (showEditTimestamps) {
        var aSec by remember { mutableStateOf(String.format("%.2f", loopState.startMs / 1000.0)) }
        var bSec by remember { mutableStateOf(String.format("%.2f", loopState.endMs / 1000.0)) }
        AlertDialog(
            onDismissRequest = { showEditTimestamps = false },
            title = { Text("Edit Loop Timestamps (sec)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = aSec, onValueChange = { aSec = it }, label = { Text("Start A (seconds)") }, singleLine = true)
                    OutlinedTextField(value = bSec, onValueChange = { bSec = it }, label = { Text("End B (seconds)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val s = ((aSec.toDoubleOrNull() ?: 0.0) * 1000.0).toLong().coerceIn(0L, durationMs)
                    val e = ((bSec.toDoubleOrNull() ?: (durationMs / 1000.0)) * 1000.0).toLong().coerceIn(s + 200L, durationMs)
                    onManualEdit(s, e)
                    showEditTimestamps = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showEditTimestamps = false }) { Text("Cancel") } }
        )
    }

    if (showSaveLoopDialog) {
        var name by remember { mutableStateOf("Loop ${savedLoops.size + 1}") }
        AlertDialog(
            onDismissRequest = { showSaveLoopDialog = false },
            title = { Text("Save Loop") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Loop name") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    onSaveLoop(name)
                    showSaveLoopDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSaveLoopDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun MarkersCard(
    markers: List<MarkerEntity>,
    durationMs: Long,
    onAddMarker: (String) -> Unit,
    onJumpPrev: () -> Unit,
    onJumpNext: () -> Unit,
    onSeekMs: (Long) -> Unit,
    onUpdateMarker: (MarkerEntity) -> Unit,
    onDeleteMarker: (Long) -> Unit,
    onCreateLoopFromMarkers: (MarkerEntity, MarkerEntity) -> Unit
) {
    var editingMarker by remember { mutableStateOf<MarkerEntity?>(null) }
    var selectedForLoop by remember { mutableStateOf<MarkerEntity?>(null) }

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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = AccentAmber)
                    Text("Markers (${markers.size})", style = MaterialTheme.typography.titleMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onJumpPrev, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous marker")
                    }
                    IconButton(onClick = onJumpNext, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next marker")
                    }
                    FilledTonalButton(
                        onClick = { onAddMarker("Marker ${markers.size + 1}") },
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp).testTag("add_marker_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }

            if (selectedForLoop != null) {
                Text(
                    text = "Tap a second marker to create A-B loop with \"${selectedForLoop!!.name}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (markers.isEmpty()) {
                Text(
                    "Tap Add to bookmark the current playback position.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                markers.forEach { marker ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(
                                onClick = {
                                    val first = selectedForLoop
                                    if (first != null && first.id != marker.id) {
                                        onCreateLoopFromMarkers(first, marker)
                                        selectedForLoop = null
                                    } else {
                                        onSeekMs(marker.timestampMs)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(marker.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        FormatUtils.formatTimePreciseMs(marker.timestampMs),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = AccentAmber
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    selectedForLoop = if (selectedForLoop?.id == marker.id) null else marker
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Loop,
                                    contentDescription = "Create loop from marker",
                                    tint = if (selectedForLoop?.id == marker.id) AccentEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(onClick = { editingMarker = marker }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit marker", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDeleteMarker(marker.id) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete marker", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    editingMarker?.let { m ->
        var name by remember { mutableStateOf(m.name) }
        var sec by remember { mutableStateOf(String.format("%.2f", m.timestampMs / 1000.0)) }
        AlertDialog(
            onDismissRequest = { editingMarker = null },
            title = { Text("Edit Marker") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Marker name") }, singleLine = true)
                    OutlinedTextField(value = sec, onValueChange = { sec = it }, label = { Text("Timestamp (seconds)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val ts = ((sec.toDoubleOrNull() ?: (m.timestampMs / 1000.0)) * 1000.0).toLong().coerceIn(0L, durationMs.coerceAtLeast(1000L))
                    onUpdateMarker(m.copy(name = name.ifBlank { m.name }, timestampMs = ts))
                    editingMarker = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingMarker = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun MetronomeCard(
    metronome: MetronomeState,
    pressHoldRepeat: Boolean,
    onUpdate: (MetronomeState) -> Unit,
    onTriggerCountIn: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (metronome.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Studio Metronome", style = MaterialTheme.typography.titleMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Beat indicator dots
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (b in 0 until metronome.beatsPerBar.coerceAtMost(7)) {
                            val active = metronome.enabled && metronome.currentBeatIndex == b
                            Box(
                                modifier = Modifier
                                    .size(if (b == 0) 11.dp else 9.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline
                                    )
                            )
                        }
                    }
                    Switch(
                        checked = metronome.enabled,
                        onCheckedChange = { onUpdate(metronome.copy(enabled = it)) },
                        modifier = Modifier.testTag("metronome_enable_switch")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FilterChip(
                    selected = metronome.syncWithTrack,
                    onClick = { onUpdate(metronome.copy(syncWithTrack = !metronome.syncWithTrack)) },
                    label = { Text("Sync to Track BPM") }
                )
                if (metronome.countInBars > 0) {
                    OutlinedButton(onClick = onTriggerCountIn) {
                        Text("Count-In (${metronome.countInBars} bar)")
                    }
                }
            }

            PrecisionSlider(
                label = "Metronome BPM",
                value = metronome.bpm,
                minValue = 30f,
                maxValue = 300f,
                defaultValue = 120f,
                step = 1f,
                decimals = 1,
                unitSuffix = " BPM",
                pressHoldRepeat = pressHoldRepeat,
                onValueChange = { onUpdate(metronome.copy(bpm = it, syncWithTrack = false)) }
            )

            PrecisionSlider(
                label = "Metronome Volume",
                value = metronome.volume * 100f,
                minValue = 0f,
                maxValue = 150f,
                defaultValue = 70f,
                step = 5f,
                decimals = 0,
                unitSuffix = "%",
                pressHoldRepeat = pressHoldRepeat,
                onValueChange = { onUpdate(metronome.copy(volume = it / 100f)) }
            )

            // Click Sound & Time Signature
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetronomeSound.entries.forEach { snd ->
                    FilterChip(
                        selected = metronome.sound == snd,
                        onClick = { onUpdate(metronome.copy(sound = snd)) },
                        label = { Text(snd.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Time Sig: ${metronome.beatsPerBar}/4", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(2, 3, 4, 5, 6, 7).forEach { beats ->
                        FilterChip(
                            selected = metronome.beatsPerBar == beats,
                            onClick = { onUpdate(metronome.copy(beatsPerBar = beats)) },
                            label = { Text("$beats") }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Count-In Bars", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0, 1, 2).forEach { bars ->
                        FilterChip(
                            selected = metronome.countInBars == bars,
                            onClick = { onUpdate(metronome.copy(countInBars = bars)) },
                            label = { Text(if (bars == 0) "Off" else "$bars") }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomizeEditorSheet(
    visibility: EditorComponentVisibility,
    onUpdateVisibility: ((EditorComponentVisibility) -> EditorComponentVisibility) -> Unit,
    onRestoreDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    val itemsList = listOf(
        Triple("Album Artwork", visibility.artwork) { v: EditorComponentVisibility, b: Boolean -> v.copy(artwork = b) },
        Triple("Tempo / Rate", visibility.tempoRate) { v: EditorComponentVisibility, b: Boolean -> v.copy(tempoRate = b) },
        Triple("Pitch & Formant", visibility.pitchFormant) { v: EditorComponentVisibility, b: Boolean -> v.copy(pitchFormant = b) },
        Triple("BPM Analysis", visibility.bpm) { v: EditorComponentVisibility, b: Boolean -> v.copy(bpm = b) },
        Triple("Musical Key", visibility.musicalKey) { v: EditorComponentVisibility, b: Boolean -> v.copy(musicalKey = b) },
        Triple("Track Isolation (Stems)", visibility.trackIsolation) { v: EditorComponentVisibility, b: Boolean -> v.copy(trackIsolation = b) },
        Triple("A-B Loop", visibility.abLoop) { v: EditorComponentVisibility, b: Boolean -> v.copy(abLoop = b) },
        Triple("Markers", visibility.markers) { v: EditorComponentVisibility, b: Boolean -> v.copy(markers = b) },
        Triple("Metronome", visibility.metronome) { v: EditorComponentVisibility, b: Boolean -> v.copy(metronome = b) },
        Triple("Equalizer (8-Band)", visibility.equalizer) { v: EditorComponentVisibility, b: Boolean -> v.copy(equalizer = b) },
        Triple("Preamp", visibility.preamp) { v: EditorComponentVisibility, b: Boolean -> v.copy(preamp = b) },
        Triple("Stereo Balance", visibility.balance) { v: EditorComponentVisibility, b: Boolean -> v.copy(balance = b) },
        Triple("Vocal Reducer", visibility.vocalReducer) { v: EditorComponentVisibility, b: Boolean -> v.copy(vocalReducer = b) },
        Triple("Reverb", visibility.reverb) { v: EditorComponentVisibility, b: Boolean -> v.copy(reverb = b) },
        Triple("Echo / Delay", visibility.echo) { v: EditorComponentVisibility, b: Boolean -> v.copy(echo = b) },
        Triple("Flanger", visibility.flanger) { v: EditorComponentVisibility, b: Boolean -> v.copy(flanger = b) },
        Triple("Compressor", visibility.compressor) { v: EditorComponentVisibility, b: Boolean -> v.copy(compressor = b) },
        Triple("Limiter", visibility.limiter) { v: EditorComponentVisibility, b: Boolean -> v.copy(limiter = b) },
        Triple("Mono Output", visibility.mono) { v: EditorComponentVisibility, b: Boolean -> v.copy(mono = b) },
        Triple("Invert Stereo", visibility.invertStereo) { v: EditorComponentVisibility, b: Boolean -> v.copy(invertStereo = b) }
    )

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Customize Editor Components", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onRestoreDefault) {
                    Text("Restore Default")
                }
            }
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(itemsList) { (label, checked, updater) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                        Switch(
                            checked = checked,
                            onCheckedChange = { b -> onUpdateVisibility { updater(it, b) } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PresetManagerDialog(
    presets: List<AudioPresetEntity>,
    onApply: (AudioPresetEntity) -> Unit,
    onSaveNew: (String) -> Unit,
    onRename: (AudioPresetEntity, String) -> Unit,
    onDuplicate: (AudioPresetEntity) -> Unit,
    onDelete: (String) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var renamingTarget by remember { mutableStateOf<AudioPresetEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audio Presets") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("Save current as...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        onSaveNew(newName)
                        newName = ""
                    }) { Text("Save") }
                }

                LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(presets, key = { it.id }) { p ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(
                                onClick = {
                                    onApply(p)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(p.name, fontWeight = if (p.isBuiltIn) FontWeight.Medium else FontWeight.Bold)
                            }
                            IconButton(onClick = { onDuplicate(p) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate", modifier = Modifier.size(16.dp))
                            }
                            if (!p.isBuiltIn) {
                                IconButton(onClick = { renamingTarget = p }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Rename", modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onDelete(p.id) }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            TextButton(onClick = {
                onResetAll()
                onDismiss()
            }) { Text("Reset DSP") }
        }
    )

    renamingTarget?.let { target ->
        var editText by remember { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text("Rename Preset") },
            text = { OutlinedTextField(value = editText, onValueChange = { editText = it }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    onRename(target, editText)
                    renamingTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renamingTarget = null }) { Text("Cancel") } }
        )
    }
}
