package com.example.ui.home

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.ime.ImeStatusHelper
import com.example.model.ModelInstallState
import com.example.model.ModelSpec
import com.example.ui.components.WordlyWordmark
import com.example.ui.theme.WordlyEmerald
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    activeSpec: ModelSpec,
    installState: ModelInstallState,
    onOpenOnboarding: () -> Unit,
    onGoToModelLab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(ImeStatusHelper.snapshot(context)) }
    var sandboxText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            snapshot = ImeStatusHelper.snapshot(context)
            delay(550L)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        snapshot = ImeStatusHelper.snapshot(context)
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        snapshot = ImeStatusHelper.snapshot(context)
    }

    val modelReady = installState is ModelInstallState.Ready
    val allReady = snapshot.micGranted && snapshot.imeEnabled && snapshot.imeSelected && modelReady

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WordlyWordmark(fontSize = 36.sp)
                Text(
                    text = if (allReady) {
                        "Ready to voice-type with ${activeSpec.displayName}."
                    } else {
                        "Complete the checklist below to turn on voice typing."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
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
                            contentDescription = null,
                            tint = WordlyEmerald,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Offline · No cloud · No transcript logs",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        // Try It Here Sandbox
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Try it here",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (sandboxText.isNotEmpty()) {
                            TextButton(onClick = { sandboxText = "" }) {
                                Text("Clear")
                            }
                        }
                    }

                    OutlinedTextField(
                        value = sandboxText,
                        onValueChange = { sandboxText = it },
                        placeholder = {
                            Text("Tap here, switch to Wordly if needed, and tap the mic to dictate...")
                        },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_try_it_field"),
                    )

                    if (!snapshot.imeSelected) {
                        OutlinedButton(
                            onClick = {
                                if (snapshot.imeEnabled) {
                                    ImeStatusHelper.showInputMethodPicker(context)
                                } else {
                                    ImeStatusHelper.openInputMethodSettings(context)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (snapshot.imeEnabled) "Switch to Wordly Keyboard" else "Enable Wordly Keyboard")
                        }
                    }
                }
            }
        }

        // Readiness Checklist
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Readiness Checklist",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        TextButton(
                            onClick = onOpenOnboarding,
                            modifier = Modifier.testTag("home_wizard_button"),
                        ) {
                            Text("Guided Setup")
                        }
                    }

                    ChecklistItemRow(
                        title = "Microphone Permission",
                        subtitle = if (snapshot.micGranted) "Granted" else "Tap to allow microphone",
                        done = snapshot.micGranted,
                        actionLabel = "Allow",
                        onAction = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    )
                    ChecklistItemRow(
                        title = "Enable Wordly Keyboard",
                        subtitle = if (snapshot.imeEnabled) "Enabled in Android Settings" else "Tap to turn on in Settings",
                        done = snapshot.imeEnabled,
                        actionLabel = "Enable",
                        onAction = { ImeStatusHelper.openInputMethodSettings(context) },
                    )
                    ChecklistItemRow(
                        title = "Select Active Keyboard",
                        subtitle = if (snapshot.imeSelected) "Wordly is active" else "Tap to choose Wordly",
                        done = snapshot.imeSelected,
                        actionLabel = "Select",
                        onAction = { ImeStatusHelper.showInputMethodPicker(context) },
                    )
                    ChecklistItemRow(
                        title = activeSpec.displayName,
                        subtitle = when (installState) {
                            is ModelInstallState.Ready -> "Downloaded & ready (${activeSpec.downloadSizeLabel})"
                            is ModelInstallState.Downloading -> "Downloading..."
                            else -> "Tap to get ${activeSpec.downloadSizeLabel} model (or switch in Model Lab)"
                        },
                        done = modelReady,
                        actionLabel = "Get",
                        onAction = onGoToModelLab,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChecklistItemRow(
    title: String,
    subtitle: String,
    done: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        onClick = { if (!done) onAction() },
        enabled = !done,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = if (done) "$title completed" else "$title pending",
                tint = if (done) WordlyEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!done) {
                Button(
                    onClick = onAction,
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
