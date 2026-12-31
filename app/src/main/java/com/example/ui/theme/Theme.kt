package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val JicDarkColorScheme = darkColorScheme(
    primary = JicCyan,
    onPrimary = JicNavyAbyss,
    primaryContainer = JicCyanSoft,
    onPrimaryContainer = JicCyan,
    secondary = JicBlue,
    onSecondary = Color.White,
    secondaryContainer = JicBlueSoft,
    onSecondaryContainer = Color(0xFFB7D3FF),
    tertiary = JicEmerald,
    onTertiary = JicNavyAbyss,
    tertiaryContainer = JicEmeraldSoft,
    onTertiaryContainer = JicEmerald,
    error = JicCrimson,
    onError = Color.White,
    errorContainer = JicCrimsonSoft,
    onErrorContainer = JicCrimson,
    background = JicNavyAbyss,
    onBackground = JicTextPrimary,
    surface = JicNavySurface,
    onSurface = JicTextPrimary,
    surfaceVariant = JicNavyElevated,
    onSurfaceVariant = JicTextSecondary,
    surfaceContainerLowest = JicNavyAbyss,
    surfaceContainerLow = JicNavySurface,
    surfaceContainer = JicNavyElevated,
    surfaceContainerHigh = JicNavyHighlight,
    outline = JicBorderDark,
    outlineVariant = Color(0xFF162640)
)

private val JicLightColorScheme = lightColorScheme(
    primary = JicBlueDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = JicBlueDeep,
    secondary = JicCyanDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1F3FA),
    onSecondaryContainer = JicCyanDeep,
    tertiary = Color(0xFF00875A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD0F6E7),
    onTertiaryContainer = Color(0xFF005B3C),
    error = Color(0xFFC92544),
    onError = Color.White,
    errorContainer = Color(0xFFFFDCE2),
    onErrorContainer = Color(0xFF8C1129),
    background = JicLightBg,
    onBackground = JicLightTextPrimary,
    surface = JicLightSurface,
    onSurface = JicLightTextPrimary,
    surfaceVariant = JicLightElevated,
    onSurfaceVariant = JicLightTextSecondary,
    surfaceContainerLowest = JicLightSurface,
    surfaceContainerLow = Color(0xFFF8FAFE),
    surfaceContainer = JicLightSurface,
    surfaceContainerHigh = JicLightElevated,
    outline = JicLightBorder,
    outlineVariant = Color(0xFFE3EAF5)
)

val JicShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun JicTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) JicDarkColorScheme else JicLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = JicTypography,
        shapes = JicShapes,
        content = content
    )
}
