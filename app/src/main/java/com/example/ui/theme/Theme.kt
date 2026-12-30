package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class BedDeskExtendedColors(
    val positive: Color,
    val onPositive: Color,
    val positiveContainer: Color,
    val onPositiveContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val negative: Color,
    val onNegative: Color,
    val negativeContainer: Color,
    val onNegativeContainer: Color
)

val LightBedDeskExtendedColors = BedDeskExtendedColors(
    positive = LightPositive,
    onPositive = LightOnPositive,
    positiveContainer = LightPositiveContainer,
    onPositiveContainer = LightOnPositiveContainer,
    warning = LightWarning,
    onWarning = LightOnWarning,
    warningContainer = LightWarningContainer,
    onWarningContainer = LightOnWarningContainer,
    negative = LightNegative,
    onNegative = LightOnNegative,
    negativeContainer = LightNegativeContainer,
    onNegativeContainer = LightOnNegativeContainer
)

val DarkBedDeskExtendedColors = BedDeskExtendedColors(
    positive = DarkPositive,
    onPositive = DarkOnPositive,
    positiveContainer = DarkPositiveContainer,
    onPositiveContainer = DarkOnPositiveContainer,
    warning = DarkWarning,
    onWarning = DarkOnWarning,
    warningContainer = DarkWarningContainer,
    onWarningContainer = DarkOnWarningContainer,
    negative = DarkNegative,
    onNegative = DarkOnNegative,
    negativeContainer = DarkNegativeContainer,
    onNegativeContainer = DarkOnNegativeContainer
)

val LocalBedDeskExtendedColors = staticCompositionLocalOf { LightBedDeskExtendedColors }

object BedDeskTheme {
    val extendedColors: BedDeskExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalBedDeskExtendedColors.current
}

internal val LightColorScheme = lightColorScheme(
    primary = SlateNavy,
    onPrimary = CrispWhite,
    primaryContainer = SlateNavyContainer,
    onPrimaryContainer = OnSlateNavyContainer,
    secondary = BrassGold,
    onSecondary = CrispWhite,
    secondaryContainer = BrassGoldContainer,
    onSecondaryContainer = OnBrassGoldContainer,
    tertiary = SageEmerald,
    onTertiary = CrispWhite,
    tertiaryContainer = SageEmeraldContainer,
    onTertiaryContainer = OnSageEmeraldContainer,
    background = WarmIvory,
    onBackground = ObsidianInk,
    surface = CrispWhite,
    onSurface = ObsidianInk,
    surfaceVariant = LinenSurface,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLow = LinenSurface,
    surfaceContainer = LinenSurfaceHigh,
    outline = WarmStoneOutline,
    outlineVariant = HairlineWarm,
    error = TerracottaRed,
    onError = CrispWhite,
    errorContainer = TerracottaContainer,
    onErrorContainer = Color(0xFF5C1611)
)

internal val DarkColorScheme = darkColorScheme(
    primary = NightPrimary,
    onPrimary = SlateNavyDark,
    primaryContainer = NightPrimaryContainer,
    onPrimaryContainer = NightInk,
    secondary = BrassGoldLight,
    onSecondary = ObsidianInk,
    secondaryContainer = Color(0xFF473310),
    onSecondaryContainer = BrassGoldContainer,
    tertiary = Color(0xFF56C99E),
    onTertiary = ObsidianInk,
    tertiaryContainer = Color(0xFF134433),
    onTertiaryContainer = SageEmeraldContainer,
    background = NightNavy,
    onBackground = NightInk,
    surface = NightSurface,
    onSurface = NightInk,
    surfaceVariant = NightSurfaceHigh,
    onSurfaceVariant = NightMuted,
    surfaceContainerLow = NightSurface,
    surfaceContainer = NightSurfaceHigh,
    outline = NightOutline,
    outlineVariant = NightHairline,
    error = Color(0xFFF28B82),
    onError = ObsidianInk,
    errorContainer = Color(0xFF5C1D18),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val BedDeskShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BedDeskTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) DarkBedDeskExtendedColors else LightBedDeskExtendedColors
    CompositionLocalProvider(LocalBedDeskExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = BedDeskTypography,
            shapes = BedDeskShapes,
            content = content
        )
    }
}
