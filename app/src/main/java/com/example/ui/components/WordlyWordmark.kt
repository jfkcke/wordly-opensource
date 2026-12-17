package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.WordlyPink
import com.example.ui.theme.WordlyPurple
import com.example.ui.theme.WordlyViolet

/**
 * Signature brand wordmark: lowercase "wordly" in crisp bold black (or theme onBackground)
 * paired with a custom-drawn exclamation mark whose dot radiates a purple-to-pink gradient.
 */
@Composable
fun WordlyWordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 34.sp,
    textColor: Color = MaterialTheme.colorScheme.onBackground,
) {
    val scale = fontSize.value / 34f
    val markWidth = (11f * scale).dp
    val markHeight = (27f * scale).dp

    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "wordly!"
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Text(
            text = "wordly",
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize,
            lineHeight = fontSize,
            letterSpacing = (-1.1).sp,
            color = textColor,
        )
        Spacer(modifier = Modifier.width((2f * scale).dp))
        Canvas(
            modifier = Modifier
                .width(markWidth)
                .height(markHeight),
        ) {
            val w = size.width
            val h = size.height
            val dotRadius = (w * 0.42f).coerceAtLeast(2.5f)
            val dotCenter = Offset(w * 0.5f, h - dotRadius)

            // Crisp stem of the "!" in matching black/onBackground
            val stemWidth = (w * 0.56f).coerceAtLeast(3f)
            val stemHeight = h - dotRadius * 2.95f
            drawRoundRect(
                color = textColor,
                topLeft = Offset((w - stemWidth) * 0.5f, 0f),
                size = Size(stemWidth, stemHeight.coerceAtLeast(4f)),
                cornerRadius = CornerRadius(stemWidth * 0.45f, stemWidth * 0.45f),
            )

            // Soft purple-pink glow halo behind the dot
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        WordlyPink.copy(alpha = 0.28f),
                        WordlyPurple.copy(alpha = 0.12f),
                        Color.Transparent,
                    ),
                    center = dotCenter,
                    radius = dotRadius * 2.2f,
                ),
                radius = dotRadius * 2.2f,
                center = dotCenter,
            )

            // Signature Purple-Pink gradient dot of "!"
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(WordlyViolet, WordlyPurple, WordlyPink),
                    start = Offset(dotCenter.x - dotRadius, dotCenter.y - dotRadius),
                    end = Offset(dotCenter.x + dotRadius, dotCenter.y + dotRadius),
                ),
                radius = dotRadius,
                center = dotCenter,
            )
        }
    }
}
