package com.example.model

import kotlinx.serialization.Serializable
import java.io.File

enum class ModelId(val storageFolderName: String) {
    PARAKEET_TDT_V2("parakeet_tdt_v2_int8"),
    WHISPER_DISTIL_LARGE_V3_5("whisper_distil_large_v3_5_int8"),
    ;

    companion object {
        fun fromStored(raw: String?): ModelId =
            entries.firstOrNull { it.name == raw } ?: PARAKEET_TDT_V2
    }
}

enum class ModelRuntimeKind {
    SHERPA_NEMO_TDT_VAD,
    SHERPA_WHISPER_VAD,
}

@Serializable
data class ModelFileSpec(
    val remotePath: String,
    val localFileName: String,
    val approximateSizeBytes: Long,
    val sha256: String? = null,
    val sourceRepoId: String? = null,
    val sourceCommitSha: String? = null,
)

data class ModelSpec(
    val id: ModelId,
    val displayName: String,
    val shortBadgeLabel: String,
    val subtitle: String,
    val languageSummary: String,
    val repoId: String,
    val hardcodedCommitSha: String?,
    val treeSubPath: String = "",
    val cardPath: String?,
    val runtimeKind: ModelRuntimeKind,
    val files: List<ModelFileSpec>,
    val downloadSizeLabel: String,
    val honestNote: String,
    val recommended: Boolean = false,
) {
    val totalApproximateBytes: Long
        get() = files.sumOf { it.approximateSizeBytes }

    val apiMetadataUrl: String
        get() = "https://huggingface.co/api/models/$repoId"

    fun resolveUrl(commitSha: String, remotePath: String): String =
        "https://huggingface.co/$repoId/resolve/$commitSha/$remotePath"

    fun resolveFileUrl(defaultCommitSha: String, fileSpec: ModelFileSpec): String {
        val repo = fileSpec.sourceRepoId ?: repoId
        val commit = fileSpec.sourceCommitSha ?: defaultCommitSha
        return "https://huggingface.co/$repo/resolve/$commit/${fileSpec.remotePath}"
    }
}

@Serializable
data class PinnedModelManifest(
    val repoId: String,
    val commitSha: String,
    val files: List<ModelFileSpec>,
    val cardNotes: String? = null,
    val pinnedAtEpochMs: Long,
)

sealed interface ModelInstallState {
    data object NotInstalled : ModelInstallState

    data class Queued(val message: String = "Waiting to start...") : ModelInstallState

    data class Downloading(
        val currentFileName: String,
        val fileIndex: Int,
        val totalFiles: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long,
    ) : ModelInstallState

    data class Paused(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val reason: String,
    ) : ModelInstallState

    data class Verifying(val currentFileName: String) : ModelInstallState

    data class Ready(
        val modelDirPath: String,
        val commitSha: String,
        val totalBytesOnDisk: Long,
        val checksumVerified: Boolean,
        val verifiedAtEpochMs: Long,
    ) : ModelInstallState

    data class Error(
        val title: String,
        val message: String,
        val canRetry: Boolean = true,
        val needsCellularOverride: Boolean = false,
    ) : ModelInstallState
}

object ModelRegistry {

    const val SILERO_VAD_FILE_NAME = "silero_vad.onnx"
    private const val SILERO_VAD_REPO = "csukuangfj/vad"
    private const val SILERO_VAD_COMMIT = "fba88cd2e921609e7675c3aaf51e0b9b295da4bc"
    const val SILERO_VAD_SHA256 = "a35ebf52fd3ce5f1469b2a36158dba761bc47b973ea3382b3186ca15b1f5af28"
    private const val SILERO_VAD_SIZE_BYTES = 1_807_522L

    val LEGACY_FOLDER_NAMES = listOf(
        "whisper_small_int8",
        "parakeet_tdt_v3_int8",
    )

    private fun sileroVadFileSpec(): ModelFileSpec = ModelFileSpec(
        remotePath = SILERO_VAD_FILE_NAME,
        localFileName = SILERO_VAD_FILE_NAME,
        approximateSizeBytes = SILERO_VAD_SIZE_BYTES,
        sha256 = SILERO_VAD_SHA256,
        sourceRepoId = SILERO_VAD_REPO,
        sourceCommitSha = SILERO_VAD_COMMIT,
    )

