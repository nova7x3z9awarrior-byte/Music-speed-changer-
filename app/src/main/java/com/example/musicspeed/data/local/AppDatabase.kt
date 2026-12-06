package com.example.musicspeed.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.musicspeed.data.local.dao.EditorDataDao
import com.example.musicspeed.data.local.dao.LibraryExtrasDao
import com.example.musicspeed.data.local.dao.StudioJobsDao
import com.example.musicspeed.data.local.dao.TrackDao
import com.example.musicspeed.data.local.entity.*

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        FavoriteEntity::class,
        PlaybackHistoryEntity::class,
        QueueItemEntity::class,
        AudioPresetEntity::class,
        TrackSettingsEntity::class,
        MarkerEntity::class,
        LoopPointEntity::class,
        WaveformCacheEntity::class,
        ExportHistoryEntity::class,
        AiJobEntity::class,
        AiModelEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun libraryExtrasDao(): LibraryExtrasDao
    abstract fun editorDataDao(): EditorDataDao
    abstract fun studioJobsDao(): StudioJobsDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "music_speed_studio.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
