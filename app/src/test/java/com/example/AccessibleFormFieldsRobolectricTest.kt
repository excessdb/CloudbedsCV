package com.example

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.ui.components.AccessibleOutlinedTextField
import com.example.ui.components.AdminSettingsSheet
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
                    onApplyPropertyId = { appliedPropertyId = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        val propInput = composeTestRule.onNodeWithTag("connection_property_id_input")
        propInput.assertTextContains("Property ID (Optional)", substring = true)
        propInput.assert(hasNoErrorSemantics())

        propInput.performTextInput("abc-123")
        composeTestRule.waitForIdle()

        // Label persists after text entry
        propInput.assertTextContains("Property ID (Optional)", substring = true)

        composeTestRule.onNodeWithTag("apply_property_id_button").performClick()
        composeTestRule.waitForIdle()

        // Invalid input is blocked and exposes error semantics + supporting text
        assertEquals(null, appliedPropertyId)
        propInput.assert(hasErrorSemantics())
        composeTestRule.onNodeWithText("digits only", substring = true).assertIsDisplayed()

        // Editing clears error and allows valid numeric submission
        propInput.performTextClearance()
        propInput.performTextInput("31200")
        composeTestRule.waitForIdle()
        propInput.assert(hasNoErrorSemantics())

        composeTestRule.onNodeWithTag("apply_property_id_button").performClick()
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
        composeTestRule.onNodeWithTag("booking_checkin_input").performScrollTo().assert(hasErrorSemantics())
        composeTestRule.onNodeWithTag("booking_checkout_input").performScrollTo().assert(hasErrorSemantics())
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

        composeTestRule.onNodeWithTag("booking_checkin_input").performScrollTo().performTextInput("2026-11-25")
        composeTestRule.onNodeWithTag("booking_checkout_input").performScrollTo().performTextInput("2026-11-22")
        composeTestRule.onNodeWithText("Deluxe King").performScrollTo().performClick()
        createBtn.performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Date ordering error blocks submission
        assertEquals(null, submittedDraft)
        composeTestRule.onNodeWithTag("booking_checkout_input").performScrollTo().assert(hasErrorSemantics())

        // Fix check-out date and submit
        composeTestRule.onNodeWithTag("booking_checkout_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("booking_checkout_input").performTextInput("2026-11-28")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("booking_checkout_input").assert(hasNoErrorSemantics())

        createBtn.performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(submittedDraft != null)
        assertEquals("Devon", submittedDraft?.guestFirstName)
        assertEquals("+1 555-0199", submittedDraft?.guestPhone)
    }

    @Test
    fun `process payment sheet validates blank and zero amounts on submit and clears errors on edit`() {
        var submitted = false
        composeTestRule.setContent {
            BedDeskTheme {
                ProcessPaymentSheet(
                    reservation = null,
                    onDismiss = {},
                    onSubmitPayment = { _, _, _, _, _ -> submitted = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payment_required_legend").assertIsDisplayed()
        val submitBtn = composeTestRule.onNodeWithTag("submit_payment_button")
        submitBtn.performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertFalse(submitted)
        composeTestRule.onNodeWithTag("payment_error_summary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("payment_reservation_id_input").performScrollTo().assert(hasErrorSemantics())
        composeTestRule.onNodeWithTag("payment_amount_input").performScrollTo().assert(hasErrorSemantics())

        composeTestRule.onNodeWithTag("payment_reservation_id_input").performScrollTo().performTextInput("RES-101")
        composeTestRule.onNodeWithTag("payment_amount_input").performScrollTo().performTextInput("0")
        submitBtn.performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertFalse(submitted)
        composeTestRule.onNodeWithTag("payment_reservation_id_input").performScrollTo().assert(hasNoErrorSemantics())
        composeTestRule.onNodeWithTag("payment_amount_input").performScrollTo().assert(hasErrorSemantics())

        composeTestRule.onNodeWithTag("payment_amount_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("payment_amount_input").performTextInput("140.00")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_amount_input").assert(hasNoErrorSemantics())

        submitBtn.performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(submitted)
    }

    @Test
    fun `admin settings keyword form validates blank fields on submit and clears errors on edit`() {
        var addedTrigger: String? = null
        composeTestRule.setContent {
            BedDeskTheme {
                AdminSettingsSheet(
                    settings = AdminAutomationSettings(),
                    onDismiss = {},
                    onUpdateSettings = {},
                    onAddKeywordRule = { trigger, _ -> addedTrigger = trigger },
                    onRemoveKeywordRule = {},
                    onResetDefaults = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_keyword_required_legend").performScrollTo().assertIsDisplayed()
        val addBtn = composeTestRule.onNodeWithTag("admin_add_keyword_button")
        addBtn.performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertEquals(null, addedTrigger)
        composeTestRule.onNodeWithTag("admin_keyword_error_summary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_keyword_trigger_input").performScrollTo().assert(hasErrorSemantics())
        composeTestRule.onNodeWithTag("admin_keyword_reply_input").performScrollTo().assert(hasErrorSemantics())

        composeTestRule.onNodeWithTag("admin_keyword_trigger_input").performScrollTo().performTextInput("/parking")
        composeTestRule.onNodeWithTag("admin_keyword_trigger_input").assert(hasNoErrorSemantics())
        composeTestRule.onNodeWithTag("admin_keyword_reply_input").performScrollTo().performTextInput("Parking is $25/night.")
        composeTestRule.onNodeWithTag("admin_keyword_reply_input").assert(hasNoErrorSemantics())

        addBtn.performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("/parking", addedTrigger)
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

        composeTestRule.onNodeWithTag("search_date_from_input").performTextInput("2026/11/20")
        composeTestRule.onNodeWithTag("execute_search_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(null, lastFilter)
        composeTestRule.onNodeWithTag("search_date_from_input").performScrollTo().assert(hasErrorSemantics())

        composeTestRule.onNodeWithTag("search_date_from_input").performTextClearance()
        composeTestRule.onNodeWithTag("search_date_from_input").performTextInput("2026-11-25")
        composeTestRule.onNodeWithTag("search_date_to_input").performTextInput("2026-11-20")
        composeTestRule.onNodeWithTag("execute_search_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(null, lastFilter)
        composeTestRule.onNodeWithTag("search_date_to_input").performScrollTo().assert(hasErrorSemantics())

        composeTestRule.onNodeWithTag("search_date_to_input").performTextClearance()
        composeTestRule.onNodeWithTag("search_date_to_input").performTextInput("2026-11-25")
        composeTestRule.onNodeWithTag("execute_search_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals("2026-11-25", lastFilter?.checkInFrom)
        assertEquals("2026-11-25", lastFilter?.checkInTo)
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
            checkOutDate = "2026-11-19",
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

        composeTestRule.onNodeWithTag("edit_checkout_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("edit_checkout_input").performTextInput("2026-11-16")
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertFalse(saved)
        composeTestRule.onNodeWithTag("edit_checkout_input").performScrollTo().assert(hasErrorSemantics())

        composeTestRule.onNodeWithTag("edit_checkout_input").performTextClearance()
        composeTestRule.onNodeWithTag("edit_checkout_input").performTextInput("2026-11-20")
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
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
