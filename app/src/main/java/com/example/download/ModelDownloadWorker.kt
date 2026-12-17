package com.example.download

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.R
import com.example.WordlyApplication
import com.example.data.PersistedDownloadRecord
import com.example.model.ModelFileSpec
import com.example.model.ModelId
import com.example.model.ModelRegistry
import kotlinx.coroutines.CancellationException
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val container by lazy { (applicationContext as WordlyApplication).container }

    override suspend fun doWork(): Result {
        val modelId = ModelId.fromStored(inputData.getString(KEY_MODEL_ID))
        val allowMetered = inputData.getBoolean(KEY_ALLOW_METERED, false)
        val spec = ModelRegistry.byId(modelId)
        val notifId = BASE_NOTIFICATION_ID + modelId.ordinal

        val preferences = container.preferences
        val hfClient = container.huggingFaceClient

        return try {
            setForeground(
                createForegroundInfo(
                    notificationId = notifId,
                    modelId = modelId,
                    title = "Preparing ${spec.displayName}",
                    progress = 0,
                    max = 100,
                    indeterminate = true,
                ),
            )

            // 1. Network check
            val connectivity = applicationContext.getSystemService(ConnectivityManager::class.java)
            val activeNetwork = connectivity?.activeNetwork
            val caps = connectivity?.getNetworkCapabilities(activeNetwork)
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                preferences.saveDownloadRecord(
                    modelId,
                    PersistedDownloadRecord(
                        stateKind = "error",
                        message = "No Internet Connection|Connect to Wi-Fi and tap Retry to resume.",
                    ),
                )
                return Result.failure(workDataOf(KEY_ERROR to "No Internet Connection"))
            }
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!isWifi && !allowMetered) {
                preferences.saveDownloadRecord(
                    modelId,
                    PersistedDownloadRecord(
                        stateKind = "error_cellular",
                        message = "Wi-Fi Recommended|You are on mobile data (${spec.downloadSizeLabel} download). Connect to Wi-Fi or tap Download Anyway.",
                    ),
                )
                return Result.failure(workDataOf(KEY_ERROR to "Wi-Fi required"))
            }

            // 2. Resolve & pin commit SHA + manifest (uses existing pinned manifest if present)
            val manualSha = preferences.getManualPinnedSha(modelId)
            val existingManifest = preferences.getPinnedManifestOnce(modelId)
            val manifest = if (existingManifest != null &&
                existingManifest.repoId == spec.repoId &&
                (manualSha == null || existingManifest.commitSha == manualSha)
            ) {
                existingManifest
            } else {
                hfClient.resolvePinnedManifest(spec, manualSha).also {
                    preferences.savePinnedManifest(modelId, it)
                }
            }

            // 3. Storage check (remaining bytes + 200 MB safety buffer)
            val modelDir = ModelRegistry.modelDir(applicationContext.filesDir, modelId).apply { mkdirs() }
            val totalSizeBytes = manifest.files.sumOf { it.approximateSizeBytes }
            val alreadyOnDisk = manifest.files.sumOf { file ->
                val finalFile = File(modelDir, file.localFileName)
                val partFile = File(modelDir, "${file.localFileName}.part")
                when {
                    finalFile.exists() -> finalFile.length()
                    partFile.exists() -> partFile.length()
                    else -> 0L
                }
            }
            val remainingBytes = max(0L, totalSizeBytes - alreadyOnDisk)
            val requiredWithBuffer = remainingBytes + 200L * 1024L * 1024L
            val freeBytes = StatFs(applicationContext.filesDir.absolutePath).availableBytes
            if (freeBytes < requiredWithBuffer) {
                val neededMb = requiredWithBuffer / (1024 * 1024)
                val freeMb = freeBytes / (1024 * 1024)
                val msg = "Need ~${neededMb} MB free (including safety buffer), but only ${freeMb} MB is available."
                preferences.saveDownloadRecord(
                    modelId,
                    PersistedDownloadRecord(
                        stateKind = "error",
                        message = "Not Enough Storage|$msg",
                        bytesDownloaded = alreadyOnDisk,
                        totalBytes = totalSizeBytes,
                        activeCommitSha = manifest.commitSha,
                    ),
                )
                return Result.failure(workDataOf(KEY_ERROR to msg))
            }

            // 4. Download each file with Range resume + SHA256 verification + 1 automatic checksum retry
            var completedFilesBytes = 0L
            manifest.files.forEachIndexed { index, fileSpec ->
                val finalFile = File(modelDir, fileSpec.localFileName)
                val partFile = File(modelDir, "${fileSpec.localFileName}.part")

                if (finalFile.exists() && verifyFileChecksum(finalFile, fileSpec.sha256)) {
                    completedFilesBytes += finalFile.length()
                    return@forEachIndexed
                }

                var attempts = 0
                var downloadedAndVerified = false
                var lastChecksumError: String? = null

                while (attempts < 2 && !downloadedAndVerified) {
                    attempts++
                    if (isStopped) throw CancellationException("Worker stopped")

                    downloadSingleFileWithResume(
                        modelId = modelId,
                        notificationId = notifId,
                        url = spec.resolveFileUrl(manifest.commitSha, fileSpec),
                        fileSpec = fileSpec,
                        partFile = partFile,
                        completedBeforeThisFile = completedFilesBytes,
                        totalBundleBytes = totalSizeBytes,
                        fileIndex = index + 1,
                        totalFiles = manifest.files.size,
                    )

                    // Verify SHA256 before atomic rename
                    preferences.saveDownloadRecord(
                        modelId,
                        PersistedDownloadRecord(
                            stateKind = "verifying",
                            message = fileSpec.localFileName,
                            bytesDownloaded = completedFilesBytes + partFile.length(),
                            totalBytes = totalSizeBytes,
                            activeCommitSha = manifest.commitSha,
                        ),
                    )
                    setForeground(
                        createForegroundInfo(
                            notificationId = notifId,
                            modelId = modelId,
                            title = "Verifying ${fileSpec.localFileName}",
                            progress = 100,
                            max = 100,
                            indeterminate = true,
                        ),
                    )

                    if (verifyFileChecksum(partFile, fileSpec.sha256)) {
                        if (finalFile.exists()) finalFile.delete()
                        if (!partFile.renameTo(finalFile)) {
                            partFile.copyTo(finalFile, overwrite = true)
                            partFile.delete()
                        }
                        downloadedAndVerified = true
                    } else {
                        lastChecksumError = "Checksum mismatch on ${fileSpec.localFileName} (attempt $attempts/2)."
                        partFile.delete()
                    }
                }

                if (!downloadedAndVerified) {
                    throw IOException(
                        "${lastChecksumError ?: "Checksum verification failed"} Deleted corrupted file; tap Retry to download again.",
                    )
                }

                completedFilesBytes += finalFile.length()
            }

            val totalOnDisk = manifest.files.sumOf { File(modelDir, it.localFileName).length() }
            val hasChecksums = manifest.files.any { !it.sha256.isNullOrBlank() }
            preferences.saveDownloadRecord(
                modelId,
                PersistedDownloadRecord(
                    stateKind = "ready",
                    message = "Ready",
                    bytesDownloaded = totalOnDisk,
                    totalBytes = totalOnDisk,
                    checksumVerified = hasChecksums,
                    verifiedAtEpochMs = System.currentTimeMillis(),
                    activeCommitSha = manifest.commitSha,
                ),
            )
            Result.success()
        } catch (ce: CancellationException) {
            val currentRecord = container.preferences
            val modelDir = ModelRegistry.modelDir(applicationContext.filesDir, modelId)
            val bytesNow = currentBytesInDir(modelDir, spec.files)
            val totalBytes = currentRecord.getPinnedManifestOnce(modelId)?.files?.sumOf { it.approximateSizeBytes }
                ?: spec.totalApproximateBytes
            if (PauseSignalStore.consumePauseRequested(modelId)) {
                currentRecord.saveDownloadRecord(
                    modelId,
                    PersistedDownloadRecord(
                        stateKind = "paused",
                        message = "Paused by user",
                        bytesDownloaded = bytesNow,
                        totalBytes = totalBytes,
                    ),
                )
            }
            Result.failure()
        } catch (t: Throwable) {
            val (title, msg) = HuggingFaceClient.friendlyErrorMessage(t)
            val modelDir = ModelRegistry.modelDir(applicationContext.filesDir, modelId)
            val bytesNow = currentBytesInDir(modelDir, spec.files)
            preferences.saveDownloadRecord(
                modelId,
                PersistedDownloadRecord(
                    stateKind = "error",
                    message = "$title|$msg",
                    bytesDownloaded = bytesNow,
                    totalBytes = spec.totalApproximateBytes,
                ),
            )
            Result.failure(workDataOf(KEY_ERROR to msg))
        }
    }

    private suspend fun downloadSingleFileWithResume(
        modelId: ModelId,
        notificationId: Int,
        url: String,
        fileSpec: ModelFileSpec,
        partFile: File,
        completedBeforeThisFile: Long,
        totalBundleBytes: Long,
        fileIndex: Int,
        totalFiles: Int,
    ) {
        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (existingBytes > fileSpec.approximateSizeBytes && fileSpec.approximateSizeBytes > 0L) {
            partFile.delete()
            existingBytes = 0L
        }

        val requestBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        container.huggingFaceClient.httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 416 && existingBytes > 0L) {
                if (existingBytes >= fileSpec.approximateSizeBytes) return
                partFile.delete()
                existingBytes = 0L
            } else {
                container.huggingFaceClient.ensureSuccess(response, fileSpec.localFileName)
            }

            val appendMode = response.code == 206 && existingBytes > 0L
            if (!appendMode && existingBytes > 0L) {
                partFile.delete()
                existingBytes = 0L
            }

            val body = response.body ?: throw IOException("Empty response body for ${fileSpec.localFileName}")
            val buffer = ByteArray(64 * 1024)
            var currentFileBytes = existingBytes
            var lastUiUpdateMs = 0L
            var lastSpeedSampleMs = System.currentTimeMillis()
            var bytesSinceSpeedSample = 0L
            var currentSpeedBps = 0L

            FileOutputStream(partFile, appendMode).use { out ->
                body.byteStream().use { input ->
                    while (true) {
                        if (isStopped) throw CancellationException("Download stopped")
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        currentFileBytes += read
                        bytesSinceSpeedSample += read

                        val now = System.currentTimeMillis()
                        val elapsedSpeedMs = now - lastSpeedSampleMs
                        if (elapsedSpeedMs >= 800L) {
                            currentSpeedBps = (bytesSinceSpeedSample * 1000L) / max(1L, elapsedSpeedMs)
                            lastSpeedSampleMs = now
                            bytesSinceSpeedSample = 0L
                        }

                        if (now - lastUiUpdateMs >= 450L) {
                            lastUiUpdateMs = now
                            val overallBytes = completedBeforeThisFile + currentFileBytes
                            val pct = if (totalBundleBytes > 0L) {
                                ((overallBytes * 100L) / totalBundleBytes).toInt().coerceIn(0, 100)
                            } else 0

                            setProgress(
                                workDataOf(
                                    KEY_PROGRESS_FILE to fileSpec.localFileName,
                                    KEY_PROGRESS_FILE_INDEX to fileIndex,
                                    KEY_PROGRESS_TOTAL_FILES to totalFiles,
                                    KEY_PROGRESS_BYTES to overallBytes,
                                    KEY_PROGRESS_TOTAL_BYTES to totalBundleBytes,
                                    KEY_PROGRESS_SPEED to currentSpeedBps,
                                ),
                            )
                            setForeground(
                                createForegroundInfo(
                                    notificationId = notificationId,
                                    modelId = modelId,
                                    title = "Downloading ${fileSpec.localFileName} ($fileIndex/$totalFiles)",
                                    progress = pct,
                                    max = 100,
                                    indeterminate = false,
                                    subtitle = "${formatMb(overallBytes)} / ${formatMb(totalBundleBytes)} · ${formatSpeed(currentSpeedBps)}",
                                ),
                            )
                        }
                    }
                    out.flush()
                }
            }
        }
    }

    private fun createForegroundInfo(
        notificationId: Int,
        modelId: ModelId,
        title: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean,
        subtitle: String = "",
    ): ForegroundInfo {
        val channelId = applicationContext.getString(R.string.download_notification_channel_id)
        val openAppIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            applicationContext,
            10 + modelId.ordinal,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val pauseIntent = Intent(applicationContext, DownloadActionReceiver::class.java).apply {
            action = DownloadActionReceiver.ACTION_PAUSE
            putExtra(DownloadActionReceiver.EXTRA_WORK_ID, id.toString())
            putExtra(DownloadActionReceiver.EXTRA_MODEL_ID, modelId.name)
        }
        val pausePending = PendingIntent.getBroadcast(
            applicationContext,
            20 + modelId.ordinal,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelPending = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle.ifBlank { "Offline speech model · Hugging Face" })
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, indeterminate)
            .addAction(0, applicationContext.getString(R.string.action_pause), pausePending)
            .addAction(0, applicationContext.getString(R.string.action_cancel), cancelPending)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun currentBytesInDir(dir: File, files: List<ModelFileSpec>): Long =
        files.sumOf { spec ->
            val f = File(dir, spec.localFileName)
            val p = File(dir, "${spec.localFileName}.part")
            when {
                f.exists() -> f.length()
                p.exists() -> p.length()
                else -> 0L
            }
        }

    companion object {
        const val KEY_MODEL_ID = "model_id"
        const val KEY_ALLOW_METERED = "allow_metered"
        const val KEY_ERROR = "error"

        const val KEY_PROGRESS_FILE = "progress_file"
        const val KEY_PROGRESS_FILE_INDEX = "progress_file_index"
        const val KEY_PROGRESS_TOTAL_FILES = "progress_total_files"
        const val KEY_PROGRESS_BYTES = "progress_bytes"
        const val KEY_PROGRESS_TOTAL_BYTES = "progress_total_bytes"
        const val KEY_PROGRESS_SPEED = "progress_speed"

        private const val BASE_NOTIFICATION_ID = 4101

        fun verifyFileChecksum(file: File, expectedSha256: String?): Boolean {
            if (!file.exists() || file.length() == 0L) return false
            if (expectedSha256.isNullOrBlank()) return true
            val actual = computeSha256(file)
            return actual.equals(expectedSha256.trim(), ignoreCase = true)
        }

        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun formatMb(bytes: Long): String = "%.1f MB".format(bytes / (1024.0 * 1024.0))
        private fun formatSpeed(bps: Long): String =
            if (bps <= 0L) "..." else "%.1f MB/s".format(bps / (1024.0 * 1024.0))
    }
}

object PauseSignalStore {
    private val pausedModels: MutableSet<ModelId> =
        Collections.newSetFromMap(ConcurrentHashMap())

    fun markPauseRequested(modelId: ModelId) {
        pausedModels.add(modelId)
    }

    fun consumePauseRequested(modelId: ModelId): Boolean =
        pausedModels.remove(modelId)
}
