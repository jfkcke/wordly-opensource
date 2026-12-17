package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Captures 16 kHz mono PCM16 audio via VOICE_RECOGNITION in 160 ms (2560-sample) chunks.
 * Computes fast-attack, slower-release loudness in [0f, 1f]. Never logs or stores raw audio.
 */
class AudioCaptureController {

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private var captureJob: Job? = null
    private val recordLock = Any()
    @Volatile
    private var activeAudioRecord: AudioRecord? = null
    @Volatile
    private var stopRequested = false
    private var smoothedLevel = 0f

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onChunk: suspend (FloatArray) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (captureJob?.isActive == true) return

        val minBufferBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufferBytes <= 0) {
            onError("Microphone hardware does not support 16 kHz mono capture.")
            return
        }

        val chunkBytes = CHUNK_SAMPLES * 2
        val bufferSizeBytes = maxOf(minBufferBytes * 2, chunkBytes * 4)

        val audioRecord = try {
            createBestAudioRecord(bufferSizeBytes)
        } catch (se: SecurityException) {
            onError("Microphone permission is missing.")
            return
        } catch (t: Throwable) {
            onError("Unable to open microphone: ${t.message ?: "unknown error"}")
            return
        }

        if (audioRecord == null || audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord?.release()
            onError("Microphone failed to initialize.")
            return
        }

        stopRequested = false
        activeAudioRecord = audioRecord
        smoothedLevel = 0f
        _amplitude.value = 0f
        _isRecording.value = true

        captureJob = scope.launch(Dispatchers.IO) {
            val pcmBuffer = ShortArray(CHUNK_SAMPLES)
            try {
                audioRecord.startRecording()
                while (currentCoroutineContext().isActive && !stopRequested) {
                    var offset = 0
                    while (offset < CHUNK_SAMPLES && currentCoroutineContext().isActive && !stopRequested) {
                        val read = audioRecord.read(
                            pcmBuffer,
                            offset,
                            CHUNK_SAMPLES - offset,
                            AudioRecord.READ_BLOCKING,
                        )
                        if (stopRequested || !currentCoroutineContext().isActive) {
                            if (read > 0) offset += read
                            break
                        }
                        if (read < 0) {
                            onError("Microphone read interrupted (code $read).")
                            return@launch
                        }
                        offset += read
                    }

                    if (offset > 0) {
                        val floats = FloatArray(offset)
                        var sumSquares = 0.0
                        for (i in 0 until offset) {
                            val sample = pcmBuffer[i] / 32768f
                            floats[i] = sample
                            sumSquares += sample * sample
                        }

                        val rms = sqrt(sumSquares / offset).toFloat()
                        // Perceptual scaling so normal speaking volume animates bars clearly & triggers VAD
                        val normalized = min(1f, (sqrt(rms) * 1.9f).coerceIn(0f, 1f))
                        val alpha = if (normalized > smoothedLevel) 0.58f else 0.16f
                        smoothedLevel = alpha * normalized + (1f - alpha) * smoothedLevel
                        _amplitude.value = smoothedLevel

                        onChunk(floats)
                    }

                    if (stopRequested || !currentCoroutineContext().isActive) break
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (!stopRequested) {
                    onError("Microphone error: ${t.message ?: "stopped unexpectedly"}")
                }
            } finally {
                synchronized(recordLock) {
                    if (activeAudioRecord === audioRecord) {
                        activeAudioRecord = null
                    }
                    _isRecording.value = false
                    _amplitude.value = 0f
                    runCatching {
                        if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            audioRecord.stop()
                        }
                    }
                    runCatching { audioRecord.release() }
                }
            }
        }
    }

    suspend fun stop() {
        stopRequested = true
        val job = captureJob
        captureJob = null
        synchronized(recordLock) {
            runCatching {
                val record = activeAudioRecord
                if (record != null && record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            }
        }
        if (job != null) {
            val finishedGracefully = withTimeoutOrNull(2_000L) {
                job.join()
                true
            } ?: false
            if (!finishedGracefully) {
                job.cancel()
                job.join()
            }
        }
        _isRecording.value = false
        _amplitude.value = 0f
        smoothedLevel = 0f
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecord(bufferSizeBytes: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
        )
        var lastError: Throwable? = null
        for (src in sources) {
            try {
                val rec = AudioRecord(
                    src,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes,
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec
                }
                rec.release()
            } catch (se: SecurityException) {
                throw se
            } catch (t: Throwable) {
                lastError = t
            }
        }
        if (lastError != null) throw lastError
        return null
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val CHUNK_SAMPLES = 2_560 // 160 ms at 16 kHz
    }
}
