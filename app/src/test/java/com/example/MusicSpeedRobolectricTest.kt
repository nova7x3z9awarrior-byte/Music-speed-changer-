package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.musicspeed.core.ui.PrecisionSlider
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.local.BuiltInPresets
import com.example.musicspeed.data.local.entity.LoopPointEntity
import com.example.musicspeed.data.local.entity.MarkerEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.MusicalKeyUtils
import com.example.ui.theme.MusicSpeedTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MusicSpeedRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `precision slider plus minus manual entry and reset stay synchronized`() {
        var tempo by mutableFloatStateOf(100f)

        composeRule.setContent {
            MusicSpeedTheme {
                PrecisionSlider(
                    label = "Tempo",
                    value = tempo,
                    minValue = 15f,
                    maxValue = 500f,
                    defaultValue = 100f,
                    step = 1f,
                    decimals = 0,
                    unitSuffix = "%",
                    testTagPrefix = "tempo",
                    onValueChange = { tempo = it }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tempo_value_chip").assertTextContains("100%")

        // Tap Plus -> 101%
        composeRule.onNodeWithTag("tempo_plus_button").performClick()
        composeRule.waitForIdle()
        assertEquals(101f, tempo, 0.01f)
        composeRule.onNodeWithTag("tempo_value_chip").assertTextContains("101%")

        // Tap Minus -> 100%
        composeRule.onNodeWithTag("tempo_minus_button").performClick()
        composeRule.waitForIdle()
        assertEquals(100f, tempo, 0.01f)

        // Manual Entry -> 150%
        composeRule.onNodeWithTag("tempo_value_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("manual_entry_input").performTextReplacement("150")
        composeRule.onNodeWithTag("manual_entry_confirm").performClick()
        composeRule.waitForIdle()
        assertEquals(150f, tempo, 0.01f)
        composeRule.onNodeWithTag("tempo_value_chip").assertTextContains("150%")

        // Clamp upper bound -> 999 clamps to 500
        composeRule.onNodeWithTag("tempo_value_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("manual_entry_input").performTextReplacement("999")
        composeRule.onNodeWithTag("manual_entry_confirm").performClick()
        composeRule.waitForIdle()
        assertEquals(500f, tempo, 0.01f)

        // Reset -> 100%
        composeRule.onNodeWithTag("tempo_reset_button").performClick()
        composeRule.waitForIdle()
        assertEquals(100f, tempo, 0.01f)
    }

    @Test
    fun `musical key transposes accurately with semitones`() {
        assertEquals("C maj", MusicalKeyUtils.formatKey(0, isMinor = false, pitchSemitones = 0f))
        assertEquals("D maj", MusicalKeyUtils.formatKey(0, isMinor = false, pitchSemitones = 2f))
        assertEquals("G#m" == "Abm" || MusicalKeyUtils.formatKey(9, isMinor = true, pitchSemitones = -1f) == "Abm", true)
        assertEquals("Am", MusicalKeyUtils.formatKey(9, isMinor = true, pitchSemitones = 12f))
    }

    @Test
    fun `room database persists tracks markers loops and presets`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val track = TrackEntity(
                id = "t1",
                uriString = "file:///music/test.mp3",
                title = "Studio Test",
                artist = "DSP Artist",
                album = "Lab",
                durationMs = 180_000L,
                format = "MP3",
                sizeBytes = 4_200_000L
            )
            db.trackDao().upsertTrack(track)
            assertEquals("Studio Test", db.trackDao().getTrackById("t1")?.title)

            db.editorDataDao().upsertMarker(MarkerEntity(trackId = "t1", name = "Chorus", timestampMs = 45_000L))
            val markers = db.editorDataDao().observeMarkers("t1").first()
            assertEquals(1, markers.size)
            assertEquals("Chorus", markers.first().name)

            db.editorDataDao().upsertLoop(LoopPointEntity(trackId = "t1", name = "Solo Loop", startMs = 60_000L, endMs = 90_000L))
            val loops = db.editorDataDao().observeLoops("t1").first()
            assertEquals(1, loops.size)

            BuiltInPresets.createBuiltInPresets().forEach { db.editorDataDao().upsertPreset(it) }
            val presets = db.editorDataDao().observePresets().first()
            assertEquals(10, presets.size)
        } finally {
            db.close()
        }
    }
}
