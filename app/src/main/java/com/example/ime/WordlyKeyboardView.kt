package com.example.ime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.MicTriggerMode
import com.example.ui.components.GradientVoiceBar
import com.example.ui.components.VoiceBarState
import com.example.ui.theme.VoiceGradientPreset
import com.example.ui.theme.WordlyError
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class WordlyKeyboardUiState(
    val statusText: String = "Tap to speak",
    val voiceBarState: VoiceBarState = VoiceBarState.IDLE,
    val amplitude: Float = 0f,
    val gradientPreset: VoiceGradientPreset = VoiceGradientPreset.PURPLE_PINK,
    val micTriggerMode: MicTriggerMode = MicTriggerMode.TAP,
    val isRecording: Boolean = false,
    val isPasswordField: Boolean = false,
    val hasMicPermission: Boolean = true,
    val isModelInstalled: Boolean = false,
    val activeModelBadge: String = "Parakeet v2 · 663 MB",
    val canSwitchModel: Boolean = false,
    val enterKeyType: EnterKeyType = EnterKeyType.RETURN,
    val canSwitchIme: Boolean = true,
)

private val PunctuationKeys = listOf(".", ",", "?", "!", "'")

@Composable
fun WordlyKeyboardView(
    state: WordlyKeyboardUiState,
    onMicTap: () -> Unit,
    onMicHoldStart: () -> Unit,
    onMicHoldEnd: () -> Unit,
    onSwitchModelClick: () -> Unit,
    onOpenAppAction: () -> Unit,
    onPunctuationClick: (String) -> Unit,
    onSwitchKeyboardClick: () -> Unit,
    onBackspaceStep: () -> Unit,
    onSpaceClick: () -> Unit,
    onEnterClick: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val micEnabled = !state.isPasswordField

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 228.dp, max = 262.dp)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 1. Top Status Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = Color(0xFFFEFEFE),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.size(26.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.wordly_logo_mark),
                            contentDescription = "Wordly W! logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.padding(2.dp),
                        )
                    }
                    if (state.isPasswordField) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Password field",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = state.statusText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = when {
                            state.voiceBarState == VoiceBarState.ERROR -> WordlyError
                            state.isRecording -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Compact Active Model Pill with >=48dp touch target
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = !state.isRecording) { onSwitchModelClick() }
                            .semantics {
                                role = Role.Button
                                contentDescription = if (state.canSwitchModel) {
                                    "Active model ${state.activeModelBadge}. Tap to switch."
                                } else {
                                    "Active model ${state.activeModelBadge}. Tap to manage models."
                                }
                            }
                            .padding(horizontal = 2.dp)
                            .testTag("ime_model_pill"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Text(
                                text = state.activeModelBadge.substringBefore(" ·"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }

                    if (!state.hasMicPermission || !state.isModelInstalled) {
                        TextButton(
                            onClick = onOpenAppAction,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("ime_fix_setup_button"),
                        ) {
                            Text(
                                text = if (!state.hasMicPermission) "Allow Mic" else "Setup Model",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onOpenAppAction,
                            modifier = Modifier.testTag("ime_open_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Open Wordly settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // 2. Gradient Voice Bar (middle)
            GradientVoiceBar(
                state = state.voiceBarState,
                amplitude = state.amplitude,
                preset = state.gradientPreset,
                height = 42.dp,
                barCount = 40,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            // 3. Punctuation Strip (. , ? ! ') with 48.dp touch target height
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PunctuationKeys.forEach { symbol ->
                    Surface(
                        onClick = { onPunctuationClick(symbol) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("ime_punct_$symbol"),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = symbol,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // 4. Bottom Action Row: [Globe] [Backspace hold] [BIG Mic] [Space] [Enter]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Switch Keyboard (Globe)
                ImeKeySurface(
                    onClick = onSwitchKeyboardClick,
                    contentDescription = "Switch keyboard",
                    modifier = Modifier
                        .weight(0.9f)
                        .height(52.dp)
                        .testTag("ime_globe_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }

                // Backspace (hold to repeat)
                Surface(
                    modifier = Modifier
                        .weight(1.0f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    onBackspaceStep()
                                    val repeatJob = coroutineScope.launch {
                                        delay(380L)
                                        while (true) {
                                            onBackspaceStep()
                                            delay(55L)
                                        }
                                    }
                                    tryAwaitRelease()
                                    repeatJob.cancel()
                                },
                            )
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = "Backspace"
                        }
                        .testTag("ime_backspace_button"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }

                // BIG Round Mic Button (tap or hold depending on setting)
                val micDesc = when {
                    state.isPasswordField -> "Voice typing disabled in password fields"
                    state.isRecording -> "Stop voice dictation"
                    state.micTriggerMode == MicTriggerMode.HOLD -> "Hold to dictate"
                    else -> "Tap to dictate"
                }

                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.linearGradient(
                                colors = when {
                                    !micEnabled -> listOf(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        MaterialTheme.colorScheme.surfaceVariant,
                                    )
                                    state.isRecording -> listOf(WordlyError, Color(0xFFFB7185))
                                    else -> state.gradientPreset.colors
                                },
                            ),
                        )
                        .pointerInput(state.micTriggerMode, micEnabled) {
                            if (state.micTriggerMode == MicTriggerMode.HOLD) {
                                detectTapGestures(
                                    onPress = {
                                        if (!micEnabled) return@detectTapGestures
                                        onMicHoldStart()
                                        tryAwaitRelease()
                                        onMicHoldEnd()
                                    },
                                )
                            } else {
                                detectTapGestures(
                                    onTap = {
                                        if (micEnabled) onMicTap()
                                    },
                                )
                            }
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = micDesc
                        }
                        .testTag("ime_mic_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = when {
                            state.isPasswordField -> Icons.Default.Lock
                            state.isRecording -> Icons.Default.Stop
                            else -> Icons.Default.Mic
                        },
                        contentDescription = null,
                        tint = if (micEnabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                }

                // Space
                ImeKeySurface(
                    onClick = onSpaceClick,
                    contentDescription = "Space",
                    modifier = Modifier
                        .weight(1.3f)
                        .height(52.dp)
                        .testTag("ime_space_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.SpaceBar,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }

                // Enter / IME Action
                ImeKeySurface(
                    onClick = onEnterClick,
                    contentDescription = state.enterKeyType.contentDescription,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .weight(1.0f)
                        .height(52.dp)
                        .testTag("ime_enter_button"),
                ) {
                    Icon(
                        imageVector = enterIconFor(state.enterKeyType),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ImeKeySurface(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.semantics { this.contentDescription = contentDescription },
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

private fun enterIconFor(type: EnterKeyType): ImageVector = when (type) {
    EnterKeyType.SEARCH -> Icons.Default.Search
    EnterKeyType.SEND -> Icons.AutoMirrored.Filled.Send
    EnterKeyType.GO -> Icons.Default.Forward
    EnterKeyType.NEXT -> Icons.Default.Forward
    EnterKeyType.DONE -> Icons.Default.Done
    EnterKeyType.RETURN -> Icons.AutoMirrored.Filled.KeyboardReturn
}
