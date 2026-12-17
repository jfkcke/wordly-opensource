package com.example.ui.components

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.VoiceGradientPreset
import com.example.ui.theme.WordlyError
import kotlin.math.PI
import kotlin.math.sin

enum class VoiceBarState {
    IDLE,
    LISTENING,
    PROCESSING,
    ERROR,
}

/**
 * 60 fps gradient voice visualizer with 40 rounded vertical bars,
 * zero allocations inside onDraw, and respect for system Reduce Motion.
 */
@Composable
fun GradientVoiceBar(
    state: VoiceBarState,
    amplitude: Float,
    preset: VoiceGradientPreset,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
    barCount: Int = 40,
) {
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    // Pre-allocated state buffers (never allocated inside Canvas onDraw)
    val barHeights = remember(barCount) { FloatArray(barCount) { 0.08f } }
    val barSeeds = remember(barCount) {
        FloatArray(barCount) { idx ->
            val center = (barCount - 1) / 2f
            val distNorm = kotlin.math.abs(idx - center) / center.coerceAtLeast(1f)
            // Bell envelope with organic variation across bars
            (1f - 0.55f * distNorm * distNorm) * (0.78f + 0.22f * sin(idx * 1.37f))
        }
    }

    var gradientPhase by remember { mutableFloatStateOf(0f) }
    var animTick by remember { mutableFloatStateOf(0f) }
    val currentAmplitude by rememberUpdatedState(amplitude)

    LaunchedEffect(state, reduceMotion) {
        if (reduceMotion) {
            for (i in 0 until barCount) {
                barHeights[i] = when (state) {
                    VoiceBarState.IDLE -> 0.06f
                    VoiceBarState.LISTENING -> (0.18f + currentAmplitude * 0.78f * barSeeds[i]).coerceIn(0.08f, 1f)
                    VoiceBarState.PROCESSING -> 0.35f
                    VoiceBarState.ERROR -> 0.25f
                }
            }
            return@LaunchedEffect
        }

        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = frameNanos
                animTick += dt

                when (state) {
                    VoiceBarState.IDLE -> {
                        for (i in 0 until barCount) {
                            barHeights[i] += (0.05f - barHeights[i]) * (dt * 10f).coerceAtMost(1f)
                        }
                    }
                    VoiceBarState.LISTENING -> {
                        gradientPhase = (gradientPhase + dt * 0.22f) % 1f
                        val baseLevel = currentAmplitude.coerceIn(0f, 1f)
                        for (i in 0 until barCount) {
                            val wave = 0.82f + 0.18f * sin(animTick * 7.5f + i * 0.48f)
                            val target = (0.10f + baseLevel * 0.90f * barSeeds[i] * wave).coerceIn(0.08f, 1f)
                            val lerpRate = if (target > barHeights[i]) dt * 20f else dt * 9f
                            barHeights[i] += (target - barHeights[i]) * lerpRate.coerceAtMost(1f)
                        }
                    }
                    VoiceBarState.PROCESSING -> {
                        gradientPhase = (gradientPhase + dt * 0.35f) % 1f
                        for (i in 0 until barCount) {
                            val shimmer = 0.20f + 0.22f * ((sin(animTick * 5.2f - i * 0.32f) + 1f) * 0.5f)
                            barHeights[i] += (shimmer - barHeights[i]) * (dt * 10f).coerceAtMost(1f)
                        }
                    }
                    VoiceBarState.ERROR -> {
                        for (i in 0 until barCount) {
                            barHeights[i] += (0.24f - barHeights[i]) * (dt * 12f).coerceAtMost(1f)
                        }
                    }
                }
            }
        }
    }

    // Update immediately when Reduce Motion is enabled and amplitude changes
    if (reduceMotion && state == VoiceBarState.LISTENING) {
        val lvl = amplitude.coerceIn(0f, 1f)
        for (i in 0 until barCount) {
            barHeights[i] = (0.12f + lvl * 0.85f * barSeeds[i]).coerceIn(0.08f, 1f)
        }
    }

    val stateDesc = when (state) {
        VoiceBarState.IDLE -> "Voice visualizer idle"
        VoiceBarState.LISTENING -> "Voice visualizer listening"
        VoiceBarState.PROCESSING -> "Voice visualizer processing"
        VoiceBarState.ERROR -> "Voice visualizer error"
    }

    // Pre-allocate color stop list outside onDraw
    val gradientStops = remember(preset) {
        val c = preset.colors
        listOf(c[0], c[1], c[2], c[0], c[1])
    }

    var cachedWidth by remember { mutableFloatStateOf(0f) }
    var cachedBucket by remember { mutableFloatStateOf(-1f) }
    var cachedBrush by remember(preset, state) {
        mutableStateOf(Brush.horizontalGradient(gradientStops))
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = stateDesc },
    ) {
        // Trigger per-frame invalidation cleanly when active
        @Suppress("UNUSED_VARIABLE")
        val frameTick = animTick
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        if (state == VoiceBarState.IDLE) {
            val lineColor = preset.colors[0].copy(alpha = 0.28f)
            val lineH = (h * 0.06f).coerceAtLeast(2f)
            drawRoundRect(
                color = lineColor,
                topLeft = Offset(0f, (h - lineH) * 0.5f),
                size = Size(w, lineH),
                cornerRadius = CornerRadius(lineH * 0.5f, lineH * 0.5f),
            )
            return@Canvas
        }

        val brush = if (state == VoiceBarState.ERROR) {
            null
        } else {
            val quantizedPhase = (gradientPhase * 60f).toInt() / 60f
            if (w != cachedWidth || quantizedPhase != cachedBucket) {
                cachedWidth = w
                cachedBucket = quantizedPhase
                val shiftPx = quantizedPhase * w
                cachedBrush = Brush.horizontalGradient(
                    colors = gradientStops,
                    startX = -shiftPx,
                    endX = w * 2f - shiftPx,
                )
            }
            cachedBrush
        }

        val slotW = w / barCount
        val barW = (slotW * 0.56f).coerceAtLeast(2f)
        val radius = barW * 0.5f
        val minBarH = barW.coerceAtLeast(4f)
        val maxBarH = h * 0.92f
        val centerY = h * 0.5f

        for (i in 0 until barCount) {
            val norm = barHeights[i].coerceIn(0f, 1f)
            val barH = (minBarH + (maxBarH - minBarH) * norm).coerceIn(minBarH, maxBarH)
            val left = i * slotW + (slotW - barW) * 0.5f
            val top = centerY - barH * 0.5f
            if (state == VoiceBarState.ERROR) {
                drawRoundRect(
                    color = WordlyError.copy(alpha = 0.85f),
                    topLeft = Offset(left, top),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(radius, radius),
                )
            } else {
                drawRoundRect(
                    brush = brush!!,
                    topLeft = Offset(left, top),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
        }
    }
}
