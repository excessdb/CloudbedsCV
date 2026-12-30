package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.ResourceFont
import com.example.data.CurrencyFormatter
import com.example.data.PmsDateUtils
import com.example.data.model.BookingDraft
import com.example.ui.components.resolveSubstitutionBadgeLabel
import com.example.ui.theme.CrispWhite
import com.example.ui.theme.DarkBedDeskExtendedColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LightBedDeskExtendedColors
import com.example.ui.theme.LinenSurface
import com.example.ui.theme.NightNavy
import com.example.ui.theme.NightSurface
import com.example.ui.theme.NightSurfaceHigh
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.WarmIvory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeAndFormattingTest {

    // ---- WCAG 2.2 AA Contrast Verification ----

    @Test
    fun `dark mode extended tokens meet WCAG AA contrast on buttons, containers, and dark surfaces`() {
        val dark = DarkBedDeskExtendedColors

        // Filled button foreground/background pairs (>= 4.5:1)
        assertContrastAtLeast(dark.positive, dark.onPositive, 4.5, "Dark positive / onPositive")
        assertContrastAtLeast(dark.warning, dark.onWarning, 4.5, "Dark warning / onWarning")
        assertContrastAtLeast(dark.negative, dark.onNegative, 4.5, "Dark negative / onNegative")

        // Container pairs (>= 4.5:1)
        assertContrastAtLeast(dark.positiveContainer, dark.onPositiveContainer, 4.5, "Dark positiveContainer")
        assertContrastAtLeast(dark.warningContainer, dark.onWarningContainer, 4.5, "Dark warningContainer")
        assertContrastAtLeast(dark.negativeContainer, dark.onNegativeContainer, 4.5, "Dark negativeContainer")

        // Status text & indicators against dark surfaces (>= 4.5:1 for text, >= 3.0:1 for non-text)
        listOf(
            "NightNavy" to NightNavy,
            "NightSurface" to NightSurface,
            "NightSurfaceHigh" to NightSurfaceHigh
        ).forEach { (surfaceName, surface) ->
            assertContrastAtLeast(dark.positive, surface, 4.5, "Dark positive on $surfaceName")
            assertContrastAtLeast(dark.warning, surface, 4.5, "Dark warning on $surfaceName")
            assertContrastAtLeast(dark.negative, surface, 4.5, "Dark negative on $surfaceName")
        }
    }

    @Test
    fun `light mode extended tokens meet WCAG AA contrast on buttons, containers, and light surfaces`() {
        val light = LightBedDeskExtendedColors

        assertContrastAtLeast(light.positive, light.onPositive, 4.5, "Light positive / onPositive")
        assertContrastAtLeast(light.warning, light.onWarning, 4.5, "Light warning / onWarning")
        assertContrastAtLeast(light.negative, light.onNegative, 4.5, "Light negative / onNegative")

        assertContrastAtLeast(light.positiveContainer, light.onPositiveContainer, 4.5, "Light positiveContainer")
        assertContrastAtLeast(light.warningContainer, light.onWarningContainer, 4.5, "Light warningContainer")
        assertContrastAtLeast(light.negativeContainer, light.onNegativeContainer, 4.5, "Light negativeContainer")

        listOf(
            "CrispWhite" to CrispWhite,
            "WarmIvory" to WarmIvory,
            "LinenSurface" to LinenSurface
        ).forEach { (surfaceName, surface) ->
            assertContrastAtLeast(light.positive, surface, 4.5, "Light positive on $surfaceName")
            assertContrastAtLeast(light.warning, surface, 4.5, "Light warning on $surfaceName")
            assertContrastAtLeast(light.negative, surface, 4.5, "Light negative on $surfaceName")
        }
    }

    // ---- Bundled Multi-Weight Font Mapping Verification ----

    @Test
    fun `font families bind each weight to a distinct bundled resource file`() {
        val jakartaFonts = (PlusJakartaSansFontFamily as FontListFontFamily).fonts
            .filterIsInstance<ResourceFont>()
        assertEquals(4, jakartaFonts.size)
        assertEquals(4, jakartaFonts.map { it.resId }.distinct().size)

        val monoFonts = (JetBrainsMonoFontFamily as FontListFontFamily).fonts
            .filterIsInstance<ResourceFont>()
        assertEquals(3, monoFonts.size)
        assertEquals(3, monoFonts.map { it.resId }.distinct().size)
    }

    // ---- CurrencyFormatter Verification ----

    @Test
    fun `CurrencyFormatter formats supported, blank, unknown, zero, and negative amounts consistently`() {
        assertEquals("$150.00", CurrencyFormatter.format(150.0, "USD"))
        assertEquals("$150.00", CurrencyFormatter.format(150.0, " usd "))
        assertEquals("$150.00", CurrencyFormatter.format(150.0, ""))
        assertEquals("$150.00", CurrencyFormatter.format(150.0, "CAD"))
        assertEquals("$150.00", CurrencyFormatter.format(150.0, "AUD"))
        assertEquals("€89.50", CurrencyFormatter.format(89.5, "EUR"))
        assertEquals("£210.00", CurrencyFormatter.format(210.0, "GBP"))
        assertEquals("CHF 320.25", CurrencyFormatter.format(320.25, "CHF"))
        assertEquals("$0.00", CurrencyFormatter.format(-0.0, "USD"))
        assertEquals("-$45.50", CurrencyFormatter.format(-45.5, "USD"))
        assertEquals(CurrencyFormatter.format(518.0, "USD"), PmsDateUtils.formatCurrency(518.0, "USD"))
    }

    // ---- Dynamic Substitution Badge Verification ----

    @Test
    fun `resolveSubstitutionBadgeLabel derives accurate labels and never hardcodes 2-Bed Upgrade`() {
        val emptyDraft = BookingDraft(substitutionNote = "")
        assertEquals("", resolveSubstitutionBadgeLabel(emptyDraft))

        val twoBedSub = BookingDraft(
            bedPreference = "1 bed",
            roomTypeName = "Double Queen Suite",
            substitutionNote = "No 1-bed rooms are available for 2026-11-23 → 2026-11-25 — only 2-bed rooms are available. Quoting the higher-priced Double Queen Suite."
        )
        assertEquals("2-Bed Substitution", resolveSubstitutionBadgeLabel(twoBedSub))
        assertNotEquals("2-Bed Upgrade", resolveSubstitutionBadgeLabel(twoBedSub))

        val oneBedSub = BookingDraft(
            bedPreference = "2 beds",
            roomTypeName = "Deluxe King",
            substitutionNote = "No 2-bed rooms are available — only 1-bed options are available. Quoting Deluxe King."
        )
        assertEquals("1-Bed Substitution", resolveSubstitutionBadgeLabel(oneBedSub))

        val notifyOnly = BookingDraft(
            bedPreference = "1 bed",
            substitutionNote = "No 1-bed rooms are available — only 2-bed rooms are available. Choose an available room below (e.g. Double Queen Suite)."
        )
        assertEquals("Select Alternate", resolveSubstitutionBadgeLabel(notifyOnly))

        val genericSub = BookingDraft(
            roomTypeName = "Deluxe King",
            substitutionNote = "Standard Queen unavailable. Substituted with Deluxe King at the original quoted rate."
        )
        assertEquals("Room Substitution", resolveSubstitutionBadgeLabel(genericSub))
    }

    private fun assertContrastAtLeast(a: Color, b: Color, minRatio: Double, label: String) {
        val ratio = contrastRatio(a, b)
        assertTrue(
            "$label contrast ratio was ${"%.2f".format(ratio)}:1, expected >= $minRatio:1",
            ratio >= minRatio
        )
    }

    private fun contrastRatio(a: Color, b: Color): Double {
        val lumA = relativeLuminance(a)
        val lumB = relativeLuminance(b)
        val lighter = max(lumA, lumB)
        val darker = min(lumA, lumB)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }
}
