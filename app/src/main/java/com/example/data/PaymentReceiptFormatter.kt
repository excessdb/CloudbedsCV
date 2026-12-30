package com.example.data

import com.example.data.model.PaymentReceipt
import java.util.Locale

object PaymentReceiptFormatter {

    private val apiKeyPattern = Regex(
        pattern = "(?i)(cbat_[A-Za-z0-9_\\-]+|bearer\\s+[A-Za-z0-9._\\-]{8,}|x-api-key\\s*[:=]\\s*\\S+|api[_\\s-]?key\\s*[:=]\\s*\\S+)"
    )

    fun formatMoney(amount: Double, currency: String): String {
        return String.format(Locale.US, "%s %.2f", currency.ifBlank { "USD" }, amount)
    }

    fun formatShareSubject(receipt: PaymentReceipt): String {
        val property = receipt.propertyName?.trim()?.takeIf { it.isNotBlank() }
        return if (property != null) {
            "$property — Payment Receipt (#${receipt.reservationId})"
        } else {
            "Payment Receipt — Reservation #${receipt.reservationId}"
        }
    }

    fun formatPlainText(receipt: PaymentReceipt): String {
        val currency = receipt.currency.ifBlank { "USD" }
        val lines = mutableListOf<String>()
        val property = receipt.propertyName?.trim()?.takeIf { it.isNotBlank() }
        lines += if (property != null) {
            "$property — Payment Receipt"
        } else {
            "Payment Receipt"
        }
        lines += "------------------------------"
        receipt.guestName?.trim()?.takeIf { it.isNotBlank() }?.let { guest ->
            lines += "Guest: $guest"
        }
        lines += "Reservation: #${receipt.reservationId}"
        lines += "Amount Paid: ${formatMoney(receipt.amount, currency)}"
        val methodLabel = receipt.paymentType.trim()
            .replace("_", " ")
            .uppercase(Locale.US)
            .ifBlank { "PAYMENT" }
        val methodSuffix = if (receipt.isDeposit) " (Deposit)" else ""
        lines += "Payment Method: $methodLabel$methodSuffix"
        lines += "Transaction ID: ${receipt.transactionId}"

        when {
            receipt.remainingBalance != null -> {
                lines += "Remaining Balance: ${formatMoney(receipt.remainingBalance, currency)}"
            }
            receipt.isBalanceRefreshFailed -> {
                lines += "Remaining Balance: Unverified (pending refresh)"
            }
        }

        val cleanNote = sanitizeUserText(receipt.note)
        if (cleanNote.isNotBlank()) {
            lines += "Note: $cleanNote"
        }

        return lines.joinToString("\n")
    }

    fun sanitizeUserText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (looksLikeRawJson(trimmed)) return ""
        return apiKeyPattern.replace(trimmed, "[redacted]").trim()
    }

    fun sanitizeFolioErrorMessage(error: Throwable?): String {
        val raw = error?.localizedMessage?.trim().orEmpty()
        if (raw.isBlank()) {
            return "Unable to load itemized folio right now. Please try again."
        }
        val redacted = apiKeyPattern.replace(raw, "[redacted]")
        val firstLine = redacted.lineSequence().firstOrNull()?.trim().orEmpty()
        if (firstLine.isBlank() || looksLikeRawJson(firstLine)) {
            return "Unable to load itemized folio right now. Please try again."
        }
        val withoutJsonSuffix = firstLine.replace(Regex("\\{.*\\}"), "").trim().trimEnd(':', '-')
        return withoutJsonSuffix.ifBlank {
            "Unable to load itemized folio right now. Please try again."
        }
    }

    private fun looksLikeRawJson(text: String): Boolean {
        val trimmed = text.trim()
        return (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
            (trimmed.startsWith("[") && trimmed.endsWith("]"))
    }
}
