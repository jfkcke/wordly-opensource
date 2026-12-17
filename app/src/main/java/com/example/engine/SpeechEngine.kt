package com.example.engine

import kotlinx.coroutines.flow.Flow
import java.io.File

data class EngineMetrics(
    val runtimeUsed: String = "Not loaded",
    val loadTimeMs: Long = 0L,
    val firstTextDelayMs: Long? = null,
    val lastChunkProcessingMs: Long = 0L,
    val totalAudioMs: Long = 0L,
    val totalProcessingMs: Long = 0L,
    val realTimeFactor: Float = 0f,
    val processPssMb: Int = 0,
    val deviceAvailableRamMb: Long = 0L,
    val detectedScript: String = "Waiting for speech",
    val diagnosticNote: String = "",
)

sealed interface EngineLoadResult {
    data class Success(
        val runtimeName: String,
        val loadTimeMs: Long,
        val detail: String,
    ) : EngineLoadResult

    data class Failure(
        val title: String,
        val message: String,
        val isLowRam: Boolean = false,
    ) : EngineLoadResult
}

interface SpeechEngine {
    val runtimeName: String
    val partialText: Flow<String>
    val finalText: Flow<String>
    val amplitude: Flow<Float>
    val metrics: Flow<EngineMetrics>

    suspend fun load(modelDir: File): EngineLoadResult
    suspend fun start()
    suspend fun feed(audio: FloatArray)
    suspend fun stop()
    fun release()
}

object ScriptDetector {
    fun describe(text: String): String {
        if (text.isBlank()) return "Waiting for speech"
        val hasLetters = text.any { it.isLetter() }
        return if (hasLetters) "English" else "Numbers / Symbols"
    }
}
