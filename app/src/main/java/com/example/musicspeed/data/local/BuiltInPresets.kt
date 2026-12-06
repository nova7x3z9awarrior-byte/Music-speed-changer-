package com.example.musicspeed.data.local

import com.example.musicspeed.data.local.entity.AudioPresetEntity
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.domain.model.EditorComponentVisibility
import com.example.musicspeed.domain.model.EditorLayoutPreset
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object BuiltInPresets {
    private val json = Json { encodeDefaults = true }

    fun createBuiltInPresets(): List<AudioPresetEntity> {
        val entries = listOf(
            "preset_slow_music" to ("Slow Music" to AudioProcessingState(
                tempoPercent = 80f,
                pitchSemitones = 0f
            )),
            "preset_nightcore" to ("Nightcore" to AudioProcessingState(
                tempoPercent = 125f,
                pitchSemitones = 3.0f,
                linkTempoPitch = true,
                eqEnabled = true,
                eqBandsDb = listOf(2f, 1f, 0f, 0f, 1f, 2f, 3f, 3f)
            )),
            "preset_fast_playback" to ("Fast Playback" to AudioProcessingState(
                tempoPercent = 150f,
                pitchSemitones = 0f
            )),
            "preset_slowed_reverb" to ("Slowed + Reverb" to AudioProcessingState(
                tempoPercent = 82f,
                pitchSemitones = -2.0f,
                reverbEnabled = true,
                reverbRoomSize = 0.72f,
                reverbDamping = 0.50f,
                reverbMix = 0.36f
            )),
            "preset_vocal_practice" to ("Vocal Practice" to AudioProcessingState(
                tempoPercent = 85f,
                formantEnabled = true,
                formantAuto = true,
                eqEnabled = true,
                eqBandsDb = listOf(-2f, -1f, 1f, 2f, 3f, 3f, 2f, 0f)
            )),
            "preset_instrument_practice" to ("Instrument Practice" to AudioProcessingState(
                tempoPercent = 75f,
                vocalReducerEnabled = true,
                vocalReducerStrength = 0.75f,
                eqEnabled = true,
                eqBandsDb = listOf(0f, 1f, 2f, 2f, 1f, 2f, 2f, 1f)
            )),
            "preset_bass_practice" to ("Bass Practice" to AudioProcessingState(
                tempoPercent = 80f,
                eqEnabled = true,
                eqBandsDb = listOf(6f, 5f, 2f, 0f, -1f, -2f, -2f, -3f)
            )),
            "preset_karaoke" to ("Karaoke" to AudioProcessingState(
                tempoPercent = 100f,
                vocalReducerEnabled = true,
                vocalReducerStrength = 0.92f,
                reverbEnabled = true,
                reverbRoomSize = 0.45f,
                reverbMix = 0.18f
            )),
            "preset_podcast" to ("Podcast" to AudioProcessingState(
                tempoPercent = 135f,
                compressorEnabled = true,
                compThresholdDb = -20f,
                compRatio = 3.5f,
                compMakeupDb = 4f,
                eqEnabled = true,
                eqBandsDb = listOf(-4f, -2f, 1f, 3f, 4f, 3f, 1f, 0f)
            )),
            "preset_audiobook" to ("Audiobook" to AudioProcessingState(
                tempoPercent = 150f,
                compressorEnabled = true,
                compThresholdDb = -22f,
                compRatio = 3.0f,
                compMakeupDb = 3f,
                eqEnabled = true,
                eqBandsDb = listOf(-3f, -1f, 1f, 3f, 3f, 2f, 1f, 0f)
            ))
        )

        return entries.map { (id, pair) ->
            AudioPresetEntity(
                id = id,
                name = pair.first,
                isBuiltIn = true,
                stateJson = json.encodeToString(pair.second)
            )
        }
    }

    fun visibilityForPreset(preset: EditorLayoutPreset, custom: EditorComponentVisibility): EditorComponentVisibility {
        return when (preset) {
            EditorLayoutPreset.PITCH_TEMPO -> EditorComponentVisibility(
                artwork = true, tempoRate = true, pitchFormant = true, bpm = true,
                musicalKey = true, abLoop = true, markers = true
            )
            EditorLayoutPreset.KEY_BPM -> EditorComponentVisibility(
                artwork = false, tempoRate = true, pitchFormant = true, bpm = true,
                musicalKey = true, metronome = true, abLoop = true
            )
            EditorLayoutPreset.TRACK_ISOLATION -> EditorComponentVisibility(
                artwork = false, trackIsolation = true, tempoRate = true, abLoop = true, vocalReducer = true
            )
            EditorLayoutPreset.MARKERS -> EditorComponentVisibility(
                artwork = false, abLoop = true, markers = true, tempoRate = true, metronome = true
            )
            EditorLayoutPreset.EQUALIZER -> EditorComponentVisibility(
                artwork = false, equalizer = true, preamp = true, balance = true, limiter = true
            )
            EditorLayoutPreset.EFFECTS -> EditorComponentVisibility(
                artwork = false, preamp = true, balance = true, reverb = true, echo = true,
                flanger = true, compressor = true, limiter = true, vocalReducer = true,
                mono = true, invertStereo = true
            )
            EditorLayoutPreset.ARTWORK -> EditorComponentVisibility(
                artwork = true, tempoRate = true, pitchFormant = true
            )
            EditorLayoutPreset.CUSTOM -> custom
        }
    }
}
