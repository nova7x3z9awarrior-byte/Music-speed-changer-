package com.example.musicspeed.feature

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.musicspeed.MusicSpeedApplication
import com.example.musicspeed.ai.DeviceAiCapabilities
import com.example.musicspeed.data.datastore.AppSettings
import com.example.musicspeed.data.local.BuiltInPresets
import com.example.musicspeed.data.local.entity.*
import com.example.musicspeed.domain.model.*
import com.example.musicspeed.dsp.NativeAudioEngine
import com.example.musicspeed.playback.AudioDecoder
import com.example.musicspeed.playback.AudioExporter
import com.example.musicspeed.playback.ExportConfig
import com.example.musicspeed.playback.PlayerUiState
import com.example.musicspeed.playback.RecorderUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class LibraryFilterTab {
    ALL,
    FAVORITES,
    RECENT,
    PLAYLISTS,
    QUEUE
}

data class ExportUiState(
    val isExporting: Boolean = false,
    val progress: Float = 0f,
    val lastSuccessPath: String? = null,
    val lastError: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MusicSpeedApplication
    private val repo = app.musicRepository
    private val settingsRepo = app.settingsRepository
    val coordinator = app.playbackCoordinator
    private val recorder = app.audioRecorderManager
    private val stemSeparator = app.stemSeparator

    val playerState: StateFlow<PlayerUiState> = coordinator.uiState
    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val recorderState: StateFlow<RecorderUiState> = recorder.state

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.TITLE_ASC)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _libraryTab = MutableStateFlow(LibraryFilterTab.ALL)
    val libraryTab: StateFlow<LibraryFilterTab> = _libraryTab.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _exportState = MutableStateFlow(ExportUiState())
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    val aiCapabilities: DeviceAiCapabilities = stemSeparator.inspectDeviceCapabilities()

    val allTracks: StateFlow<List<TrackEntity>> = repo.allTracks
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favoriteIds: StateFlow<Set<String>> = repo.favoriteIds
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val history: StateFlow<List<PlaybackHistoryEntity>> = repo.playbackHistory
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val queueItems: StateFlow<List<QueueItemEntity>> = repo.queueItems
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val playlists: StateFlow<List<PlaylistEntity>> = repo.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val presets: StateFlow<List<AudioPresetEntity>> = repo.presets
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val exportHistory: StateFlow<List<ExportHistoryEntity>> = repo.exportHistory
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val aiModels: StateFlow<List<AiModelEntity>> = repo.aiModels
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val aiJobs: StateFlow<List<AiJobEntity>> = repo.aiJobs
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val savedFolders: StateFlow<Set<String>> = settingsRepo.savedFoldersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val currentMarkers: StateFlow<List<MarkerEntity>> = playerState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repo.observeMarkers(id)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val currentSavedLoops: StateFlow<List<LoopPointEntity>> = playerState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repo.observeLoops(id)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val filteredTracks: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        favoriteIds,
        history,
        searchQuery,
        sortOrder,
        libraryTab
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val tracks = values[0] as List<TrackEntity>
        @Suppress("UNCHECKED_CAST")
        val favs = values[1] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val hist = values[2] as List<PlaybackHistoryEntity>
        val query = values[3] as String
        val order = values[4] as SortOrder
        val tab = values[5] as LibraryFilterTab

        val base = when (tab) {
            LibraryFilterTab.FAVORITES -> tracks.filter { it.id in favs }
            LibraryFilterTab.RECENT -> {
                val map = hist.associateBy { it.trackId }
                tracks.filter { it.id in map }.sortedByDescending { map[it.id]?.playedAtMs ?: 0L }
            }
            else -> tracks
        }

        val searched = if (query.isBlank()) base else {
            val q = query.trim().lowercase()
            base.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }

        if (tab == LibraryFilterTab.RECENT) searched else when (order) {
            SortOrder.TITLE_ASC -> searched.sortedBy { it.title.lowercase() }
            SortOrder.ARTIST_ASC -> searched.sortedBy { it.artist.lowercase() }
            SortOrder.ALBUM_ASC -> searched.sortedBy { it.album.lowercase() }
            SortOrder.DURATION_DESC -> searched.sortedByDescending { it.durationMs }
            SortOrder.RECENTLY_ADDED -> searched.sortedByDescending { it.dateAddedMs }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var exportJob: Job? = null
    private var aiSeparationJob: Job? = null

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun setSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun setSortOrder(order: SortOrder) {
        _sortOrder.value = order
    }

    fun setLibraryTab(tab: LibraryFilterTab) {
        _libraryTab.value = tab
    }

    fun scanDeviceMusic() {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val count = repo.scanDeviceMediaStoreIncremental()
                _statusMessage.value = if (count > 0) "Added/updated $count audio tracks" else "Library is up to date"
            } catch (e: Exception) {
                _statusMessage.value = "Scan error: ${e.message}"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun importAudioFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanning.value = true
            var firstTrack: TrackEntity? = null
            var imported = 0
            for (u in uris) {
                val t = repo.importAudioUri(u)
                if (t != null) {
                    if (firstTrack == null) firstTrack = t
                    imported++
                }
            }
            _isScanning.value = false
            _statusMessage.value = "Imported $imported file(s)"
            if (playerState.value.currentTrack == null && firstTrack != null) {
                coordinator.loadAndPlayTrack(firstTrack, autoPlay = true)
            }
        }
    }

    fun importFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            settingsRepo.addSavedFolder(treeUri.toString())
            val count = repo.scanSafFolder(treeUri)
            _isScanning.value = false
            _statusMessage.value = "Scanned folder: $count track(s)"
        }
    }

    fun removeFolder(treeUri: String) {
        viewModelScope.launch { settingsRepo.removeSavedFolder(treeUri) }
    }

    fun playTrack(track: TrackEntity) {
        coordinator.loadAndPlayTrack(track, autoPlay = true)
    }

    fun playNextInQueue(trackId: String) {
        viewModelScope.launch {
            val currentId = playerState.value.currentTrack?.id
            val existing = queueItems.value.map { it.trackId }.toMutableList()
            existing.remove(trackId)
            val insertIdx = if (currentId != null) {
                val idx = existing.indexOf(currentId)
                if (idx >= 0) idx + 1 else 0
            } else 0
            existing.add(insertIdx, trackId)
            repo.replaceQueue(existing)
            _statusMessage.value = "Queued to play next"
        }
    }

    fun addToQueue(trackId: String) {
        viewModelScope.launch {
            repo.addToQueue(trackId, queueItems.value)
            _statusMessage.value = "Added to queue"
        }
    }

    fun removeFromQueue(queueId: Long) {
        viewModelScope.launch { repo.removeFromQueue(queueId) }
    }

    fun toggleFavorite(trackId: String) {
        viewModelScope.launch {
            repo.toggleFavorite(trackId, trackId in favoriteIds.value)
        }
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repo.createPlaylist(name.trim())
            _statusMessage.value = "Created playlist \"$name\""
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch { repo.deletePlaylist(playlistId) }
    }

    fun addTrackToPlaylist(playlistId: Long, trackId: String) {
        viewModelScope.launch {
            val existing = repo.observePlaylistTracks(playlistId).first()
            repo.addTrackToPlaylist(playlistId, trackId, existing.size)
            _statusMessage.value = "Added to playlist"
        }
    }

    fun observePlaylistTracks(playlistId: Long) = repo.observePlaylistTracks(playlistId)

    // DSP Updates
    fun updateDsp(transform: (AudioProcessingState) -> AudioProcessingState) {
        coordinator.applyDspState(transform(playerState.value.dspState))
    }

    fun resetAllDsp() {
        coordinator.applyDspState(AudioProcessingState())
    }

    // Manual BPM override
    fun setManualBpm(bpm: Float?) {
        val t = playerState.value.currentTrack ?: return
        viewModelScope.launch {
            repo.setManualBpm(t.id, bpm)
            val updated = repo.getTrackById(t.id)
            if (updated != null) {
                coordinator.runTrackAnalysis(updated)
            }
        }
    }

    // A-B Loop helpers
    fun setLoopPointA(ms: Long = playerState.value.positionMs) {
        val st = playerState.value.loopState
        val newB = if (st.endMs <= ms) playerState.value.durationMs else st.endMs
        coordinator.updateLoop(st.copy(startMs = ms, endMs = newB))
    }

    fun setLoopPointB(ms: Long = playerState.value.positionMs) {
        val st = playerState.value.loopState
        val newA = if (st.startMs >= ms) 0L else st.startMs
        coordinator.updateLoop(st.copy(startMs = newA, endMs = ms))
    }

    fun toggleLoopEnabled() {
        val st = playerState.value.loopState
        coordinator.updateLoop(st.copy(enabled = !st.enabled))
    }

    fun resetLoop() {
        val dur = playerState.value.durationMs
        coordinator.updateLoop(LoopState(enabled = false, startMs = 0L, endMs = dur, snapToBeats = playerState.value.loopState.snapToBeats))
    }

    fun shiftLoopByBeats(beatsDelta: Int) {
        val track = playerState.value.currentTrack ?: return
        val bpm = (track.manualBpmOverride ?: track.originalBpm).takeIf { it > 0f } ?: 120f
        val deltaMs = ((60000.0 / bpm) * beatsDelta).toLong()
        val st = playerState.value.loopState
        val span = (st.endMs - st.startMs).coerceAtLeast(200L)
        val dur = playerState.value.durationMs
        val newStart = (st.startMs + deltaMs).coerceIn(0L, (dur - span).coerceAtLeast(0L))
        coordinator.updateLoop(st.copy(startMs = newStart, endMs = (newStart + span).coerceAtMost(dur)))
    }

    fun saveCurrentLoop(name: String) {
        val trackId = playerState.value.currentTrack?.id ?: return
        val loop = playerState.value.loopState
        if (loop.endMs <= loop.startMs) return
        viewModelScope.launch {
            repo.saveLoop(LoopPointEntity(trackId = trackId, name = name, startMs = loop.startMs, endMs = loop.endMs))
            _statusMessage.value = "Loop saved"
        }
    }

    fun applySavedLoop(loop: LoopPointEntity) {
        coordinator.updateLoop(
            playerState.value.loopState.copy(
                enabled = true,
                startMs = loop.startMs,
                endMs = loop.endMs
            )
        )
        coordinator.seekToMs(loop.startMs)
    }

    fun deleteSavedLoop(loopId: Long) {
        viewModelScope.launch { repo.deleteLoop(loopId) }
    }

    // Markers
    fun addMarkerAtCurrentPos(name: String) {
        val trackId = playerState.value.currentTrack?.id ?: return
        val pos = playerState.value.positionMs
        val finalName = name.ifBlank { "Marker ${currentMarkers.value.size + 1}" }
        viewModelScope.launch {
            repo.saveMarker(MarkerEntity(trackId = trackId, name = finalName, timestampMs = pos))
        }
    }

    fun updateMarker(marker: MarkerEntity) {
        viewModelScope.launch { repo.saveMarker(marker) }
    }

    fun deleteMarker(markerId: Long) {
        viewModelScope.launch { repo.deleteMarker(markerId) }
    }

    fun jumpToNextMarker() {
        val pos = playerState.value.positionMs
        val next = currentMarkers.value.firstOrNull { it.timestampMs > pos + 250L } ?: currentMarkers.value.firstOrNull()
        next?.let { coordinator.seekToMs(it.timestampMs) }
    }

    fun jumpToPrevMarker() {
        val pos = playerState.value.positionMs
        val prev = currentMarkers.value.lastOrNull { it.timestampMs < pos - 500L } ?: currentMarkers.value.lastOrNull()
        prev?.let { coordinator.seekToMs(it.timestampMs) }
    }

    fun createLoopFromMarkers(m1: MarkerEntity, m2: MarkerEntity) {
        val start = minOf(m1.timestampMs, m2.timestampMs)
        val end = maxOf(m1.timestampMs, m2.timestampMs)
        if (end <= start) return
        coordinator.updateLoop(playerState.value.loopState.copy(enabled = true, startMs = start, endMs = end))
        coordinator.seekToMs(start)
    }

    // Presets
    fun applyPreset(preset: AudioPresetEntity) {
        val state = repo.decodePresetState(preset)
        coordinator.applyDspState(state)
        _statusMessage.value = "Applied preset: ${preset.name}"
    }

    fun saveCustomPreset(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repo.savePreset("custom_${UUID.randomUUID()}", name.trim(), playerState.value.dspState)
            _statusMessage.value = "Saved preset \"$name\""
        }
    }

    fun renamePreset(preset: AudioPresetEntity, newName: String) {
        if (preset.isBuiltIn || newName.isBlank()) return
        viewModelScope.launch {
            repo.savePreset(preset.id, newName.trim(), repo.decodePresetState(preset))
        }
    }

    fun duplicatePreset(preset: AudioPresetEntity) {
        viewModelScope.launch {
            repo.savePreset("custom_${UUID.randomUUID()}", "${preset.name} (Copy)", repo.decodePresetState(preset))
        }
    }

    fun deletePreset(presetId: String) {
        viewModelScope.launch { repo.deletePreset(presetId) }
    }

    // Settings & Editor Layout
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepo.updateSettings(transform) }
    }

    fun setEditorLayout(preset: EditorLayoutPreset) {
        updateSettings { it.copy(activeEditorLayout = preset) }
    }

    fun updateComponentVisibility(transform: (EditorComponentVisibility) -> EditorComponentVisibility) {
        updateSettings {
            it.copy(
                activeEditorLayout = EditorLayoutPreset.CUSTOM,
                customVisibility = transform(it.customVisibility)
            )
        }
    }

    fun restoreDefaultEditorLayout() {
        updateSettings {
            it.copy(
                activeEditorLayout = EditorLayoutPreset.PITCH_TEMPO,
                customVisibility = EditorComponentVisibility()
            )
        }
    }

    // Recorder
    fun startRecording(fileName: String) {
        recorder.startRecording(fileName)
    }

    fun pauseRecording() = recorder.pauseRecording()
    fun resumeRecording() = recorder.resumeRecording()
    fun setRecordingFormat(fmt: String) = recorder.setOutputFormat(fmt)
    fun setRecordingInputGain(gain: Float) = recorder.setInputGain(gain)

    fun stopAndSaveRecording(customName: String? = null) {
        viewModelScope.launch {
            val file = recorder.stopAndSave(customName)
            if (file != null) {
                val track = repo.importLocalFile(file)
                _statusMessage.value = "Saved recording: ${file.name}"
                coordinator.loadAndPlayTrack(track, autoPlay = false)
            }
        }
    }

    // Exporter
    fun startExport(
        fileName: String,
        format: ExportFormat,
        region: ExportRegion,
        bitrateKbps: Int,
        wavBitDepth: Int
    ) {
        val track = playerState.value.currentTrack ?: return
        val st = playerState.value
        val (startMs, endMs) = when (region) {
            ExportRegion.FULL_TRACK -> 0.0 to st.durationMs.toDouble()
            ExportRegion.AB_LOOP -> st.loopState.startMs.toDouble() to st.loopState.endMs.toDouble()
            ExportRegion.SELECTION -> st.selectionStartMs.toDouble() to st.selectionEndMs.toDouble()
        }

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _exportState.value = ExportUiState(isExporting = true, progress = 0f)
            try {
                val outcome = AudioExporter.exportProcessedAudio(
                    context = app,
                    config = ExportConfig(
                        fileName = fileName,
                        format = format,
                        startMs = startMs,
                        endMs = endMs,
                        bitrateKbps = bitrateKbps,
                        wavBitDepth = wavBitDepth,
                        sampleRate = settings.value.preferredSampleRate
                    ),
                    onProgress = { pct ->
                        _exportState.value = _exportState.value.copy(progress = pct)
                    }
                )
                repo.recordExport(
                    ExportHistoryEntity(
                        sourceTrackId = track.id,
                        outputFileName = outcome.outputFile.name,
                        outputUriString = Uri.fromFile(outcome.outputFile).toString(),
                        format = format.name,
                        regionLabel = region.name,
                        status = "COMPLETED",
                        sizeBytes = outcome.sizeBytes
                    )
                )
                _exportState.value = ExportUiState(
                    isExporting = false,
                    progress = 1f,
                    lastSuccessPath = outcome.outputFile.absolutePath
                )
                _statusMessage.value = "Exported ${outcome.outputFile.name}"
            } catch (e: CancellationException) {
                _exportState.value = ExportUiState(isExporting = false, lastError = "Export cancelled")
            } catch (e: Exception) {
                _exportState.value = ExportUiState(isExporting = false, lastError = e.message ?: "Export failed")
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    // AI Models & Stem Separation
    fun importOnnxModel(uri: Uri, stemCount: Int, family: String) {
        viewModelScope.launch {
            try {
                val model = stemSeparator.importOnnxModel(uri, stemCount, family)
                repo.upsertAiModel(model)
                _statusMessage.value = "Installed ONNX model: ${model.name}"
            } catch (e: Exception) {
                _statusMessage.value = "Model import failed: ${e.message}"
            }
        }
    }

    fun deleteAiModel(model: AiModelEntity) {
        viewModelScope.launch {
            runCatching { File(model.filePath).delete() }
            repo.deleteAiModel(model.id)
        }
    }

    fun runAiStemSeparation(model: AiModelEntity, useNnapi: Boolean) {
        val track = playerState.value.currentTrack ?: return
        val pcm = coordinator.getDecodedPcmSnapshot()
        if (pcm == null) {
            _statusMessage.value = "Load and decode a track first"
            return
        }

        aiSeparationJob?.cancel()
        aiSeparationJob = viewModelScope.launch {
            val jobId = repo.upsertAiJob(
                AiJobEntity(
                    trackId = track.id,
                    modelId = model.id,
                    stemCount = model.stemCount,
                    status = "RUNNING",
                    progress = 0f
                )
            )
            coordinator.updateSeparationProgress(true, 0.02f, "Starting ${model.name}...")
            try {
                val result = stemSeparator.separateTrackOffline(
                    trackId = track.id,
                    model = model,
                    pcmStereo = pcm.pcmStereo,
                    numFrames = pcm.numFrames,
                    sampleRate = pcm.sampleRate,
                    lowMemoryMode = settings.value.lowMemoryAiMode || aiCapabilities.isLowMemoryDevice,
                    useNnapi = useNnapi,
                    onProgress = { pct, msg ->
                        coordinator.updateSeparationProgress(true, pct, msg)
                    }
                )
                val loadedStems = mutableListOf<StemChannelState>()
                for ((idx, file) in result.stemFiles.entries.sortedBy { it.key }) {
                    val decodedStem = AudioDecoder.decodeToStereoFloat(app, Uri.fromFile(file).toString(), pcm.sampleRate)
                    NativeAudioEngine.loadStemPcm(idx, decodedStem.pcmStereo, decodedStem.numFrames)
                    loadedStems += StemChannelState(
                        index = idx,
                        name = result.stemNames.getOrElse(idx) { "Stem ${idx + 1}" },
                        filePath = file.absolutePath
                    )
                }
                coordinator.setLoadedStems(loadedStems)
                repo.upsertAiJob(
                    AiJobEntity(
                        id = jobId,
                        trackId = track.id,
                        modelId = model.id,
                        stemCount = model.stemCount,
                        status = "COMPLETED",
                        progress = 1f,
                        outputDirPath = stemSeparator.getStemsDir(track.id).absolutePath
                    )
                )
                _statusMessage.value = "Separated ${loadedStems.size} stems offline"
            } catch (e: CancellationException) {
                coordinator.updateSeparationProgress(false, 0f, "Cancelled")
                repo.upsertAiJob(
                    AiJobEntity(id = jobId, trackId = track.id, modelId = model.id, stemCount = model.stemCount, status = "CANCELLED")
                )
            } catch (e: Exception) {
                coordinator.updateSeparationProgress(false, 0f, "Failed: ${e.message}")
                repo.upsertAiJob(
                    AiJobEntity(
                        id = jobId, trackId = track.id, modelId = model.id,
                        stemCount = model.stemCount, status = "FAILED", errorMessage = e.message
                    )
                )
                _statusMessage.value = "AI Separation failed: ${e.message}"
            }
        }
    }

    fun cancelAiSeparation() {
        aiSeparationJob?.cancel()
    }

    fun clearWaveformAndTempCache() {
        viewModelScope.launch {
            File(app.filesDir, "waveforms").deleteRecursively()
            File(app.cacheDir, ".").listFiles()?.forEach { it.deleteRecursively() }
            _statusMessage.value = "Cleared temporary waveform cache"
        }
    }
}
