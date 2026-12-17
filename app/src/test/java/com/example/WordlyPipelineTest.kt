package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.engine.ScriptDetector
import com.example.ime.TextFormatter
import com.example.ime.WordlyKeyboardUiState
import com.example.ime.WordlyKeyboardView
import com.example.model.ModelId
import com.example.model.ModelRegistry
import com.example.ui.theme.WordlyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WordlyPipelineTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `text formatter applies filler cleanup and capitalization`() {
        val formatted = TextFormatter.formatDictation(
            raw = "um hello, how are you?",
            shouldCapitalize = true,
            removeFillers = true,
        )
        assertEquals("Hello, how are you?", formatted)

        val untouched = TextFormatter.formatDictation(
            raw = "um hello there",
            shouldCapitalize = false,
            removeFillers = false,
        )
        assertEquals("um hello there", untouched)
    }

    @Test
    fun `script detector identifies english output`() {
        assertEquals("Waiting for speech", ScriptDetector.describe(""))
        assertEquals("English", ScriptDetector.describe("Testing voice keyboard."))
        assertEquals("Numbers / Symbols", ScriptDetector.describe("2026!"))
    }

    @Test
    fun `model registry defines top english models under 1gb with bundled silero vad`() {
        assertEquals(
            listOf(ModelId.PARAKEET_TDT_V2, ModelId.WHISPER_DISTIL_LARGE_V3_5),
            ModelRegistry.ALL_MODELS.map { it.id },
        )
        assertEquals(ModelId.PARAKEET_TDT_V2, ModelId.fromStored("WHISPER_SMALL"))

        for (spec in ModelRegistry.ALL_MODELS) {
            assertTrue(
                "${spec.id} must be under 1 GB (${spec.totalApproximateBytes} bytes)",
                spec.totalApproximateBytes < 1_000_000_000L,
            )
            val vadSpec = spec.files.firstOrNull { it.localFileName == ModelRegistry.SILERO_VAD_FILE_NAME }
            assertTrue("Expected Silero VAD bundled with ${spec.id}", vadSpec != null)
            assertFalse(vadSpec!!.sha256.isNullOrBlank())
            val vadUrl = spec.resolveFileUrl("dummy_commit", vadSpec)
            assertTrue(vadUrl.contains("csukuangfj/vad/resolve/"))
        }

        val parakeetUrl = ModelRegistry.PARAKEET_TDT_V2.resolveFileUrl(
            "abc123",
            ModelRegistry.PARAKEET_TDT_V2.files.first(),
        )
        assertEquals(
            "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/abc123/encoder.int8.onnx",
            parakeetUrl,
        )

        val whisperUrl = ModelRegistry.WHISPER_DISTIL_LARGE_V3_5.resolveFileUrl(
            "def456",
            ModelRegistry.WHISPER_DISTIL_LARGE_V3_5.files.first(),
        )
        assertEquals(
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-distil-large-v3.5/resolve/def456/distil-large-v3.5-encoder.int8.onnx",
            whisperUrl,
        )
    }

    @Test
    fun `keyboard view renders model pill and mic button`() {
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            WordlyTheme {
                WordlyKeyboardView(
                    state = WordlyKeyboardUiState(
                        statusText = "Ready · Tap to speak",
                        isModelInstalled = true,
                        activeModelBadge = "Parakeet v2 · 663 MB",
                        canSwitchModel = true,
                    ),
                    onMicTap = {},
                    onMicHoldStart = {},
                    onMicHoldEnd = {},
                    onSwitchModelClick = {},
                    onOpenAppAction = {},
                    onPunctuationClick = {},
                    onSwitchKeyboardClick = {},
                    onBackspaceStep = {},
                    onSpaceClick = {},
                    onEnterClick = {},
                )
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("ime_model_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ime_mic_button").assertIsDisplayed()
    }
}
