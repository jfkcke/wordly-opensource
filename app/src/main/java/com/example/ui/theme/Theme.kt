package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class ThemeMode(val id: String, val label: String) {
    LIGHT("light", "White"),
    DARK("dark", "Black"),
    SYSTEM("system", "System");

    companion object {
        fun fromId(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: LIGHT
    }
}

private val WordlyLightColorScheme = lightColorScheme(
    primary = WordlyBlack,
    onPrimary = WordlyWhite,
    primaryContainer = WordlyLightSurfaceVariant,
    onPrimaryContainer = WordlyBlack,
    secondary = WordlyPurple,
    onSecondary = WordlyWhite,
    secondaryContainer = Color(0xFFF3E8FF),
    onSecondaryContainer = Color(0xFF3B0764),
    tertiary = WordlyPink,
    onTertiary = WordlyWhite,
    background = WordlyLightBg,
    onBackground = WordlyLightTextPrimary,
    surface = WordlyLightSurface,
    onSurface = WordlyLightTextPrimary,
    surfaceVariant = WordlyLightSurfaceVariant,
    onSurfaceVariant = WordlyLightTextSecondary,
    outline = WordlyLightOutline,
    error = WordlyError,
    onError = WordlyWhite,
)

private val WordlyDarkColorScheme = darkColorScheme(
    primary = WordlyWhite,
    onPrimary = WordlyBlack,
    primaryContainer = WordlyDarkSurfaceVariant,
    onPrimaryContainer = WordlyWhite,
    secondary = WordlyPurple,
    onSecondary = WordlyWhite,
    secondaryContainer = Color(0xFF2E1065),
    onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = WordlyPink,
    onTertiary = WordlyWhite,
    background = WordlyDarkBg,
    onBackground = WordlyDarkTextPrimary,
    surface = WordlyDarkSurface,
    onSurface = WordlyDarkTextPrimary,
    surfaceVariant = WordlyDarkSurfaceVariant,
    onSurfaceVariant = WordlyDarkTextSecondary,
    outline = WordlyDarkOutline,
    error = WordlyError,
    onError = WordlyWhite,
)

val WordlyShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun WordlyTheme(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (isDark) WordlyDarkColorScheme else WordlyLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !isDark
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = WordlyTypography,
        shapes = WordlyShapes,
        content = content,
    )
}
