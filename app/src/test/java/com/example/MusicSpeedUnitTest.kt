package com.example

import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.data.local.BuiltInPresets
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.domain.model.EditorComponentVisibility
import com.example.musicspeed.domain.model.EditorLayoutPreset
import com.example.musicspeed.domain.model.MusicalKeyUtils
import com.example.musicspeed.playback.AudioDecoder
import com.example.musicspeed.playback.AudioExporter
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.sin

class MusicSpeedUnitTest {

    @Test
    fun `musical key transposition covers all semitones`() {
        assertEquals("C maj", MusicalKeyUtils.formatKey(0, isMinor = false, pitchSemitones = 0f))
        assertEquals("D maj", MusicalKeyUtils.formatKey(0, isMinor = false, pitchSemitones = 2f))
        assertEquals("C maj", MusicalKeyUtils.formatKey(0, isMinor = false, pitchSemitones = 12f))
        assertEquals("C maj", MusicalKeyUtils.formatKey(0, isMinor = false, pitchSemitones = -24f))
        assertEquals("Am", MusicalKeyUtils.formatKey(9, isMinor = true, pitchSemitones = 0f))
        assertEquals("Abm", MusicalKeyUtils.formatKey(9, isMinor = true, pitchSemitones = -1f))
        assertEquals("Unknown", MusicalKeyUtils.formatKey(-1, isMinor = false, pitchSemitones = 0f))
    }

    @Test
    fun `built-in presets include all 10 studio presets`() {
        val presets = BuiltInPresets.createBuiltInPresets()
        assertEquals(10, presets.size)
        val names = presets.map { it.name }.toSet()
        assertTrue("Slow Music" in names)
        assertTrue("Nightcore" in names)
        assertTrue("Slowed + Reverb" in names)
        assertTrue("Vocal Practice" in names)
        assertTrue("Karaoke" in names)
        assertTrue("Podcast" in names)
        assertTrue("Audiobook" in names)
    }

    @Test
    fun `editor layout presets map component visibility correctly`() {
        val custom = EditorComponentVisibility(reverb = true, echo = true, metronome = true)
        val pitchTempo = BuiltInPresets.visibilityForPreset(EditorLayoutPreset.PITCH_TEMPO, custom)
        assertTrue(pitchTempo.tempoRate)
        assertTrue(pitchTempo.pitchFormant)
        assertFalse(pitchTempo.reverb)

        val effects = BuiltInPresets.visibilityForPreset(EditorLayoutPreset.EFFECTS, custom)
        assertTrue(effects.reverb)
        assertTrue(effects.echo)
        assertTrue(effects.flanger)
        assertTrue(effects.compressor)
        assertTrue(effects.limiter)

        val appliedCustom = BuiltInPresets.visibilityForPreset(EditorLayoutPreset.CUSTOM, custom)
        assertEquals(custom, appliedCustom)
    }

    @Test
    fun `waveform peak extraction produces accurate normalized bars`() {
        val frames = 4410
        val pcm = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = (0.75 * sin(2.0 * Math.PI * 440.0 * i / 44100.0)).toFloat()
            pcm[i * 2] = s
            pcm[i * 2 + 1] = s
        }
        val peaks = AudioDecoder.computeWaveformPeaks(pcm, frames, 100)
        assertEquals(100, peaks.size)
        assertTrue(peaks.all { it in 0f..1f })
        assertTrue(peaks.maxOrNull()!! > 0.6f)
    }

    @Test
    fun `wav exporter writes valid RIFF WAVE header and PCM data`() {
        val tempFile = File.createTempFile("ms_test_", ".wav")
        try {
            val pcm = FloatArray(4410 * 2) { 0.25f }
            AudioExporter.writeWavFile(tempFile, pcm, 44100, bitDepth = 16)
            val bytes = tempFile.readBytes()
            assertEquals("RIFF", String(bytes.copyOfRange(0, 4)))
            assertEquals("WAVE", String(bytes.copyOfRange(8, 12)))
            assertEquals(44 + pcm.size * 2, bytes.size)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `format utils formats timecodes and file sizes`() {
        assertEquals("00:00", FormatUtils.formatTimeMs(0L))
        assertEquals("01:05", FormatUtils.formatTimeMs(65_000L))
        assertEquals("01:05.3", FormatUtils.formatTimePreciseMs(65_340L))
        assertEquals("2.0 MB", FormatUtils.formatFileSize(2L * 1024L * 1024L))
    }
}
