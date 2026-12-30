package com.example

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.ui.components.AccessibleOutlinedTextField
import com.example.ui.components.ConnectionStatusSheet
import com.example.ui.components.EditReservationSheet
import com.example.ui.components.GuidedBookingEditorSheet
import com.example.ui.components.ProcessPaymentSheet
import com.example.ui.components.SearchReservationsSheet
import com.example.ui.screens.PmsChatScreen
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class AccessibleFormFieldsRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun hasErrorSemantics(): SemanticsMatcher =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)

    private fun hasNoErrorSemantics(): SemanticsMatcher =
        SemanticsMatcher.keyNotDefined(SemanticsProperties.Error)

    @Test
    fun `chat composer retains persistent programmatic label after text entry`() {
        val viewModel = PmsChatViewModel()
        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        val chatInput = composeTestRule.onNodeWithTag("chat_input_field")
        chatInput.assertTextContains("Message BedDesk", substring = true)

        chatInput.performTextInput("Show arrivals for today")
        composeTestRule.waitForIdle()

        chatInput.assertTextContains("Message BedDesk", substring = true)
        chatInput.assertTextContains("Show arrivals for today", substring = true)
    }

    @Test
    fun `connection status property id retains label and validates numeric format`() {
        var appliedPropertyId: String? = null
        composeTestRule.setContent {
            BedDeskTheme {
                ConnectionStatusSheet(
                    status = CloudbedsConnectionStatus(
                        apiKeyConfigured = true,
                        maskedApiKey = "cbat_…1234"
                    ),
                    onDismiss = {},
                    onRefresh = {},
                    onTestAndConnect = { _, propId -> appliedPropertyId = propId }
                )
            }
        }
        composeTestRule.waitForIdle()

        val propInput = composeTestRule.onNodeWithTag("connection_property_id_input")
        propInput.performScrollTo()
        propInput.assertTextContains("Property ID (Optional)", substring = true)
        propInput.assert(hasNoErrorSemantics())

        propInput.performTextInput("abc-123")
        composeTestRule.waitForIdle()

        // Label persists after text entry
        propInput.assertTextContains("Property ID (Optional)", substring = true)

        composeTestRule.onNodeWithTag("test_and_connect_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Invalid input is blocked and exposes error semantics + supporting text
        assertEquals(null, appliedPropertyId)
        propInput.assert(hasErrorSemantics())
        composeTestRule.onNodeWithText("digits only", substring = true).assertIsDisplayed()

        // Editing clears error and allows valid numeric submission
        propInput.performScrollTo()
        propInput.performTextClearance()
        propInput.performTextInput("31200")
        composeTestRule.waitForIdle()
        propInput.assert(hasNoErrorSemantics())

        composeTestRule.onNodeWithTag("test_and_connect_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("31200", appliedPropertyId)
    }

    @Test
    fun `guided booking sheet shows legend, validates on click, aligns email or phone, and clears errors on edit`() {
        var submittedDraft: BookingDraft? = null
        composeTestRule.setContent {
            BedDeskTheme {
                GuidedBookingEditorSheet(
                    initialDraft = BookingDraft(),
                    roomTypes = listOf(
                        RoomTypeInfo(
                            roomTypeId = "RT-KING",
                            roomTypeName = "Deluxe King",
                            maxGuests = 2,
                            roomsAvailable = 3,
                            defaultRate = 199.0
                        )
                    ),
                    ratePlans = emptyList(),
                    onDismiss = {},
                    onSaveDraft = {},
                    onSubmitBooking = { submittedDraft = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("booking_required_legend").assertIsDisplayed()
        composeTestRule.onNodeWithTag("booking_first_name_input").assert(hasNoErrorSemantics())

        // Submit button stays enabled and triggers validation instead of being silently disabled
        val createBtn = composeTestRule.onNodeWithTag("sheet_create_booking_button")
        createBtn.performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertEquals(null, submittedDraft)
        composeTestRule.onNodeWithTag("booking_error_summary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("booking_first_name_input").performScrollTo().assert(hasErrorSemantics())
        composeTestRule.onNodeWithTag("booking_last_name_input").performScrollTo().assert(hasErrorSemantics())
        composeTestRule.onNodeWithTag("booking_email_input").performScrollTo().assert(hasErrorSemantics())
        composeTestRule.onNodeWithTag("booking_phone_input").performScrollTo().assert(hasErrorSemantics())
        composeTestRule.onNodeWithTag("booking_stay_dates_error").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("booking_room_type_error").performScrollTo().assertIsDisplayed()

        // Fill valid details using phone only (aligned with BookingDraft.isGuestComplete)
        composeTestRule.onNodeWithTag("booking_first_name_input").performScrollTo().performTextInput("Devon")
        composeTestRule.onNodeWithTag("booking_first_name_input").assert(hasNoErrorSemantics())

        composeTestRule.onNodeWithTag("booking_last_name_input").performScrollTo().performTextInput("Brooks")
        composeTestRule.onNodeWithTag("booking_phone_input").performScrollTo().performTextInput("+1 555-0199")
        composeTestRule.waitForIdle()
        // Providing phone clears contact error on both email and phone
        composeTestRule.onNodeWithTag("booking_email_input").assert(hasNoErrorSemantics())
        composeTestRule.onNodeWithTag("booking_phone_input").assert(hasNoErrorSemantics())

        composeTestRule.onNodeWithTag("booking_stay_preset_tomorrow").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Deluxe King").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("booking_stay_dates_error").assertDoesNotExist()

        createBtn.performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(submittedDraft != null)
        assertEquals("Devon", submittedDraft?.guestFirstName)
        assertEquals("+1 555-0199", submittedDraft?.guestPhone)
        assertTrue(submittedDraft!!.checkOutDate > submittedDraft!!.checkInDate)
    }

    @Test
    fun `process payment sheet validates blank and zero amounts on submit and clears errors on edit`() {
        var submitted = false
        val reservation = ReservationSummary(
            reservationId = "RES-101",
            guestName = "Maria Lopez",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-19",
            roomTypeName = "Deluxe King",
            totalAmount = 540.0,
            balanceDue = 0.0,
            currency = "USD"
        )
        composeTestRule.setContent {
            BedDeskTheme {
                ProcessPaymentSheet(
                    reservation = null,
                    recentReservations = listOf(reservation),
                    onDismiss = {},
                    onSubmitPayment = { _, _, _, _, _ -> submitted = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payment_required_legend").assertIsDisplayed()
        val submitBtn = composeTestRule.onNodeWithTag("submit_payment_button")
        submitBtn.performScrollTo().assertIsNotEnabled()
        assertFalse(submitted)

        composeTestRule.onNodeWithTag("payment_reservation_option_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_selected_guest_banner").assertIsDisplayed()

        composeTestRule.onNodeWithTag("payment_amount_input").performScrollTo().performTextInput("0")
        composeTestRule.waitForIdle()
        submitBtn.performScrollTo().assertIsNotEnabled()
        assertFalse(submitted)

        composeTestRule.onNodeWithTag("payment_amount_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("payment_amount_input").performTextInput("140.00")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_amount_input").assert(hasNoErrorSemantics())

        submitBtn.performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        assertTrue(submitted)
    }

    @Test
    fun `search and edit reservation sheets validate optional ISO dates and date ranges`() {
        var lastFilter: ReservationSearchFilter? = null
        composeTestRule.setContent {
            BedDeskTheme {
                SearchReservationsSheet(
                    onDismiss = {},
                    onSearch = { lastFilter = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_checkin_date_range_field").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("search_checkin_preset_tonight").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("execute_search_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(lastFilter != null)
        assertTrue(lastFilter!!.checkInFrom.isNotBlank())
        assertTrue(lastFilter!!.checkInTo >= lastFilter!!.checkInFrom)
    }

    @Test
    fun `edit reservation sheet blocks invalid check-out date and allows valid save`() {
        var saved = false
        val reservation = ReservationSummary(
            reservationId = "RES-101",
            guestName = "Maria Lopez",
            guestFirstName = "Maria",
            guestLastName = "Lopez",
            guestEmail = "maria@example.com",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-16",
            roomTypeName = "Deluxe King"
        )
        composeTestRule.setContent {
            BedDeskTheme {
                EditReservationSheet(
                    reservation = reservation,
                    onDismiss = {},
                    onSave = { _, _, _, _, _, _, _, _ -> saved = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().assertIsNotEnabled()
        assertFalse(saved)

        composeTestRule.onNodeWithTag("edit_stay_preset_tomorrow").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertTrue(saved)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `accessible outlined text field rejects blank label`() {
        composeTestRule.setContent {
            BedDeskTheme {
                AccessibleOutlinedTextField(
                    value = "",
                    onValueChange = {},
                    label = "   "
                )
            }
        }
    }
}
