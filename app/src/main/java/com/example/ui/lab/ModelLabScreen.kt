package com.example.ui.lab

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.ModelId
import com.example.model.ModelInstallState
import com.example.model.ModelRegistry
import com.example.model.ModelSpec
import com.example.ui.components.GradientVoiceBar
import com.example.ui.components.WordlyWordmark
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.VoiceGradientPreset
import com.example.ui.theme.WordlyEmerald
import com.example.ui.theme.WordlyError

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelLabScreen(
    viewModel: ModelLabViewModel,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val installStates by viewModel.installStates.collectAsStateWithLifecycle()
    val activeInstallState by viewModel.activeInstallState.collectAsStateWithLifecycle()
    val pinnedManifests by viewModel.pinnedManifests.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val activeSpec = ModelRegistry.byId(settings.selectedModelId)

    var pendingDownloadModel by remember { mutableStateOf<Pair<ModelId, Boolean>?>(null) }
    var pendingImportModel by remember { mutableStateOf(settings.selectedModelId) }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            viewModel.toggleRecording()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        val pending = pendingDownloadModel
        pendingDownloadModel = null
        if (pending != null) {
            viewModel.startOrResumeDownload(pending.first, downloadAnywayOnCellular = pending.second)
        }
    }

    val importFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importOfflineFiles(pendingImportModel, uris)
        }
    }

    LaunchedEffect(uiState.actionMessage) {
        val msg = uiState.actionMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearActionMessage()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Header
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            WordlyWordmark(fontSize = 34.sp)
                            Text(
                                text = "Model Lab · sherpa-onnx + Silero VAD",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        FilterChip(
                            selected = settings.themeMode == ThemeMode.DARK,
                            onClick = {
                                val next = if (settings.themeMode == ThemeMode.DARK) ThemeMode.LIGHT else ThemeMode.DARK
                                viewModel.setThemeMode(next)
                            },
                            label = { Text(settings.themeMode.label) },
                            modifier = Modifier.testTag("theme_toggle_chip"),
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = "On-device privacy shield",
                                tint = WordlyEmerald,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "100% On-Device Speech · Audio & text never leave phone",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Live Mic Test Stage
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Live Voice Test",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    text = "Active: ${activeSpec.displayName} (${activeSpec.downloadSizeLabel})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (uiState.isEngineLoaded) {
                                TextButton(
                                    onClick = { viewModel.unloadEngine() },
                                    modifier = Modifier.testTag("unload_model_button"),
                                ) {
                                    Text("Unload RAM")
                                }
                            }
                        }

                        if (!hasMicPermission) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "Microphone access needed to test live speech.",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(
                                            onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                            modifier = Modifier.testTag("grant_mic_button"),
                                        ) {
                                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Allow Microphone")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                    data = Uri.fromParts("package", context.packageName, null)
                                                }
                                                context.startActivity(intent)
                                            },
                                        ) {
                                            Text("App Settings")
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = uiState.statusText,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (uiState.sessionStatus == LabSessionStatus.ERROR) {
                                WordlyError
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )

                        GradientVoiceBar(
                            state = uiState.voiceBarState,
                            amplitude = uiState.amplitude,
                            preset = settings.gradientPreset,
                            height = 60.dp,
                        )

                        // Gradient Preset Selector
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            VoiceGradientPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = settings.gradientPreset == preset,
                                    onClick = { viewModel.setGradientPreset(preset) },
                                    label = { Text(preset.label) },
                                )
                            }
                        }

                        // Big Round Mic Control
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            val isListeningOrLoading = uiState.sessionStatus == LabSessionStatus.LISTENING ||
                                uiState.sessionStatus == LabSessionStatus.LOADING_MODEL
                            val isReady = activeInstallState is ModelInstallState.Ready

                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(
                                        brush = Brush.linearGradient(
                                            colors = if (isListeningOrLoading) {
                                                listOf(WordlyError, Color(0xFFFB7185))
                                            } else if (isReady) {
                                                settings.gradientPreset.colors
                                            } else {
                                                listOf(
                                                    MaterialTheme.colorScheme.surfaceVariant,
                                                    MaterialTheme.colorScheme.surfaceVariant,
                                                )
                                            },
                                        ),
                                    )
                                    .clickable {
                                        if (!hasMicPermission) {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            viewModel.toggleRecording()
                                        }
                                    }
                                    .testTag("lab_record_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isListeningOrLoading) Icons.Default.Stop else Icons.Default.Mic,
                                    contentDescription = if (isListeningOrLoading) "Stop listening" else "Start listening",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }

                        // Live Transcript Box
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Transcript",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row {
                                        IconButton(
                                            onClick = {
                                                val combined = listOf(uiState.committedText, uiState.partialText)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" ")
                                                if (combined.isNotBlank()) {
                                                    clipboard.setText(AnnotatedString(combined))
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy transcript")
                                        }
                                        IconButton(onClick = { viewModel.clearTranscript() }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Clear transcript")
                                        }
                                    }
                                }

                                if (uiState.committedText.isBlank() && uiState.partialText.isBlank()) {
                                    Text(
                                        text = "Speak naturally and pause briefly (~0.5s) or tap Stop. Silero VAD segments your speech and types it cleanly.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    if (uiState.committedText.isNotBlank()) {
                                        Text(
                                            text = uiState.committedText,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    if (uiState.partialText.isNotBlank()) {
                                        Text(
                                            text = uiState.partialText,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }

                        // Speed & RAM Telemetry
                        TelemetryGrid(uiState = uiState)
                    }
                }
            }

            // Dual English Benchmark Model Cards (<1 GB: Parakeet TDT 0.6B v2 & Whisper Distil-Large v3.5)
            items(ModelRegistry.ALL_MODELS, key = { it.id.name }) { spec ->
                val stateForModel = installStates[spec.id] ?: ModelInstallState.NotInstalled
                val manifestForModel = pinnedManifests[spec.id]
                val isActive = settings.selectedModelId == spec.id

                ModelSpecCard(
                    spec = spec,
                    isActive = isActive,
                    installState = stateForModel,
                    pinnedCommitSha = manifestForModel?.commitSha,
                    freeStorageMb = uiState.freeStorageMb,
                    onSetActive = { viewModel.setSelectedModel(spec.id) },
                    onDownload = { allowCellular ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            pendingDownloadModel = spec.id to allowCellular
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.startOrResumeDownload(spec.id, downloadAnywayOnCellular = allowCellular)
                        }
                    },
                    onPause = { viewModel.pauseDownload(spec.id) },
                    onCancel = { viewModel.cancelDownload(spec.id) },
                    onDelete = { viewModel.deleteModel(spec.id) },
                    onReverify = { viewModel.reverifyModel(spec.id) },
                    onImportFiles = {
                        pendingImportModel = spec.id
                        importFilesLauncher.launch(arrayOf("*/*"))
                    },
                    onOpenManifestDialog = { viewModel.openManifestDialog(spec.id) },
                )
            }

            // Shared Download & Hugging Face Settings Card
            item {
                DownloadOptionsCard(
                    wifiOnly = settings.wifiOnlyDownloads,
                    hasHfToken = settings.hasHfToken,
                    showAdvancedToken = uiState.showAdvancedTokenSection,
                    onWifiOnlyChange = { viewModel.setWifiOnly(it) },
                    onToggleAdvancedToken = { viewModel.toggleAdvancedTokenSection() },
                    onSaveToken = { viewModel.saveHfToken(it) },
                    onClearToken = { viewModel.clearHfToken() },
                )
            }
        }
    }

    val dialogModelId = uiState.manifestDialogModelId
    if (dialogModelId != null) {
        val spec = ModelRegistry.byId(dialogModelId)
        val manifest = pinnedManifests[dialogModelId]
        ManifestPinDialog(
            modelName = spec.displayName,
            currentSha = manifest?.commitSha ?: spec.hardcodedCommitSha,
            files = manifest?.files ?: spec.files,
            onFetchAndPin = { customSha -> viewModel.fetchAndPinManifest(dialogModelId, customSha) },
            onDismiss = { viewModel.openManifestDialog(null) },
        )
    }
}

