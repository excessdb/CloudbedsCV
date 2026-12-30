package com.example.ui.components

/**
 * Pure Kotlin validation helpers for BedDesk forms.
 *
 * Returns `null` when valid, or an actionable human-readable error message with correction
 * guidance when invalid (WCAG 2.2 SC 3.3.1 & SC 3.3.3).
 */
object FormValidation {
    private val ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun validateRequiredText(value: String, fieldName: String): String? {
        return if (value.isBlank()) {
            "$fieldName is required."
        } else {
            null
        }
    }

    fun validateIsoDate(
        value: String,
        fieldName: String,
        required: Boolean = false
    ): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            return if (required) {
                "$fieldName is required. Use YYYY-MM-DD (for example, 2026-11-22)."
            } else {
                null
            }
        }
        if (!isValidIsoDate(trimmed)) {
            return "Enter $fieldName as YYYY-MM-DD (for example, 2026-11-22)."
        }
        return null
    }

    fun validateDateRange(
        startDate: String,
        endDate: String,
        allowEqual: Boolean = false,
        startLabel: String = "Check-in",
        endLabel: String = "Check-out"
    ): String? {
        val start = startDate.trim()
        val end = endDate.trim()
        if (start.isEmpty() || end.isEmpty()) return null
        if (!isValidIsoDate(start) || !isValidIsoDate(end)) return null

        return when {
            allowEqual && end < start -> "$endLabel must be on or after $startLabel."
            !allowEqual && end <= start -> "$endLabel must be after $startLabel."
            else -> null
        }
    }

    fun validateContactPresence(email: String, phone: String): String? {
        return if (email.isBlank() && phone.isBlank()) {
            "Enter a guest email or phone number."
        } else {
            null
        }
    }

    fun validatePositiveDecimal(value: String, fieldName: String = "Amount"): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            return "$fieldName is required. Enter an amount greater than 0."
        }
        val parsed = trimmed.toDoubleOrNull()
        if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
            return "Enter a valid ${fieldName.lowercase()} greater than 0 (for example, 140.00)."
        }
        return null
    }

    fun validateOptionalNumericPropertyId(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        return if (!trimmed.all { it.isDigit() }) {
            "Property ID must contain digits only (for example, 31200)."
        } else {
            null
        }
    }

    internal fun isValidIsoDate(value: String): Boolean {
        if (!ISO_DATE_REGEX.matches(value)) return false
        val year = value.substring(0, 4).toIntOrNull() ?: return false
        val month = value.substring(5, 7).toIntOrNull() ?: return false
        val day = value.substring(8, 10).toIntOrNull() ?: return false
        if (month !in 1..12) return false
        val maxDay = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (isLeapYear(year)) 29 else 28
            else -> return false
        }
        return day in 1..maxDay
    }

    private fun isLeapYear(year: Int): Boolean {
        return (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
    }
}
