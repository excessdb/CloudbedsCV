package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.FolioTransaction
import com.example.data.model.FolioTransactionType
import com.example.data.model.PaymentReceipt
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.ui.components.FolioDetailSheetContent
import com.example.ui.components.PaymentReceiptAttachmentCard
import com.example.ui.components.ReservationCard
import com.example.ui.state.FolioSheetState
import com.example.ui.theme.BedDeskTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BillingComponentsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `ReservationCard displays Total, Paid, Balance Due, and Folio action button`() {
        var folioClicked = false
        val reservation = ReservationSummary(
            reservationId = "R-42",
            guestName = "Jordan Lee",
            status = ReservationStatus.CHECKED_IN,
            checkInDate = "2026-12-28",
            checkOutDate = "2026-12-30",
            totalAmount = 400.0,
            paidAmount = 150.0,
            balanceDue = 250.0,
            currency = "USD"
        )

        composeTestRule.setContent {
            BedDeskTheme {
                ReservationCard(
                    reservation = reservation,
                    onCheckIn = {},
                    onCheckOut = {},
                    onEdit = {},
                    onPay = {},
                    onViewFolio = { folioClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithText("Total USD 400.00 • Paid USD 150.00").assertIsDisplayed()
        composeTestRule.onNodeWithText("Balance Due: USD 250.00").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folio_res_button_R-42").assertIsDisplayed().performClick()
        assertTrue(folioClicked)
    }

    @Test
    fun `FolioDetailSheetContent renders itemized transactions, totals, and Pay shortcut`() {
        var payClickedFor: ReservationSummary? = null
        val reservation = ReservationSummary(
            reservationId = "R-88",
            guestName = "Maya Lin",
            checkInDate = "2026-12-28",
            checkOutDate = "2026-12-30",
            totalAmount = 224.0,
            paidAmount = 100.0,
            balanceDue = 124.0,
            currency = "USD"
        )
        val folioState = FolioSheetState(
            reservation = reservation,
            transactions = listOf(
                FolioTransaction(
                    transactionId = "T-1",
                    reservationId = "R-88",
                    dateTime = "2026-12-28 14:00",
                    description = "Room Charge - Queen",
                    category = "Room Revenue",
                    amount = 200.0,
                    currency = "USD",
                    transactionType = FolioTransactionType.CHARGE,
                    isDebit = true
                ),
                FolioTransaction(
                    transactionId = "T-2",
                    reservationId = "R-88",
                    dateTime = "2026-12-28 14:01",
                    description = "Occupancy Tax",
                    category = "Taxes",
                    amount = 24.0,
                    currency = "USD",
                    transactionType = FolioTransactionType.TAX,
                    isDebit = true
                ),
                FolioTransaction(
                    transactionId = "T-3",
                    reservationId = "R-88",
                    dateTime = "2026-12-28 15:00",
                    description = "Visa Deposit",
                    category = "Payment",
                    amount = 100.0,
                    currency = "USD",
                    transactionType = FolioTransactionType.PAYMENT,
                    isDebit = false
                )
            ),
            isLoading = false,
            errorMessage = null
        )

        composeTestRule.setContent {
            BedDeskTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    FolioDetailSheetContent(
                        folioState = folioState,
                        onDismiss = {},
                        onRetry = {},
                        onPay = { payClickedFor = it }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("folio_summary_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folio_transaction_list").assertIsDisplayed()
        composeTestRule.onNodeWithText("Room Charge - Queen").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Occupancy Tax").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Visa Deposit").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("-USD 100.00").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("folio_pay_button").performScrollTo().performClick()
        assertEquals("R-88", payClickedFor?.reservationId)
    }

    @Test
    fun `FolioDetailSheetContent renders retryable error state`() {
        var retried = false
        val reservation = ReservationSummary(
            reservationId = "R-ERR",
            guestName = "Samira Roy"
        )
        val folioState = FolioSheetState(
            reservation = reservation,
            isLoading = false,
            errorMessage = "Network timeout while loading folio."
        )

        composeTestRule.setContent {
            BedDeskTheme {
                Column {
                    FolioDetailSheetContent(
                        folioState = folioState,
                        onDismiss = {},
                        onRetry = { retried = true },
                        onPay = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("folio_error").assertIsDisplayed()
        composeTestRule.onNodeWithText("Network timeout while loading folio.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folio_retry_button").performClick()
        assertTrue(retried)
    }

    @Test
    fun `PaymentReceiptAttachmentCard renders guest name, remaining balance, Share, Copy, and Retry Refresh`() {
        var sharedText: String? = null
        var copiedText: String? = null
        var retried = false

        val unverifiedReceipt = PaymentReceipt(
            transactionId = "TXN-55",
            reservationId = "R-55",
            amount = 120.0,
            currency = "USD",
            paymentType = "visa",
            isDeposit = false,
            note = "Front desk",
            statusMessage = "Posted",
            guestName = "Elena Alvarez",
            propertyName = "Harbor Inn",
            remainingBalance = null,
            isBalanceRefreshFailed = true
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PaymentReceiptAttachmentCard(
                    receipt = unverifiedReceipt,
                    onRetryRefreshBalance = { retried = true },
                    onShareReceipt = { sharedText = it },
                    onCopyReceipt = { copiedText = it }
                )
            }
        }

        composeTestRule.onNodeWithText("Guest: Elena Alvarez").assertIsDisplayed()
        composeTestRule.onNodeWithText("Remaining Balance: Unverified (refresh failed)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("share_receipt_button").performClick()
        composeTestRule.onNodeWithTag("copy_receipt_button").performClick()
        composeTestRule.onNodeWithTag("retry_refresh_receipt_button").performClick()

        assertTrue(sharedText?.contains("TXN-55") == true)
        assertTrue(copiedText?.contains("Elena Alvarez") == true)
        assertTrue(sharedText?.contains("Front desk") == false)
        assertTrue(copiedText?.contains("Front desk") == false)
        assertTrue(retried)
    }
}
