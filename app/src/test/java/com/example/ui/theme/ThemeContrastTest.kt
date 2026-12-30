package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure JVM WCAG 2.2 Level AA contrast regression suite for BedDesk's light and dark color schemes.
 *
 * - Normal text (WCAG 2.2 SC 1.4.3): >= 4.5:1
 * - Non-text UI components, icons, and graphics (WCAG 2.2 SC 1.4.11): >= 3.0:1
 */
class ThemeContrastTest {

    private data class ContrastPair(
        val name: String,
        val foreground: Color,
        val background: Color,
        val minRatio: Double
    )

    @Test
    fun `light color scheme satisfies WCAG 2_2 AA text and non-text contrast`() {
        val scheme = LightColorScheme
        assertAllPass("LightColorScheme", lightAuditedPairs(scheme))
    }

    @Test
    fun `dark color scheme satisfies WCAG 2_2 AA text and non-text contrast`() {
        val scheme = DarkColorScheme
        assertAllPass("DarkColorScheme", darkAuditedPairs(scheme))
    }

    @Test
    fun `interactive outline is distinct from decorative outlineVariant in both themes`() {
        assertNotEquals(
            "LightColorScheme.outline should differ from decorative outlineVariant",
            LightColorScheme.outline,
            LightColorScheme.outlineVariant
        )
        assertNotEquals(
            "DarkColorScheme.outline should differ from decorative outlineVariant",
            DarkColorScheme.outline,
            DarkColorScheme.outlineVariant
        )
    }

