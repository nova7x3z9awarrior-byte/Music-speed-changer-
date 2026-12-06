package com.example.musicspeed.feature.eqeffects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.musicspeed.core.ui.PrecisionSlider
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.feature.MainViewModel

@Composable
fun EqAndEffectsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val playerState by viewModel.playerState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val presets by viewModel.presets.collectAsState()
    val dsp = playerState.dspState

    var eqExpanded by remember { mutableStateOf(true) }
    var showSaveEqDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 104.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("EQ & Effects Studio", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Real-time 8-band biquad EQ & 10 studio effects",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = viewModel::resetAllDsp,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("fx_reset_all_button")
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset All")
                }
            }
        }

        // 8-Band Graphic Equalizer Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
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
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Equalizer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("8-Band Graphic Equalizer", style = MaterialTheme.typography.titleLarge)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = dsp.eqEnabled,
                                onCheckedChange = { en -> viewModel.updateDsp { it.copy(eqEnabled = en) } },
                                modifier = Modifier.testTag("eq_enable_switch")
                            )
                            IconButton(onClick = { eqExpanded = !eqExpanded }) {
                                Icon(
                                    if (eqExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Expand or collapse EQ"
                                )
                            }
                        }
                    }

                    // EQ Preset actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(presets.take(8), key = { it.id }) { p ->
                                AssistChip(
                                    onClick = { viewModel.applyPreset(p) },
                                    label = { Text(p.name, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        IconButton(onClick = { showSaveEqDialog = true }) {
                            Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Save EQ preset")
                        }
                        IconButton(onClick = {
                            viewModel.updateDsp {
                                it.copy(eqPreampDb = 0f, eqBandsDb = List(8) { 0f })
                            }
                        }) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset EQ bands")
                        }
                    }

                    AnimatedVisibility(visible = eqExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrecisionSlider(
                                label = "EQ Preamp",
                                value = dsp.eqPreampDb,
                                minValue = -15f,
                                maxValue = 15f,
                                defaultValue = 0f,
                                step = 0.5f,
                                unitSuffix = " dB",
                                showPlusSign = true,
                                pressHoldRepeat = settings.pressHoldRepeat,
                                onValueChange = { v -> viewModel.updateDsp { it.copy(eqPreampDb = v) } }
                            )

                            val bandLabels = listOf("60 Hz", "170 Hz", "310 Hz", "600 Hz", "1 kHz", "3 kHz", "6 kHz", "12 kHz")
                            bandLabels.forEachIndexed { idx, freqLabel ->
                                val currentVal = dsp.eqBandsDb.getOrElse(idx) { 0f }
                                PrecisionSlider(
                                    label = freqLabel,
                                    value = currentVal,
                                    minValue = -15f,
                                    maxValue = 15f,
                                    defaultValue = 0f,
                                    step = 0.5f,
                                    unitSuffix = " dB",
                                    showPlusSign = true,
                                    pressHoldRepeat = settings.pressHoldRepeat,
                                    testTagPrefix = "eq_band_$idx",
                                    onValueChange = { v ->
                                        viewModel.updateDsp { st ->
                                            val updated = st.eqBandsDb.toMutableList()
                                            while (updated.size < 8) updated.add(0f)
                                            updated[idx] = v
                                            st.copy(eqBandsDb = updated)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Preamp, Balance, Mono, Stereo Invert
        item {
            EffectModuleCard(
                title = "Preamp & Stereo Routing",
                enabled = true,
                showSwitch = false,
                onToggle = {},
                onReset = {
                    viewModel.updateDsp {
                        it.copy(preampDb = 0f, stereoBalance = 0f, monoOutput = false, stereoInvert = false)
                    }
                }
            ) {
                PrecisionSlider(
                    label = "Master Preamp",
                    value = dsp.preampDb,
                    minValue = -24f,
                    maxValue = 24f,
                    defaultValue = 0f,
                    step = 0.5f,
                    unitSuffix = " dB",
                    showPlusSign = true,
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(preampDb = v) } }
                )
                PrecisionSlider(
                    label = "Stereo Balance (L / R)",
                    value = dsp.stereoBalance * 100f,
                    minValue = -100f,
                    maxValue = 100f,
                    defaultValue = 0f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    showPlusSign = true,
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(stereoBalance = v / 100f) } }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = dsp.monoOutput,
                        onClick = { viewModel.updateDsp { it.copy(monoOutput = !it.monoOutput) } },
                        label = { Text("Mono Output") },
                        modifier = Modifier.weight(1f).testTag("fx_mono_toggle")
                    )
                    FilterChip(
                        selected = dsp.stereoInvert,
                        onClick = { viewModel.updateDsp { it.copy(stereoInvert = !it.stereoInvert) } },
                        label = { Text("Invert Stereo") },
                        modifier = Modifier.weight(1f).testTag("fx_invert_stereo_toggle")
                    )
                }
            }
        }

        // Vocal Reducer
        item {
            EffectModuleCard(
                title = "Vocal Reducer (Center Cancel)",
                enabled = dsp.vocalReducerEnabled,
                onToggle = { en -> viewModel.updateDsp { it.copy(vocalReducerEnabled = en) } },
                onReset = { viewModel.updateDsp { it.copy(vocalReducerEnabled = false, vocalReducerStrength = 0.8f) } }
            ) {
                PrecisionSlider(
                    label = "Reduction Strength",
                    value = dsp.vocalReducerStrength * 100f,
                    minValue = 0f,
                    maxValue = 100f,
                    defaultValue = 80f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(vocalReducerStrength = v / 100f) } }
                )
            }
        }

        // Reverb
        item {
            EffectModuleCard(
                title = "Studio Reverb",
                enabled = dsp.reverbEnabled,
                onToggle = { en -> viewModel.updateDsp { it.copy(reverbEnabled = en) } },
                onReset = {
                    viewModel.updateDsp {
                        it.copy(reverbEnabled = false, reverbRoomSize = 0.55f, reverbDamping = 0.45f, reverbMix = 0.25f)
                    }
                }
            ) {
                PrecisionSlider(
                    label = "Room Size",
                    value = dsp.reverbRoomSize * 100f,
                    minValue = 0f,
                    maxValue = 100f,
                    defaultValue = 55f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(reverbRoomSize = v / 100f) } }
                )
                PrecisionSlider(
                    label = "Damping",
                    value = dsp.reverbDamping * 100f,
                    minValue = 0f,
                    maxValue = 100f,
                    defaultValue = 45f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(reverbDamping = v / 100f) } }
                )
                PrecisionSlider(
                    label = "Wet Mix",
                    value = dsp.reverbMix * 100f,
                    minValue = 0f,
                    maxValue = 100f,
                    defaultValue = 25f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(reverbMix = v / 100f) } }
                )
            }
        }

        // Echo / Delay with BPM Sync
        item {
            EffectModuleCard(
                title = "Echo / Stereo Delay",
                enabled = dsp.echoEnabled,
                onToggle = { en -> viewModel.updateDsp { it.copy(echoEnabled = en) } },
                onReset = {
                    viewModel.updateDsp {
                        it.copy(echoEnabled = false, echoDelayMs = 280f, echoFeedback = 0.35f, echoMix = 0.30f, echoBpmSync = false)
                    }
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Sync to Track BPM", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = dsp.echoBpmSync,
                        onCheckedChange = { sync -> viewModel.updateDsp { it.copy(echoBpmSync = sync) } },
                        modifier = Modifier.testTag("echo_bpm_sync_switch")
                    )
                }
                if (dsp.echoBpmSync) {
                    val divs = listOf("1/2", "1/4", "1/8.", "1/8", "1/16")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        divs.forEachIndexed { idx, label ->
                            FilterChip(
                                selected = dsp.echoSyncDivision == idx,
                                onClick = { viewModel.updateDsp { it.copy(echoSyncDivision = idx) } },
                                label = { Text(label) }
                            )
                        }
                    }
                } else {
                    PrecisionSlider(
                        label = "Delay Time",
                        value = dsp.echoDelayMs,
                        minValue = 20f,
                        maxValue = 1500f,
                        defaultValue = 280f,
                        step = 10f,
                        decimals = 0,
                        unitSuffix = " ms",
                        pressHoldRepeat = settings.pressHoldRepeat,
                        onValueChange = { v -> viewModel.updateDsp { it.copy(echoDelayMs = v) } }
                    )
                }
                PrecisionSlider(
                    label = "Feedback",
                    value = dsp.echoFeedback * 100f,
                    minValue = 0f,
                    maxValue = 90f,
                    defaultValue = 35f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(echoFeedback = v / 100f) } }
                )
                PrecisionSlider(
                    label = "Echo Mix",
                    value = dsp.echoMix * 100f,
                    minValue = 0f,
                    maxValue = 100f,
                    defaultValue = 30f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(echoMix = v / 100f) } }
                )
            }
        }

        // Flanger with BPM Sync
        item {
            EffectModuleCard(
                title = "Flanger",
                enabled = dsp.flangerEnabled,
                onToggle = { en -> viewModel.updateDsp { it.copy(flangerEnabled = en) } },
                onReset = {
                    viewModel.updateDsp {
                        it.copy(flangerEnabled = false, flangerRateHz = 0.4f, flangerDepth = 0.6f, flangerFeedback = 0.35f, flangerMix = 0.45f, flangerBpmSync = false)
                    }
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Sync LFO to BPM", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = dsp.flangerBpmSync,
                        onCheckedChange = { sync -> viewModel.updateDsp { it.copy(flangerBpmSync = sync) } }
                    )
                }
                if (!dsp.flangerBpmSync) {
                    PrecisionSlider(
                        label = "LFO Rate",
                        value = dsp.flangerRateHz,
                        minValue = 0.05f,
                        maxValue = 5.0f,
                        defaultValue = 0.4f,
                        step = 0.05f,
                        decimals = 2,
                        unitSuffix = " Hz",
                        pressHoldRepeat = settings.pressHoldRepeat,
                        onValueChange = { v -> viewModel.updateDsp { it.copy(flangerRateHz = v) } }
                    )
                }
                PrecisionSlider(
                    label = "Sweep Depth",
                    value = dsp.flangerDepth * 100f,
                    minValue = 0f,
                    maxValue = 100f,
                    defaultValue = 60f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(flangerDepth = v / 100f) } }
                )
                PrecisionSlider(
                    label = "Feedback",
                    value = dsp.flangerFeedback * 100f,
                    minValue = 0f,
                    maxValue = 90f,
                    defaultValue = 35f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(flangerFeedback = v / 100f) } }
                )
                PrecisionSlider(
                    label = "Flanger Mix",
                    value = dsp.flangerMix * 100f,
                    minValue = 0f,
                    maxValue = 100f,
                    defaultValue = 45f,
                    step = 5f,
                    decimals = 0,
                    unitSuffix = "%",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(flangerMix = v / 100f) } }
                )
            }
        }

        // Compressor
        item {
            EffectModuleCard(
                title = "Dynamics Compressor",
                enabled = dsp.compressorEnabled,
                onToggle = { en -> viewModel.updateDsp { it.copy(compressorEnabled = en) } },
                onReset = {
                    viewModel.updateDsp {
                        it.copy(compressorEnabled = false, compThresholdDb = -18f, compRatio = 4f, compAttackMs = 10f, compReleaseMs = 120f, compMakeupDb = 3f)
                    }
                }
            ) {
                PrecisionSlider(
                    label = "Threshold",
                    value = dsp.compThresholdDb,
                    minValue = -40f,
                    maxValue = 0f,
                    defaultValue = -18f,
                    step = 1f,
                    decimals = 0,
                    unitSuffix = " dB",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(compThresholdDb = v) } }
                )
                PrecisionSlider(
                    label = "Ratio",
                    value = dsp.compRatio,
                    minValue = 1f,
                    maxValue = 20f,
                    defaultValue = 4f,
                    step = 0.5f,
                    decimals = 1,
                    unitSuffix = ":1",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(compRatio = v) } }
                )
                PrecisionSlider(
                    label = "Makeup Gain",
                    value = dsp.compMakeupDb,
                    minValue = 0f,
                    maxValue = 24f,
                    defaultValue = 3f,
                    step = 0.5f,
                    unitSuffix = " dB",
                    showPlusSign = true,
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(compMakeupDb = v) } }
                )
            }
        }

        // Limiter
        item {
            EffectModuleCard(
                title = "Brickwall Limiter",
                enabled = dsp.limiterEnabled,
                onToggle = { en -> viewModel.updateDsp { it.copy(limiterEnabled = en) } },
                onReset = { viewModel.updateDsp { it.copy(limiterEnabled = true, limiterCeilingDb = -0.3f) } }
            ) {
                PrecisionSlider(
                    label = "Output Ceiling",
                    value = dsp.limiterCeilingDb,
                    minValue = -12f,
                    maxValue = 0f,
                    defaultValue = -0.3f,
                    step = 0.1f,
                    decimals = 1,
                    unitSuffix = " dB",
                    pressHoldRepeat = settings.pressHoldRepeat,
                    onValueChange = { v -> viewModel.updateDsp { it.copy(limiterCeilingDb = v) } }
                )
            }
        }
    }

    if (showSaveEqDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveEqDialog = false },
            title = { Text("Save Preset") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveCustomPreset(presetName)
                    showSaveEqDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveEqDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun EffectModuleCard(
    title: String,
    enabled: Boolean,
    showSwitch: Boolean = true,
    onToggle: (Boolean) -> Unit,
    onReset: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onReset, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset $title", modifier = Modifier.size(18.dp))
                    }
                    if (showSwitch) {
                        Switch(checked = enabled, onCheckedChange = onToggle)
                    }
                }
            }
            content()
        }
    }
}
