package com.example.musicspeed.feature.studio

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.musicspeed.core.ui.PrecisionSlider
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.domain.model.ExportFormat
import com.example.musicspeed.domain.model.ExportRegion
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.playback.AudioExporter
import com.example.musicspeed.playback.RecordingStatus
import com.example.ui.theme.AccentAmber
import com.example.ui.theme.AccentEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File

private enum class StudioSubTab(val label: String) {
    AI_SPLITTER("AI Stems"),
    RECORDER("Recorder"),
    EXPORT("Export")
}

@Composable
fun AiAndToolsScreen(
    viewModel: MainViewModel,
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf(StudioSubTab.entries.getOrElse(initialTab) { StudioSubTab.AI_SPLITTER }) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Audio Studio Tools",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(top = 12.dp)
        )

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            StudioSubTab.entries.forEachIndexed { idx, tab ->
                SegmentedButton(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = StudioSubTab.entries.size),
                    modifier = Modifier.testTag("studio_tab_${tab.name.lowercase()}")
                ) {
                    Text(tab.label)
                }
            }
        }

        when (activeTab) {
            StudioSubTab.AI_SPLITTER -> AiSplitterPane(viewModel = viewModel)
            StudioSubTab.RECORDER -> RecorderPane(viewModel = viewModel)
            StudioSubTab.EXPORT -> ExportPane(viewModel = viewModel)
        }
    }
}