    private fun lightAuditedPairs(scheme: ColorScheme): List<ContrastPair> = listOf(
        // Primary & surfaces (text >= 4.5:1)
        ContrastPair("onPrimary on primary", scheme.onPrimary, scheme.primary, TEXT_AA_RATIO),
        ContrastPair("onPrimaryContainer on primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer, TEXT_AA_RATIO),
        ContrastPair("primary on surface", scheme.primary, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("primary on surfaceContainerLow", scheme.primary, scheme.surfaceContainerLow, TEXT_AA_RATIO),
        ContrastPair("onBackground on background", scheme.onBackground, scheme.background, TEXT_AA_RATIO),
        ContrastPair("onSurface on surface", scheme.onSurface, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("onSurface on surfaceContainerLow", scheme.onSurface, scheme.surfaceContainerLow, TEXT_AA_RATIO),
        ContrastPair("onSurface on surfaceContainer", scheme.onSurface, scheme.surfaceContainer, TEXT_AA_RATIO),
        ContrastPair("onSurfaceVariant on surface", scheme.onSurfaceVariant, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("onSurfaceVariant on surfaceVariant", scheme.onSurfaceVariant, scheme.surfaceVariant, TEXT_AA_RATIO),
        ContrastPair("onSurfaceVariant on surfaceContainerLow", scheme.onSurfaceVariant, scheme.surfaceContainerLow, TEXT_AA_RATIO),

        // Secondary accent & status (text >= 4.5:1)
        ContrastPair("secondary on surface (section headers & tool badges)", scheme.secondary, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("secondary on surfaceVariant (LinenSurface)", scheme.secondary, scheme.surfaceVariant, TEXT_AA_RATIO),
        ContrastPair("secondary on secondaryContainer", scheme.secondary, scheme.secondaryContainer, TEXT_AA_RATIO),
        ContrastPair("onSecondary on secondary", scheme.onSecondary, scheme.secondary, TEXT_AA_RATIO),
        ContrastPair("onSecondaryContainer on secondaryContainer", scheme.onSecondaryContainer, scheme.secondaryContainer, TEXT_AA_RATIO),

        // Tertiary / positive status & Check In / Selected buttons (text >= 4.5:1)
        ContrastPair("tertiary on surface (MCP reachable text)", scheme.tertiary, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("tertiary on surfaceContainerLow (Balance Due $0)", scheme.tertiary, scheme.surfaceContainerLow, TEXT_AA_RATIO),
        ContrastPair("tertiary on tertiaryContainer", scheme.tertiary, scheme.tertiaryContainer, TEXT_AA_RATIO),
        ContrastPair("onTertiary on tertiary (Check In / Selected buttons)", scheme.onTertiary, scheme.tertiary, TEXT_AA_RATIO),
        ContrastPair("onTertiaryContainer on tertiaryContainer (status & receipt titles)", scheme.onTertiaryContainer, scheme.tertiaryContainer, TEXT_AA_RATIO),

        // Error / balance due & alerts (text >= 4.5:1)
        ContrastPair("error on surface", scheme.error, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("error on surfaceContainerLow (Balance Due > 0)", scheme.error, scheme.surfaceContainerLow, TEXT_AA_RATIO),
        ContrastPair("error on errorContainer", scheme.error, scheme.errorContainer, TEXT_AA_RATIO),
        ContrastPair("onError on error", scheme.onError, scheme.error, TEXT_AA_RATIO),
        ContrastPair("onErrorContainer on errorContainer (error card & API status titles)", scheme.onErrorContainer, scheme.errorContainer, TEXT_AA_RATIO),

        // Non-text UI components, icons, and graphics (>= 3.0:1)
        ContrastPair("outline on surface (OutlinedTextField unfocused border & pending icon)", scheme.outline, scheme.surface, NON_TEXT_AA_RATIO),
        ContrastPair("outline on surfaceContainerLow (LinenSurface inputs & icons)", scheme.outline, scheme.surfaceContainerLow, NON_TEXT_AA_RATIO),
        ContrastPair("secondary on surface (OccupancyRingGauge 50-84% arc & dot)", scheme.secondary, scheme.surface, NON_TEXT_AA_RATIO),
        ContrastPair("secondary on surfaceContainerLow (KPI tile icons)", scheme.secondary, scheme.surfaceContainerLow, NON_TEXT_AA_RATIO),
        ContrastPair("tertiary on surface (OccupancyRingGauge >=85% arc & connection dot)", scheme.tertiary, scheme.surface, NON_TEXT_AA_RATIO),
        ContrastPair("onSecondaryContainer on secondaryContainer (WarningAmber icon)", scheme.onSecondaryContainer, scheme.secondaryContainer, NON_TEXT_AA_RATIO)
    )

    private fun darkAuditedPairs(scheme: ColorScheme): List<ContrastPair> = listOf(
        // Primary & surfaces (text >= 4.5:1)
        ContrastPair("onPrimary on primary", scheme.onPrimary, scheme.primary, TEXT_AA_RATIO),
        ContrastPair("onPrimaryContainer on primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer, TEXT_AA_RATIO),
        ContrastPair("primary on surface", scheme.primary, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("onBackground on background", scheme.onBackground, scheme.background, TEXT_AA_RATIO),
        ContrastPair("onSurface on surface", scheme.onSurface, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("onSurface on surfaceContainerLow", scheme.onSurface, scheme.surfaceContainerLow, TEXT_AA_RATIO),
        ContrastPair("onSurface on surfaceContainer", scheme.onSurface, scheme.surfaceContainer, TEXT_AA_RATIO),
        ContrastPair("onSurfaceVariant on surface", scheme.onSurfaceVariant, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("onSurfaceVariant on surfaceVariant", scheme.onSurfaceVariant, scheme.surfaceVariant, TEXT_AA_RATIO),

        // Secondary accent & status (text >= 4.5:1)
        ContrastPair("secondary on surface (section headers & tool badges)", scheme.secondary, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("secondary on surfaceVariant", scheme.secondary, scheme.surfaceVariant, TEXT_AA_RATIO),
        ContrastPair("onSecondary on secondary", scheme.onSecondary, scheme.secondary, TEXT_AA_RATIO),
        ContrastPair("onSecondaryContainer on secondaryContainer", scheme.onSecondaryContainer, scheme.secondaryContainer, TEXT_AA_RATIO),

        // Tertiary / positive status & Check In / Selected buttons (text >= 4.5:1)
        ContrastPair("tertiary on surface (MCP reachable & Balance Due $0)", scheme.tertiary, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("tertiary on surfaceVariant", scheme.tertiary, scheme.surfaceVariant, TEXT_AA_RATIO),
        ContrastPair("onTertiary on tertiary (Check In / Selected buttons)", scheme.onTertiary, scheme.tertiary, TEXT_AA_RATIO),
        ContrastPair("onTertiaryContainer on tertiaryContainer (status & receipt titles)", scheme.onTertiaryContainer, scheme.tertiaryContainer, TEXT_AA_RATIO),

        // Error / balance due & alerts (text >= 4.5:1)
        ContrastPair("error on surface (Balance Due > 0)", scheme.error, scheme.surface, TEXT_AA_RATIO),
        ContrastPair("error on surfaceVariant", scheme.error, scheme.surfaceVariant, TEXT_AA_RATIO),
        ContrastPair("onError on error", scheme.onError, scheme.error, TEXT_AA_RATIO),
        ContrastPair("onErrorContainer on errorContainer (error card & API status titles)", scheme.onErrorContainer, scheme.errorContainer, TEXT_AA_RATIO),

        // Non-text UI components, icons, and graphics (>= 3.0:1)
        ContrastPair("outline on surface (OutlinedTextField unfocused border & pending icon)", scheme.outline, scheme.surface, NON_TEXT_AA_RATIO),
        ContrastPair("outline on surfaceVariant (NightSurfaceHigh inputs & icons)", scheme.outline, scheme.surfaceVariant, NON_TEXT_AA_RATIO),
        ContrastPair("secondary on surface (OccupancyRingGauge 50-84% arc & dot)", scheme.secondary, scheme.surface, NON_TEXT_AA_RATIO),
        ContrastPair("secondary on surfaceContainerLow (KPI tile icons)", scheme.secondary, scheme.surfaceContainerLow, NON_TEXT_AA_RATIO),
        ContrastPair("tertiary on surface (OccupancyRingGauge >=85% arc & connection dot)", scheme.tertiary, scheme.surface, NON_TEXT_AA_RATIO),
        ContrastPair("onSecondaryContainer on secondaryContainer (WarningAmber icon)", scheme.onSecondaryContainer, scheme.secondaryContainer, NON_TEXT_AA_RATIO)
    )

    private fun assertAllPass(schemeName: String, pairs: List<ContrastPair>) {
        val failures = pairs.mapNotNull { pair ->
            val ratio = contrastRatio(pair.foreground, pair.background)
            if (ratio < pair.minRatio) {
                String.format(
                    Locale.US,
                    "%s [%s]: %.2f:1 < required %.1f:1 (fg=%s, bg=%s)",
                    schemeName,
                    pair.name,
                    ratio,
                    pair.minRatio,
                    pair.foreground.toHex(),
                    pair.background.toHex()
                )
            } else {
                null
            }
        }
        assertTrue(
            "WCAG 2.2 contrast violations in $schemeName:\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        val r = linearize(color.red.toDouble())
        val g = linearize(color.green.toDouble())
        val b = linearize(color.blue.toDouble())
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun linearize(channel: Double): Double =
        if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

    private fun Color.toHex(): String {
        val r = (red * 255f + 0.5f).toInt().coerceIn(0, 255)
        val g = (green * 255f + 0.5f).toInt().coerceIn(0, 255)
        val b = (blue * 255f + 0.5f).toInt().coerceIn(0, 255)
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    private companion object {
        const val TEXT_AA_RATIO = 4.5
        const val NON_TEXT_AA_RATIO = 3.0
    }
}
