package com.example.ime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.WordlyApplication
import com.example.audio.AudioCaptureController
import com.example.data.MicTriggerMode
import com.example.data.WordlySettings
import com.example.engine.EngineLoadResult
import com.example.engine.SpeechEngine
import com.example.model.ModelId
import com.example.model.ModelInstallState
import com.example.model.ModelRegistry
import com.example.ui.components.VoiceBarState
import com.example.ui.theme.WordlyTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class WordlyImeService :
    InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry

    private val store = ViewModelStore()
    override val viewModelStore: ViewModelStore get() = store

    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container by lazy { (application as WordlyApplication).container }
    private val audioCapture = AudioCaptureController()

    private val uiState = MutableStateFlow(WordlyKeyboardUiState())
    private var settings = WordlySettings()
    private var latestInstallState: ModelInstallState = ModelInstallState.NotInstalled
    private val installedModelsMap = MutableStateFlow<Map<ModelId, Boolean>>(emptyMap())

    private var activeEngine: SpeechEngine? = null
    private var loadedModelKey: String? = null
    private var engineCollectorsJob: Job? = null
    private var idleUnloadJob: Job? = null
    private var silenceMonitorJob: Job? = null
    private var activeLoadDeferred: CompletableDeferred<Boolean>? = null

    private var keyboardView: ComposeView? = null
    private var isKeyboardVisible = false
    private var shouldCapitalizeUtterance = false
    private var composingSupportedInField = true
    private var lastSpeechActiveMs = 0L
    private var activePartialRaw = ""
    private var lastTypingFailureNote: String? = null

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        serviceScope.launch {
            container.preferences.settingsFlow.collectLatest { s ->
                val previous = settings
                settings = s
                val newKey = engineConfigKey(s)
                if (activeEngine != null && loadedModelKey != null && loadedModelKey != newKey && !uiState.value.isRecording) {
                    releaseEngine()
                }
                refreshIdleStatusAndAppearance()
                if (previous.selectedModelId != s.selectedModelId &&
                    isKeyboardVisible &&
                    !uiState.value.isPasswordField &&
                    hasMicPermission()
                ) {
                    resolveReadyModelDirOnDisk(s.selectedModelId)?.let { dir ->
                        triggerPreloadIfNeeded(s.selectedModelId, dir)
                    }
                }
            }
        }

        serviceScope.launch {
            container.preferences.settingsFlow
                .map { it.selectedModelId }
                .distinctUntilChanged()
                .flatMapLatest { modelId ->
                    container.downloadController.observeModelState(modelId)
                }
                .collectLatest { st ->
                    latestInstallState = st
                    refreshIdleStatusAndAppearance()
                    if (st is ModelInstallState.Ready &&
                        isKeyboardVisible &&
                        !uiState.value.isPasswordField &&
                        hasMicPermission()
                    ) {
                        triggerPreloadIfNeeded(
                            settings.selectedModelId,
                            File(st.modelDirPath),
                        )
                    }
                }
        }

        // Observe install status of all models so the keyboard model pill knows what's installed
        ModelId.entries.forEach { modelId ->
            serviceScope.launch {
                container.downloadController.observeModelState(modelId).collectLatest { st ->
                    val current = installedModelsMap.value.toMutableMap()
                    current[modelId] = st is ModelInstallState.Ready
                    installedModelsMap.value = current
                    refreshIdleStatusAndAppearance()
                }
            }
        }

        serviceScope.launch {
            audioCapture.amplitude.collectLatest { amp ->
                if (amp >= SPEECH_AMPLITUDE_THRESHOLD) {
                    lastSpeechActiveMs = SystemClock.elapsedRealtime()
                }
                uiState.value = uiState.value.copy(amplitude = amp)
            }
        }
    }

    override fun onCreateInputView(): View {
        attachViewTreeOwners()
        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val state by uiState.collectAsStateWithLifecycle()
                val currentSettings by container.preferences.settingsFlow.collectAsStateWithLifecycle(
                    initialValue = settings,
                )
                WordlyTheme(themeMode = currentSettings.themeMode) {
                    WordlyKeyboardView(
                        state = state,
                        onMicTap = { onMicTap() },
                        onMicHoldStart = { onMicHoldStart() },
                        onMicHoldEnd = { onMicHoldEnd() },
                        onSwitchModelClick = { cycleActiveModel() },
                        onOpenAppAction = { openMainAppForSetup() },
                        onPunctuationClick = { symbol -> insertLiteral(symbol) },
                        onSwitchKeyboardClick = { switchKeyboard() },
                        onBackspaceStep = { handleBackspace() },
                        onSpaceClick = { insertLiteral(" ") },
                        onEnterClick = { handleEnterAction() },
                    )
                }
            }
        }
        keyboardView = view
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        attachViewTreeOwners()
        isKeyboardVisible = true
        lastTypingFailureNote = null
        idleUnloadJob?.cancel()

        if (lifecycleRegistry.currentState != Lifecycle.State.RESUMED &&
            lifecycleRegistry.currentState != Lifecycle.State.DESTROYED
        ) {
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        val isPassword = TextFormatter.isPasswordField(info)
        composingSupportedInField = TextFormatter.supportsComposingText(info)
        val enterType = TextFormatter.resolveEnterActionLabel(info)
        val hasMic = hasMicPermission()
        val canSwitch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { shouldOfferSwitchingToNextInputMethod() }.getOrDefault(true)
        } else {
            true
        }

        if (isPassword && uiState.value.isRecording) {
            serviceScope.launch { stopRecordingInternal(commitPending = false) }
        }

        uiState.value = uiState.value.copy(
            isPasswordField = isPassword,
            hasMicPermission = hasMic,
            enterKeyType = enterType,
            canSwitchIme = canSwitch,
        )

        val readyDir = resolveReadyModelDirOnDisk(settings.selectedModelId)
        if (!isPassword && hasMic && readyDir != null) {
            triggerPreloadIfNeeded(settings.selectedModelId, readyDir)
        }
        refreshIdleStatusAndAppearance()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        onKeyboardClosed()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        onKeyboardClosed()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (uiState.value.isRecording) {
            serviceScope.launch { stopRecordingInternal(commitPending = true) }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            serviceScope.launch {
                stopRecordingInternal(commitPending = true)
                releaseEngine()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        idleUnloadJob?.cancel()
        silenceMonitorJob?.cancel()
        activeLoadDeferred?.cancel()
        activeLoadDeferred = null
        engineCollectorsJob?.cancel()
        runCatching {
            activeEngine?.release()
            activeEngine = null
            loadedModelKey = null
        }
        serviceScope.cancel()
        store.clear()
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
    }

    private fun cycleActiveModel() {
        if (uiState.value.isRecording) return
        performHapticTick()
        val installedIds = ModelId.entries.filter { resolveReadyModelDirOnDisk(it) != null }
        if (installedIds.size <= 1) {
            openMainAppForSetup()
            return
        }
        val currentIdx = installedIds.indexOf(settings.selectedModelId)
        val nextId = installedIds[(currentIdx + 1) % installedIds.size]
        serviceScope.launch {
            container.preferences.setSelectedModelId(nextId)
        }
    }

    private fun resolveReadyModelDirOnDisk(modelId: ModelId): File? {
        if (modelId == settings.selectedModelId) {
            val readyState = latestInstallState as? ModelInstallState.Ready
            if (readyState != null) {
                val candidate = File(readyState.modelDirPath)
                if (candidate.exists()) return candidate
            }
        }
        val spec = ModelRegistry.byId(modelId)
        val dir = ModelRegistry.modelDir(filesDir, modelId)
        val present = spec.files.isNotEmpty() && spec.files.all {
            val f = File(dir, it.localFileName)
            f.exists() && f.length() > 0L
        }
        return if (present) dir else null
    }

    private fun triggerPreloadIfNeeded(
        modelId: ModelId,
        modelDir: File,
    ) {
        val targetKey = modelId.name
        if ((activeEngine != null && loadedModelKey == targetKey) || activeLoadDeferred?.isActive == true) {
            return
        }
        serviceScope.launch {
            ensureEngineLoaded(modelId, modelDir)
        }
    }

    private fun onKeyboardClosed() {
        isKeyboardVisible = false
        if (uiState.value.isRecording) {
            serviceScope.launch { stopRecordingInternal(commitPending = true) }
        }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
        scheduleIdleUnload()
    }

    private fun scheduleIdleUnload() {
        idleUnloadJob?.cancel()
        idleUnloadJob = serviceScope.launch {
            delay(IDLE_UNLOAD_DELAY_MS)
            if (!isKeyboardVisible && !uiState.value.isRecording) {
                releaseEngine()
            }
        }
    }

    private fun attachViewTreeOwners() {
        val decor = window?.window?.decorView ?: return
        decor.setViewTreeLifecycleOwner(this)
        decor.setViewTreeViewModelStoreOwner(this)
        decor.setViewTreeSavedStateRegistryOwner(this)
    }

    private fun onMicTap() {
        performHapticTick()
        if (!hasMicPermission()) {
            openMainAppForSetup()
            return
        }
        if (uiState.value.isRecording) {
            serviceScope.launch { stopRecordingInternal(commitPending = true) }
        } else {
            serviceScope.launch { startRecordingInternal() }
        }
    }

    private fun onMicHoldStart() {
        performHapticTick()
        if (!hasMicPermission()) {
            openMainAppForSetup()
            return
        }
        if (!uiState.value.isRecording) {
            serviceScope.launch { startRecordingInternal() }
        }
    }

    private fun onMicHoldEnd() {
        if (uiState.value.isRecording) {
            performHapticTick()
            serviceScope.launch { stopRecordingInternal(commitPending = true) }
        }
    }

    private suspend fun startRecordingInternal() {
        if (!isKeyboardVisible || uiState.value.isPasswordField) return
        if (!hasMicPermission()) {
            openMainAppForSetup()
            return
        }
        val activeModelId = settings.selectedModelId
        val activeSpec = ModelRegistry.byId(activeModelId)
        val readyDir = resolveReadyModelDirOnDisk(activeModelId)
        if (readyDir == null) {
            uiState.value = uiState.value.copy(
                voiceBarState = VoiceBarState.ERROR,
                statusText = "Download ${activeSpec.displayName} in Wordly first",
            )
            return
        }

        lastTypingFailureNote = null
        idleUnloadJob?.cancel()
        val targetKey = engineConfigKey(settings)
        if (activeEngine == null || loadedModelKey != targetKey) {
            uiState.value = uiState.value.copy(
                voiceBarState = VoiceBarState.PROCESSING,
                statusText = "Warming up ${activeSpec.displayName}...",
            )
            val loaded = ensureEngineLoaded(activeModelId, readyDir)
            if (!loaded) return
        }

        val engine = activeEngine ?: return
        val ic = currentInputConnection
        if (ic == null) {
            uiState.value = uiState.value.copy(
                voiceBarState = VoiceBarState.ERROR,
                statusText = "Tap inside a text box before speaking",
            )
            return
        }
        val editorType = currentInputEditorInfo?.inputType ?: 0
        shouldCapitalizeUtterance = settings.autoCapitalize &&
            (ic.getCursorCapsMode(editorType) != 0 || ic.getTextBeforeCursor(2, 0).isNullOrEmpty())
        activePartialRaw = ""

        engine.start()
        lastSpeechActiveMs = SystemClock.elapsedRealtime()
        uiState.value = uiState.value.copy(
            isRecording = true,
            voiceBarState = VoiceBarState.LISTENING,
            statusText = "Listening · ${activeSpec.shortBadgeLabel}",
        )

        audioCapture.start(
            scope = serviceScope,
            onChunk = { chunk ->
                if (isKeyboardVisible) {
                    engine.feed(chunk)
                }
            },
            onError = { err ->
                serviceScope.launch {
                    audioCapture.stop()
                    uiState.value = uiState.value.copy(
                        isRecording = false,
                        voiceBarState = VoiceBarState.ERROR,
                        statusText = err,
                    )
                }
            },
        )
        startSilenceWatcher()
    }

    private suspend fun stopRecordingInternal(commitPending: Boolean) {
        silenceMonitorJob?.cancel()
        silenceMonitorJob = null
        if (uiState.value.isRecording) {
            uiState.value = uiState.value.copy(
                isRecording = false,
                voiceBarState = VoiceBarState.PROCESSING,
                statusText = "Decoding speech...",
            )
        }
        audioCapture.stop()
        if (commitPending) {
            activeEngine?.stop()
        } else {
            activePartialRaw = ""
            currentInputConnection?.finishComposingText()
        }
        refreshIdleStatusAndAppearance()
        if (!isKeyboardVisible) {
            scheduleIdleUnload()
        }
    }

    private fun startSilenceWatcher() {
        silenceMonitorJob?.cancel()
        val timeoutSec = settings.silenceTimeoutSeconds
        if (timeoutSec <= 0) return

        silenceMonitorJob = serviceScope.launch {
            val timeoutMs = timeoutSec * 1000L
            while (isActive && uiState.value.isRecording) {
                delay(400L)
                if (!isKeyboardVisible) {
                    stopRecordingInternal(commitPending = true)
                    break
                }
                val idleMs = SystemClock.elapsedRealtime() - lastSpeechActiveMs
                if (idleMs >= timeoutMs) {
                    stopRecordingInternal(commitPending = true)
                    break
                }
            }
        }
    }

    private suspend fun ensureEngineLoaded(
        modelId: ModelId,
        modelDir: File,
    ): Boolean {
        val targetKey = modelId.name
        if (activeEngine != null && loadedModelKey == targetKey) return true
        activeLoadDeferred?.let { inFlight ->
            return inFlight.await()
        }

        if (activeEngine != null && loadedModelKey != targetKey) {
            releaseEngine()
        }

        val spec = ModelRegistry.byId(modelId)
        val deferred = CompletableDeferred<Boolean>()
        activeLoadDeferred = deferred
        refreshIdleStatusAndAppearance()

        return try {
            val selection = container.engineSelector.loadModel(
                spec = spec,
                modelDir = modelDir,
            )
            when (val res = selection.loadResult) {
                is EngineLoadResult.Success -> {
                    activeEngine = selection.engine
                    loadedModelKey = targetKey
                    attachEngineCollectors(selection.engine!!)
                    deferred.complete(true)
                    refreshIdleStatusAndAppearance()
                    true
                }
                is EngineLoadResult.Failure -> {
                    uiState.value = uiState.value.copy(
                        voiceBarState = VoiceBarState.ERROR,
                        statusText = res.message,
                        isRecording = false,
                    )
                    deferred.complete(false)
                    false
                }
            }
        } catch (ce: CancellationException) {
            deferred.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            uiState.value = uiState.value.copy(
                voiceBarState = VoiceBarState.ERROR,
                statusText = t.message ?: "Failed to load ${spec.displayName}.",
                isRecording = false,
            )
            deferred.complete(false)
            false
        } finally {
            if (activeLoadDeferred === deferred) {
                activeLoadDeferred = null
            }
        }
    }

    private fun attachEngineCollectors(engine: SpeechEngine) {
        engineCollectorsJob?.cancel()
        engineCollectorsJob = serviceScope.launch {
            launch {
                engine.partialText.collectLatest { raw ->
                    if (!uiState.value.isRecording || !isKeyboardVisible) return@collectLatest
                    activePartialRaw = raw
                    val formatted = TextFormatter.formatDictation(
                        raw = raw,
                        shouldCapitalize = shouldCapitalizeUtterance,
                        removeFillers = settings.fillerCleanupEnabled,
                    )
                    if (formatted.isNotEmpty() && composingSupportedInField) {
                        val ic = currentInputConnection
                        if (ic != null) {
                            val ok = ic.setComposingText(formatted, 1)
                            if (!ok) {
                                composingSupportedInField = false
                            }
                        }
                    }
                }
            }
            launch {
                engine.finalText.collect { raw ->
                    val source = raw.ifBlank { activePartialRaw }
                    activePartialRaw = ""
                    if (source.isBlank()) return@collect

                    val ic = currentInputConnection
                    if (ic == null) {
                        lastTypingFailureNote = "Target app closed its text box before typing"
                        refreshIdleStatusAndAppearance()
                        return@collect
                    }

                    val textBefore = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
                    val editorType = currentInputEditorInfo?.inputType ?: 0
                    val capNeeded = settings.autoCapitalize &&
                        (shouldCapitalizeUtterance ||
                            textBefore.isEmpty() ||
                            ic.getCursorCapsMode(editorType) != 0)
                    shouldCapitalizeUtterance = false

                    val formatted = TextFormatter.formatDictation(
                        raw = source,
                        shouldCapitalize = capNeeded,
                        removeFillers = settings.fillerCleanupEnabled,
                    )
                    if (formatted.isNotEmpty()) {
                        ic.finishComposingText()
                        val prefixSpace = if (textBefore.isNotEmpty() && !textBefore.last().isWhitespace()) " " else ""
                        val committed = ic.commitText("$prefixSpace$formatted ", 1)
                        if (!committed) {
                            lastTypingFailureNote = "Active app rejected text insertion"
                            refreshIdleStatusAndAppearance()
                        }
                    }
                }
            }
        }
    }

    private suspend fun releaseEngine() {
        engineCollectorsJob?.cancel()
        engineCollectorsJob = null
        withContext(Dispatchers.IO) {
            activeEngine?.release()
        }
        activeEngine = null
        loadedModelKey = null
    }

    private fun refreshIdleStatusAndAppearance() {
        val current = uiState.value
        val activeSpec = ModelRegistry.byId(settings.selectedModelId)
        val hasMic = hasMicPermission()
        val isReady = resolveReadyModelDirOnDisk(settings.selectedModelId) != null
        val isWarming = activeLoadDeferred?.isActive == true
        val readyCount = ModelId.entries.count { resolveReadyModelDirOnDisk(it) != null }
        val idleText = when {
            current.isPasswordField -> "Voice typing disabled in password fields"
            !hasMic -> "Microphone permission needed"
            !isReady -> "${activeSpec.displayName} not downloaded"
            !lastTypingFailureNote.isNullOrBlank() -> lastTypingFailureNote!!
            isWarming -> "Warming ${activeSpec.displayName} in RAM..."
            settings.micTriggerMode == MicTriggerMode.HOLD -> "Ready · Hold mic to speak"
            else -> "Ready · Tap to speak"
        }

        val idleBarState = when {
            !lastTypingFailureNote.isNullOrBlank() -> VoiceBarState.ERROR
            isWarming -> VoiceBarState.PROCESSING
            else -> VoiceBarState.IDLE
        }

        uiState.value = current.copy(
            gradientPreset = settings.gradientPreset,
            micTriggerMode = settings.micTriggerMode,
            hasMicPermission = hasMic,
            isModelInstalled = isReady,
            activeModelBadge = activeSpec.shortBadgeLabel,
            canSwitchModel = readyCount > 1,
            statusText = if (current.isRecording) current.statusText else idleText,
            voiceBarState = if (current.isRecording) current.voiceBarState else idleBarState,
        )
    }

    private fun engineConfigKey(s: WordlySettings): String =
        s.selectedModelId.name

    private fun insertLiteral(text: String) {
        performHapticTick()
        val ic = currentInputConnection ?: return
        ic.finishComposingText()
        ic.commitText(text, 1)
    }

    private fun handleBackspace() {
        performHapticTick()
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        val deleted = ic.deleteSurroundingTextInCodePoints(1, 0)
        if (!deleted) {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun handleEnterAction() {
        performHapticTick()
        val ic = currentInputConnection ?: return
        ic.finishComposingText()
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0

        if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            if (ic.performEditorAction(action)) return
        }
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    private fun switchKeyboard() {
        performHapticTick()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val switched = runCatching { switchToNextInputMethod(false) }.getOrDefault(false)
            if (switched) return
        }
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    private fun openMainAppForSetup() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_SETUP, true)
        }
        startActivity(intent)
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun performHapticTick() {
        if (!settings.hapticsEnabled) return
        keyboardView?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    companion object {
        private const val IDLE_UNLOAD_DELAY_MS = 180_000L
        private const val SPEECH_AMPLITUDE_THRESHOLD = 0.04f
    }
}
