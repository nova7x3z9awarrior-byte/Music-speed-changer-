package com.example.musicspeed.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SortOrder {
    TITLE_ASC,
    ARTIST_ASC,
    ALBUM_ASC,
    DURATION_DESC,
    RECENTLY_ADDED
}

@Serializable
enum class RepeatMode {
    OFF,
    ONE,
    ALL
}

@Serializable
enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

@Serializable
enum class AccentPalette {
    CYAN,
    VIOLET,
    AMBER,
    EMERALD,
    ROSE
}

@Serializable
enum class LayoutDensity {
    COMPACT,
    STANDARD,
    LARGE
}

@Serializable
enum class EditorLayoutPreset(val displayName: String) {
    PITCH_TEMPO("Pitch & Tempo"),
    KEY_BPM("Key & BPM"),
    TRACK_ISOLATION("Track Isolation"),
    MARKERS("Markers & Loop"),
    EQUALIZER("Equalizer"),
    EFFECTS("Effects Studio"),
    ARTWORK("Artwork Focus"),
    CUSTOM("Custom")
}

@Serializable
enum class ExportFormat(val extension: String, val mimeType: String, val displayName: String) {
    WAV("wav", "audio/wav", "WAV (Lossless PCM)"),
    M4A("m4a", "audio/mp4", "AAC (.m4a)"),
    FLAC("flac", "audio/flac", "FLAC (Lossless)"),
    OGG("ogg", "audio/ogg", "OGG / Opus"),
    MP3("mp3", "audio/mpeg", "MP3")
}

@Serializable
enum class ExportRegion {
    FULL_TRACK,
    AB_LOOP,
    SELECTION
}

@Serializable
enum class MetronomeSound(val id: Int, val label: String) {
    WOODBLOCK(0, "Woodblock"),
    DIGITAL_BEEP(1, "Digital"),
    RIMSHOT(2, "Rimshot"),
    HIHAT(3, "Hi-Hat")
}

@Serializable
data class EditorComponentVisibility(
    val artwork: Boolean = true,
    val tempoRate: Boolean = true,
    val bpm: Boolean = true,
    val pitchFormant: Boolean = true,
    val musicalKey: Boolean = true,
    val trackIsolation: Boolean = false,
    val abLoop: Boolean = true,
    val markers: Boolean = true,
    val preamp: Boolean = false,
    val balance: Boolean = false,
    val equalizer: Boolean = false,
    val compressor: Boolean = false,
    val limiter: Boolean = false,
    val vocalReducer: Boolean = false,
    val flanger: Boolean = false,
    val echo: Boolean = false,
    val reverb: Boolean = false,
    val mono: Boolean = false,
    val invertStereo: Boolean = false,
    val metronome: Boolean = false
)

@Serializable
data class AudioProcessingState(
    val tempoPercent: Float = 100f,
    val pitchSemitones: Float = 0f,
    val linkTempoPitch: Boolean = false,
    val formantEnabled: Boolean = false,
    val formantAuto: Boolean = true,
    val manualFormantSemitones: Float = 0f,
    val reverse: Boolean = false,

    val eqEnabled: Boolean = false,
    val eqPreampDb: Float = 0f,
    val eqBandsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),

    val preampDb: Float = 0f,
    val stereoBalance: Float = 0f,
    val monoOutput: Boolean = false,
    val stereoInvert: Boolean = false,

    val vocalReducerEnabled: Boolean = false,
    val vocalReducerStrength: Float = 0.8f,

    val flangerEnabled: Boolean = false,
    val flangerRateHz: Float = 0.4f,
    val flangerDepth: Float = 0.6f,
    val flangerFeedback: Float = 0.35f,
    val flangerMix: Float = 0.45f,
    val flangerBpmSync: Boolean = false,

    val echoEnabled: Boolean = false,
    val echoDelayMs: Float = 280f,
    val echoFeedback: Float = 0.35f,
    val echoMix: Float = 0.30f,
    val echoBpmSync: Boolean = false,
    val echoSyncDivision: Int = 1,

    val reverbEnabled: Boolean = false,
    val reverbRoomSize: Float = 0.55f,
    val reverbDamping: Float = 0.45f,
    val reverbMix: Float = 0.25f,

    val compressorEnabled: Boolean = false,
    val compThresholdDb: Float = -18f,
    val compRatio: Float = 4f,
    val compAttackMs: Float = 10f,
    val compReleaseMs: Float = 120f,
    val compMakeupDb: Float = 3f,

    val limiterEnabled: Boolean = true,
    val limiterCeilingDb: Float = -0.3f
)

@Serializable
data class StemChannelState(
    val index: Int,
    val name: String,
    val enabled: Boolean = true,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val volume: Float = 1.0f,
    val filePath: String = ""
)

@Serializable
data class MetronomeState(
    val enabled: Boolean = false,
    val bpm: Float = 120f,
    val syncWithTrack: Boolean = true,
    val volume: Float = 0.7f,
    val beatsPerBar: Int = 4,
    val sound: MetronomeSound = MetronomeSound.WOODBLOCK,
    val countInBars: Int = 0,
    val activeDuringLoopOnly: Boolean = false,
    val currentBeatIndex: Int = 0
)

@Serializable
data class LoopState(
    val enabled: Boolean = false,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val snapToBeats: Boolean = false
)

object MusicalKeyUtils {
    private val NOTE_NAMES = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

    fun formatKey(keyIndex: Int, isMinor: Boolean, pitchSemitones: Float = 0f): String {
        if (keyIndex !in 0..11) return "Unknown"
        val shift = kotlin.math.round(pitchSemitones).toInt()
        val shifted = ((keyIndex + shift) % 12 + 12) % 12
        val suffix = if (isMinor) "m" else " maj"
        return "${NOTE_NAMES[shifted]}$suffix"
    }
}
