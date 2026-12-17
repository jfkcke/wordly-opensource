package com.example.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.MicTriggerMode
import com.example.data.WordlySettings
import com.example.model.ModelId
import com.example.model.ModelInstallState
import com.example.model.ModelRegistry
import com.example.ui.components.GradientVoiceBar
import com.example.ui.components.VoiceBarState
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.VoiceGradientPreset
import com.example.ui.theme.WordlyEmerald
import com.example.ui.theme.WordlyError

private val TimeoutChoices = listOf(
    4 to "4s",
    8 to "8s (Default)",
    12 to "12s",
    20 to "20s",
    0 to "Never",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: WordlySettings,
    installStates: Map<ModelId, ModelInstallState>,
    onSelectedModelChange: (ModelId) -> Unit,
    onMicTriggerModeChange: (MicTriggerMode) -> Unit,
    onHapticsChange: (Boolean) -> Unit,
    onSilenceTimeoutChange: (Int) -> Unit,
    onAutoCapitalizeChange: (Boolean) -> Unit,
    onFillerCleanupChange: (Boolean) -> Unit,
    onGradientPresetChange: (VoiceGradientPreset) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onReverifyModel: () -> Unit,
    onDeleteModel: () -> Unit,
    onImportFiles: (List<Uri>) -> Unit,
    onOpenModelLab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeSpec = ModelRegistry.byId(settings.selectedModelId)
    val activeInstallState = installStates[settings.selectedModelId] ?: ModelInstallState.NotInstalled

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onImportFiles(uris)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = "Settings", style = MaterialTheme.typography.displaySmall)
                Text(
                    text = "Switch between the top English speech models under 1 GB and tune keyboard feel.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Recognition Model
        item {
            SettingsCard(title = "Speech Model") {
                Text(
                    text = "Active Offline English Model",
                    style = MaterialTheme.typography.titleMedium,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ModelRegistry.ALL_MODELS.forEach { spec ->
                        val isReady = installStates[spec.id] is ModelInstallState.Ready
                        val suffix = if (isReady) " ✓" else ""
                        FilterChip(
                            selected = settings.selectedModelId == spec.id,
                            onClick = { onSelectedModelChange(spec.id) },
                            label = { Text("${spec.displayName}$suffix") },
                            modifier = Modifier.testTag("settings_model_${spec.id.name}"),
                        )
                    }
                }
                Text(
                    text = activeSpec.honestNote,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Voice & Keyboard Behavior
        item {
            SettingsCard(title = "Keyboard Behavior") {
                Text(text = "Microphone Button", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MicTriggerMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.micTriggerMode == mode,
                            onClick = { onMicTriggerModeChange(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("settings_mic_${mode.id}"),
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                Text(text = "Stop after silence", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TimeoutChoices.forEach { (sec, label) ->
                        FilterChip(
                            selected = settings.silenceTimeoutSeconds == sec,
                            onClick = { onSilenceTimeoutChange(sec) },
                            label = { Text(label) },
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                SettingToggleRow(
                    title = "Haptic feedback",
                    subtitle = "Subtle tap vibration on keys and mic button",
                    checked = settings.hapticsEnabled,
                    onCheckedChange = onHapticsChange,
                )
                SettingToggleRow(
                    title = "Auto-capitalize",
                    subtitle = "Capitalize start of sentences when the field asks",
                    checked = settings.autoCapitalize,
                    onCheckedChange = onAutoCapitalizeChange,
                )
                SettingToggleRow(
                    title = "Light filler cleanup",
                    subtitle = "Remove standalone \"um\" and \"uh\" offline (rule-based)",
                    checked = settings.fillerCleanupEnabled,
                    onCheckedChange = onFillerCleanupChange,
                )
            }
        }

        // Appearance & Gradient Voice Bar
        item {
            SettingsCard(title = "Appearance & Voice Bar") {
                GradientVoiceBar(
                    state = VoiceBarState.PROCESSING,
                    amplitude = 0.6f,
                    preset = settings.gradientPreset,
                    height = 46.dp,
                )

                Text(text = "Gradient Theme", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VoiceGradientPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = settings.gradientPreset == preset,
                            onClick = { onGradientPresetChange(preset) },
                            label = { Text(preset.label) },
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                Text(text = "App & Keyboard Theme", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
            }
        }

        // Model Manager Shortcut
        item {
            SettingsCard(title = "Active Model Storage") {
                val statusLabel = when (activeInstallState) {
                    is ModelInstallState.Ready -> "${activeSpec.displayName} installed (${"%.1f".format(activeInstallState.totalBytesOnDisk / (1024.0 * 1024.0))} MB)"
                    is ModelInstallState.Downloading -> "Downloading ${activeSpec.displayName}..."
                    is ModelInstallState.Paused -> "${activeSpec.displayName} paused (${"%.1f".format(activeInstallState.bytesDownloaded / (1024.0 * 1024.0))} MB saved)"
                    else -> "${activeSpec.displayName} not installed (${activeSpec.downloadSizeLabel})"
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (activeInstallState is ModelInstallState.Ready) WordlyEmerald else MaterialTheme.colorScheme.onSurface,
                )

                SettingToggleRow(
                    title = "Wi-Fi only downloads",
                    subtitle = "Prevent large model downloads over cellular data",
                    checked = settings.wifiOnlyDownloads,
                    onCheckedChange = onWifiOnlyChange,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onOpenModelLab,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("Open Model Lab")
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("Import Files")
                    }
                    if (activeInstallState is ModelInstallState.Ready) {
                        OutlinedButton(
                            onClick = onReverifyModel,
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text("Re-verify")
                        }
                        OutlinedButton(
                            onClick = onDeleteModel,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = WordlyError),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text("Delete")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