@Composable
private fun TelemetryGrid(uiState: ModelLabUiState) {
    val m = uiState.metrics
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricCell(
                    label = "First Text",
                    value = m.firstTextDelayMs?.let { "${it} ms" } ?: "--",
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = "RTF Speed",
                    value = if (m.realTimeFactor > 0f) "%.2fx".format(m.realTimeFactor) else "--",
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = "App RAM",
                    value = if (m.processPssMb > 0) "${m.processPssMb} MB" else "--",
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricCell(
                    label = "Phone Free RAM",
                    value = "${uiState.availableRamMb} MB",
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = "Mic Level",
                    value = "${(uiState.amplitude * 100f).toInt()}%",
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = "Output Script",
                    value = m.detectedScript,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "Runtime: ${m.runtimeUsed}" +
                    if (m.loadTimeMs > 0L) " · Loaded in ${m.loadTimeMs} ms" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (m.diagnosticNote.isNotBlank()) {
                Text(
                    text = m.diagnosticNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (uiState.ladderLog.isNotEmpty()) {
                uiState.ladderLog.forEach { entry ->
                    Text(
                        text = "• $entry",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelSpecCard(
    spec: ModelSpec,
    isActive: Boolean,
    installState: ModelInstallState,
    pinnedCommitSha: String?,
    freeStorageMb: Long,
    onSetActive: () -> Unit,
    onDownload: (Boolean) -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onReverify: () -> Unit,
    onImportFiles: () -> Unit,
    onOpenManifestDialog: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isActive) 2.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = spec.displayName,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (isActive) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(
                                    text = "Active",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        } else if (spec.recommended) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(
                                    text = "Recommended",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = "${spec.repoId} · ${spec.downloadSizeLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (installState is ModelInstallState.Ready) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "${spec.displayName} ready",
                        tint = WordlyEmerald,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            // Language coverage badge
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = MaterialTheme.shapes.small,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = spec.languageSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = spec.honestNote,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Free: $freeStorageMb MB · SHA: ${(pinnedCommitSha ?: spec.hardcodedCommitSha)?.take(10) ?: "auto"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onOpenManifestDialog,
                    modifier = Modifier.testTag("inspect_manifest_${spec.id.name}"),
                ) {
                    Text("Manifest & SHA")
                }
            }

            when (installState) {
                is ModelInstallState.NotInstalled -> {
                    val fileNames = spec.files.joinToString(", ") { it.localFileName }
                    Text(
                        text = "Files: $fileNames",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onDownload(false) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("download_${spec.id.name}"),
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Download (${spec.downloadSizeLabel})")
                        }
                        OutlinedButton(
                            onClick = onImportFiles,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("import_${spec.id.name}"),
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Import Files")
                        }
                        if (!isActive) {
                            TextButton(
                                onClick = onSetActive,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("set_active_${spec.id.name}"),
                            ) {
                                Text("Set Active")
                            }
                        }
                    }
                }

                is ModelInstallState.Queued -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(installState.message, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                }

                is ModelInstallState.Downloading -> {
                    val frac = if (installState.totalBytes > 0L) {
                        (installState.bytesDownloaded.toFloat() / installState.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val dlMb = "%.1f".format(installState.bytesDownloaded / (1024.0 * 1024.0))
                    val totMb = "%.1f".format(installState.totalBytes / (1024.0 * 1024.0))
                    val spd = if (installState.speedBytesPerSec > 0L) {
                        "%.1f MB/s".format(installState.speedBytesPerSec / (1024.0 * 1024.0))
                    } else "..."
                    Text(
                        text = "${installState.currentFileName} (${installState.fileIndex}/${installState.totalFiles}) · $dlMb / $totMb MB · $spd",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = onPause,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("pause_${spec.id.name}"),
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pause")
                        }
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("cancel_${spec.id.name}"),
                        ) {
                            Text("Cancel")
                        }
                    }
                }

                is ModelInstallState.Paused -> {
                    val frac = if (installState.totalBytes > 0L) {
                        (installState.bytesDownloaded.toFloat() / installState.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "${installState.reason} · ${"%.1f".format(installState.bytesDownloaded / (1024.0 * 1024.0))} MB saved",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onDownload(false) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("resume_${spec.id.name}"),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Resume")
                        }
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text("Discard Partial")
                        }
                    }
                }

                is ModelInstallState.Verifying -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Verifying SHA256: ${installState.currentFileName}...",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                is ModelInstallState.Ready -> {
                    val sizeMb = "%.1f".format(installState.totalBytesOnDisk / (1024.0 * 1024.0))
                    Text(
                        text = "Installed ($sizeMb MB) · ${if (installState.checksumVerified) "SHA256 verified" else "Files present"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WordlyEmerald,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!isActive) {
                            Button(
                                onClick = onSetActive,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("set_active_${spec.id.name}"),
                            ) {
                                Text("Use Model")
                            }
                        }
                        FilledTonalButton(
                            onClick = onReverify,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("reverify_${spec.id.name}"),
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Re-verify")
                        }
                        OutlinedButton(
                            onClick = onImportFiles,
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import")
                        }
                        OutlinedButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = WordlyError),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("delete_${spec.id.name}"),
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }

                is ModelInstallState.Error -> {
                    Surface(
                        color = WordlyError.copy(alpha = 0.12f),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, WordlyError.copy(alpha = 0.4f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = installState.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = WordlyError,
                            )
                            Text(
                                text = installState.message,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (installState.needsCellularOverride) {
                                    Button(
                                        onClick = { onDownload(true) },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("download_anyway_${spec.id.name}"),
                                    ) {
                                        Text("Download Anyway")
                                    }
                                }
                                if (installState.canRetry) {
                                    OutlinedButton(
                                        onClick = { onDownload(false) },
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Retry")
                                    }
                                }
                                OutlinedButton(
                                    onClick = onImportFiles,
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Text("Import File")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadOptionsCard(
    wifiOnly: Boolean,
    hasHfToken: Boolean,
    showAdvancedToken: Boolean,
    onWifiOnlyChange: (Boolean) -> Unit,
    onToggleAdvancedToken: () -> Unit,
    onSaveToken: (String) -> Unit,
    onClearToken: () -> Unit,
) {
    var tokenDraft by remember { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = "Download Preferences", style = MaterialTheme.typography.titleLarge)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Wi-Fi only downloads", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Avoid mobile data charges when fetching models",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = wifiOnly,
                    onCheckedChange = onWifiOnlyChange,
                    modifier = Modifier.testTag("wifi_only_switch"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable { onToggleAdvancedToken() }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Advanced: Hugging Face Token (Optional)",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Text(
                    text = if (hasHfToken) "Saved (Encrypted)" else if (showAdvancedToken) "Hide" else "Show",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            AnimatedVisibility(visible = showAdvancedToken) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Public models need no token. Optional Android Keystore-encrypted token is sent only to huggingface.co.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("hf_...") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                onSaveToken(tokenDraft)
                                tokenDraft = ""
                            },
                            enabled = tokenDraft.isNotBlank(),
                        ) {
                            Text("Save Encrypted")
                        }
                        if (hasHfToken) {
                            OutlinedButton(onClick = onClearToken) {
                                Text("Clear Saved Token")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManifestPinDialog(
    modelName: String,
    currentSha: String?,
    files: List<com.example.model.ModelFileSpec>,
    onFetchAndPin: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var shaInput by remember(currentSha) { mutableStateOf(currentSha.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$modelName Manifest") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Downloads pin to an exact Hugging Face commit SHA so resumes never mix mismatched weights.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = shaInput,
                    onValueChange = { shaInput = it },
                    label = { Text("Commit SHA (blank = fetch latest)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                files.forEach { f ->
                    Text(
                        text = "• ${f.localFileName}\n  sha256: ${f.sha256?.take(20)?.plus("...") ?: "verified by size/repo"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onFetchAndPin(shaInput.trim().takeIf { it.isNotEmpty() })
                    onDismiss()
                },
            ) {
                Text("Fetch & Pin")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
