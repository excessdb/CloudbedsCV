package com.example.data

import java.util.Locale
import kotlin.math.abs

/**
 * Shared currency formatter used across reservation cards, booking quotes,
 * rate plans, and payment receipts so every monetary value renders consistently.
 */
object CurrencyFormatter {

    fun format(amount: Double, currencyCode: String = "USD"): String {
        val code = currencyCode.trim().uppercase(Locale.US).ifBlank { "USD" }
        val normalized = if (abs(amount) < 0.005) 0.0 else amount
        val sign = if (normalized < 0.0) "-" else ""
        val formattedNumber = String.format(Locale.US, "%.2f", abs(normalized))
        val prefix = when (code) {
            "USD", "CAD", "AUD" -> "$"
            "EUR" -> "€"
            "GBP" -> "£"
            else -> "$code "
        }
        return "$sign$prefix$formattedNumber"
    }
}
