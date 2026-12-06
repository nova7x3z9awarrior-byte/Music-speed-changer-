package com.example.musicspeed.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.musicspeed.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "music_speed_settings")

@Serializable
data class AppSettings(
    // UI & Theme
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentPalette: AccentPalette = AccentPalette.CYAN,
    val layoutDensity: LayoutDensity = LayoutDensity.STANDARD,
    val waveformHeightDp: Int = 140,
    val showArtworkInPlayer: Boolean = true,

    // Playback defaults
    val defaultTempoPercent: Float = 100f,
    val defaultPitchSemitones: Float = 0f,
    val defaultVolume: Float = 1.0f,
    val seekJumpSeconds: Int = 10,
    val rememberLastPosition: Boolean = true,
    val rememberPerTrackSettings: Boolean = true,
    val autoNextTrack: Boolean = true,

    // Slider & Precision controls
    val tempoIncrementPercent: Float = 1f,
    val pitchIncrementSemitones: Float = 0.5f,
    val semitoneSnap: Boolean = false,
    val pressHoldRepeat: Boolean = true,
    val sliderPrecisionDecimals: Int = 1,

    // Audio Engine
    val preferredSampleRate: Int = 44100,
    val lowLatencyBuffer: Boolean = true,
    val lowMemoryAiMode: Boolean = false,

    // Editor Layout & Customization
    val activeEditorLayout: EditorLayoutPreset = EditorLayoutPreset.PITCH_TEMPO,
    val customVisibility: EditorComponentVisibility = EditorComponentVisibility()
)

class SettingsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private object Keys {
        val SETTINGS_JSON = stringPreferencesKey("app_settings_json")
        val LAST_TRACK_ID = stringPreferencesKey("last_track_id")
        val SAVED_FOLDERS = stringSetPreferencesKey("saved_saf_folders")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            val raw = prefs[Keys.SETTINGS_JSON]
            if (raw.isNullOrBlank()) {
                AppSettings()
            } else {
                runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
            }
        }

    val lastTrackIdFlow: Flow<String?> = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { it[Keys.LAST_TRACK_ID] }

    val savedFoldersFlow: Flow<Set<String>> = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { it[Keys.SAVED_FOLDERS] ?: emptySet() }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.SETTINGS_JSON]?.let {
                runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull()
            } ?: AppSettings()
            val updated = transform(current)
            prefs[Keys.SETTINGS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun setLastTrackId(trackId: String?) {
        context.settingsDataStore.edit { prefs ->
            if (trackId == null) prefs.remove(Keys.LAST_TRACK_ID)
            else prefs[Keys.LAST_TRACK_ID] = trackId
        }
    }

    suspend fun addSavedFolder(treeUri: String) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_FOLDERS] ?: emptySet()
            prefs[Keys.SAVED_FOLDERS] = current + treeUri
        }
    }

    suspend fun removeSavedFolder(treeUri: String) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_FOLDERS] ?: emptySet()
            prefs[Keys.SAVED_FOLDERS] = current - treeUri
        }
    }
}
