package com.example.musicspeed.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.musicspeed.data.local.entity.MarkerEntity
import com.example.musicspeed.domain.model.LoopState
import com.example.ui.theme.AccentAmber
import com.example.ui.theme.AccentEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive hardware-accelerated Canvas waveform editor supporting:
 * - Cached peak bars (zero audio decoding on scroll/zoom)
 * - Tap-to-seek and horizontal drag-to-seek / pan
 * - Zoom in / Zoom out / Fit to screen
 * - A-B loop region shading & A/B markers
 * - Beat grid lines (when BPM detected)
 * - Track bookmark marker pins
 */
@Composable
fun WaveformEditorPanel(
    peaks: FloatArray,
    durationMs: Long,
    positionMs: Long,
    loopState: LoopState,
    selectionStartMs: Long,
    selectionEndMs: Long,
    markers: List<MarkerEntity>,
    bpm: Float,
    beatOffsetSec: Float,
    waveformHeight: Dp,
    onSeekMs: (Long) -> Unit,
    onUpdateLoopA: (Long) -> Unit,
    onUpdateLoopB: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var zoomFactor by remember { mutableFloatStateOf(1f) }
    var scrollFraction by remember { mutableFloatStateOf(0f) } // 0f .. (1f - 1f/zoomFactor)
    var dragMode by remember { mutableStateOf("SEEK") } // SEEK or PAN

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = MaterialTheme.colorScheme.outline

    val visibleSpanFraction = (1f / zoomFactor).coerceIn(0.05f, 1f)
    val maxScroll = (1f - visibleSpanFraction).coerceAtLeast(0f)
    val clampedScroll = scrollFraction.coerceIn(0f, maxScroll)

    // Keep playhead in view when zoomed and playing
    LaunchedEffect(positionMs, zoomFactor) {
        if (zoomFactor > 1.01f && durationMs > 0 && dragMode == "SEEK") {
            val posFrac = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            if (posFrac < clampedScroll || posFrac > clampedScroll + visibleSpanFraction) {
                scrollFraction = (posFrac - visibleSpanFraction * 0.25f).coerceIn(0f, maxScroll)
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Toolbar: Zoom + Drag Mode + Fit
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = dragMode == "SEEK",
                    onClick = { dragMode = "SEEK" },
                    label = { Text("Seek", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("waveform_mode_seek")
                )
                FilterChip(
                    selected = dragMode == "PAN",
                    onClick = { dragMode = "PAN" },
                    label = { Text("Scroll", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("waveform_mode_pan")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = String.format("%.1fx", zoomFactor),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = onSurfaceVariant,
                    modifier = Modifier.padding(end = 4.dp)
                )
                IconButton(
                    onClick = { zoomFactor = (zoomFactor / 1.5f).coerceAtLeast(1f) },
                    modifier = Modifier.size(36.dp).testTag("waveform_zoom_out")
                ) {
                    Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out waveform", modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = { zoomFactor = (zoomFactor * 1.5f).coerceAtMost(16f) },
                    modifier = Modifier.size(36.dp).testTag("waveform_zoom_in")
                ) {
                    Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in waveform", modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        zoomFactor = 1f
                        scrollFraction = 0f
                    },
                    modifier = Modifier.size(36.dp).testTag("waveform_fit_screen")
                ) {
                    Icon(Icons.Rounded.FitScreen, contentDescription = "Fit waveform to screen", modifier = Modifier.size(18.dp))
                }
            }
        }

        // Main Waveform Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(waveformHeight)
                .clip(RoundedCornerShape(14.dp))
                .background(surfaceVariant)
                .testTag("waveform_canvas")
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(durationMs, zoomFactor, clampedScroll) {
                        detectTapGestures { offset ->
                            if (durationMs > 0 && size.width > 0) {
                                val tapFrac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val globalFrac = clampedScroll + tapFrac * visibleSpanFraction
                                val targetMs = (globalFrac * durationMs).toLong().coerceIn(0L, durationMs)
                                onSeekMs(targetMs)
                            }
                        }
                    }
                    .pointerInput(durationMs, zoomFactor, dragMode) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            if (size.width <= 0 || durationMs <= 0) return@detectHorizontalDragGestures
                            val deltaFrac = dragAmount / size.width.toFloat()
                            if (dragMode == "PAN" && zoomFactor > 1.01f) {
                                scrollFraction = (scrollFraction - deltaFrac * visibleSpanFraction)
                                    .coerceIn(0f, (1f - 1f / zoomFactor).coerceAtLeast(0f))
                            } else {
                                val posFrac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val globalFrac = (clampedScroll + posFrac * visibleSpanFraction).coerceIn(0f, 1f)
                                onSeekMs((globalFrac * durationMs).toLong())
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                val centerY = h / 2f

                fun msToX(ms: Long): Float {
                    if (durationMs <= 0L) return 0f
                    val f = ms.toFloat() / durationMs.toFloat()
                    return ((f - clampedScroll) / visibleSpanFraction) * w
                }

                // 1. Selection region background
                if (durationMs > 0L && selectionEndMs > selectionStartMs &&
                    (selectionStartMs > 0L || selectionEndMs < durationMs)
                ) {
                    val sx1 = msToX(selectionStartMs).coerceIn(0f, w)
                    val sx2 = msToX(selectionEndMs).coerceIn(0f, w)
                    if (sx2 > sx1) {
                        drawRect(
                            color = Color.White.copy(alpha = 0.06f),
                            topLeft = Offset(sx1, 0f),
                            size = Size(sx2 - sx1, h)
                        )
                    }
                }

                // 2. A-B Loop region overlay
                if (durationMs > 0L && loopState.endMs > loopState.startMs) {
                    val ax = msToX(loopState.startMs)
                    val bx = msToX(loopState.endMs)
                    val drawLeft = max(0f, ax)
                    val drawRight = min(w, bx)
                    if (drawRight > drawLeft) {
                        drawRect(
                            color = (if (loopState.enabled) AccentEmerald else onSurfaceVariant).copy(alpha = 0.16f),
                            topLeft = Offset(drawLeft, 0f),
                            size = Size(drawRight - drawLeft, h)
                        )
                    }
                    if (ax in 0f..w) {
                        drawLine(AccentEmerald, Offset(ax, 0f), Offset(ax, h), strokeWidth = 3f)
                    }
                    if (bx in 0f..w) {
                        drawLine(AccentEmerald, Offset(bx, 0f), Offset(bx, h), strokeWidth = 3f)
                    }
                }

                // 3. Beat grid vertical lines
                if (bpm > 20f && durationMs > 0L) {
                    val beatMs = 60000.0 / bpm
                    val startTimeMs = clampedScroll * durationMs
                    val endTimeMs = (clampedScroll + visibleSpanFraction) * durationMs
                    val firstBeatIdx = max(0, ((startTimeMs - beatOffsetSec * 1000.0) / beatMs).toInt())
                    var bIdx = firstBeatIdx
                    var guard = 0
                    while (guard < 120) {
                        val tMs = (beatOffsetSec * 1000.0 + bIdx * beatMs).toLong()
                        if (tMs > endTimeMs) break
                        val bx = msToX(tMs)
                        if (bx in 0f..w) {
                            drawLine(
                                color = outlineColor.copy(alpha = if (bIdx % 4 == 0) 0.55f else 0.25f),
                                start = Offset(bx, 0f),
                                end = Offset(bx, h),
                                strokeWidth = if (bIdx % 4 == 0) 2f else 1f
                            )
                        }
                        bIdx++
                        guard++
                    }
                }

                // 4. Center baseline
                drawLine(
                    color = outlineColor.copy(alpha = 0.5f),
                    start = Offset(0f, centerY),
                    end = Offset(w, centerY),
                    strokeWidth = 1f
                )

                // 5. Waveform amplitude bars
                if (peaks.isNotEmpty()) {
                    val startPeak = (clampedScroll * peaks.size).toInt().coerceIn(0, peaks.lastIndex)
                    val endPeak = ((clampedScroll + visibleSpanFraction) * peaks.size).toInt().coerceIn(startPeak + 1, peaks.size)
                    val visibleCount = max(1, endPeak - startPeak)
                    val barStep = w / visibleCount.toFloat()
                    val barWidth = max(1.5f, barStep * 0.68f)
                    val playedFrac = if (durationMs > 0) positionMs.toFloat() / durationMs.toFloat() else 0f

                    for (i in 0 until visibleCount) {
                        val peakIdx = startPeak + i
                        val amp = peaks[peakIdx].coerceIn(0.03f, 1f)
                        val barH = amp * (h * 0.82f)
                        val x = i * barStep
                        val peakFrac = peakIdx.toFloat() / peaks.size.toFloat()
                        val barColor = if (peakFrac <= playedFrac) primaryColor else onSurfaceVariant.copy(alpha = 0.45f)
                        drawRect(
                            color = barColor,
                            topLeft = Offset(x, centerY - barH / 2f),
                            size = Size(barWidth, barH)
                        )
                    }
                }

                // 6. Markers pins
                markers.forEach { marker ->
                    val mx = msToX(marker.timestampMs)
                    if (mx in 0f..w) {
                        drawLine(
                            color = AccentAmber,
                            start = Offset(mx, 0f),
                            end = Offset(mx, h),
                            strokeWidth = 2.5f
                        )
                        val flag = Path().apply {
                            moveTo(mx, 0f)
                            lineTo(mx + 14f, 8f)
                            lineTo(mx, 16f)
                            close()
                        }
                        drawPath(flag, color = AccentAmber)
                    }
                }

                // 7. Playhead cursor
                if (durationMs > 0L) {
                    val px = msToX(positionMs)
                    if (px in 0f..w) {
                        drawLine(
                            color = Color.White,
                            start = Offset(px, 0f),
                            end = Offset(px, h),
                            strokeWidth = 3.5f
                        )
                        drawCircle(
                            color = primaryColor,
                            radius = 7f,
                            center = Offset(px, 9f)
                        )
                    }
                }
            }
        }
    }
}
