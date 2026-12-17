package com.example.ui.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.ime.ImeStatusHelper
import com.example.model.ModelId
import com.example.model.ModelInstallState
import com.example.model.ModelRegistry
import com.example.ui.components.WordlyWordmark
import com.example.ui.theme.WordlyEmerald
import com.example.ui.theme.WordlyError
import kotlinx.coroutines.delay

@Composable
fun OnboardingScreen(
    selectedModelId: ModelId,
    installState: ModelInstallState,
    onSelectModel: (ModelId) -> Unit,
    onDownloadModel: (Boolean) -> Unit,
    onPauseDownload: () -> Unit,
    onImportModelFiles: (List<Uri>) -> Unit,
    onFinishOnboarding: () -> Unit,
) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(ImeStatusHelper.snapshot(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            snapshot = ImeStatusHelper.snapshot(context)
            delay(450L)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        snapshot = ImeStatusHelper.snapshot(context)
    }

    val currentStep = when {
        !snapshot.micGranted -> 1
        !snapshot.imeEnabled -> 2
        !snapshot.imeSelected -> 3
        installState !is ModelInstallState.Ready -> 4
        else -> 5
    }

    LaunchedEffect(currentStep) {
        if (currentStep == 5) {
            onFinishOnboarding()
        }
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        snapshot = ImeStatusHelper.snapshot(context)
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        onDownloadModel(false)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onImportModelFiles(uris)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top Progress Indicator
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WordlyWordmark(fontSize = 26.sp)
                        Text(
                            text = "Step ${currentStep.coerceAtMost(4)} of 4",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (currentStep.coerceAtMost(4)) / 4f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Single-Action Step Card
                when (currentStep) {
                    1 -> StepCard(
                        icon = Icons.Default.Mic,
                        title = "Allow Microphone",
                        description = "Wordly listens only when you tap the mic button. Audio stays on your phone and is never saved or sent to the cloud.",
                        primaryLabel = "Allow Microphone",
                        onPrimaryClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        primaryTestTag = "onboarding_mic_button",
                        secondaryLabel = "Open App Settings",
                        onSecondaryClick = {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            context.startActivity(intent)
                        },
                    )

                    2 -> StepCard(
                        icon = Icons.Default.Keyboard,
                        title = "Enable Wordly Keyboard",
                        description = "Turn on \"Wordly Voice Keyboard\" in Android's Keyboard Settings, then press Back to continue automatically.",
                        primaryLabel = "Open Keyboard Settings",
                        onPrimaryClick = { ImeStatusHelper.openInputMethodSettings(context) },
                        primaryTestTag = "onboarding_enable_ime_button",
                    )

                    3 -> StepCard(
                        icon = Icons.Default.Language,
                        title = "Select Wordly Keyboard",
                        description = "Choose \"Wordly Voice Keyboard\" in the keyboard switcher popup so you can dictate in any app.",
                        primaryLabel = "Choose Keyboard",
                        onPrimaryClick = { ImeStatusHelper.showInputMethodPicker(context) },
                        primaryTestTag = "onboarding_select_ime_button",
                    )

                    else -> DownloadStepCard(
                        selectedModelId = selectedModelId,
                        installState = installState,
                        onSelectModel = onSelectModel,
                        onDownload = { allowCellular ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onDownloadModel(allowCellular)
                            }
                        },
                        onPause = onPauseDownload,
                        onImport = { importLauncher.launch(arrayOf("*/*")) },
                    )
                }

                // Bottom Skip Action
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TextButton(
                        onClick = onFinishOnboarding,
                        modifier = Modifier.testTag("onboarding_skip_button"),
                    ) {
                        Text("Skip to Home for now")
                    }
                }
            }
        }
    }
}

@Composable
private fun StepCard(
    icon: ImageVector,
    title: String,
    description: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    primaryTestTag: String,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Text(text = title, style = MaterialTheme.typography.headlineMedium)
            Text(
                text = description,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onPrimaryClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag(primaryTestTag),
            ) {
                Text(primaryLabel)
            }
            if (secondaryLabel != null && onSecondaryClick != null) {
                OutlinedButton(
                    onClick = onSecondaryClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(secondaryLabel)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadStepCard(
    selectedModelId: ModelId,
    installState: ModelInstallState,
    onSelectModel: (ModelId) -> Unit,
    onDownload: (Boolean) -> Unit,
    onPause: () -> Unit,
    onImport: () -> Unit,
) {
    val spec = ModelRegistry.byId(selectedModelId)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Text(text = "Download Speech Model", style = MaterialTheme.typography.headlineMedium)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModelRegistry.ALL_MODELS.forEach { m ->
                    FilterChip(
                        selected = m.id == selectedModelId,
                        onClick = { onSelectModel(m.id) },
                        label = { Text("${m.displayName} (${m.downloadSizeLabel})") },
                    )
                }
            }

            Text(
                text = spec.honestNote,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (installState) {
                is ModelInstallState.Downloading -> {
                    val frac = if (installState.totalBytes > 0L) {
                        (installState.bytesDownloaded.toFloat() / installState.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "${installState.currentFileName} · ${"%.1f".format(installState.bytesDownloaded / (1024.0 * 1024.0))} / ${"%.1f".format(installState.totalBytes / (1024.0 * 1024.0))} MB",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    OutlinedButton(
                        onClick = onPause,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("Pause Download")
                    }
                }

                is ModelInstallState.Queued, is ModelInstallState.Verifying -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = if (installState is ModelInstallState.Verifying) {
                            "Verifying ${installState.currentFileName}..."
                        } else {
                            "Starting download..."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                is ModelInstallState.Error -> {
                    Text(
                        text = "${installState.title}: ${installState.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WordlyError,
                    )
                    if (installState.needsCellularOverride) {
                        Button(
                            onClick = { onDownload(true) },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            Text("Download Anyway (${spec.downloadSizeLabel})")
                        }
                    } else {
                        Button(
                            onClick = { onDownload(false) },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            Text("Retry Download")
                        }
                    }
                }

                is ModelInstallState.Ready -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = WordlyEmerald)
                        Text("Model ready!", style = MaterialTheme.typography.titleMedium, color = WordlyEmerald)
                    }
                }

                else -> {
                    Button(
                        onClick = { onDownload(false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("onboarding_download_button"),
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (installState is ModelInstallState.Paused) "Resume Download" else "Download (${spec.downloadSizeLabel})")
                    }
                    OutlinedButton(
                        onClick = onImport,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Import from File")
                    }
                }
            }
        }
    }
}
