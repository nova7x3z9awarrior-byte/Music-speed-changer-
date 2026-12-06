package com.example.musicspeed.data.repository

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.local.BuiltInPresets
import com.example.musicspeed.data.local.entity.*
import com.example.musicspeed.domain.model.AudioProcessingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class MusicRepository(
    private val context: Context,
    private val db: AppDatabase
) {
    private val trackDao = db.trackDao()
    private val extrasDao = db.libraryExtrasDao()
    private val editorDao = db.editorDataDao()
    private val studioDao = db.studioJobsDao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val allTracks: Flow<List<TrackEntity>> = trackDao.observeAllTracks()
    val favoriteIds: Flow<List<String>> = extrasDao.observeFavoriteIds()
    val playbackHistory: Flow<List<PlaybackHistoryEntity>> = extrasDao.observeHistory()
    val queueItems: Flow<List<QueueItemEntity>> = extrasDao.observeQueue()
    val playlists: Flow<List<PlaylistEntity>> = extrasDao.observePlaylists()
    val presets: Flow<List<AudioPresetEntity>> = editorDao.observePresets()
    val exportHistory: Flow<List<ExportHistoryEntity>> = studioDao.observeExports()
    val aiModels: Flow<List<AiModelEntity>> = studioDao.observeAiModels()
    val aiJobs: Flow<List<AiJobEntity>> = studioDao.observeAiJobs()

    suspend fun ensureBuiltInPresetsSeeded() = withContext(Dispatchers.IO) {
        BuiltInPresets.createBuiltInPresets().forEach { preset ->
            editorDao.upsertPreset(preset)
        }
    }

    suspend fun getTrackById(id: String): TrackEntity? = withContext(Dispatchers.IO) {
        trackDao.getTrackById(id)
    }

    /**
     * Incremental MediaStore audio scan: only inserts/updates tracks whose URI or lastModified changed.
     */
    suspend fun scanDeviceMediaStoreIncremental(): Int = withContext(Dispatchers.IO) {
        val existingMap = trackDao.getAllTracksSnapshot().associateBy { it.uriString }
        val found = mutableListOf<TrackEntity>()

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.RELATIVE_PATH
        )

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 1000"
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val pathCol = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)

            while (cursor.moveToNext()) {
                val mediaId = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                val uriStr = uri.toString()
                val modMs = cursor.getLong(modCol) * 1000L
                val existing = existingMap[uriStr]
                if (existing != null && existing.lastModifiedMs == modMs) {
                    continue // Incremental skip: unchanged
                }

                val albumId = cursor.getLong(albumIdCol)
                val artUri = ContentUris.withAppendedId(
                    Uri.parse("content://media/external/audio/albumart"),
                    albumId
                ).toString()

                val mime = cursor.getString(mimeCol) ?: "audio/*"
                val format = mime.substringAfter('/').uppercase().replace("MPEG", "MP3").replace("MP4", "M4A")
                val folder = if (pathCol >= 0) cursor.getString(pathCol) ?: "" else ""

                found += TrackEntity(
                    id = existing?.id ?: "ms_$mediaId",
                    uriString = uriStr,
                    title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Unknown Track",
                    artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown Artist",
                    album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() } ?: "Unknown Album",
                    durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                    format = format,
                    sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
                    folderPath = folder,
                    artworkUri = artUri,
                    dateAddedMs = cursor.getLong(addedCol) * 1000L,
                    lastModifiedMs = modMs,
                    originalBpm = existing?.originalBpm ?: 0f,
                    bpmConfidence = existing?.bpmConfidence ?: 0f,
                    beatOffsetSec = existing?.beatOffsetSec ?: 0f,
                    detectedKeyIndex = existing?.detectedKeyIndex ?: -1,
                    detectedKeyIsMinor = existing?.detectedKeyIsMinor ?: false,
                    keyConfidence = existing?.keyConfidence ?: 0f,
                    a4TuningHz = existing?.a4TuningHz ?: 440f,
                    manualBpmOverride = existing?.manualBpmOverride
                )
            }
        }

        if (found.isNotEmpty()) {
            trackDao.upsertTracks(found)
        }
        found.size
    }

    /**
     * Imports a single audio file URI via Android Storage Access Framework (zero storage permissions).
     */
    suspend fun importAudioUri(uri: Uri): TrackEntity? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        var displayName = "Imported Audio"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }

        val retriever = android.media.MediaMetadataRetriever()
        var title = displayName.substringBeforeLast('.')
        var artist = "Local File"
        var album = "Imported"
        var durationMs = 0L
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { durationMs = it }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }

        val ext = displayName.substringAfterLast('.', "AUDIO").uppercase()
        val id = "saf_${uri.toString().hashCode().toUInt()}"
        val entity = TrackEntity(
            id = id,
            uriString = uri.toString(),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            format = ext,
            sizeBytes = size,
            folderPath = "SAF"
        )
        trackDao.upsertTrack(entity)
        entity
    }

    /**
     * Imports a local File (e.g. from Recorder or Export) directly into the library.
     */
    suspend fun importLocalFile(file: File, artist: String = "Studio Recording", album: String = "Recordings"): TrackEntity = withContext(Dispatchers.IO) {
        val uri = Uri.fromFile(file)
        val retriever = android.media.MediaMetadataRetriever()
        var durationMs = 0L
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { durationMs = it }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }
        val entity = TrackEntity(
            id = "file_${UUID.randomUUID()}",
            uriString = uri.toString(),
            title = file.nameWithoutExtension,
            artist = artist,
            album = album,
            durationMs = durationMs,
            format = file.extension.uppercase(),
            sizeBytes = file.length(),
            folderPath = file.parent ?: ""
        )
        trackDao.upsertTrack(entity)
        entity
    }

    /**
     * Scans a user-picked SAF folder incrementally for audio files.
     */
    suspend fun scanSafFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        var count = 0
        val audioExts = setOf("mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "wma")
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val pendingDirs = ArrayDeque<String>()
        pendingDirs.add(rootDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        while (pendingDirs.isNotEmpty()) {
            val dirId = pendingDirs.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: ""
                    val mime = cursor.getString(mimeCol) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        pendingDirs.add(docId)
                    } else {
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (ext in audioExts || mime.startsWith("audio/")) {
                            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            importAudioUri(fileUri)
                            count++
                        }
                    }
                }
            }
        }
        count
    }

    suspend fun toggleFavorite(trackId: String, currentlyFav: Boolean) = withContext(Dispatchers.IO) {
        if (currentlyFav) extrasDao.removeFavorite(trackId)
        else extrasDao.addFavorite(FavoriteEntity(trackId = trackId))
    }

    suspend fun recordPlayback(trackId: String, positionMs: Long = 0L) = withContext(Dispatchers.IO) {
        extrasDao.upsertHistory(PlaybackHistoryEntity(trackId = trackId, playedAtMs = System.currentTimeMillis(), lastPositionMs = positionMs))
    }

    suspend fun getLastPositionMs(trackId: String): Long = withContext(Dispatchers.IO) {
        extrasDao.getLastPositionMs(trackId) ?: 0L
    }

    suspend fun replaceQueue(trackIds: List<String>) = withContext(Dispatchers.IO) {
        extrasDao.clearQueue()
        extrasDao.insertQueueItems(trackIds.mapIndexed { index, id ->
            QueueItemEntity(trackId = id, position = index)
        })
    }

    suspend fun addToQueue(trackId: String, currentQueue: List<QueueItemEntity>) = withContext(Dispatchers.IO) {
        val nextPos = (currentQueue.maxOfOrNull { it.position } ?: -1) + 1
        extrasDao.insertQueueItems(listOf(QueueItemEntity(trackId = trackId, position = nextPos)))
    }

    suspend fun removeFromQueue(queueId: Long) = withContext(Dispatchers.IO) {
        extrasDao.removeQueueItem(queueId)
    }

    suspend fun createPlaylist(name: String): Long = withContext(Dispatchers.IO) {
        extrasDao.insertPlaylist(PlaylistEntity(name = name))
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        extrasDao.deletePlaylist(playlistId)
    }

    fun observePlaylistTracks(playlistId: Long): Flow<List<PlaylistTrackEntity>> =
        extrasDao.observePlaylistTracks(playlistId)

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: String, position: Int) = withContext(Dispatchers.IO) {
        extrasDao.addTrackToPlaylist(PlaylistTrackEntity(playlistId, trackId, position))
    }

    // Analysis & Track Settings
    suspend fun saveAnalysis(
        trackId: String,
        bpm: Float,
        bpmConf: Float,
        beatOffset: Float,
        keyIndex: Int,
        isMinor: Boolean,
        keyConf: Float,
        a4Hz: Float
    ) = withContext(Dispatchers.IO) {
        trackDao.updateAnalysis(trackId, bpm, bpmConf, beatOffset, keyIndex, isMinor, keyConf, a4Hz)
    }

    suspend fun setManualBpm(trackId: String, bpm: Float?) = withContext(Dispatchers.IO) {
        trackDao.updateManualBpm(trackId, bpm)
    }

    suspend fun getTrackSettings(trackId: String): AudioProcessingState? = withContext(Dispatchers.IO) {
        val raw = editorDao.getTrackSettings(trackId)?.stateJson ?: return@withContext null
        runCatching { json.decodeFromString<AudioProcessingState>(raw) }.getOrNull()
    }

    suspend fun saveTrackSettings(trackId: String, state: AudioProcessingState) = withContext(Dispatchers.IO) {
        editorDao.saveTrackSettings(TrackSettingsEntity(trackId = trackId, stateJson = json.encodeToString(state)))
    }

    // Markers & Loops
    fun observeMarkers(trackId: String): Flow<List<MarkerEntity>> = editorDao.observeMarkers(trackId)

    suspend fun saveMarker(marker: MarkerEntity): Long = withContext(Dispatchers.IO) {
        editorDao.upsertMarker(marker)
    }

    suspend fun deleteMarker(markerId: Long) = withContext(Dispatchers.IO) {
        editorDao.deleteMarker(markerId)
    }

    fun observeLoops(trackId: String): Flow<List<LoopPointEntity>> = editorDao.observeLoops(trackId)

    suspend fun saveLoop(loop: LoopPointEntity): Long = withContext(Dispatchers.IO) {
        editorDao.upsertLoop(loop)
    }

    suspend fun deleteLoop(loopId: Long) = withContext(Dispatchers.IO) {
        editorDao.deleteLoop(loopId)
    }

    // Presets
    suspend fun savePreset(id: String, name: String, state: AudioProcessingState) = withContext(Dispatchers.IO) {
        editorDao.upsertPreset(
            AudioPresetEntity(
                id = id,
                name = name,
                isBuiltIn = false,
                stateJson = json.encodeToString(state)
            )
        )
    }

    suspend fun deletePreset(id: String) = withContext(Dispatchers.IO) {
        editorDao.deletePreset(id)
    }

    fun decodePresetState(preset: AudioPresetEntity): AudioProcessingState {
        return runCatching { json.decodeFromString<AudioProcessingState>(preset.stateJson) }
            .getOrDefault(AudioProcessingState())
    }

    // Waveform cache
    suspend fun getWaveformCache(trackId: String): WaveformCacheEntity? = withContext(Dispatchers.IO) {
        editorDao.getWaveformCache(trackId)
    }

    suspend fun saveWaveformCache(cache: WaveformCacheEntity) = withContext(Dispatchers.IO) {
        editorDao.upsertWaveformCache(cache)
    }

    // Export & AI
    suspend fun recordExport(export: ExportHistoryEntity): Long = withContext(Dispatchers.IO) {
        studioDao.insertExport(export)
    }

    suspend fun upsertAiModel(model: AiModelEntity) = withContext(Dispatchers.IO) {
        studioDao.upsertAiModel(model)
    }

    suspend fun deleteAiModel(modelId: String) = withContext(Dispatchers.IO) {
        studioDao.deleteAiModel(modelId)
    }

    suspend fun upsertAiJob(job: AiJobEntity): Long = withContext(Dispatchers.IO) {
        studioDao.upsertAiJob(job)
    }
}
