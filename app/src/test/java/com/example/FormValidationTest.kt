package com.example

import com.example.ui.components.FormValidation
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormValidationTest {

    @Test
    fun `validateRequiredText rejects blank and accepts non-blank`() {
        val blankError = FormValidation.validateRequiredText("", "First name")
        assertNotNull(blankError)
        assertTrue(blankError!!.contains("First name"))

        assertNotNull(FormValidation.validateRequiredText("   ", "Last name"))
        assertNull(FormValidation.validateRequiredText("Devon", "First name"))
    }

    @Test
    fun `validateIsoDate enforces YYYY-MM-DD format and calendar validity`() {
        assertNull(FormValidation.validateIsoDate("", "Check-in", required = false))
        assertNotNull(FormValidation.validateIsoDate("", "Check-in", required = true))

        assertNull(FormValidation.validateIsoDate("2026-11-22", "Check-in", required = true))
        assertNull(FormValidation.validateIsoDate("2024-02-29", "Check-in", required = true))

        val badFormat = FormValidation.validateIsoDate("11/22/2026", "Check-in", required = false)
        assertNotNull(badFormat)
        assertTrue(badFormat!!.contains("YYYY-MM-DD"))

        assertNotNull(FormValidation.validateIsoDate("2026-02-29", "Check-in", required = false))
        assertNotNull(FormValidation.validateIsoDate("2026-13-01", "Check-in", required = false))
        assertNotNull(FormValidation.validateIsoDate("2026-04-31", "Check-in", required = false))
    }

    @Test
    fun `validateDateRange checks check-out after check-in ordering`() {
        assertNull(FormValidation.validateDateRange("2026-11-22", "2026-11-25", allowEqual = false))
        assertNull(FormValidation.validateDateRange("2026-11-22", "2026-11-22", allowEqual = true))
        assertNull(FormValidation.validateDateRange("", "2026-11-22", allowEqual = false))
        assertNull(FormValidation.validateDateRange("bad-date", "2026-11-22", allowEqual = false))

        val equalErr = FormValidation.validateDateRange("2026-11-22", "2026-11-22", allowEqual = false)
        assertNotNull(equalErr)
        assertTrue(equalErr!!.contains("after"))

        val reversedErr = FormValidation.validateDateRange("2026-11-25", "2026-11-22", allowEqual = true)
        assertNotNull(reversedErr)
        assertTrue(reversedErr!!.contains("on or after"))
    }

    @Test
    fun `validateContactPresence requires email or phone`() {
        val bothBlank = FormValidation.validateContactPresence("", "   ")
        assertNotNull(bothBlank)
        assertTrue(bothBlank!!.contains("email", ignoreCase = true))
        assertTrue(bothBlank.contains("phone", ignoreCase = true))

        assertNull(FormValidation.validateContactPresence("guest@example.com", ""))
        assertNull(FormValidation.validateContactPresence("", "+1 555-0100"))
        assertNull(FormValidation.validateContactPresence("guest@example.com", "+1 555-0100"))
    }

    @Test
    fun `validatePositiveDecimal requires positive finite numeric value`() {
        assertNotNull(FormValidation.validatePositiveDecimal(""))
        assertNotNull(FormValidation.validatePositiveDecimal("0"))
        assertNotNull(FormValidation.validatePositiveDecimal("0.00"))
        assertNotNull(FormValidation.validatePositiveDecimal("-25.50"))
        assertNotNull(FormValidation.validatePositiveDecimal("abc"))
        assertNotNull(FormValidation.validatePositiveDecimal("NaN"))
        assertNotNull(FormValidation.validatePositiveDecimal("Infinity"))

        assertNull(FormValidation.validatePositiveDecimal("140.00"))
        assertNull(FormValidation.validatePositiveDecimal("0.01"))
    }

    @Test
    fun `validateOptionalNumericPropertyId allows blank or digits only`() {
        assertNull(FormValidation.validateOptionalNumericPropertyId(""))
        assertNull(FormValidation.validateOptionalNumericPropertyId("   "))
        assertNull(FormValidation.validateOptionalNumericPropertyId("31200"))

        val nonNumeric = FormValidation.validateOptionalNumericPropertyId("PROP-31200")
        assertNotNull(nonNumeric)
        assertTrue(nonNumeric!!.contains("digits", ignoreCase = true))
    }
}
