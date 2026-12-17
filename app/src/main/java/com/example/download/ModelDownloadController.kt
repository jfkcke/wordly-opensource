package com.example.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.PersistedDownloadRecord
import com.example.data.WordlyPreferences
import com.example.model.ModelId
import com.example.model.ModelInstallState
import com.example.model.ModelRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class ModelDownloadController(
    private val context: Context,
    private val preferences: WordlyPreferences,
    private val huggingFaceClient: HuggingFaceClient,
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun observeModelState(modelId: ModelId): Flow<ModelInstallState> {
        val workName = uniqueWorkName(modelId)
        val workFlow = workManager.getWorkInfosForUniqueWorkFlow(workName)
        return combine(
            workFlow,
            preferences.downloadRecordFlow(modelId),
            preferences.pinnedManifestFlow(modelId),
        ) { workInfos, record, manifest ->
            val spec = ModelRegistry.byId(modelId)
            val activeInfo = workInfos.firstOrNull {
                it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
            }
            if (activeInfo != null) {
                if (activeInfo.state == WorkInfo.State.ENQUEUED) {
                    return@combine ModelInstallState.Queued("Starting ${spec.displayName} download...")
                }
                val p = activeInfo.progress
                val bytes = p.getLong(ModelDownloadWorker.KEY_PROGRESS_BYTES, record.bytesDownloaded)
                val total = p.getLong(
                    ModelDownloadWorker.KEY_PROGRESS_TOTAL_BYTES,
                    manifest?.files?.sumOf { it.approximateSizeBytes } ?: spec.totalApproximateBytes,
                )
                val fileName = p.getString(ModelDownloadWorker.KEY_PROGRESS_FILE)
                    ?: "Connecting to Hugging Face..."
                val idx = p.getInt(ModelDownloadWorker.KEY_PROGRESS_FILE_INDEX, 1)
                val totalFiles = p.getInt(ModelDownloadWorker.KEY_PROGRESS_TOTAL_FILES, spec.files.size)
                val speed = p.getLong(ModelDownloadWorker.KEY_PROGRESS_SPEED, 0L)

                if (record.stateKind == "verifying") {
                    return@combine ModelInstallState.Verifying(record.message.ifBlank { fileName })
                }
                return@combine ModelInstallState.Downloading(
                    currentFileName = fileName,
                    fileIndex = idx,
                    totalFiles = totalFiles,
                    bytesDownloaded = bytes,
                    totalBytes = total,
                    speedBytesPerSec = speed,
                )
            }

            val modelDir = ModelRegistry.modelDir(context.filesDir, modelId)
            val allFilesPresent = spec.files.isNotEmpty() && spec.files.all {
                val f = File(modelDir, it.localFileName)
                f.exists() && f.length() > 0L
            }

            if (allFilesPresent && record.stateKind != "error" && record.stateKind != "verifying") {
                val totalOnDisk = spec.files.sumOf { File(modelDir, it.localFileName).length() }
                return@combine ModelInstallState.Ready(
                    modelDirPath = modelDir.absolutePath,
                    commitSha = manifest?.commitSha ?: record.activeCommitSha.ifBlank {
                        spec.hardcodedCommitSha ?: "local-import"
                    },
                    totalBytesOnDisk = totalOnDisk,
                    checksumVerified = record.checksumVerified,
                    verifiedAtEpochMs = record.verifiedAtEpochMs,
                )
            }

            when (record.stateKind) {
                "paused" -> ModelInstallState.Paused(
                    bytesDownloaded = record.bytesDownloaded,
                    totalBytes = record.totalBytes.takeIf { it > 0L } ?: spec.totalApproximateBytes,
                    reason = record.message.ifBlank { "Paused" },
                )
                "verifying" -> ModelInstallState.Verifying(record.message.ifBlank { "Checking files..." })
                "error_cellular" -> {
                    val parts = record.message.split("|", limit = 2)
                    ModelInstallState.Error(
                        title = parts.getOrElse(0) { "Wi-Fi Recommended" },
                        message = parts.getOrElse(1) { "Switch to Wi-Fi or choose Download Anyway." },
                        canRetry = true,
                        needsCellularOverride = true,
                    )
                }
                "error" -> {
                    val parts = record.message.split("|", limit = 2)
                    ModelInstallState.Error(
                        title = parts.getOrElse(0) { "Download Error" },
                        message = parts.getOrElse(1) { "Tap Retry to resume." },
                        canRetry = true,
                    )
                }
                else -> {
                    val partBytes = spec.files.sumOf { File(modelDir, "${it.localFileName}.part").length() }
                    if (partBytes > 0L) {
                        ModelInstallState.Paused(
                            bytesDownloaded = partBytes,
                            totalBytes = manifest?.files?.sumOf { it.approximateSizeBytes }
                                ?: spec.totalApproximateBytes,
                            reason = "Partial download saved (${formatMb(partBytes)})",
                        )
                    } else {
                        ModelInstallState.NotInstalled
                    }
                }
            }
        }
    }

    suspend fun startOrResumeDownload(
        modelId: ModelId,
        downloadAnywayOnCellular: Boolean = false,
    ) {
        val spec = ModelRegistry.byId(modelId)
        val settings = preferences.settingsFlow.first()

        // Pre-flight storage check
        val modelDir = ModelRegistry.modelDir(context.filesDir, modelId).apply { mkdirs() }
        // Reuse silero_vad.onnx from another installed model folder if already verified there
        maybeCopySharedVad(modelDir)

        val existingBytes = spec.files.sumOf { file ->
            val f = File(modelDir, file.localFileName)
            val p = File(modelDir, "${file.localFileName}.part")
            when {
                f.exists() -> f.length()
                p.exists() -> p.length()
                else -> 0L
            }
        }
        val remaining = (spec.totalApproximateBytes - existingBytes).coerceAtLeast(0L)
        val requiredWithBuffer = remaining + 200L * 1024L * 1024L
        val freeBytes = StatFs(context.filesDir.absolutePath).availableBytes
        if (freeBytes < requiredWithBuffer) {
            preferences.saveDownloadRecord(
                modelId,
                PersistedDownloadRecord(
                    stateKind = "error",
                    message = "Not Enough Storage|Need ~${requiredWithBuffer / (1024 * 1024)} MB free (including safety buffer), only ${freeBytes / (1024 * 1024)} MB available.",
                    bytesDownloaded = existingBytes,
                    totalBytes = spec.totalApproximateBytes,
                ),
            )
            return
        }

        // Pre-flight Wi-Fi check
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val caps = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            preferences.saveDownloadRecord(
                modelId,
                PersistedDownloadRecord(
                    stateKind = "error",
                    message = "No Internet Connection|Connect to Wi-Fi and tap Download.",
                    bytesDownloaded = existingBytes,
                    totalBytes = spec.totalApproximateBytes,
                ),
            )
            return
        }
        val onWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (settings.wifiOnlyDownloads && !onWifi && !downloadAnywayOnCellular) {
            preferences.saveDownloadRecord(
                modelId,
                PersistedDownloadRecord(
                    stateKind = "error_cellular",
                    message = "Wi-Fi Recommended|You are on cellular data (${spec.downloadSizeLabel} download). Connect to Wi-Fi or tap Download Anyway.",
                    bytesDownloaded = existingBytes,
                    totalBytes = spec.totalApproximateBytes,
                ),
            )
            return
        }

        preferences.saveDownloadRecord(
            modelId,
            PersistedDownloadRecord(
                stateKind = "none",
                bytesDownloaded = existingBytes,
                totalBytes = spec.totalApproximateBytes,
            ),
        )

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(
                workDataOf(
                    ModelDownloadWorker.KEY_MODEL_ID to modelId.name,
                    ModelDownloadWorker.KEY_ALLOW_METERED to (!settings.wifiOnlyDownloads || downloadAnywayOnCellular),
                ),
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        workManager.enqueueUniqueWork(
            uniqueWorkName(modelId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun pauseDownload(modelId: ModelId) {
        PauseSignalStore.markPauseRequested(modelId)
        workManager.cancelUniqueWork(uniqueWorkName(modelId))
    }

    fun cancelAndCleanupPartFiles(modelId: ModelId) {
        workManager.cancelUniqueWork(uniqueWorkName(modelId))
        scope.launch {
            val modelDir = ModelRegistry.modelDir(context.filesDir, modelId)
            modelDir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
            preferences.clearDownloadRecord(modelId)
        }
    }

    suspend fun deleteInstalledModel(modelId: ModelId) = withContext(Dispatchers.IO) {
        workManager.cancelUniqueWork(uniqueWorkName(modelId))
        val modelDir = ModelRegistry.modelDir(context.filesDir, modelId)
        modelDir.deleteRecursively()
        preferences.clearDownloadRecord(modelId)
    }

    suspend fun reverifyInstalledModel(modelId: ModelId): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val spec = ModelRegistry.byId(modelId)
        val modelDir = ModelRegistry.modelDir(context.filesDir, modelId)
        val existingManifest = preferences.getPinnedManifestOnce(modelId)
        val filesToVerify = existingManifest?.files ?: spec.files

        preferences.saveDownloadRecord(
            modelId,
            PersistedDownloadRecord(
                stateKind = "verifying",
                message = "Checking files...",
            ),
        )

        for (fileSpec in filesToVerify) {
            val f = File(modelDir, fileSpec.localFileName)
            if (!f.exists() || f.length() == 0L) {
                val msg = "Missing file: ${fileSpec.localFileName}"
                preferences.saveDownloadRecord(
                    modelId,
                    PersistedDownloadRecord(
                        stateKind = "error",
                        message = "Verification Failed|$msg",
                    ),
                )
                return@withContext false to msg
            }
            if (!fileSpec.sha256.isNullOrBlank()) {
                preferences.saveDownloadRecord(
                    modelId,
                    PersistedDownloadRecord(stateKind = "verifying", message = fileSpec.localFileName),
                )
                val ok = ModelDownloadWorker.verifyFileChecksum(f, fileSpec.sha256)
                if (!ok) {
                    val msg = "SHA256 mismatch on ${fileSpec.localFileName}. Delete or re-download to repair."
                    preferences.saveDownloadRecord(
                        modelId,
                        PersistedDownloadRecord(
                            stateKind = "error",
                            message = "Checksum Mismatch|$msg",
                        ),
                    )
                    return@withContext false to msg
                }
            }
        }

        val totalOnDisk = filesToVerify.sumOf { File(modelDir, it.localFileName).length() }
        val verifiedCount = filesToVerify.count { !it.sha256.isNullOrBlank() }
        preferences.saveDownloadRecord(
            modelId,
            PersistedDownloadRecord(
                stateKind = "ready",
                message = "Ready",
                bytesDownloaded = totalOnDisk,
                totalBytes = totalOnDisk,
                checksumVerified = verifiedCount > 0,
                verifiedAtEpochMs = System.currentTimeMillis(),
                activeCommitSha = existingManifest?.commitSha ?: spec.hardcodedCommitSha ?: "local-import",
            ),
        )
        val note = "All ${filesToVerify.size} files verified ($verifiedCount SHA256 checked, ${formatMb(totalOnDisk)})."
        true to note
    }

    suspend fun importModelFilesFromUris(
        modelId: ModelId,
        uris: List<Uri>,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val spec = ModelRegistry.byId(modelId)
        val expectedNames = spec.files.map { it.localFileName }.toSet()
        val modelDir = ModelRegistry.modelDir(context.filesDir, modelId).apply { mkdirs() }
        maybeCopySharedVad(modelDir)

        var importedCount = 0
        val unmatchedNames = mutableListOf<String>()

        for (uri in uris) {
            val displayName = resolveDisplayName(uri) ?: continue
            if (displayName in expectedNames) {
                val dest = File(modelDir, displayName)
                val temp = File(modelDir, "$displayName.import")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(temp).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@withContext false to "Could not read $displayName"
                if (dest.exists()) dest.delete()
                temp.renameTo(dest)
                importedCount++
            } else {
                unmatchedNames += displayName
            }
        }

        val missing = spec.files.filter { !File(modelDir, it.localFileName).exists() }
        if (missing.isEmpty()) {
            val (_, verifyMsg) = reverifyInstalledModel(modelId)
            return@withContext true to "Imported $importedCount file(s). $verifyMsg"
        }

        val missingList = missing.joinToString(", ") { it.localFileName }
        val extraHint = if (unmatchedNames.isNotEmpty()) " Ignored: ${unmatchedNames.joinToString(", ")}." else ""
        false to "Imported $importedCount file(s). Still missing: $missingList.$extraHint"
    }

    suspend fun fetchAndPinManifestPreview(modelId: ModelId, overrideSha: String? = null): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val spec = ModelRegistry.byId(modelId)
                val manifest = huggingFaceClient.resolvePinnedManifest(spec, overrideSha)
                preferences.savePinnedManifest(modelId, manifest)
                val hashed = manifest.files.count { !it.sha256.isNullOrBlank() }
                "Pinned ${spec.displayName} @ ${manifest.commitSha.take(12)} ($hashed/${manifest.files.size} SHA256 hashes)"
            }
        }

    suspend fun cleanupLegacyModelDirs() = withContext(Dispatchers.IO) {
        val modelsRoot = File(context.filesDir, "models")
        for (legacyName in ModelRegistry.LEGACY_FOLDER_NAMES) {
            val dir = File(modelsRoot, legacyName)
            if (dir.exists()) {
                runCatching { dir.deleteRecursively() }
            }
        }
    }

    private fun maybeCopySharedVad(targetDir: File) {
        val targetVad = File(targetDir, ModelRegistry.SILERO_VAD_FILE_NAME)
        if (targetVad.exists() && targetVad.length() > 0L) return
        val expectedSha = ModelRegistry.SILERO_VAD_SHA256
        for (otherId in ModelId.entries) {
            val candidate = File(ModelRegistry.modelDir(context.filesDir, otherId), ModelRegistry.SILERO_VAD_FILE_NAME)
            if (candidate.exists() && candidate.length() > 0L &&
                ModelDownloadWorker.verifyFileChecksum(candidate, expectedSha)
            ) {
                runCatching {
                    val temp = File(targetDir, "${ModelRegistry.SILERO_VAD_FILE_NAME}.copy")
                    candidate.copyTo(temp, overwrite = true)
                    temp.renameTo(targetVad)
                }
                if (targetVad.exists() && targetVad.length() > 0L) return
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun uniqueWorkName(modelId: ModelId): String = "wordly_dl_${modelId.name}"

    private fun formatMb(bytes: Long): String = "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
