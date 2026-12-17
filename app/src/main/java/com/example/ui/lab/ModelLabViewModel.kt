package com.example.ui.lab

import android.app.ActivityManager
import android.app.Application
import android.net.Uri
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.WordlyApplication
import com.example.audio.AudioCaptureController
import com.example.data.MicTriggerMode
import com.example.data.WordlySettings
import com.example.engine.EngineLoadResult
import com.example.engine.EngineMetrics
import com.example.engine.SpeechEngine
import com.example.ime.ImeStatusHelper
import com.example.ime.TextFormatter
import com.example.model.ModelId
import com.example.model.ModelInstallState
import com.example.model.ModelRegistry
import com.example.model.PinnedModelManifest
import com.example.ui.components.VoiceBarState
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.VoiceGradientPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class LabSessionStatus {
    IDLE,
    LOADING_MODEL,
    LISTENING,
    PROCESSING,
    ERROR,
}

data class ModelLabUiState(
    val sessionStatus: LabSessionStatus = LabSessionStatus.IDLE,
    val statusText: String = "Tap to speak",
    val partialText: String = "",
    val committedText: String = "",
    val amplitude: Float = 0f,
    val metrics: EngineMetrics = EngineMetrics(),
    val ladderLog: List<String> = emptyList(),
    val isEngineLoaded: Boolean = false,
    val freeStorageMb: Long = 0L,
    val availableRamMb: Long = 0L,
    val actionMessage: String? = null,
    val manifestDialogModelId: ModelId? = null,
    val showAdvancedTokenSection: Boolean = false,
) {
    val voiceBarState: VoiceBarState
        get() = when (sessionStatus) {
            LabSessionStatus.IDLE -> VoiceBarState.IDLE
            LabSessionStatus.LOADING_MODEL, LabSessionStatus.PROCESSING -> VoiceBarState.PROCESSING
            LabSessionStatus.LISTENING -> VoiceBarState.LISTENING
            LabSessionStatus.ERROR -> VoiceBarState.ERROR
        }
}

class ModelLabViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as WordlyApplication).container
    private val preferences = container.preferences
    private val downloadController = container.downloadController
    private val tokenKeystore = container.tokenKeystore
    private val engineSelector = container.engineSelector
    private val audioCapture = AudioCaptureController()

    val settings: StateFlow<WordlySettings> = preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WordlySettings())

    val installStates: StateFlow<Map<ModelId, ModelInstallState>> = combine(
        downloadController.observeModelState(ModelId.PARAKEET_TDT_V2),
        downloadController.observeModelState(ModelId.WHISPER_DISTIL_LARGE_V3_5),
    ) { parakeet, distilWhisper ->
        mapOf(
            ModelId.PARAKEET_TDT_V2 to parakeet,
            ModelId.WHISPER_DISTIL_LARGE_V3_5 to distilWhisper,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        mapOf(
            ModelId.PARAKEET_TDT_V2 to ModelInstallState.NotInstalled,
            ModelId.WHISPER_DISTIL_LARGE_V3_5 to ModelInstallState.NotInstalled,
        ),
    )

    val activeInstallState: StateFlow<ModelInstallState> = combine(
        settings,
        installStates,
    ) { s, states ->
        states[s.selectedModelId] ?: ModelInstallState.NotInstalled
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelInstallState.NotInstalled)

    val pinnedManifests: StateFlow<Map<ModelId, PinnedModelManifest?>> = combine(
        preferences.pinnedManifestFlow(ModelId.PARAKEET_TDT_V2),
        preferences.pinnedManifestFlow(ModelId.WHISPER_DISTIL_LARGE_V3_5),
    ) { parakeet, distilWhisper ->
        mapOf(
            ModelId.PARAKEET_TDT_V2 to parakeet,
            ModelId.WHISPER_DISTIL_LARGE_V3_5 to distilWhisper,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _uiState = MutableStateFlow(ModelLabUiState())
    val uiState: StateFlow<ModelLabUiState> = _uiState.asStateFlow()

    private val _resolvedStartAtHome = MutableStateFlow<Boolean?>(null)
    val resolvedStartAtHome: StateFlow<Boolean?> = _resolvedStartAtHome.asStateFlow()

    private var activeEngine: SpeechEngine? = null
    private var loadedModelKey: String? = null
    private var engineCollectorsJob: Job? = null
    private var amplitudeCollectorJob: Job? = null

    init {
        viewModelScope.launch {
            downloadController.cleanupLegacyModelDirs()
            val initialSettings = preferences.settingsFlow.first()
            val snap = ImeStatusHelper.snapshot(getApplication())
            val anyReady = ModelId.entries.any { id ->
                downloadController.observeModelState(id).first() is ModelInstallState.Ready
            }
            _resolvedStartAtHome.value = initialSettings.onboardingCompletedOnce ||
                (snap.micGranted && snap.imeEnabled && snap.imeSelected && anyReady)
            refreshSystemStats()
        }
        refreshSystemStats()
        amplitudeCollectorJob = viewModelScope.launch {
            audioCapture.amplitude.collectLatest { amp ->
                _uiState.value = _uiState.value.copy(amplitude = amp)
            }
        }
    }

    fun refreshSystemStats() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val freeMb = StatFs(app.filesDir.absolutePath).availableBytes / (1024L * 1024L)
            val memInfo = ActivityManager.MemoryInfo()
            app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memInfo)
            val availRam = memInfo.availMem / (1024L * 1024L)
            _uiState.value = _uiState.value.copy(
                freeStorageMb = freeMb,
                availableRamMb = availRam,
            )
        }
    }

    fun setSelectedModel(modelId: ModelId) {
        viewModelScope.launch {
            if (settings.value.selectedModelId != modelId) {
                stopRecordingAndUnload()
                preferences.setSelectedModelId(modelId)
                _uiState.value = _uiState.value.copy(
                    actionMessage = "Active model set to ${ModelRegistry.byId(modelId).displayName}.",
                )
            }
        }
    }

    fun startOrResumeDownload(modelId: ModelId, downloadAnywayOnCellular: Boolean = false) {
        viewModelScope.launch {
            downloadController.startOrResumeDownload(
                modelId,
                downloadAnywayOnCellular = downloadAnywayOnCellular,
            )
        }
    }

    fun pauseDownload(modelId: ModelId) {
        downloadController.pauseDownload(modelId)
    }

    fun cancelDownload(modelId: ModelId) {
        downloadController.cancelAndCleanupPartFiles(modelId)
    }

    fun deleteModel(modelId: ModelId) {
        viewModelScope.launch {
            if (settings.value.selectedModelId == modelId) {
                stopRecordingAndUnload()
            }
            downloadController.deleteInstalledModel(modelId)
            refreshSystemStats()
            // If deleted model was active and the other model is ready, switch automatically
            if (settings.value.selectedModelId == modelId) {
                val otherReady = ModelId.entries.firstOrNull {
                    it != modelId && installStates.value[it] is ModelInstallState.Ready
                }
                if (otherReady != null) {
                    preferences.setSelectedModelId(otherReady)
                }
            }
            _uiState.value = _uiState.value.copy(
                actionMessage = "${ModelRegistry.byId(modelId).displayName} deleted from storage.",
            )
        }
    }

    fun reverifyModel(modelId: ModelId) {
        viewModelScope.launch {
            val (_, message) = downloadController.reverifyInstalledModel(modelId)
            _uiState.value = _uiState.value.copy(actionMessage = message)
        }
    }

    fun importOfflineFiles(modelId: ModelId, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val (_, message) = downloadController.importModelFilesFromUris(modelId, uris)
            refreshSystemStats()
            _uiState.value = _uiState.value.copy(actionMessage = message)
        }
    }

    fun fetchAndPinManifest(modelId: ModelId, overrideSha: String? = null) {
        viewModelScope.launch {
            if (!overrideSha.isNullOrBlank()) {
                preferences.setManualPinnedSha(modelId, overrideSha)
            }
            val result = downloadController.fetchAndPinManifestPreview(modelId, overrideSha)
            _uiState.value = _uiState.value.copy(
                actionMessage = result.fold(
                    onSuccess = { it },
                    onFailure = { "Could not fetch manifest: ${it.message}" },
                ),
            )
        }
    }

    fun openManifestDialog(modelId: ModelId?) {
        _uiState.value = _uiState.value.copy(manifestDialogModelId = modelId)
    }

    fun toggleAdvancedTokenSection() {
        _uiState.value = _uiState.value.copy(
            showAdvancedTokenSection = !_uiState.value.showAdvancedTokenSection,
        )
    }

    fun saveHfToken(rawToken: String) {
        viewModelScope.launch {
            tokenKeystore.saveToken(rawToken)
            _uiState.value = _uiState.value.copy(
                actionMessage = if (rawToken.isBlank()) {
                    "Hugging Face token removed."
                } else {
                    "Hugging Face token encrypted with Android Keystore."
                },
            )
        }
    }

    fun clearHfToken() {
        viewModelScope.launch {
            tokenKeystore.clearToken()
            _uiState.value = _uiState.value.copy(actionMessage = "Hugging Face token cleared.")
        }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { preferences.setWifiOnlyDownloads(enabled) }
    }

    fun setGradientPreset(preset: VoiceGradientPreset) {
        viewModelScope.launch { preferences.setGradientPreset(preset) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setMicTriggerMode(mode: MicTriggerMode) {
        viewModelScope.launch { preferences.setMicTriggerMode(mode) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setHapticsEnabled(enabled) }
    }

    fun setSilenceTimeoutSeconds(seconds: Int) {
        viewModelScope.launch { preferences.setSilenceTimeoutSeconds(seconds) }
    }

    fun setAutoCapitalize(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoCapitalize(enabled) }
    }

    fun setFillerCleanupEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setFillerCleanupEnabled(enabled) }
    }

    fun setOnboardingCompletedOnce(completed: Boolean) {
        viewModelScope.launch { preferences.setOnboardingCompletedOnce(completed) }
    }

    fun clearActionMessage() {
        _uiState.value = _uiState.value.copy(actionMessage = null)
    }

    fun clearTranscript() {
        _uiState.value = _uiState.value.copy(partialText = "", committedText = "")
    }

    fun toggleRecording() {
        when (_uiState.value.sessionStatus) {
            LabSessionStatus.LISTENING, LabSessionStatus.LOADING_MODEL -> stopRecording()
            LabSessionStatus.PROCESSING -> Unit
            LabSessionStatus.IDLE, LabSessionStatus.ERROR -> startRecording()
        }
    }

    private fun startRecording() {
        val currentSettings = settings.value
        val activeModelId = currentSettings.selectedModelId
        val activeSpec = ModelRegistry.byId(activeModelId)
        val modelReady = installStates.value[activeModelId] as? ModelInstallState.Ready
        if (modelReady == null) {
            _uiState.value = _uiState.value.copy(
                sessionStatus = LabSessionStatus.ERROR,
                statusText = "Download ${activeSpec.displayName} first (or switch Active Model).",
            )
            return
        }

        val targetKey = activeModelId.name

        viewModelScope.launch {
            val modelDir = File(modelReady.modelDirPath)
            if (activeEngine != null && loadedModelKey != targetKey) {
                stopRecordingAndUnload()
            }

            if (activeEngine == null) {
                _uiState.value = _uiState.value.copy(
                    sessionStatus = LabSessionStatus.LOADING_MODEL,
                    statusText = "Loading ${activeSpec.displayName} into RAM...",
                )
                val selection = engineSelector.loadModel(
                    spec = activeSpec,
                    modelDir = modelDir,
                )
                when (val res = selection.loadResult) {
                    is EngineLoadResult.Failure -> {
                        _uiState.value = _uiState.value.copy(
                            sessionStatus = LabSessionStatus.ERROR,
                            statusText = "${res.title}: ${res.message}",
                            ladderLog = selection.ladderLog,
                            isEngineLoaded = false,
                        )
                        refreshSystemStats()
                        return@launch
                    }
                    is EngineLoadResult.Success -> {
                        activeEngine = selection.engine
                        loadedModelKey = targetKey
                        attachEngineCollectors(selection.engine!!)
                        _uiState.value = _uiState.value.copy(
                            ladderLog = selection.ladderLog,
                            isEngineLoaded = true,
                        )
                    }
                }
            }

            val engine = activeEngine ?: return@launch
            engine.start()
            _uiState.value = _uiState.value.copy(
                sessionStatus = LabSessionStatus.LISTENING,
                statusText = "Listening (${activeSpec.shortBadgeLabel})...",
                partialText = "",
            )
            audioCapture.start(
                scope = viewModelScope,
                onChunk = { chunk ->
                    engine.feed(chunk)
                },
                onError = { errMsg ->
                    viewModelScope.launch {
                        audioCapture.stop()
                        _uiState.value = _uiState.value.copy(
                            sessionStatus = LabSessionStatus.ERROR,
                            statusText = errMsg,
                        )
                    }
                },
            )
        }
    }

    fun stopRecording() {
        viewModelScope.launch {
            if (_uiState.value.sessionStatus == LabSessionStatus.LISTENING) {
                _uiState.value = _uiState.value.copy(
                    sessionStatus = LabSessionStatus.PROCESSING,
                    statusText = "Decoding speech...",
                )
            }
            audioCapture.stop()
            activeEngine?.stop()
            refreshSystemStats()
            if (_uiState.value.sessionStatus != LabSessionStatus.ERROR) {
                _uiState.value = _uiState.value.copy(
                    sessionStatus = LabSessionStatus.IDLE,
                    statusText = "Tap to speak",
                    partialText = "",
                )
            }
        }
    }

    fun unloadEngine() {
        viewModelScope.launch {
            stopRecordingAndUnload()
            refreshSystemStats()
            _uiState.value = _uiState.value.copy(
                actionMessage = "Model unloaded from RAM.",
            )
        }
    }

    private suspend fun stopRecordingAndUnload() {
        audioCapture.stop()
        engineCollectorsJob?.cancel()
        engineCollectorsJob = null
        withContext(Dispatchers.IO) {
            activeEngine?.release()
        }
        activeEngine = null
        loadedModelKey = null
        _uiState.value = _uiState.value.copy(
            sessionStatus = LabSessionStatus.IDLE,
            statusText = "Tap to speak",
            isEngineLoaded = false,
            partialText = "",
        )
    }

    private fun attachEngineCollectors(engine: SpeechEngine) {
        engineCollectorsJob?.cancel()
        engineCollectorsJob = viewModelScope.launch {
            launch {
                engine.partialText.collectLatest { partial ->
                    val currentSettings = settings.value
                    val formatted = TextFormatter.formatDictation(
                        raw = partial,
                        shouldCapitalize = currentSettings.autoCapitalize,
                        removeFillers = currentSettings.fillerCleanupEnabled,
                    )
                    _uiState.value = _uiState.value.copy(partialText = formatted)
                }
            }
            launch {
                engine.finalText.collect { finalSegment ->
                    val currentSettings = settings.value
                    val existing = _uiState.value.committedText
                    val formatted = TextFormatter.formatDictation(
                        raw = finalSegment,
                        shouldCapitalize = currentSettings.autoCapitalize && existing.isBlank(),
                        removeFillers = currentSettings.fillerCleanupEnabled,
                    )
                    if (formatted.isNotBlank()) {
                        val joined = if (existing.isBlank()) formatted else "$existing $formatted"
                        _uiState.value = _uiState.value.copy(
                            committedText = joined,
                            partialText = "",
                        )
                    }
                }
            }
            launch {
                engine.metrics.collectLatest { m ->
                    _uiState.value = _uiState.value.copy(metrics = m)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeEngine?.release()
        activeEngine = null
        loadedModelKey = null
    }
}
