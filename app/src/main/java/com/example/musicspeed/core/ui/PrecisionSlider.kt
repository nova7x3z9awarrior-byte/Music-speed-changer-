package com.example.musicspeed.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.round

/**
 * Reusable synchronized precision audio control:
 * [ - ]  [=====●=====]  [ + ]
 *      [ Exact Value ]  [Reset]
 * Supports continuous drag, synchronized +/- buttons, press-and-hold auto-repeat,
 * manual keyboard entry dialog, clamping, and optional snapping.
 */
@Composable
fun PrecisionSlider(
    label: String,
    value: Float,
    minValue: Float,
    maxValue: Float,
    defaultValue: Float,
    step: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    unitSuffix: String = "",
    decimals: Int = 1,
    showPlusSign: Boolean = false,
    snapToStep: Boolean = false,
    pressHoldRepeat: Boolean = true,
    enabled: Boolean = true,
    testTagPrefix: String = label.lowercase().replace(Regex("[^a-z0-9]"), "_"),
    valueFormatter: ((Float) -> String)? = null
) {
    var showManualDialog by remember { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val scope = rememberCoroutineScope()

    fun clampAndSnap(raw: Float, forceSnap: Boolean): Float {
        val clamped = raw.coerceIn(minValue, maxValue)
        return if (forceSnap && step > 0f) {
            val snapped = round(clamped / step) * step
            snapped.coerceIn(minValue, maxValue)
        } else {
            clamped
        }
    }

    val formattedValue = remember(value, unitSuffix, decimals, showPlusSign, valueFormatter) {
        if (valueFormatter != null) {
            valueFormatter(value)
        } else {
            val numText = if (decimals <= 0) {
                round(value).toInt().toString()
            } else {
                String.format("%.${decimals}f", value)
            }
            val sign = if (showPlusSign && value > 0.0001f) "+" else ""
            "$sign$numText$unitSuffix"
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    onClick = { if (enabled) showManualDialog = true },
                    enabled = enabled,
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 32.dp)
                        .testTag("${testTagPrefix}_value_chip")
                ) {
                    Text(
                        text = formattedValue,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                IconButton(
                    onClick = { latestOnChange(defaultValue.coerceIn(minValue, maxValue)) },
                    enabled = enabled,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("${testTagPrefix}_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset $label",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RepeatStepButton(
                isIncrement = false,
                enabled = enabled && value > minValue + 0.0001f,
                pressHoldRepeat = pressHoldRepeat,
                contentDescription = "Decrease $label",
                testTag = "${testTagPrefix}_minus_button",
                onStep = {
                    val next = (latestValue - step).coerceIn(minValue, maxValue)
                    latestOnChange(next)
                },
                scope = scope
            )

            Slider(
                value = value.coerceIn(minValue, maxValue),
                onValueChange = { raw ->
                    latestOnChange(clampAndSnap(raw, snapToStep))
                },
                valueRange = minValue..maxValue,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .testTag("${testTagPrefix}_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
            )

            RepeatStepButton(
                isIncrement = true,
                enabled = enabled && value < maxValue - 0.0001f,
                pressHoldRepeat = pressHoldRepeat,
                contentDescription = "Increase $label",
                testTag = "${testTagPrefix}_plus_button",
                onStep = {
                    val next = (latestValue + step).coerceIn(minValue, maxValue)
                    latestOnChange(next)
                },
                scope = scope
            )
        }
    }

    if (showManualDialog) {
        ManualNumberEntryDialog(
            title = label,
            currentValue = value,
            minValue = minValue,
            maxValue = maxValue,
            unitSuffix = unitSuffix,
            decimals = decimals,
            onDismiss = { showManualDialog = false },
            onConfirm = { entered ->
                latestOnChange(entered.coerceIn(minValue, maxValue))
                showManualDialog = false
            }
        )
    }
}

@Composable
private fun RepeatStepButton(
    isIncrement: Boolean,
    enabled: Boolean,
    pressHoldRepeat: Boolean,
    contentDescription: String,
    testTag: String,
    onStep: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val currentOnStep by rememberUpdatedState(onStep)
    val currentEnabled by rememberUpdatedState(enabled)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
            .pointerInput(pressHoldRepeat) {
                detectTapGestures(
                    onTap = {
                        if (currentEnabled) currentOnStep()
                    },
                    onLongPress = {
                        if (pressHoldRepeat && currentEnabled) {
                            scope.launch {
                                var interval = 130L
                                var count = 0
                                while (currentEnabled) {
                                    currentOnStep()
                                    delay(interval)
                                    count++
                                    if (count > 8) interval = 65L
                                    if (count > 35) break
                                }
                            }
                        }
                    }
                )
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (isIncrement) Icons.Rounded.Add else Icons.Rounded.Remove,
                contentDescription = contentDescription,
                tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ManualNumberEntryDialog(
    title: String,
    currentValue: Float,
    minValue: Float,
    maxValue: Float,
    unitSuffix: String,
    decimals: Int,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit
) {
    var text by remember {
        val initStr = if (decimals <= 0) round(currentValue).toInt().toString()
        else String.format("%.${decimals}f", currentValue)
        mutableStateOf(initStr)
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val parsed = text.trim().toFloatOrNull()
        if (parsed == null) {
            errorMsg = "Enter a valid number"
            return
        }
        onConfirm(parsed.coerceIn(minValue, maxValue))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set $title", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Range: $minValue to $maxValue $unitSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        errorMsg = null
                    },
                    singleLine = true,
                    isError = errorMsg != null,
                    suffix = if (unitSuffix.isNotBlank()) {
                        { Text(unitSuffix) }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        textAlign = TextAlign.Start
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_entry_input")
                )
                errorMsg?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { submit() },
                modifier = Modifier.testTag("manual_entry_confirm")
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
