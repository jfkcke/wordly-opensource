package com.example.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.WordlyBlack
import com.example.ui.theme.WordlyPink
import com.example.ui.theme.WordlyPurple
import com.example.ui.theme.WordlyViolet
import com.example.ui.theme.WordlyWhite
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Pixar-inspired physics intro splash on a pure white studio stage:
 * "wordly" settles in bold black while the "!" character hops across in parabolic bounces
 * with squash-and-stretch and ground shadows, stomping the exclamation dot alive with a
 * purple-to-pink gradient pulse.
 */
@Composable
fun WordlyIntroSplash(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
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

    val wordAlpha = remember { Animatable(if (reduceMotion) 1f else 0f) }
    val wordLift = remember { Animatable(if (reduceMotion) 0f else 24f) }

    // Hop progress of the "!" character: 0f -> 3f (3 parabolic hops from right to final position)
    val hopProgress = remember { Animatable(if (reduceMotion) 3f else 0f) }
    val squashX = remember { Animatable(1f) }
    val squashY = remember { Animatable(1f) }
    val tiltDeg = remember { Animatable(0f) }

    // Purple-pink dot pop & shockwave ring on final stomp
    val dotScale = remember { Animatable(if (reduceMotion) 1f else 0.15f) }
    val ringProgress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    val taglineAlpha = remember { Animatable(if (reduceMotion) 1f else 0f) }
    val screenAlpha = remember { Animatable(1f) }

    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            delay(380L)
            screenAlpha.animateTo(0f, tween(200))
            onFinished()
            return@LaunchedEffect
        }

        // 1. Letters glide in
        launch { wordAlpha.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
        launch {
            wordLift.animateTo(
                0f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
            )
        }
        delay(180L)

        // 2. Three Pixar-style Luxo hops
        // Hop 1 (right -> mid-right)
        launch { tiltDeg.animateTo(-14f, tween(130)) }
        launch {
            squashX.animateTo(0.86f, tween(70))
            squashX.animateTo(1f, tween(160))
        }
        launch {
            squashY.animateTo(1.16f, tween(70))
            squashY.animateTo(1f, tween(160))
        }
        hopProgress.animateTo(1f, tween(250, easing = LinearEasing))

        // Impact squash 1
        squashX.snapTo(1.24f)
        squashY.snapTo(0.74f)
        launch { squashX.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f)) }
        launch { squashY.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f)) }
        delay(55L)

        // Hop 2 (mid-right -> near y)
        launch { tiltDeg.animateTo(-9f, tween(120)) }
        hopProgress.animateTo(2f, tween(230, easing = LinearEasing))

        // Impact squash 2
        squashX.snapTo(1.28f)
        squashY.snapTo(0.70f)
        launch { squashX.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 520f)) }
        launch { squashY.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 520f)) }
        delay(50L)

        // Hop 3 (high playful arc -> stomp onto the purple-pink dot!)
        launch { tiltDeg.animateTo(6f, tween(140)) }
        launch { squashX.animateTo(0.88f, tween(110)) }
        launch { squashY.animateTo(1.15f, tween(110)) }
        hopProgress.animateTo(3f, tween(260, easing = LinearEasing))

        // Big stomp squash + dot pop + gradient shockwave ring
        launch { tiltDeg.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 450f)) }
        squashX.snapTo(1.34f)
        squashY.snapTo(0.64f)
        launch { squashX.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 420f)) }
        launch { squashY.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 420f)) }
        launch {
            dotScale.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = 460f),
            )
        }
        launch { ringProgress.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }

        delay(160L)
        taglineAlpha.animateTo(1f, tween(260))
        delay(420L)

        screenAlpha.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
        onFinished()
    }

    // Derive parabolic Y-arc and X position from hopProgress (0..3)
    val p = hopProgress.value
    val localT = when {
        p < 1f -> p
        p < 2f -> p - 1f
        p < 3f -> p - 2f
        else -> 0f
    }
    val arcHeightDp = when {
        p < 1f -> 36f
        p < 2f -> 46f
        p < 3f -> 64f
        else -> 0f
    }
    val bounceYDp = -4f * localT * (1f - localT) * arcHeightDp
    val xTravelDp = ((3f - p).coerceAtLeast(0f)) * 46f
    val shadowScale = (1f - (-bounceYDp / 75f)).coerceIn(0.32f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .alpha(screenAlpha.value)
            .background(WordlyWhite)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                onFinished()
            }
            .semantics { contentDescription = "wordly! intro animation" }
            .testTag("wordly_intro_splash"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "wordly",
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 52.sp,
                    lineHeight = 52.sp,
                    letterSpacing = (-1.8).sp,
                    color = WordlyBlack,
                    modifier = Modifier
                        .alpha(wordAlpha.value)
                        .offset { IntOffset(0, wordLift.value.roundToInt()) },
                )

                Spacer(modifier = Modifier.width(3.dp))

                // Bouncing "!" character + floor-anchored shadow + purple-pink dot burst
                Box(
                    modifier = Modifier
                        .width(22.dp)
                        .height(50.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    // Shadow anchored to floor (moves horizontally with "!" but stays on ground)
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = xTravelDp * density
                            },
                    ) {
                        val w = size.width
                        val h = size.height
                        val dotRadius = w * 0.30f
                        drawOval(
                            color = Color.Black.copy(alpha = 0.14f * shadowScale),
                            topLeft = Offset(
                                w * 0.5f - dotRadius * 1.4f * shadowScale,
                                h - 3f,
                            ),
                            size = Size(dotRadius * 2.8f * shadowScale, 4f * shadowScale),
                        )
                    }

                    // Hopping "!" character with squash-and-stretch
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = xTravelDp * density
                                translationY = bounceYDp * density
                                scaleX = squashX.value
                                scaleY = squashY.value
                                rotationZ = tiltDeg.value
                            },
                    ) {
                        val w = size.width
                        val h = size.height
                        val dotRadius = w * 0.30f
                        val dotCenter = Offset(w * 0.5f, h - dotRadius - 4f)

                        // Expanding purple-pink ring ripple on final stomp
                        val ring = ringProgress.value
                        if (ring > 0f && ring < 1f) {
                            drawCircle(
                                brush = Brush.linearGradient(listOf(WordlyViolet, WordlyPink)),
                                radius = dotRadius * (1.2f + ring * 3.4f),
                                center = dotCenter,
                                alpha = (1f - ring) * 0.65f,
                                style = Stroke(width = 3.5f * (1f - ring * 0.6f)),
                            )
                        }

                        // Stem of "!" in deep black
                        val stemW = w * 0.42f
                        val stemH = h - dotRadius * 3.2f - 6f
                        drawRoundRect(
                            color = WordlyBlack,
                            topLeft = Offset((w - stemW) * 0.5f, 3f),
                            size = Size(stemW, stemH.coerceAtLeast(8f)),
                            cornerRadius = CornerRadius(stemW * 0.45f, stemW * 0.45f),
                        )

                        // Glowing purple-pink gradient dot of "!"
                        val dR = dotRadius * dotScale.value
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    WordlyPink.copy(alpha = 0.35f),
                                    WordlyPurple.copy(alpha = 0.14f),
                                    Color.Transparent,
                                ),
                                center = dotCenter,
                                radius = dR * 2.4f,
                            ),
                            radius = dR * 2.4f,
                            center = dotCenter,
                        )
                        drawCircle(
                            brush = Brush.linearGradient(
                                colors = listOf(WordlyViolet, WordlyPurple, WordlyPink),
                                start = Offset(dotCenter.x - dR, dotCenter.y - dR),
                                end = Offset(dotCenter.x + dR, dotCenter.y + dR),
                            ),
                            radius = dR,
                            center = dotCenter,
                        )
                    }
                }
            }

            Text(
                text = "speak anywhere · 100% on-device",
                fontFamily = PlusJakartaSansFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                letterSpacing = 0.4.sp,
                color = Color(0xFF52525B),
                modifier = Modifier.alpha(taglineAlpha.value),
            )
        }
    }
}
