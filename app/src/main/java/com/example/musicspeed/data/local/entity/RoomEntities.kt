package com.example.musicspeed.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val format: String,
    val sizeBytes: Long,
    val sampleRate: Int = 44100,
    val bitrateKbps: Int = 0,
    val folderPath: String = "",
    val artworkUri: String? = null,
    val dateAddedMs: Long = System.currentTimeMillis(),
    val lastModifiedMs: Long = System.currentTimeMillis(),
    val originalBpm: Float = 0f,
    val bpmConfidence: Float = 0f,
    val beatOffsetSec: Float = 0f,
    val detectedKeyIndex: Int = -1,
    val detectedKeyIsMinor: Boolean = false,
    val keyConfidence: Float = 0f,
    val a4TuningHz: Float = 440f,
    val manualBpmOverride: Float? = null
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId", "position"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId"), Index("trackId")]
)
data class PlaylistTrackEntity(
    val playlistId: Long,
    val trackId: String,
    val position: Int
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val trackId: String,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "playback_history")
data class PlaybackHistoryEntity(
    @PrimaryKey val trackId: String,
    val playedAtMs: Long = System.currentTimeMillis(),
    val lastPositionMs: Long = 0L
)

@Entity(tableName = "playback_queue")
data class QueueItemEntity(
    @PrimaryKey(autoGenerate = true) val queueId: Long = 0L,
    val trackId: String,
    val position: Int
)

@Entity(tableName = "audio_presets")
data class AudioPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val isBuiltIn: Boolean,
    val stateJson: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "track_settings")
data class TrackSettingsEntity(
    @PrimaryKey val trackId: String,
    val stateJson: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "markers",
    indices = [Index("trackId")]
)
data class MarkerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val name: String,
    val timestampMs: Long,
    val colorHex: Long = 0xFF00E5FF
)

@Entity(
    tableName = "loop_points",
    indices = [Index("trackId")]
)
data class LoopPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val name: String,
    val startMs: Long,
    val endMs: Long
)

@Entity(tableName = "waveform_cache")
data class WaveformCacheEntity(
    @PrimaryKey val trackId: String,
    val peaksFilePath: String,
    val peakCount: Int,
    val durationMs: Long,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "export_history")
data class ExportHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceTrackId: String,
    val outputFileName: String,
    val outputUriString: String,
    val format: String,
    val regionLabel: String,
    val status: String,
    val sizeBytes: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "ai_jobs")
data class AiJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val modelId: String,
    val stemCount: Int,
    val status: String, // QUEUED, RUNNING, COMPLETED, CANCELLED, FAILED
    val progress: Float = 0f,
    val outputDirPath: String = "",
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "ai_models")
data class AiModelEntity(
    @PrimaryKey val id: String,
    val name: String,
    val family: String, // Demucs / BS-RoFormer / Custom ONNX
    val stemCount: Int, // 4 or 6
    val filePath: String,
    val sizeBytes: Long,
    val isDefault: Boolean = false,
    val installedAtMs: Long = System.currentTimeMillis()
)
