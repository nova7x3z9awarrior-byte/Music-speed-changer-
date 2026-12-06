package com.example.musicspeed

import android.app.Application
import com.example.musicspeed.ai.StemSeparator
import com.example.musicspeed.data.datastore.SettingsRepository
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.repository.MusicRepository
import com.example.musicspeed.playback.AudioRecorderManager
import com.example.musicspeed.playback.PlaybackCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MusicSpeedApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database by lazy { AppDatabase.getInstance(this) }
    val settingsRepository by lazy { SettingsRepository(this) }
    val musicRepository by lazy { MusicRepository(this, database) }
    val playbackCoordinator by lazy { PlaybackCoordinator(this, musicRepository, settingsRepository) }
    val audioRecorderManager by lazy { AudioRecorderManager(this) }
    val stemSeparator by lazy { StemSeparator(this) }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            musicRepository.ensureBuiltInPresetsSeeded()
        }
    }
}
