package com.example.musicspeed.playback

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import com.example.musicspeed.data.datastore.AppSettings
import com.example.musicspeed.data.datastore.SettingsRepository
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.data.repository.MusicRepository
import com.example.musicspeed.domain.model.*
import com.example.musicspeed.dsp.NativeAudioEngine
import com.example.musicspeed.service.MusicPlaybackService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

data class PlayerUiState(
    val currentTrack: TrackEntity? = null,
    val albumArt: Bitmap? = null,
    val isLoadingTrack: Boolean = false,
    val loadError: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,

    val dspState: AudioProcessingState = AudioProcessingState(),
    val loopState: LoopState = LoopState(),
    val metronomeState: MetronomeState = MetronomeState(),

    val waveformPeaks: FloatArray = FloatArray(0),
    val selectionStartMs: Long = 0L,
    val selectionEndMs: Long = 0L,

    val isAnalyzing: Boolean = false,
    val stemModeEnabled: Boolean = false,
    val stems: List<StemChannelState> = listOf(
        StemChannelState(0, "Vocals"),
        StemChannelState(1, "Drums"),
        StemChannelState(2, "Bass"),
        StemChannelState(3, "Other")
    ),
    val isSeparatingStems: Boolean = false,
    val stemSeparationProgress: Float = 0f,
    val stemSeparationMessage: String = ""
)

