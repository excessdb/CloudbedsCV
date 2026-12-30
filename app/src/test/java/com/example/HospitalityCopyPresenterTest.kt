package com.example

import com.example.data.model.ReservationSearchFilter
import com.example.ui.presenter.HospitalityCopyPresenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HospitalityCopyPresenterTest {

    @Test
    fun `badgeForOperation maps all Cloudbeds REST operations and AI sources to plain hospitality labels`() {
        assertEquals("Reservation Lookup", HospitalityCopyPresenter.badgeForOperation("getReservation"))
        assertEquals("Reservation Search", HospitalityCopyPresenter.badgeForOperation("getReservations"))
        assertEquals("New Reservation", HospitalityCopyPresenter.badgeForOperation("postReservation"))
        assertEquals("Reservation Update", HospitalityCopyPresenter.badgeForOperation("putReservation"))
        assertEquals("Guest Check-In", HospitalityCopyPresenter.badgeForOperation("putReservation (Check-In)"))
        assertEquals("Guest Check-Out", HospitalityCopyPresenter.badgeForOperation("putReservation (Check-Out)"))
        assertEquals("Rate Plans", HospitalityCopyPresenter.badgeForOperation("getRatePlans"))
        assertEquals("Rate Update", HospitalityCopyPresenter.badgeForOperation("postRate"))
        assertEquals("Property Details", HospitalityCopyPresenter.badgeForOperation("getHotelDetails"))
        assertEquals("Payment Update", HospitalityCopyPresenter.badgeForOperation("postPayment"))
        assertEquals("Daily Summary", HospitalityCopyPresenter.badgeForOperation("getDashboard"))
        assertEquals("Property Tools", HospitalityCopyPresenter.badgeForOperation("MCP search_docs"))
        assertEquals("Assistant", HospitalityCopyPresenter.badgeForAiReply())
    }

    @Test
    fun `formatBadge strips raw prefixes and AI model names`() {
        assertEquals("Payment Update", HospitalityCopyPresenter.formatBadge("Cloudbeds · postPayment"))
        assertEquals("Assistant", HospitalityCopyPresenter.formatBadge("Gemini 3.8 Flash"))
        assertEquals("Property Tools", HospitalityCopyPresenter.formatBadge("Cloudbeds MCP · search_docs"))
        assertEquals("Property Tools", HospitalityCopyPresenter.formatBadge("MCP · get_rooms"))
    }

    @Test
    fun `paymentMethodLabel maps raw API payment keys to human-readable names`() {
        assertEquals("Visa", HospitalityCopyPresenter.paymentMethodLabel("visa"))
        assertEquals("Mastercard", HospitalityCopyPresenter.paymentMethodLabel("master"))
        assertEquals("American Express", HospitalityCopyPresenter.paymentMethodLabel("amex"))
        assertEquals("Cash", HospitalityCopyPresenter.paymentMethodLabel("cash"))
        assertEquals("Bank Transfer", HospitalityCopyPresenter.paymentMethodLabel("bank_transfer"))
        assertEquals("Credit Card", HospitalityCopyPresenter.paymentMethodLabel("credit"))
        assertEquals("Gift Voucher", HospitalityCopyPresenter.paymentMethodLabel("gift_voucher"))
    }

    @Test
    fun `connectionSubtitle uses plain Connected and Connection needed labels`() {
        assertEquals(
            "Grand Harbor Hotel · Connected",
            HospitalityCopyPresenter.connectionSubtitle("Grand Harbor Hotel", isConnected = true)
        )
        assertEquals(
            "Grand Harbor Hotel · Connection needed",
            HospitalityCopyPresenter.connectionSubtitle("Grand Harbor Hotel", isConnected = false)
        )
    }

    @Test
    fun `presentApiError returns plain-language title and guidance with raw technical details`() {
        val presented = HospitalityCopyPresenter.presentApiError(
            operation = "postPayment",
            err = IllegalStateException("Payment gateway declined (402)")
        )

        assertEquals("Payment Update", presented.badge)
        assertEquals("Could not record payment", presented.title)
        assertTrue(presented.guidance.contains("payment processor rejected this card", ignoreCase = true))
        assertFalse(presented.chatSummary.contains("postPayment"))
        assertFalse(presented.title.contains("postPayment"))
        assertNotNull(presented.technicalDetails)
        assertTrue(presented.technicalDetails!!.contains("Payment gateway declined (402)"))
    }

    @Test
    fun `presentAiError avoids Gemini AI Logic and AI Orchestration Error in default copy`() {
        val presented = HospitalityCopyPresenter.presentAiError(
            IllegalStateException("Gemini returned an empty response.")
        )

        assertEquals("Assistant", presented.badge)
        assertFalse(presented.chatSummary.contains("Gemini", ignoreCase = true))
        assertFalse(presented.title.contains("Orchestration", ignoreCase = true))
        assertTrue(presented.technicalDetails!!.contains("Gemini returned an empty response."))
    }

    @Test
    fun `ReservationSearchFilter describe formats status through displayLabel`() {
        val filter = ReservationSearchFilter(guestName = "Lopez", status = "checked_in")
        assertEquals("Guest: \"Lopez\" • Status: Checked In", filter.describe())

        val canceledOnly = ReservationSearchFilter(status = "canceled")
        assertEquals("Status: Canceled", canceledOnly.describe())

        val pending = ReservationSearchFilter(status = "confirmation_pending")
        assertEquals("Status: Pending", pending.describe())
    }

    @Test
    fun `payment with no clear answer says to check before charging again`() {
        val unclear = listOf(
            java.net.SocketTimeoutException("timeout"),
            java.io.IOException("Connection reset"),
            IllegalStateException("Cloudbeds postPayment failed (HTTP 504): Gateway Time-out"),
            IllegalStateException("Cloudbeds postPayment returned non-JSON (HTTP 200, text/html): <html>")
        )
        unclear.forEach { err ->
            val presented = HospitalityCopyPresenter.presentApiError("postPayment", err)
            assertEquals("Payment status unknown", presented.title)
            assertFalse(presented.guidance, presented.guidance.contains("try again", ignoreCase = true))
            assertFalse(presented.guidance, presented.guidance.contains("rejected", ignoreCase = true))
        }
    }

    @Test
    fun `payment that never left the device or was refused is not reported as unknown`() {
        val clear = listOf(
            java.net.UnknownHostException("Unable to resolve host"),
            java.net.ConnectException("Failed to connect"),
            IllegalStateException("Cloudbeds postPayment failed (HTTP 400): Invalid card type"),
            IllegalStateException("Cloudbeds postPayment rejected: Amount is required")
        )
        clear.forEach { err ->
            val presented = HospitalityCopyPresenter.presentApiError("postPayment", err)
            assertEquals("Could not record payment", presented.title)
        }
    }
}
