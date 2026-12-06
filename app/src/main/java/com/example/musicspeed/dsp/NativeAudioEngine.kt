package com.example.musicspeed.dsp

import android.util.Log

data class NativeAnalysisResult(
    val bpm: Float,
    val bpmConfidence: Float,
    val beatOffsetSeconds: Float,
    val keyIndex: Int,
    val isMinor: Boolean,
    val keyConfidence: Float,
    val a4TuningHz: Float
)

object NativeAudioEngine {
    private const val TAG = "NativeAudioEngine"

    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("musicspeed_dsp")
            isLoaded = true
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "Native library not loaded (expected in JVM unit tests): ${e.message}")
            isLoaded = false
        }
    }

    fun init(sampleRate: Int = 44100, framesPerBurst: Int = 0): Boolean {
        if (!isLoaded) return false
        return nativeInit(sampleRate, framesPerBurst)
    }

    fun close() {
        if (isLoaded) nativeClose()
    }

    fun loadTrackPcm(pcmStereo: FloatArray, numFrames: Int, sampleRate: Int) {
        if (isLoaded) nativeLoadTrackPcm(pcmStereo, numFrames, sampleRate)
    }

    fun clearTrack() {
        if (isLoaded) nativeClearTrack()
    }

    fun setStemModeEnabled(enabled: Boolean) {
        if (isLoaded) nativeSetStemModeEnabled(enabled)
    }

    fun loadStemPcm(stemIndex: Int, pcmStereo: FloatArray, numFrames: Int) {
        if (isLoaded) nativeLoadStemPcm(stemIndex, pcmStereo, numFrames)
    }

    fun clearStems() {
        if (isLoaded) nativeClearStems()
    }

    fun setStemState(stemIndex: Int, enabled: Boolean, muted: Boolean, solo: Boolean, volume: Float) {
        if (isLoaded) nativeSetStemState(stemIndex, enabled, muted, solo, volume)
    }

    fun play() {
        if (isLoaded) nativePlay()
    }

    fun pause() {
        if (isLoaded) nativePause()
    }

    fun stop() {
        if (isLoaded) nativeStop()
    }

    fun seekToMs(positionMs: Double) {
        if (isLoaded) nativeSeekToMs(positionMs)
    }

    fun isPlaying(): Boolean = isLoaded && nativeIsPlaying()

    fun getPositionMs(): Double = if (isLoaded) nativeGetPositionMs() else 0.0

    fun getDurationMs(): Double = if (isLoaded) nativeGetDurationMs() else 0.0

    fun consumeTrackFinished(): Boolean = isLoaded && nativeConsumeTrackFinished()

    fun setTimePitchParams(
        tempoPercent: Float,
        pitchSemitones: Float,
        linkTempoPitch: Boolean,
        formantEnabled: Boolean,
        formantAuto: Boolean,
        manualFormantSemitones: Float
    ) {
        if (isLoaded) {
            nativeSetTimePitchParams(
                tempoPercent,
                pitchSemitones,
                linkTempoPitch,
                formantEnabled,
                formantAuto,
                manualFormantSemitones
            )
        }
    }

    fun setReverse(reverse: Boolean) {
        if (isLoaded) nativeSetReverse(reverse)
    }

    fun setLoopParams(enabled: Boolean, startMs: Double, endMs: Double) {
        if (isLoaded) nativeSetLoopParams(enabled, startMs, endMs)
    }

    fun setEqParams(enabled: Boolean, preampDb: Float, bandGainsDb: FloatArray) {
        if (isLoaded) nativeSetEqParams(enabled, preampDb, bandGainsDb)
    }

    fun setEffectsParams(
        preampDb: Float,
        stereoBalance: Float,
        monoOutput: Boolean,
        stereoInvert: Boolean,
        vocalReducerEnabled: Boolean,
        vocalReducerStrength: Float,
        flangerEnabled: Boolean,
        flangerRateHz: Float,
        flangerDepth: Float,
        flangerFeedback: Float,
        flangerMix: Float,
        flangerBpmSync: Boolean,
        echoEnabled: Boolean,
        echoDelayMs: Float,
        echoFeedback: Float,
        echoMix: Float,
        echoBpmSync: Boolean,
        echoSyncDivision: Int,
        reverbEnabled: Boolean,
        reverbRoomSize: Float,
        reverbDamping: Float,
        reverbMix: Float,
        compressorEnabled: Boolean,
        compThresholdDb: Float,
        compRatio: Float,
        compAttackMs: Float,
        compReleaseMs: Float,
        compMakeupDb: Float,
        limiterEnabled: Boolean,
        limiterCeilingDb: Float,
        currentBpm: Float
    ) {
        if (isLoaded) {
            nativeSetEffectsParams(
                preampDb, stereoBalance, monoOutput, stereoInvert,
                vocalReducerEnabled, vocalReducerStrength,
                flangerEnabled, flangerRateHz, flangerDepth, flangerFeedback, flangerMix, flangerBpmSync,
                echoEnabled, echoDelayMs, echoFeedback, echoMix, echoBpmSync, echoSyncDivision,
                reverbEnabled, reverbRoomSize, reverbDamping, reverbMix,
                compressorEnabled, compThresholdDb, compRatio, compAttackMs, compReleaseMs, compMakeupDb,
                limiterEnabled, limiterCeilingDb, currentBpm
            )
        }
    }

    fun setMetronomeParams(
        enabled: Boolean,
        bpm: Float,
        volume: Float,
        beatsPerBar: Int,
        soundType: Int,
        countInBars: Int
    ) {
        if (isLoaded) nativeSetMetronomeParams(enabled, bpm, volume, beatsPerBar, soundType, countInBars)
    }

    fun triggerCountIn() {
        if (isLoaded) nativeTriggerCountIn()
    }

    fun getMetronomeBeatIndex(): Int = if (isLoaded) nativeGetMetronomeBeatIndex() else 0

    fun analyzeTrack(): NativeAnalysisResult {
        if (!isLoaded) {
            return NativeAnalysisResult(0f, 0f, 0f, -1, false, 0f, 440f)
        }
        val arr = nativeAnalyzeTrack()
        return NativeAnalysisResult(
            bpm = arr.getOrElse(0) { 0f },
            bpmConfidence = arr.getOrElse(1) { 0f },
            beatOffsetSeconds = arr.getOrElse(2) { 0f },
            keyIndex = arr.getOrElse(3) { -1f }.toInt(),
            isMinor = (arr.getOrElse(4) { 0f } > 0.5f),
            keyConfidence = arr.getOrElse(5) { 0f },
            a4TuningHz = arr.getOrElse(6) { 440f }
        )
    }

    fun renderOffline(startMs: Double, endMs: Double): FloatArray? {
        if (!isLoaded) return null
        return nativeRenderOffline(startMs, endMs)
    }

    private external fun nativeInit(sampleRate: Int, framesPerBurst: Int): Boolean
    private external fun nativeClose()
    private external fun nativeLoadTrackPcm(pcmStereo: FloatArray, numFrames: Int, sampleRate: Int)
    private external fun nativeClearTrack()
    private external fun nativeSetStemModeEnabled(enabled: Boolean)
    private external fun nativeLoadStemPcm(stemIndex: Int, pcmStereo: FloatArray, numFrames: Int)
    private external fun nativeClearStems()
    private external fun nativeSetStemState(stemIndex: Int, enabled: Boolean, muted: Boolean, solo: Boolean, volume: Float)
    private external fun nativePlay()
    private external fun nativePause()
    private external fun nativeStop()
    private external fun nativeSeekToMs(positionMs: Double)
    private external fun nativeIsPlaying(): Boolean
    private external fun nativeGetPositionMs(): Double
    private external fun nativeGetDurationMs(): Double
    private external fun nativeConsumeTrackFinished(): Boolean
    private external fun nativeSetTimePitchParams(
        tempoPercent: Float,
        pitchSemitones: Float,
        linkTempoPitch: Boolean,
        formantEnabled: Boolean,
        formantAuto: Boolean,
        manualFormantSemitones: Float
    )
    private external fun nativeSetReverse(reverse: Boolean)
    private external fun nativeSetLoopParams(enabled: Boolean, startMs: Double, endMs: Double)
    private external fun nativeSetEqParams(enabled: Boolean, preampDb: Float, bandGainsDb: FloatArray)
    private external fun nativeSetEffectsParams(
        preampDb: Float, stereoBalance: Float, monoOutput: Boolean, stereoInvert: Boolean,
        vocalReducerEnabled: Boolean, vocalReducerStrength: Float,
        flangerEnabled: Boolean, flangerRateHz: Float, flangerDepth: Float, flangerFeedback: Float, flangerMix: Float, flangerBpmSync: Boolean,
        echoEnabled: Boolean, echoDelayMs: Float, echoFeedback: Float, echoMix: Float, echoBpmSync: Boolean, echoSyncDivision: Int,
        reverbEnabled: Boolean, reverbRoomSize: Float, reverbDamping: Float, reverbMix: Float,
        compressorEnabled: Boolean, compThresholdDb: Float, compRatio: Float, compAttackMs: Float, compReleaseMs: Float, compMakeupDb: Float,
        limiterEnabled: Boolean, limiterCeilingDb: Float, currentBpm: Float
    )
    private external fun nativeSetMetronomeParams(
        enabled: Boolean, bpm: Float, volume: Float, beatsPerBar: Int, soundType: Int, countInBars: Int
    )
    private external fun nativeTriggerCountIn()
    private external fun nativeGetMetronomeBeatIndex(): Int
    private external fun nativeAnalyzeTrack(): FloatArray
    private external fun nativeRenderOffline(startMs: Double, endMs: Double): FloatArray?
}