class PlaybackCoordinator(
    private val context: Context,
    private val repository: MusicRepository,
    private val settingsRepo: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var currentSettings: AppSettings = AppSettings()
    private var loadedPcm: DecodedAudio? = null
    private var loadJob: Job? = null
    private var positionTickerJob: Job? = null
    private var onServiceMetadataChanged: ((TrackEntity?, Bitmap?, Boolean, Long, Float) -> Unit)? = null

    init {
        scope.launch {
            settingsRepo.settingsFlow.collect { s ->
                currentSettings = s
            }
        }
        startPositionTicker()
    }

    fun attachServiceCallback(callback: (TrackEntity?, Bitmap?, Boolean, Long, Float) -> Unit) {
        onServiceMetadataChanged = callback
    }

    private fun ensureServiceStarted() {
        val intent = Intent(context, MusicPlaybackService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.startForegroundService(intent) }
        } else {
            runCatching { context.startService(intent) }
        }
    }

    private fun notifyService() {
        val st = _uiState.value
        val speed = st.dspState.tempoPercent / 100f
        onServiceMetadataChanged?.invoke(st.currentTrack, st.albumArt, st.isPlaying, st.positionMs, speed)
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (isActive) {
                if (_uiState.value.isPlaying || NativeAudioEngine.isPlaying()) {
                    val posMs = NativeAudioEngine.getPositionMs().toLong()
                    val beatIdx = NativeAudioEngine.getMetronomeBeatIndex()
                    val finished = NativeAudioEngine.consumeTrackFinished()
                    _uiState.update {
                        it.copy(
                            positionMs = posMs,
                            isPlaying = NativeAudioEngine.isPlaying(),
                            metronomeState = it.metronomeState.copy(currentBeatIndex = beatIdx)
                        )
                    }
                    if (finished) {
                        handleTrackFinished()
                    }
                }
                delay(65L)
            }
        }
    }

    fun loadAndPlayTrack(track: TrackEntity, autoPlay: Boolean = true) {
        loadJob?.cancel()
        loadJob = scope.launch {
            NativeAudioEngine.pause()
            _uiState.update {
                it.copy(
                    currentTrack = track,
                    isLoadingTrack = true,
                    loadError = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = track.durationMs,
                    waveformPeaks = FloatArray(0),
                    stemModeEnabled = false
                )
            }

            try {
                val decoded = AudioDecoder.decodeToStereoFloat(
                    context = context,
                    uriString = track.uriString,
                    targetSampleRate = currentSettings.preferredSampleRate
                )
                loadedPcm = decoded
                NativeAudioEngine.clearStems()
                NativeAudioEngine.loadTrackPcm(decoded.pcmStereo, decoded.numFrames, decoded.sampleRate)

                // Restore per-track settings or defaults
                val savedDsp = if (currentSettings.rememberPerTrackSettings) {
                    repository.getTrackSettings(track.id)
                } else null
                val dspToApply = savedDsp ?: AudioProcessingState(
                    tempoPercent = currentSettings.defaultTempoPercent,
                    pitchSemitones = currentSettings.defaultPitchSemitones
                )

                val lastPos = if (currentSettings.rememberLastPosition) {
                    repository.getLastPositionMs(track.id).coerceIn(0L, decoded.durationMs)
                } else 0L

                val art = AudioDecoder.extractAlbumArt(context, track.uriString)

                // Load or generate cached waveform peaks
                val peaksFile = File(context.filesDir, "waveforms/${track.id.hashCode()}.peaks")
                val cachedPeaks = withContext(Dispatchers.IO) {
                    AudioDecoder.loadPeaksFromFile(peaksFile)
                } ?: withContext(Dispatchers.Default) {
                    val computed = AudioDecoder.computeWaveformPeaks(decoded.pcmStereo, decoded.numFrames, 720)
                    AudioDecoder.savePeaksToFile(peaksFile, computed)
                    computed
                }

                _uiState.update {
                    it.copy(
                        isLoadingTrack = false,
                        durationMs = decoded.durationMs,
                        positionMs = lastPos,
                        albumArt = art,
                        waveformPeaks = cachedPeaks,
                        selectionStartMs = 0L,
                        selectionEndMs = decoded.durationMs,
                        loopState = it.loopState.copy(
                            enabled = false,
                            startMs = 0L,
                            endMs = decoded.durationMs
                        )
                    )
                }

                applyDspState(dspToApply, persist = false)
                if (lastPos > 0L && lastPos < decoded.durationMs - 1000L) {
                    NativeAudioEngine.seekToMs(lastPos.toDouble())
                }

                // Check if stems already exist locally from prior AI job
                checkExistingStems(track.id)

                // Record history & last track
                settingsRepo.setLastTrackId(track.id)
                repository.recordPlayback(track.id, lastPos)

                // Auto-run BPM/Key analysis if not yet analyzed
                if (track.originalBpm <= 0f || track.detectedKeyIndex < 0) {
                    runTrackAnalysis(track)
                } else {
                    syncMetronomeWithTrack(track)
                }

                if (autoPlay) {
                    ensureServiceStarted()
                    play()
                } else {
                    notifyService()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingTrack = false,
                        loadError = e.message ?: "Unable to decode audio track"
                    )
                }
            }
        }
    }

    private suspend fun checkExistingStems(trackId: String) = withContext(Dispatchers.IO) {
        val safeId = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val dir = File(context.filesDir, "stems/$safeId")
        if (!dir.exists()) return@withContext
        val names4 = listOf("Vocals", "Drums", "Bass", "Other")
        val names6 = listOf("Vocals", "Drums", "Bass", "Piano", "Guitar", "Other")
        val has6 = File(dir, "piano.wav").exists() && File(dir, "guitar.wav").exists()
        val targetNames = if (has6) names6 else names4
        val existingFiles = targetNames.mapIndexed { idx, name ->
            val f = File(dir, "${name.lowercase()}.wav")
            if (f.exists()) idx to f else null
        }.filterNotNull()

        if (existingFiles.size == targetNames.size) {
            val loadedStems = mutableListOf<StemChannelState>()
            for ((idx, f) in existingFiles) {
                val dec = AudioDecoder.decodeToStereoFloat(context, android.net.Uri.fromFile(f).toString())
                NativeAudioEngine.loadStemPcm(idx, dec.pcmStereo, dec.numFrames)
                loadedStems += StemChannelState(index = idx, name = targetNames[idx], filePath = f.absolutePath)
            }
            _uiState.update { it.copy(stems = loadedStems) }
        }
    }

    fun runTrackAnalysis(track: TrackEntity? = _uiState.value.currentTrack) {
        val target = track ?: return
        scope.launch {
            _uiState.update { it.copy(isAnalyzing = true) }
            val result = withContext(Dispatchers.Default) {
                NativeAudioEngine.analyzeTrack()
            }
            repository.saveAnalysis(
                trackId = target.id,
                bpm = result.bpm,
                bpmConf = result.bpmConfidence,
                beatOffset = result.beatOffsetSeconds,
                keyIndex = result.keyIndex,
                isMinor = result.isMinor,
                keyConf = result.keyConfidence,
                a4Hz = result.a4TuningHz
            )
            val updatedTrack = repository.getTrackById(target.id) ?: target
            _uiState.update { st ->
                st.copy(
                    isAnalyzing = false,
                    currentTrack = if (st.currentTrack?.id == target.id) updatedTrack else st.currentTrack
                )
            }
            syncMetronomeWithTrack(updatedTrack)
        }
    }

    private fun syncMetronomeWithTrack(track: TrackEntity) {
        val baseBpm = track.manualBpmOverride ?: track.originalBpm
        if (baseBpm > 0f && _uiState.value.metronomeState.syncWithTrack) {
            val scaledBpm = (baseBpm * (_uiState.value.dspState.tempoPercent / 100f)).coerceIn(30f, 350f)
            updateMetronome(_uiState.value.metronomeState.copy(bpm = scaledBpm))
        }
    }

    fun play() {
        if (_uiState.value.currentTrack == null) return
        ensureServiceStarted()
        NativeAudioEngine.play()
        _uiState.update { it.copy(isPlaying = true) }
        notifyService()
    }

    fun pause() {
        NativeAudioEngine.pause()
        val pos = NativeAudioEngine.getPositionMs().toLong()
        _uiState.update { it.copy(isPlaying = false, positionMs = pos) }
        _uiState.value.currentTrack?.let { t ->
            scope.launch { repository.recordPlayback(t.id, pos) }
        }
        notifyService()
    }

    fun togglePlayPause() {
        if (_uiState.value.isPlaying) pause() else play()
    }

    fun stop() {
        NativeAudioEngine.stop()
        _uiState.update { it.copy(isPlaying = false, positionMs = 0L) }
        notifyService()
    }

    fun seekToMs(ms: Long) {
        val clamped = ms.coerceIn(0L, _uiState.value.durationMs.coerceAtLeast(0L))
        NativeAudioEngine.seekToMs(clamped.toDouble())
        _uiState.update { it.copy(positionMs = clamped) }
        notifyService()
    }

    fun seekRelativeSeconds(deltaSec: Int) {
        seekToMs(_uiState.value.positionMs + deltaSec * 1000L)
    }

    fun toggleShuffle() {
        _uiState.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _uiState.update { st ->
            val next = when (st.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            st.copy(repeatMode = next)
        }
    }

    private fun handleTrackFinished() {
        scope.launch {
            val st = _uiState.value
            if (st.repeatMode == RepeatMode.ONE && st.currentTrack != null) {
                seekToMs(0L)
                play()
                return@launch
            }
            if (currentSettings.autoNextTrack) {
                skipToNext(fromAutoFinish = true)
            } else {
                _uiState.update { it.copy(isPlaying = false) }
                notifyService()
            }
        }
    }

    fun skipToNext(fromAutoFinish: Boolean = false) {
        scope.launch {
            val queue = repository.queueItems.first()
            val allTracks = repository.allTracks.first()
            val orderedIds = if (queue.isNotEmpty()) queue.map { it.trackId } else allTracks.map { it.id }
            if (orderedIds.isEmpty()) return@launch

            val currentId = _uiState.value.currentTrack?.id
            val nextId = if (_uiState.value.shuffleEnabled && orderedIds.size > 1) {
                orderedIds.filter { it != currentId }.random()
            } else {
                val idx = orderedIds.indexOf(currentId)
                if (idx < 0) orderedIds.first()
                else if (idx + 1 < orderedIds.size) orderedIds[idx + 1]
                else if (_uiState.value.repeatMode == RepeatMode.ALL || !fromAutoFinish) orderedIds.first()
                else {
                    _uiState.update { it.copy(isPlaying = false) }
                    notifyService()
                    return@launch
                }
            }
            allTracks.find { it.id == nextId }?.let { loadAndPlayTrack(it, autoPlay = true) }
        }
    }

    fun skipToPrevious() {
        if (_uiState.value.positionMs > 4000L) {
            seekToMs(0L)
            return
        }
        scope.launch {
            val queue = repository.queueItems.first()
            val allTracks = repository.allTracks.first()
            val orderedIds = if (queue.isNotEmpty()) queue.map { it.trackId } else allTracks.map { it.id }
            if (orderedIds.isEmpty()) return@launch
            val idx = orderedIds.indexOf(_uiState.value.currentTrack?.id)
            val prevIdx = if (idx <= 0) orderedIds.lastIndex else idx - 1
            allTracks.find { it.id == orderedIds[prevIdx] }?.let { loadAndPlayTrack(it, autoPlay = true) }
        }
    }

    fun applyDspState(newState: AudioProcessingState, persist: Boolean = true) {
        val clamped = newState.copy(
            tempoPercent = newState.tempoPercent.coerceIn(15f, 500f),
            pitchSemitones = newState.pitchSemitones.coerceIn(-24f, 24f),
            manualFormantSemitones = newState.manualFormantSemitones.coerceIn(-12f, 12f)
        )
        _uiState.update { it.copy(dspState = clamped) }

        NativeAudioEngine.setTimePitchParams(
            tempoPercent = clamped.tempoPercent,
            pitchSemitones = clamped.pitchSemitones,
            linkTempoPitch = clamped.linkTempoPitch,
            formantEnabled = clamped.formantEnabled,
            formantAuto = clamped.formantAuto,
            manualFormantSemitones = clamped.manualFormantSemitones
        )
        NativeAudioEngine.setReverse(clamped.reverse)
        NativeAudioEngine.setEqEnabledAndBands(clamped)

        val currentBpm = (_uiState.value.currentTrack?.let { it.manualBpmOverride ?: it.originalBpm } ?: 120f)
            .let { if (it > 0f) it * (clamped.tempoPercent / 100f) else 120f }

        NativeAudioEngine.setEffectsParams(
            preampDb = clamped.preampDb,
            stereoBalance = clamped.stereoBalance,
            monoOutput = clamped.monoOutput,
            stereoInvert = clamped.stereoInvert,
            vocalReducerEnabled = clamped.vocalReducerEnabled,
            vocalReducerStrength = clamped.vocalReducerStrength,
            flangerEnabled = clamped.flangerEnabled,
            flangerRateHz = clamped.flangerRateHz,
            flangerDepth = clamped.flangerDepth,
            flangerFeedback = clamped.flangerFeedback,
            flangerMix = clamped.flangerMix,
            flangerBpmSync = clamped.flangerBpmSync,
            echoEnabled = clamped.echoEnabled,
            echoDelayMs = clamped.echoDelayMs,
            echoFeedback = clamped.echoFeedback,
            echoMix = clamped.echoMix,
            echoBpmSync = clamped.echoBpmSync,
            echoSyncDivision = clamped.echoSyncDivision,
            reverbEnabled = clamped.reverbEnabled,
            reverbRoomSize = clamped.reverbRoomSize,
            reverbDamping = clamped.reverbDamping,
            reverbMix = clamped.reverbMix,
            compressorEnabled = clamped.compressorEnabled,
            compThresholdDb = clamped.compThresholdDb,
            compRatio = clamped.compRatio,
            compAttackMs = clamped.compAttackMs,
            compReleaseMs = clamped.compReleaseMs,
            compMakeupDb = clamped.compMakeupDb,
            limiterEnabled = clamped.limiterEnabled,
            limiterCeilingDb = clamped.limiterCeilingDb,
            currentBpm = currentBpm
        )

        if (_uiState.value.metronomeState.syncWithTrack) {
            val trackBpm = _uiState.value.currentTrack?.let { it.manualBpmOverride ?: it.originalBpm } ?: 0f
            if (trackBpm > 0f) {
                updateMetronome(_uiState.value.metronomeState.copy(bpm = (trackBpm * clamped.tempoPercent / 100f).coerceIn(30f, 350f)))
            }
        }

        if (persist && currentSettings.rememberPerTrackSettings) {
            _uiState.value.currentTrack?.let { t ->
                scope.launch { repository.saveTrackSettings(t.id, clamped) }
            }
        }
        notifyService()
    }

    private fun NativeAudioEngine.setEqEnabledAndBands(s: AudioProcessingState) {
        setEqParams(s.eqEnabled, s.eqPreampDb, s.eqBandsDb.toFloatArray())
    }

    fun updateLoop(newLoop: LoopState) {
        val dur = _uiState.value.durationMs.coerceAtLeast(1000L)
        val snappedStart = snapMsToBeatIfNeeded(newLoop.startMs, newLoop.snapToBeats).coerceIn(0L, dur)
        val snappedEnd = snapMsToBeatIfNeeded(newLoop.endMs, newLoop.snapToBeats).coerceIn(snappedStart + 200L, dur)
        val finalized = newLoop.copy(startMs = snappedStart, endMs = snappedEnd)
        _uiState.update { it.copy(loopState = finalized) }
        NativeAudioEngine.setLoopParams(finalized.enabled, finalized.startMs.toDouble(), finalized.endMs.toDouble())
    }

    private fun snapMsToBeatIfNeeded(ms: Long, snap: Boolean): Long {
        if (!snap) return ms
        val track = _uiState.value.currentTrack ?: return ms
        val bpm = track.manualBpmOverride ?: track.originalBpm
        if (bpm <= 0f) return ms
        val beatMs = 60000.0 / bpm
        val offsetMs = track.beatOffsetSec * 1000.0
        val idx = kotlin.math.round((ms - offsetMs) / beatMs)
        return (offsetMs + idx * beatMs).toLong().coerceAtLeast(0L)
    }

    fun updateSelection(startMs: Long, endMs: Long) {
        val dur = _uiState.value.durationMs.coerceAtLeast(0L)
        val s = startMs.coerceIn(0L, dur)
        val e = endMs.coerceIn(s, dur)
        _uiState.update { it.copy(selectionStartMs = s, selectionEndMs = e) }
    }

    fun updateMetronome(newMetro: MetronomeState) {
        _uiState.update { it.copy(metronomeState = newMetro) }
        NativeAudioEngine.setMetronomeParams(
            enabled = newMetro.enabled,
            bpm = newMetro.bpm,
            volume = newMetro.volume,
            beatsPerBar = newMetro.beatsPerBar,
            soundType = newMetro.sound.id,
            countInBars = newMetro.countInBars
        )
    }

    fun triggerCountIn() {
        NativeAudioEngine.triggerCountIn()
    }

    fun setStemModeEnabled(enabled: Boolean) {
        _uiState.update { it.copy(stemModeEnabled = enabled) }
        NativeAudioEngine.setStemModeEnabled(enabled)
    }

    fun updateStemChannel(stemIndex: Int, transform: (StemChannelState) -> StemChannelState) {
        _uiState.update { st ->
            val updated = st.stems.map { ch ->
                if (ch.index == stemIndex) {
                    val next = transform(ch)
                    NativeAudioEngine.setStemState(next.index, next.enabled, next.muted, next.solo, next.volume)
                    next
                } else ch
            }
            st.copy(stems = updated)
        }
    }

    fun updateSeparationProgress(isRunning: Boolean, progress: Float, message: String) {
        _uiState.update {
            it.copy(
                isSeparatingStems = isRunning,
                stemSeparationProgress = progress,
                stemSeparationMessage = message
            )
        }
    }

    fun setLoadedStems(stems: List<StemChannelState>) {
        _uiState.update {
            it.copy(
                stems = stems,
                stemModeEnabled = true,
                isSeparatingStems = false,
                stemSeparationProgress = 1f,
                stemSeparationMessage = "Stems active"
            )
        }
        NativeAudioEngine.setStemModeEnabled(true)
        stems.forEach { s ->
            NativeAudioEngine.setStemState(s.index, s.enabled, s.muted, s.solo, s.volume)
        }
    }

    fun getDecodedPcmSnapshot(): DecodedAudio? = loadedPcm
}