@Composable
private fun AiSplitterPane(viewModel: MainViewModel) {
    val player by viewModel.playerState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val models by viewModel.aiModels.collectAsState()
    val caps = viewModel.aiCapabilities

    var importStemCount by remember { mutableIntStateOf(4) }
    var importFamily by remember { mutableStateOf("Demucs ONNX") }
    var useNnapi by remember { mutableStateOf(caps.nnapiAvailable && !caps.isLowMemoryDevice) }
    var showImportDialog by remember { mutableStateOf(false) }

    val onnxPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importOnnxModel(it, importStemCount, importFamily) }
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 104.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Device Diagnostics & Compatibility
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, if (caps.is64Bit) MaterialTheme.colorScheme.outline else AccentAmber)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Offline ONNX Runtime Engine", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = caps.compatibilityMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Low-Memory Chunked Mode", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.lowMemoryAiMode,
                            onCheckedChange = { low -> viewModel.updateSettings { it.copy(lowMemoryAiMode = low) } }
                        )
                    }
                    if (caps.nnapiAvailable) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Hardware Acceleration (NNAPI)", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = useNnapi, onCheckedChange = { useNnapi = it })
                        }
                    }
                }
            }
        }

        // Model Installation & Separation Trigger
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
                        Text("Installed ONNX Models (${models.size})", style = MaterialTheme.typography.titleMedium)
                        FilledTonalButton(
                            onClick = { showImportDialog = true },
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp).testTag("import_onnx_model_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import .onnx")
                        }
                    }

                    if (models.isEmpty()) {
                        Text(
                            text = "No offline AI separation weights installed yet. Import a quantized 4-stem (Vocals/Drums/Bass/Other) or 6-stem Demucs / BS-RoFormer .onnx model file from local storage. Models stay 100% offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        models.forEach { model ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(model.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${model.family} • ${model.stemCount} stems • ${FormatUtils.formatFileSize(model.sizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(
                                        onClick = { viewModel.runAiStemSeparation(model, useNnapi) },
                                        enabled = !player.isSeparatingStems && player.currentTrack != null,
                                        modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                    ) {
                                        Text("Separate")
                                    }
                                    IconButton(onClick = { viewModel.deleteAiModel(model) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete model")
                                    }
                                }
                            }
                        }
                    }

                    if (player.isSeparatingStems) {
                        LinearProgressIndicator(
                            progress = { player.stemSeparationProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(player.stemSeparationMessage, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = viewModel::cancelAiSeparation) { Text("Cancel") }
                        }
                    }
                }
            }
        }

        // Stem Cards Mixer (4 or 6 stems)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Stem Isolation Mixer", style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Stem Mix", style = MaterialTheme.typography.labelMedium)
                    Switch(
                        checked = player.stemModeEnabled,
                        onCheckedChange = viewModel.coordinator::setStemModeEnabled,
                        modifier = Modifier.testTag("stem_mode_switch")
                    )
                }
            }
        }

        items(player.stems, key = { it.index }) { stem ->
            val hasFile = stem.filePath.isNotBlank() && File(stem.filePath).exists()
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (stem.solo) AccentEmerald else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(stem.name.uppercase(), style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (hasFile) "Separated WAV ready" else "Awaiting separation",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasFile) AccentEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = stem.muted,
                                onClick = { viewModel.coordinator.updateStemChannel(stem.index) { it.copy(muted = !it.muted) } },
                                label = { Text("M") },
                                modifier = Modifier.testTag("stem_mute_${stem.index}")
                            )
                            FilterChip(
                                selected = stem.solo,
                                onClick = { viewModel.coordinator.updateStemChannel(stem.index) { it.copy(solo = !it.solo) } },
                                label = { Text("S") },
                                modifier = Modifier.testTag("stem_solo_${stem.index}")
                            )
                            Switch(
                                checked = stem.enabled,
                                onCheckedChange = { en -> viewModel.coordinator.updateStemChannel(stem.index) { it.copy(enabled = en) } }
                            )
                        }
                    }

                    PrecisionSlider(
                        label = "${stem.name} Volume",
                        value = stem.volume * 100f,
                        minValue = 0f,
                        maxValue = 150f,
                        defaultValue = 100f,
                        step = 5f,
                        decimals = 0,
                        unitSuffix = "%",
                        testTagPrefix = "stem_${stem.index}",
                        onValueChange = { v ->
                            viewModel.coordinator.updateStemChannel(stem.index) { it.copy(volume = v / 100f) }
                        }
                    )
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Offline ONNX Model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Select stem architecture for the .onnx weights file:", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = importStemCount == 4,
                            onClick = { importStemCount = 4 },
                            label = { Text("4 Stems (V/D/B/O)") }
                        )
                        FilterChip(
                            selected = importStemCount == 6,
                            onClick = { importStemCount = 6 },
                            label = { Text("6 Stems (+Piano/Gtr)") }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Demucs ONNX", "BS-RoFormer ONNX").forEach { fam ->
                            FilterChip(
                                selected = importFamily == fam,
                                onClick = { importFamily = fam },
                                label = { Text(fam) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showImportDialog = false
                    onnxPicker.launch(arrayOf("*/*"))
                }) { Text("Choose .onnx File") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun RecorderPane(viewModel: MainViewModel) {
    val rec by viewModel.recorderState.collectAsState()
    var fileName by remember { mutableStateOf("Recording_${System.currentTimeMillis() / 1000}") }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startRecording(fileName)
        }
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 104.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = FormatUtils.formatTimePreciseMs(rec.elapsedMs),
                        style = MaterialTheme.typography.displaySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (rec.status == RecordingStatus.RECORDING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )

                    // Input Level Meter
                    LinearProgressIndicator(
                        progress = { rec.levelAmplitude },
                        modifier = Modifier.fillMaxWidth().height(10.dp),
                        color = if (rec.levelAmplitude > 0.85f) MaterialTheme.colorScheme.error else AccentEmerald
                    )

                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("Recording filename") },
                        singleLine = true,
                        enabled = rec.status == RecordingStatus.IDLE,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("WAV", "M4A").forEach { fmt ->
                            FilterChip(
                                selected = rec.outputFormat == fmt,
                                onClick = { viewModel.setRecordingFormat(fmt) },
                                enabled = rec.status == RecordingStatus.IDLE,
                                label = { Text(fmt) }
                            )
                        }
                    }

                    PrecisionSlider(
                        label = "Microphone Input Gain",
                        value = rec.inputGain * 100f,
                        minValue = 25f,
                        maxValue = 250f,
                        defaultValue = 100f,
                        step = 5f,
                        decimals = 0,
                        unitSuffix = "%",
                        onValueChange = { viewModel.setRecordingInputGain(it / 100f) }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (rec.status == RecordingStatus.IDLE) {
                            Button(
                                onClick = { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).testTag("record_start_button")
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Start Recording")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    if (rec.status == RecordingStatus.RECORDING) viewModel.pauseRecording()
                                    else viewModel.resumeRecording()
                                },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp)
                            ) {
                                Icon(
                                    if (rec.status == RecordingStatus.RECORDING) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (rec.status == RecordingStatus.RECORDING) "Pause" else "Resume")
                            }
                            Button(
                                onClick = { viewModel.stopAndSaveRecording(fileName) },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).testTag("record_stop_button")
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Stop & Save")
                            }
                        }
                    }
                }
            }
        }

        rec.lastSavedFile?.let { saved ->
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Last Saved Recording", style = MaterialTheme.typography.labelSmall)
                            Text(saved.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentEmerald)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportPane(viewModel: MainViewModel) {
    val context = LocalContext.current
    val player by viewModel.playerState.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val history by viewModel.exportHistory.collectAsState()

    val baseTitle = player.currentTrack?.title ?: "audio_export"
    var fileName by remember(baseTitle) { mutableStateOf("${baseTitle}_edited") }
    var selectedFormat by remember { mutableStateOf(ExportFormat.WAV) }
    var selectedRegion by remember { mutableStateOf(ExportRegion.FULL_TRACK) }
    var bitrateKbps by remember { mutableIntStateOf(256) }
    var wavBitDepth by remember { mutableIntStateOf(16) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 104.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Export Processed Audio", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (player.currentTrack != null) {
                            "Source: ${player.currentTrack!!.title} (Tempo ${player.dspState.tempoPercent.toInt()}%, Pitch ${player.dspState.pitchSemitones} st)"
                        } else {
                            "Load a track in Library or Editor before exporting."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("Output filename") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("export_filename_input")
                    )

                    Text("Output Format", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ExportFormat.entries.forEach { fmt ->
                            val supported = remember(fmt) { AudioExporter.isFormatSupported(fmt) }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = selectedFormat == fmt,
                                        onClick = { if (supported) selectedFormat = fmt },
                                        enabled = supported
                                    )
                                    Text(
                                        text = fmt.displayName,
                                        color = if (supported) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                }
                                if (!supported) {
                                    Text("No system encoder", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    Text("Export Region", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            ExportRegion.FULL_TRACK to "Full Track",
                            ExportRegion.AB_LOOP to "A-B Loop",
                            ExportRegion.SELECTION to "Selection"
                        ).forEach { (reg, lbl) ->
                            FilterChip(
                                selected = selectedRegion == reg,
                                onClick = { selectedRegion = reg },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    if (selectedFormat == ExportFormat.WAV) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(16, 24).forEach { depth ->
                                FilterChip(
                                    selected = wavBitDepth == depth,
                                    onClick = { wavBitDepth = depth },
                                    label = { Text("$depth-bit WAV") }
                                )
                            }
                        }
                    } else if (selectedFormat == ExportFormat.M4A || selectedFormat == ExportFormat.OGG || selectedFormat == ExportFormat.MP3) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(128, 192, 256, 320).forEach { kbps ->
                                FilterChip(
                                    selected = bitrateKbps == kbps,
                                    onClick = { bitrateKbps = kbps },
                                    label = { Text("${kbps}k") }
                                )
                            }
                        }
                    }

                    if (exportState.isExporting) {
                        LinearProgressIndicator(progress = { exportState.progress }, modifier = Modifier.fillMaxWidth())
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Rendering DSP audio ${(exportState.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = viewModel::cancelExport) { Text("Cancel") }
                        }
                    } else {
                        Button(
                            onClick = {
                                viewModel.startExport(fileName, selectedFormat, selectedRegion, bitrateKbps, wavBitDepth)
                            },
                            enabled = player.currentTrack != null,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).testTag("export_start_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Render & Export ${selectedFormat.extension.uppercase()}")
                        }
                    }

                    exportState.lastError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    exportState.lastSuccessPath?.let { path ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Saved: ${File(path).name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    runCatching {
                                        val uri: Uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            File(path)
                                        )
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = selectedFormat.mimeType
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Share Exported Audio"))
                                    }
                                }) {
                                    Text("Share")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item {
                Text("Export History", style = MaterialTheme.typography.titleMedium)
            }
            items(history, key = { it.id }) { item ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.outputFileName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${item.format} • ${item.regionLabel} • ${FormatUtils.formatFileSize(item.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Rounded.DoneAll, contentDescription = null, tint = AccentEmerald)
                    }
                }
            }
        }
    }
}
