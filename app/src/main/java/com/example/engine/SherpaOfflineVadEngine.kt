package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.SystemClock
import com.example.model.ModelId
import com.example.model.ModelRegistry
import com.example.model.ModelSpec
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

private sealed interface DecodeTask {
    data class Segment(val samples: FloatArray, val label: String) : DecodeTask
    data class FlushBarrier(val ack: CompletableDeferred<Unit>) : DecodeTask
}

/**
 * Unified official sherpa-onnx offline speech engine backed by Silero VAD.
 * Supports NVIDIA Parakeet TDT 0.6B v2 INT8 and Whisper Distil-Large v3.5 INT8 (both English-only, <1 GB).
 */
class SherpaOfflineVadEngine(
    private val context: Context,
    private val spec: ModelSpec,
) : SpeechEngine {

    override val runtimeName: String = "sherpa-onnx · ${spec.displayName}"

    private val _partialText = MutableStateFlow("")
    override val partialText: Flow<String> = _partialText.asStateFlow()

    private val _finalText = MutableSharedFlow<String>(extraBufferCapacity = 32)
    override val finalText: Flow<String> = _finalText.asSharedFlow()

    private val _amplitude = MutableStateFlow(0f)
    override val amplitude: Flow<Float> = _amplitude.asStateFlow()

    private val _metrics = MutableStateFlow(EngineMetrics(runtimeUsed = runtimeName))
    override val metrics: Flow<EngineMetrics> = _metrics.asStateFlow()

    private val workerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "WordlySherpaDecode").apply { isDaemon = true }
    }
    private val workerDispatcher = workerExecutor.asCoroutineDispatcher()
    private val workerScope = CoroutineScope(SupervisorJob() + workerDispatcher)

    private val vadLock = Any()
    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null
    private var decodeChannel: Channel<DecodeTask>? = null

    private var speechStartElapsedMs = 0L
    private var firstTextLogged = false
    private var totalAudioMs = 0L
    private var totalProcessingMs = 0L
    private var lastDecodedText = ""
    private var segmentsQueuedCount = 0

    // Bounded safety buffer for ultra-short taps (< minSpeechDuration) before Stop
    private val fallbackSamples = ArrayList<Float>(MAX_FALLBACK_SAMPLES)

    override suspend fun load(modelDir: File): EngineLoadResult = withContext(workerDispatcher) {
        val startMs = SystemClock.elapsedRealtime()
        val missingFiles = spec.files.filter { fileSpec ->
            val f = File(modelDir, fileSpec.localFileName)
            !f.exists() || f.length() == 0L
        }
        if (missingFiles.isNotEmpty()) {
            return@withContext EngineLoadResult.Failure(
                title = "Model files missing",
                message = "Missing: ${missingFiles.joinToString(", ") { it.localFileName }}",
            )
        }

        val vadFile = File(modelDir, ModelRegistry.SILERO_VAD_FILE_NAME)
        val numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        return@withContext try {
            val sileroConfig = SileroVadModelConfig(
                model = vadFile.absolutePath,
                threshold = 0.42f,
                minSilenceDuration = 0.50f,
                minSpeechDuration = 0.25f,
                windowSize = 512,
                maxSpeechDuration = 15.0f,
            )
            val vadConfig = VadModelConfig(
                sileroVadModelConfig = sileroConfig,
                sampleRate = SAMPLE_RATE_HZ,
                numThreads = 1,
                provider = "cpu",
                debug = false,
            )
            val loadedVad = Vad(assetManager = null, config = vadConfig)

            val modelConfig = when (spec.id) {
                ModelId.PARAKEET_TDT_V2 -> {
                    val transducerCfg = OfflineTransducerModelConfig(
                        encoder = File(modelDir, "encoder.int8.onnx").absolutePath,
                        decoder = File(modelDir, "decoder.int8.onnx").absolutePath,
                        joiner = File(modelDir, "joiner.int8.onnx").absolutePath,
                    )
                    OfflineModelConfig(
                        transducer = transducerCfg,
                        tokens = File(modelDir, "tokens.txt").absolutePath,
                        numThreads = numThreads,
                        debug = false,
                        provider = "cpu",
                        modelType = "nemo_transducer",
                    )
                }

                ModelId.WHISPER_DISTIL_LARGE_V3_5 -> {
                    val whisperCfg = OfflineWhisperModelConfig(
                        encoder = File(modelDir, "distil-large-v3.5-encoder.int8.onnx").absolutePath,
                        decoder = File(modelDir, "distil-large-v3.5-decoder.int8.onnx").absolutePath,
                        language = "en",
                        task = "transcribe",
                        tailPaddings = 1000,
                    )
                    OfflineModelConfig(
                        whisper = whisperCfg,
                        tokens = File(modelDir, "distil-large-v3.5-tokens.txt").absolutePath,
                        numThreads = numThreads,
                        debug = false,
                        provider = "cpu",
                        modelType = "whisper",
                    )
                }
            }

            val recConfig = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = 80, dither = 0f),
                modelConfig = modelConfig,
                decodingMethod = "greedy_search",
            )
            val loadedRecognizer = OfflineRecognizer(assetManager = null, config = recConfig)

            synchronized(vadLock) {
                vad?.release()
                vad = loadedVad
            }
            recognizer?.release()
            recognizer = loadedRecognizer
            ensureDecodeLoopStarted()

            val loadTimeMs = SystemClock.elapsedRealtime() - startMs
            updateMetrics(
                loadTimeMs = loadTimeMs,
                lastChunkMs = 0L,
                note = "Silero VAD + ${spec.displayName} ready ($numThreads threads, English)",
            )
            EngineLoadResult.Success(
                runtimeName = runtimeName,
                loadTimeMs = loadTimeMs,
                detail = "sherpa-onnx C++ INT8 ($numThreads threads, Silero VAD)",
            )
        } catch (oom: OutOfMemoryError) {
            releaseInternal()
            EngineLoadResult.Failure(
                title = "Not Enough RAM",
                message = "Not enough free memory to load ${spec.displayName}. Close other apps or switch to Parakeet TDT 0.6B v2 (~663 MB).",
                isLowRam = true,
            )
        } catch (t: Throwable) {
            releaseInternal()
            EngineLoadResult.Failure(
                title = "Could Not Load ${spec.displayName}",
                message = t.message ?: "Unexpected native initialization error.",
            )
        }
    }

    override suspend fun start() {
        withContext(workerDispatcher) {
            synchronized(vadLock) {
                vad?.reset()
                vad?.clear()
                fallbackSamples.clear()
                segmentsQueuedCount = 0
            }
            speechStartElapsedMs = SystemClock.elapsedRealtime()
            firstTextLogged = false
            totalAudioMs = 0L
            totalProcessingMs = 0L
            lastDecodedText = ""
            _partialText.value = ""
            ensureDecodeLoopStarted()
            updateMetrics(lastChunkMs = 0L, note = "Listening via Silero VAD...")
        }
    }

    override suspend fun feed(audio: FloatArray) {
        if (audio.isEmpty()) return
        val segmentsToQueue = ArrayList<FloatArray>(2)
        var speechDetected = false

        synchronized(vadLock) {
            val activeVad = vad ?: return
            totalAudioMs += (audio.size * 1000L) / SAMPLE_RATE_HZ
            appendFallbackLocked(audio)
            activeVad.acceptWaveform(audio)
            speechDetected = activeVad.isSpeechDetected()
            while (!activeVad.empty()) {
                val segment = activeVad.front()
                activeVad.pop()
                if (segment.samples.isNotEmpty()) {
                    segmentsToQueue.add(segment.samples)
                    segmentsQueuedCount++
                }
            }
        }

        val ch = decodeChannel
        if (ch != null) {
            for (seg in segmentsToQueue) {
                ch.trySend(DecodeTask.Segment(seg, "VAD phrase"))
            }
        }

        if (speechDetected && segmentsToQueue.isEmpty()) {
            updateMetrics(lastChunkMs = 0L, note = "Speech detected · buffering phrase...")
        }
    }

    override suspend fun stop() {
        val pendingSegments = ArrayList<FloatArray>(2)
        var fallbackArray: FloatArray? = null

        synchronized(vadLock) {
            val activeVad = vad
            if (activeVad != null) {
                activeVad.flush()
                while (!activeVad.empty()) {
                    val segment = activeVad.front()
                    activeVad.pop()
                    if (segment.samples.isNotEmpty()) {
                        pendingSegments.add(segment.samples)
                        segmentsQueuedCount++
                    }
                }
            }

            if (pendingSegments.isEmpty() && segmentsQueuedCount == 0 && fallbackSamples.size >= MIN_FALLBACK_SAMPLES) {
                val arr = FloatArray(fallbackSamples.size) { idx -> fallbackSamples[idx] }
                if (computeRms(arr) >= MIN_FALLBACK_RMS) {
                    fallbackArray = arr
                }
            }
            fallbackSamples.clear()
        }

        val ch = decodeChannel ?: return
        for (seg in pendingSegments) {
            ch.send(DecodeTask.Segment(seg, "Final VAD phrase"))
        }
        if (fallbackArray != null) {
            ch.send(DecodeTask.Segment(fallbackArray!!, "Short-clip fallback"))
        }

        val barrier = CompletableDeferred<Unit>()
        ch.send(DecodeTask.FlushBarrier(barrier))
        barrier.await()
        _partialText.value = ""
    }

    override fun release() {
        releaseInternal()
        runCatching { workerScope.cancel() }
        runCatching { workerExecutor.shutdownNow() }
    }

    private fun releaseInternal() {
        runCatching { decodeChannel?.close() }
        decodeChannel = null
        synchronized(vadLock) {
            runCatching { vad?.release() }
            vad = null
        }
        runCatching { recognizer?.release() }
        recognizer = null
    }

    private fun ensureDecodeLoopStarted() {
        if (decodeChannel != null) return
        val channel = Channel<DecodeTask>(Channel.UNLIMITED)
        decodeChannel = channel
        workerScope.launch {
            for (task in channel) {
                when (task) {
                    is DecodeTask.Segment -> decodeSegmentBlocking(task.samples, task.label)
                    is DecodeTask.FlushBarrier -> task.ack.complete(Unit)
                }
            }
        }
    }

    private fun decodeSegmentBlocking(rawSamples: FloatArray, sourceLabel: String) {
        val rec = recognizer ?: return
        if (rawSamples.isEmpty()) return

        val normalized = normalizeQuietAudio(rawSamples)
        val t0 = SystemClock.elapsedRealtime()
        val rawText = try {
            val stream = rec.createStream()
            try {
                stream.acceptWaveform(normalized, SAMPLE_RATE_HZ)
                rec.decode(stream)
                rec.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        } catch (t: Throwable) {
            updateMetrics(
                lastChunkMs = SystemClock.elapsedRealtime() - t0,
                note = "Decode error: ${t.message ?: "unknown"}",
            )
            return
        }

        val procMs = SystemClock.elapsedRealtime() - t0
        totalProcessingMs += procMs
        val cleaned = sanitizeModelOutput(rawText)
        if (cleaned.isNotEmpty()) {
            lastDecodedText = cleaned
            if (!firstTextLogged) {
                firstTextLogged = true
                _metrics.value = _metrics.value.copy(
                    firstTextDelayMs = SystemClock.elapsedRealtime() - speechStartElapsedMs,
                )
            }
            _finalText.tryEmit(cleaned)
            updateMetrics(
                lastChunkMs = procMs,
                note = "$sourceLabel (${rawSamples.size / 16} ms audio -> ${procMs} ms decode)",
            )
        } else {
            updateMetrics(
                lastChunkMs = procMs,
                note = "$sourceLabel skipped (silence / non-speech)",
            )
        }
    }

    private fun sanitizeModelOutput(text: String): String {
        if (text.isBlank()) return ""
        // Strip common Whisper special tokens/artifacts like [BLANK_AUDIO], (music), <|...|>
        val stripped = text
            .replace(SPECIAL_TOKEN_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        if (stripped.equals("[BLANK_AUDIO]", ignoreCase = true) ||
            stripped.equals("(silence)", ignoreCase = true) ||
            stripped.equals("you", ignoreCase = true) && totalAudioMs < 700L
        ) {
            // Leave single short hallucination check conservative; only drop explicit blank tags
            if (stripped.startsWith("[") || stripped.startsWith("(")) return ""
        }
        return stripped
    }

    private fun normalizeQuietAudio(samples: FloatArray): FloatArray {
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        if (peak <= 0.003f || peak >= 0.16f) return samples
        val gain = (0.32f / peak).coerceAtMost(6.0f)
        return FloatArray(samples.size) { i ->
            (samples[i] * gain).coerceIn(-0.98f, 0.98f)
        }
    }

    private fun appendFallbackLocked(chunk: FloatArray) {
        val overflow = (fallbackSamples.size + chunk.size) - MAX_FALLBACK_SAMPLES
        if (overflow > 0) {
            val drop = overflow.coerceAtMost(fallbackSamples.size)
            if (drop > 0) {
                fallbackSamples.subList(0, drop).clear()
            }
        }
        for (s in chunk) {
            if (fallbackSamples.size < MAX_FALLBACK_SAMPLES) {
                fallbackSamples.add(s)
            }
        }
    }

    private fun computeRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (s in samples) sum += s * s
        return sqrt(sum / samples.size).toFloat()
    }

    private fun updateMetrics(
        loadTimeMs: Long = _metrics.value.loadTimeMs,
        lastChunkMs: Long,
        note: String,
    ) {
        val rtf = if (totalAudioMs > 0L && totalProcessingMs > 0L) {
            totalProcessingMs.toFloat() / max(1L, totalAudioMs).toFloat()
        } else {
            0f
        }
        val memInfo = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memInfo)
        val dbgInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(dbgInfo)

        _metrics.value = _metrics.value.copy(
            runtimeUsed = runtimeName,
            loadTimeMs = loadTimeMs,
            lastChunkProcessingMs = lastChunkMs,
            totalAudioMs = totalAudioMs,
            totalProcessingMs = totalProcessingMs,
            realTimeFactor = rtf,
            processPssMb = dbgInfo.totalPss / 1024,
            deviceAvailableRamMb = memInfo.availMem / (1024L * 1024L),
            detectedScript = ScriptDetector.describe(lastDecodedText),
            diagnosticNote = note,
        )
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
        private const val MAX_FALLBACK_SAMPLES = 16_000 * 6
        private const val MIN_FALLBACK_SAMPLES = 16_000 / 4 // 250 ms
        private const val MIN_FALLBACK_RMS = 0.005f

        private val SPECIAL_TOKEN_REGEX = Regex("<\\|[^|]*\\|>|\\[(?:BLANK_AUDIO|MUSIC|APPLAUSE|SILENCE|NOISE)\\]", RegexOption.IGNORE_CASE)
        private val MULTI_SPACE_REGEX = Regex("\\s{2,}")
    }
}
