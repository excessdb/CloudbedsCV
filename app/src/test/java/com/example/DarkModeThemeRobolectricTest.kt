package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.BookingDraft
import com.example.data.model.PaymentReceipt
import com.example.data.model.RatePlan
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.ui.components.GuidedBookingAttachmentCard
import com.example.ui.components.PaymentReceiptAttachmentCard
import com.example.ui.components.RatePlansListAttachmentCard
import com.example.ui.components.ReservationCard
import com.example.ui.theme.BedDeskExtendedColors
import com.example.ui.theme.BedDeskTheme
import com.example.ui.theme.DarkBedDeskExtendedColors
import com.example.ui.theme.LightBedDeskExtendedColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class DarkModeThemeRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `BedDeskTheme provides dark and light extended color tokens via LocalBedDeskExtendedColors`() {
        var darkResolved: BedDeskExtendedColors? = null
        var lightResolved: BedDeskExtendedColors? = null

        composeTestRule.setContent {
            BedDeskTheme(darkTheme = true) {
                darkResolved = BedDeskTheme.extendedColors
            }
            BedDeskTheme(darkTheme = false) {
                lightResolved = BedDeskTheme.extendedColors
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(DarkBedDeskExtendedColors, darkResolved)
        assertEquals(LightBedDeskExtendedColors, lightResolved)
    }

    @Test
    fun `dark mode cards render unified currency format and dynamic substitution badge`() {
        val reservation = ReservationSummary(
            reservationId = "RES-4821",
            guestName = "Elena Vance",
            guestFirstName = "Elena",
            guestLastName = "Vance",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-12-29",
            checkOutDate = "2026-12-31",
            roomTypeName = "Deluxe King",
            totalAmount = 420.0,
            balanceDue = 150.0,
            currency = "USD"
        )
        val receipt = PaymentReceipt(
            transactionId = "TXN-4821",
            reservationId = "RES-4821",
            amount = 150.0,
            currency = "USD",
            paymentType = "visa",
            isDeposit = false,
            note = "Front desk payment",
            statusMessage = "Posted"
        )
        val ratePlan = RatePlan(
            rateId = "RP-BAR",
            name = "Best Available Rate",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 150.0,
            currency = "USD"
        )
        val draft = BookingDraft(
            checkInDate = "2026-12-29",
            checkOutDate = "2026-12-31",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            quotedNightlyRate = 150.0,
            quotedTotalAmount = 300.0,
            quotedCurrency = "USD",
            quotedNights = 2,
            substitutionNote = "Standard Queen unavailable. Substituted with Deluxe King at the original quoted rate."
        )

        composeTestRule.setContent {
            BedDeskTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ReservationCard(
                        reservation = reservation,
                        onCheckIn = {},
                        onCheckOut = {},
                        onEdit = {},
                        onPay = {}
                    )
                    PaymentReceiptAttachmentCard(receipt = receipt)
                    RatePlansListAttachmentCard(
                        ratePlans = listOf(ratePlan),
                        selectedRateId = "RP-BAR",
                        onSelectRatePlan = {}
                    )
                    GuidedBookingAttachmentCard(
                        draft = draft,
                        roomTypes = emptyList(),
                        ratePlans = emptyList(),
                        isSubmitting = false,
                        onSelectRoomType = {},
                        onSelectRatePlan = {},
                        onOpenDetailsEditor = {},
                        onConfirmCreate = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Unified currency formatting across ReservationCard, PaymentReceipt, RatePlans, and Booking Quote
        composeTestRule.onNodeWithText("Total $420.00 • Paid $0.00").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Balance Due: $150.00").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("$150.00 via VISA").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Room: Deluxe King • Base: $150.00").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("$300.00").performScrollTo().assertIsDisplayed()

        // Dynamic substitution badge (never hardcoded "2-Bed Upgrade")
        composeTestRule.onNodeWithText("Room Substitution").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("2-Bed Upgrade").assertDoesNotExist()
    }
}
