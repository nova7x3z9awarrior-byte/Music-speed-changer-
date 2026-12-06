package com.example.musicspeed.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.musicspeed.data.local.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE ASC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): TrackEntity?

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksSnapshot(): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: TrackEntity)

    @Query(
        "UPDATE tracks SET originalBpm = :bpm, bpmConfidence = :bpmConf, beatOffsetSec = :beatOffset, " +
            "detectedKeyIndex = :keyIndex, detectedKeyIsMinor = :isMinor, keyConfidence = :keyConf, " +
            "a4TuningHz = :a4Hz WHERE id = :trackId"
    )
    suspend fun updateAnalysis(
        trackId: String,
        bpm: Float,
        bpmConf: Float,
        beatOffset: Float,
        keyIndex: Int,
        isMinor: Boolean,
        keyConf: Float,
        a4Hz: Float
    )

    @Query("UPDATE tracks SET manualBpmOverride = :bpm WHERE id = :trackId")
    suspend fun updateManualBpm(trackId: String, bpm: Float?)

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteTrack(trackId: String)
}

@Dao
interface LibraryExtrasDao {
    // Favorites
    @Query("SELECT trackId FROM favorites")
    fun observeFavoriteIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(fav: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE trackId = :trackId")
    suspend fun removeFavorite(trackId: String)

    // History
    @Query("SELECT * FROM playback_history ORDER BY playedAtMs DESC LIMIT 50")
    fun observeHistory(): Flow<List<PlaybackHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entry: PlaybackHistoryEntity)

    @Query("SELECT lastPositionMs FROM playback_history WHERE trackId = :trackId LIMIT 1")
    suspend fun getLastPositionMs(trackId: String): Long?

    // Queue
    @Query("SELECT * FROM playback_queue ORDER BY position ASC")
    fun observeQueue(): Flow<List<QueueItemEntity>>

    @Query("DELETE FROM playback_queue")
    suspend fun clearQueue()

    @Insert
    suspend fun insertQueueItems(items: List<QueueItemEntity>)

    @Query("DELETE FROM playback_queue WHERE queueId = :queueId")
    suspend fun removeQueueItem(queueId: Long)

    // Playlists
    @Query("SELECT * FROM playlists ORDER BY createdAtMs DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    fun observePlaylistTracks(playlistId: Long): Flow<List<PlaylistTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addTrackToPlaylist(entry: PlaylistTrackEntity)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String)
}

@Dao
interface EditorDataDao {
    // Markers
    @Query("SELECT * FROM markers WHERE trackId = :trackId ORDER BY timestampMs ASC")
    fun observeMarkers(trackId: String): Flow<List<MarkerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMarker(marker: MarkerEntity): Long

    @Update
    suspend fun updateMarker(marker: MarkerEntity)

    @Query("DELETE FROM markers WHERE id = :markerId")
    suspend fun deleteMarker(markerId: Long)

    // Saved A-B Loops
    @Query("SELECT * FROM loop_points WHERE trackId = :trackId ORDER BY startMs ASC")
    fun observeLoops(trackId: String): Flow<List<LoopPointEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLoop(loop: LoopPointEntity): Long

    @Query("DELETE FROM loop_points WHERE id = :loopId")
    suspend fun deleteLoop(loopId: Long)

    // Presets
    @Query("SELECT * FROM audio_presets ORDER BY isBuiltIn DESC, name COLLATE NOCASE ASC")
    fun observePresets(): Flow<List<AudioPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreset(preset: AudioPresetEntity)

    @Query("DELETE FROM audio_presets WHERE id = :presetId AND isBuiltIn = 0")
    suspend fun deletePreset(presetId: String)

    // Track settings
    @Query("SELECT * FROM track_settings WHERE trackId = :trackId LIMIT 1")
    suspend fun getTrackSettings(trackId: String): TrackSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTrackSettings(settings: TrackSettingsEntity)

    // Waveform cache
    @Query("SELECT * FROM waveform_cache WHERE trackId = :trackId LIMIT 1")
    suspend fun getWaveformCache(trackId: String): WaveformCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWaveformCache(cache: WaveformCacheEntity)
}

@Dao
interface StudioJobsDao {
    // Export History
    @Query("SELECT * FROM export_history ORDER BY createdAtMs DESC LIMIT 50")
    fun observeExports(): Flow<List<ExportHistoryEntity>>

    @Insert
    suspend fun insertExport(export: ExportHistoryEntity): Long

    // AI Models
    @Query("SELECT * FROM ai_models ORDER BY isDefault DESC, installedAtMs DESC")
    fun observeAiModels(): Flow<List<AiModelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAiModel(model: AiModelEntity)

    @Query("DELETE FROM ai_models WHERE id = :modelId")
    suspend fun deleteAiModel(modelId: String)

    // AI Jobs
    @Query("SELECT * FROM ai_jobs ORDER BY createdAtMs DESC LIMIT 30")
    fun observeAiJobs(): Flow<List<AiJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAiJob(job: AiJobEntity): Long
}
