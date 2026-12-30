package com.example

import com.example.data.PaymentReceiptFormatter
import com.example.data.model.PaymentReceipt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentReceiptFormatterTest {

    @Test
    fun `formatPlainText includes property, guest, amount, method, transaction ID, remaining balance, without staff notes`() {
        val receipt = PaymentReceipt(
            transactionId = "TXN-4021",
            reservationId = "RES-901",
            amount = 185.50,
            currency = "USD",
            paymentType = "visa",
            isDeposit = false,
            note = "Front desk checkout",
            statusMessage = "Posted",
            guestName = "Elena Alvarez",
            propertyName = "Harbor Inn",
            remainingBalance = 0.0,
            isBalanceRefreshFailed = false
        )

        val formatted = PaymentReceiptFormatter.formatPlainText(receipt)
        assertTrue(formatted.contains("Harbor Inn — Payment Receipt"))
        assertTrue(formatted.contains("Guest: Elena Alvarez"))
        assertTrue(formatted.contains("Reservation: #RES-901"))
        assertTrue(formatted.contains("Amount Paid: USD 185.50"))
        assertTrue(formatted.contains("Payment Method: VISA"))
        assertTrue(formatted.contains("Transaction ID: TXN-4021"))
        assertTrue(formatted.contains("Remaining Balance: USD 0.00"))
        assertFalse(formatted.contains("Front desk checkout"))
        assertFalse(formatted.contains("Note:"))
    }

    @Test
    fun `formatPlainText marks deposit and unverified balance when refresh failed`() {
        val receipt = PaymentReceipt(
            transactionId = "TXN-900",
            reservationId = "RES-12",
            amount = 100.0,
            currency = "EUR",
            paymentType = "bank_transfer",
            isDeposit = true,
            note = "",
            statusMessage = "Posted",
            guestName = null,
            propertyName = null,
            remainingBalance = null,
            isBalanceRefreshFailed = true
        )

        val formatted = PaymentReceiptFormatter.formatPlainText(receipt)
        assertTrue(formatted.startsWith("Payment Receipt"))
        assertFalse(formatted.contains("Guest:"))
        assertTrue(formatted.contains("Amount Paid: EUR 100.00"))
        assertTrue(formatted.contains("Payment Method: BANK TRANSFER (Deposit)"))
        assertTrue(formatted.contains("Remaining Balance: Unverified"))
    }

    @Test
    fun `formatPlainText and sanitizeFolioErrorMessage redact secrets and raw JSON`() {
        val receipt = PaymentReceipt(
            transactionId = "TXN-1",
            reservationId = "RES-1",
            amount = 50.0,
            currency = "USD",
            paymentType = "cash",
            isDeposit = false,
            note = """{"raw":"json","apiKey":"cbat_super_secret"}""",
            statusMessage = "Posted"
        )

        val formatted = PaymentReceiptFormatter.formatPlainText(receipt)
        assertFalse(formatted.contains("cbat_super_secret"))
        assertFalse(formatted.contains("\"raw\""))
        assertFalse(formatted.contains("Note:"))

        val sanitizedErr = PaymentReceiptFormatter.sanitizeFolioErrorMessage(
            IllegalStateException("Cloudbeds getTransactions failed with Bearer eyJhbGciOiJIUzI1NiJ9: {\"error\":\"denied\"}")
        )
        assertFalse(sanitizedErr.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(sanitizedErr.contains("{\"error\""))
    }
}