    /**
     * Model 1: NVIDIA Parakeet TDT 0.6B v2 INT8 (~663 MB including Silero VAD)
     * English-only Open ASR Leaderboard #1 (~6.0% avg WER, 6.4% FLEURS) with fast mobile decoding.
     */
    val PARAKEET_TDT_V2 = ModelSpec(
        id = ModelId.PARAKEET_TDT_V2,
        displayName = "Parakeet TDT 0.6B v2",
        shortBadgeLabel = "Parakeet v2 · 663 MB",
        subtitle = "#1 English Benchmark · Fast NeMo TDT + Silero VAD",
        languageSummary = "English-only · ~6.0% WER (Open ASR #1)",
        repoId = "csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8",
        hardcodedCommitSha = "84b478d541cdbf0c296a7ab5f1e20a6f8f998114",
        treeSubPath = "",
        cardPath = "README.md",
        runtimeKind = ModelRuntimeKind.SHERPA_NEMO_TDT_VAD,
        files = listOf(
            ModelFileSpec(
                remotePath = "encoder.int8.onnx",
                localFileName = "encoder.int8.onnx",
                approximateSizeBytes = 652_282_309L,
                sha256 = "92a10bd9c23936ea0566c29f963bc57c2a5df4261b6a8921c39abea66557ca8b",
            ),
            ModelFileSpec(
                remotePath = "decoder.int8.onnx",
                localFileName = "decoder.int8.onnx",
                approximateSizeBytes = 7_257_753L,
                sha256 = "4d097bae3bac5c96018d5293ba39f1b657296102b142affda40378f38b020f41",
            ),
            ModelFileSpec(
                remotePath = "joiner.int8.onnx",
                localFileName = "joiner.int8.onnx",
                approximateSizeBytes = 1_739_080L,
                sha256 = "77a29f3e5ac7d37074e0af465391b80f314015d5b97f0f90c6c7767f1d56f428",
            ),
            ModelFileSpec(
                remotePath = "tokens.txt",
                localFileName = "tokens.txt",
                approximateSizeBytes = 9_384L,
            ),
            sileroVadFileSpec(),
        ),
        downloadSizeLabel = "~663 MB",
        honestNote = "#1 English benchmark under 1 GB (~6.0% avg WER, 6.4% FLEURS) with native punctuation and fastest on-device CPU decoding for 8 GB+ RAM phones.",
        recommended = true,
    )

    /**
     * Model 2: Whisper Distil-Large v3.5 INT8 (~986 MB including Silero VAD)
     * Distilled Whisper Large-v3 English model under 1 GB for strong accent & noise robustness.
     */
    val WHISPER_DISTIL_LARGE_V3_5 = ModelSpec(
        id = ModelId.WHISPER_DISTIL_LARGE_V3_5,
        displayName = "Whisper Distil-Large v3.5",
        shortBadgeLabel = "Distil-v3.5 · 986 MB",
        subtitle = "Distilled Whisper Large-v3 English · Silero VAD",
        languageSummary = "English-only · Whisper Large-v3 Accuracy (<1 GB)",
        repoId = "csukuangfj/sherpa-onnx-whisper-distil-large-v3.5",
        hardcodedCommitSha = "2933155a51e982b9ebd9ca3b7fb80fc78162fa64",
        treeSubPath = "",
        cardPath = null,
        runtimeKind = ModelRuntimeKind.SHERPA_WHISPER_VAD,
        files = listOf(
            ModelFileSpec(
                remotePath = "distil-large-v3.5-encoder.int8.onnx",
                localFileName = "distil-large-v3.5-encoder.int8.onnx",
                approximateSizeBytes = 668_147_593L,
                sha256 = "c30727100ba2dfbe64f2309a2ec44a5049b005d8a6c0acce49952f635083cbdb",
            ),
            ModelFileSpec(
                remotePath = "distil-large-v3.5-decoder.int8.onnx",
                localFileName = "distil-large-v3.5-decoder.int8.onnx",
                approximateSizeBytes = 314_871_757L,
                sha256 = "7cef98c7b5491ba52a520fd61da957a62e6e64c702c6c8aeac8cdfb146cbdb6a",
            ),
            ModelFileSpec(
                remotePath = "distil-large-v3.5-tokens.txt",
                localFileName = "distil-large-v3.5-tokens.txt",
                approximateSizeBytes = 816_730L,
            ),
            sileroVadFileSpec(),
        ),
        downloadSizeLabel = "~986 MB",
        honestNote = "Whisper Large-v3 English accuracy compressed under 1 GB INT8. Excels on diverse accents, technical terms, and noisy rooms (slightly slower CPU decode than Parakeet v2).",
        recommended = false,
    )

    val ALL_MODELS = listOf(PARAKEET_TDT_V2, WHISPER_DISTIL_LARGE_V3_5)

    fun modelDir(filesDir: File, modelId: ModelId): File =
        File(File(filesDir, "models"), modelId.storageFolderName)

    fun byId(modelId: ModelId): ModelSpec =
        ALL_MODELS.first { it.id == modelId }
}
