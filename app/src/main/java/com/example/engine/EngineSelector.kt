package com.example.engine

import android.content.Context
import com.example.model.ModelSpec
import java.io.File

/**
 * Loads the active English speech model (Parakeet TDT 0.6B v2 INT8 or Whisper Distil-Large v3.5 INT8)
 * using the official sherpa-onnx C++ Android engine + Silero VAD.
 */
class EngineSelector(private val context: Context) {

    data class SelectionResult(
        val engine: SpeechEngine?,
        val loadResult: EngineLoadResult,
        val ladderLog: List<String>,
    )

    suspend fun loadModel(
        spec: ModelSpec,
        modelDir: File,
    ): SelectionResult {
        val log = mutableListOf<String>()
        val engine = SherpaOfflineVadEngine(
            context = context,
            spec = spec,
        )
        return when (val res = engine.load(modelDir)) {
            is EngineLoadResult.Success -> {
                log += "${spec.displayName} loaded via sherpa-onnx + Silero VAD in ${res.loadTimeMs} ms"
                SelectionResult(engine, res, log)
            }
            is EngineLoadResult.Failure -> {
                log += "${spec.displayName} failed: ${res.message}"
                engine.release()
                SelectionResult(null, res, log)
            }
        }
    }
}
