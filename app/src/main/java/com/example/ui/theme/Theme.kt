package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = BeaconAmber,
    onPrimary = ObsidianBg,
    primaryContainer = BeaconAmberDark,
    onPrimaryContainer = BeaconAmberLight,
    secondary = SensorTeal,
    onSecondary = ObsidianBg,
    secondaryContainer = SensorTealDark,
    onSecondaryContainer = SensorTealLight,
    tertiary = AlertCoral,
    onTertiary = Color.White,
    tertiaryContainer = AlertCoralDark,
    onTertiaryContainer = Color(0xFFFFDAD6),
    background = ObsidianBg,
    onBackground = InkLight,
    surface = ObsidianSurface,
    onSurface = InkLight,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkMuted,
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF22304A),
    error = AlertCoral,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = AmberDeep,
    onPrimary = Color.White,
    primaryContainer = AmberContainerLight,
    onPrimaryContainer = Color(0xFF2B1800),
    secondary = TealDeep,
    onSecondary = Color.White,
    secondaryContainer = TealContainerLight,
    onSecondaryContainer = Color(0xFF00201D),
    tertiary = CoralDeep,
    onTertiary = Color.White,
    background = DaylightBg,
    onBackground = InkDark,
    surface = DaylightSurface,
    onSurface = InkDark,
    surfaceVariant = DaylightSurfaceHigh,
    onSurfaceVariant = InkDarkMuted,
    outline = DaylightOutline,
    outlineVariant = Color(0xFFCBD5E1),
    error = CoralDeep,
    onError = Color.White
)

val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MyScreenReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    forceHighContrastDark: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (forceHighContrastDark || darkTheme) {
        DarkColorScheme
    } else {
        LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
