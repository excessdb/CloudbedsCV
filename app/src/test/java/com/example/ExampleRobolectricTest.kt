package com.example

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.PmsDateUtils
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.AdminSettingsStore
import com.example.data.model.AssistantTone
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.McpToolInfo
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomSubstitutionPolicy
import com.example.data.model.RoomTypeInfo
import com.example.data.repository.CloudbedsRepository
import com.example.ui.components.BookingFieldRow
import com.example.ui.components.EditReservationSheet
import com.example.ui.components.GuidedBookingEditorSheet
import com.example.ui.components.OperationsSummaryDashboard
import com.example.ui.components.ReservationCard
import com.example.ui.components.SearchReservationsSheet
import com.example.ui.state.LocalRecompositionTracker
import com.example.ui.screens.PmsChatScreen
import com.example.ui.state.ActiveSheet
import com.example.ui.state.ChatAttachment
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import com.example.viewmodel.StreamingReplyState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app_name string resource matches BedDesk`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("BedDesk", context.getString(R.string.app_name))
    }

    @Test
    fun `dashboard renders live occupancy and upcoming check-ins and supports check-in action`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("operations_summary_dashboard").performScrollTo().assertIsDisplayed()
        // Dashboard starts collapsed by default
        composeTestRule.onNodeWithTag("occupancy_ring_gauge").assertDoesNotExist()

        // Expand inline to view occupancy gauge and upcoming check-ins
        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("occupancy_ring_gauge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("75%").assertIsDisplayed()
        composeTestRule.onNodeWithText("15/20").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-101").performScrollTo().assertIsDisplayed()

        // Tap Check In from the dashboard row and verify confirmation dialog guards the mutation
        composeTestRule.onNodeWithTag("dashboard_checkin_btn_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertIsDisplayed()
        assertEquals(ReservationStatus.CONFIRMED, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)

        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertDoesNotExist()
        assertEquals(ReservationStatus.CHECKED_IN, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)
        composeTestRule.onNodeWithText("Checked in reservation #RES-101 (Maria Lopez).").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `dismissing check-in confirmation dialog leaves reservation unchanged`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_checkin_btn_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirmation_dismiss_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertDoesNotExist()
        assertEquals(ReservationStatus.CONFIRMED, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)
    }

    @Test
    fun `unpaid-balance check-out warns staff and hands off to payment sheet cleanly`() {
        val fakeRepo = FakeCloudbedsRepository()
        val idx = fakeRepo.reservations.indexOfFirst { it.reservationId == "RES-102" }
        fakeRepo.reservations[idx] = fakeRepo.reservations[idx].copy(balanceDue = 245.50)
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_search_chip").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("search_guest_name_input").performTextInput("Liam")
        composeTestRule.onNodeWithTag("execute_search_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("checkout_button_RES-102").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("checkout_unpaid_balance_warning").assertIsDisplayed()
        composeTestRule.onNodeWithText("Unpaid Balance: USD 245.50").assertIsDisplayed()
        assertEquals(ReservationStatus.CHECKED_IN, fakeRepo.reservations.first { it.reservationId == "RES-102" }.status)

        composeTestRule.onNodeWithTag("confirmation_collect_payment_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertDoesNotExist()
        composeTestRule.onNodeWithTag("payment_reservation_id_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payment_amount_input").assertIsDisplayed()
        assertEquals(ReservationStatus.CHECKED_IN, fakeRepo.reservations.first { it.reservationId == "RES-102" }.status)
    }

    @Test
    fun `check-out confirmation completes check-out without unpaid warning when balance is zero`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_search_chip").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("search_guest_name_input").performTextInput("Liam")
        composeTestRule.onNodeWithTag("execute_search_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("checkout_button_RES-102").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("checkout_unpaid_balance_warning").assertDoesNotExist()
        assertEquals(ReservationStatus.CHECKED_IN, fakeRepo.reservations.first { it.reservationId == "RES-102" }.status)

        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertDoesNotExist()
        assertEquals(ReservationStatus.CHECKED_OUT, fakeRepo.reservations.first { it.reservationId == "RES-102" }.status)
        composeTestRule.onNodeWithText("Checked out reservation #RES-102 (Liam Carter).").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `edit reservation sheet saves routine edits directly and confirms cancellation`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Routine edit saves directly without confirmation dialog
        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertDoesNotExist()
        composeTestRule.onNodeWithText("Updated reservation #RES-101 in Cloudbeds.").performScrollTo().assertIsDisplayed()
        assertEquals(ReservationStatus.CONFIRMED, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)

        // Changing status to Canceled requires confirmation; dismissing keeps reservation active
        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Canceled").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel Reservation?").assertIsDisplayed()
        assertEquals(ReservationStatus.CONFIRMED, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)

        composeTestRule.onNodeWithTag("confirmation_dismiss_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertDoesNotExist()
        assertEquals(ReservationStatus.CONFIRMED, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)

        // Confirming cancellation updates Cloudbeds status to Canceled
        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Canceled").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertDoesNotExist()
        assertEquals(ReservationStatus.CANCELED, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)
    }

    @Test
    fun `top bar and quick actions enforce single-owner triggers without duplicate dashboard posts`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Top bar keeps only property status row and labeled Settings button
        composeTestRule.onNodeWithTag("connection_status_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("topbar_admin_settings_button")
            .assertIsDisplayed()
            .assertTextContains("Settings")
        composeTestRule.onNodeWithTag("topbar_search_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("topbar_rates_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("topbar_mcp_button").assertDoesNotExist()

        // Bottom quick-action strip has Search, New Booking, Rate Plans, Payment — no Dashboard chip
        composeTestRule.onNodeWithTag("quick_dashboard_chip").assertDoesNotExist()
        composeTestRule.onNodeWithTag("quick_search_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quick_new_booking_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quick_rate_plans_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quick_payment_chip").assertIsDisplayed()

        // Refreshing inline dashboard never appends a duplicate dashboard card in chat
        composeTestRule.onNodeWithTag("dashboard_refresh_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_dashboard_summary_card").assertDoesNotExist()
    }

    @Test
    fun `concierge hero banner omits duplicate pills and can be dismissed manually`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("concierge_hero_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Show confirmed arrivals today").assertIsDisplayed()
        composeTestRule.onNodeWithText("Check property details").assertIsDisplayed()
        composeTestRule.onNodeWithText("View all rate plans").assertDoesNotExist()
        composeTestRule.onNodeWithText("Create a new reservation").assertDoesNotExist()

        composeTestRule.onNodeWithTag("hero_banner_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("concierge_hero_banner").assertDoesNotExist()
    }

    @Test
    fun `concierge hero banner hides automatically after first user message`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("concierge_hero_banner").assertIsDisplayed()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Hello BedDesk")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("concierge_hero_banner").assertDoesNotExist()
    }

    @Test
    fun `search reservations filter sheet returns matching reservation card`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_search_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_guest_name_input").performTextInput("Lopez")
        composeTestRule.onNodeWithTag("execute_search_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservations_list_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("reservation_card_RES-101").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `search reservations action sheet dismisses cleanly on back press`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_search_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_guest_name_input").assertIsDisplayed()

        val sheetDialog = ShadowDialog.getLatestDialog() as ComponentDialog
        composeTestRule.runOnUiThread {
            sheetDialog.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_guest_name_input").assertDoesNotExist()
        assertNull(viewModel.uiState.value.activeSheet)
    }

    @Test
    fun `rate plans list renders details and selects active rate plan`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_rate_plans_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rate_plans_list_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("rate_plan_card_RP-BAR").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("select_rate_plan_button_RP-BAR").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Rate Plan: Best Available Rate").assertIsDisplayed()
    }

    @Test
    fun `guided new reservation workflow gathers info and creates reservation`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_new_booking_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("guided_booking_card").performScrollTo().assertIsDisplayed()

        // Complete guest/dates in draft and select room type + rate plan via chips
        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Devon",
                guestLastName = "Brooks",
                guestEmail = "devon@example.com",
                checkInDate = "2026-11-22",
                checkOutDate = "2026-11-25"
            )
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("room_type_chip_RT-KING").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("booking_rate_chip_RP-BAR").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("confirm_create_booking_button").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("confirm_create_booking_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-999").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `chat natural language prompt triggers ai planner and cloudbeds search`() {
        val fakeRepo = FakeCloudbedsRepository()
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.SEARCH_RESERVATIONS,
                assistantMessage = "Searching for Maria Lopez.",
                guestNameQuery = "Lopez"
            )
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Find reservation for Lopez")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-101").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `conversational booking quotes higher-priced 2-bed room when 1-bed is unavailable and books via chat reply`() {
        val fakeRepo = FakeCloudbedsRepository(
            customRoomTypes = listOf(
                RoomTypeInfo(
                    roomTypeId = "RT-KING",
                    roomTypeName = "Deluxe King",
                    description = "1 King Bed",
                    maxGuests = 2,
                    roomsAvailable = 0,
                    defaultRate = 189.0
                ),
                RoomTypeInfo(
                    roomTypeId = "RT-TWIN",
                    roomTypeName = "Standard Twin",
                    description = "2 Twin Beds",
                    maxGuests = 2,
                    roomsAvailable = 4,
                    defaultRate = 199.0
                ),
                RoomTypeInfo(
                    roomTypeId = "RT-DQ",
                    roomTypeName = "Double Queen Suite",
                    description = "2 Queen Beds",
                    maxGuests = 4,
                    roomsAvailable = 2,
                    defaultRate = 259.0
                )
            )
        )
        val fakeAi = FakeAiOrchestrator(
            planQueue = ArrayDeque(
                listOf(
                    BedDeskActionPlan(
                        intent = PmsIntent.CREATE_RESERVATION_GUIDE,
                        assistantMessage = "Checking availability for 2 guests in 1 bed.",
                        draftAdults = 2,
                        draftNights = 2,
                        draftBedPreference = "1 bed",
                        draftCheckInDate = "2026-11-23",
                        draftCheckOutDate = "2026-11-25"
                    ),
                    BedDeskActionPlan(
                        intent = PmsIntent.SUBMIT_NEW_RESERVATION,
                        assistantMessage = "Booking Double Queen Suite for Alex Rivera.",
                        draftFirstName = "Alex",
                        draftLastName = "Rivera",
                        draftEmail = "alex@example.com",
                        readyToCreateBooking = true
                    )
                )
            )
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field")
            .performTextInput("book a room for 2 people in one bed for tomorrow for 2 nights")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // Verifies substitution alert and higher-priced 2-bed quote ($259 x 2 = $518.00)
        composeTestRule.onNodeWithTag("booking_substitution_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("booking_quote_summary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("$518.00").performScrollTo().assertIsDisplayed()

        // Provide guest details via chat; should stage a confirmation card rather than auto-booking
        composeTestRule.onNodeWithTag("chat_input_field")
            .performTextInput("Alex Rivera, alex@example.com — sounds good, book it")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // Verify zero write calls occurred before explicit Confirm tap
        assertEquals(0, fakeRepo.reservations.count { it.reservationId == "RES-999" })
        composeTestRule.onNodeWithTag("pending_action_confirmation_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("pending_action_confirm_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-999").performScrollTo().assertIsDisplayed()
        val created = fakeRepo.reservations.first { it.reservationId == "RES-999" }
        assertEquals("Double Queen Suite", created.roomTypeName)
        assertEquals("2026-11-23", created.checkInDate)
        assertEquals("2026-11-25", created.checkOutDate)
    }

    @Test
    fun `admin settings sheet shows four manager sections, disables dependent booking controls when off, and validates policy notes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("beddesk_admin_settings", Context.MODE_PRIVATE).edit().clear().commit()
        val store = AdminSettingsStore(context)
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator(), store)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("topbar_admin_settings_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_settings_sheet").assertIsDisplayed()

        // 1. Four manager-focused sections are displayed; removed guest-chatbot controls are absent
        composeTestRule.onNodeWithText("Enable Booking Automations").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Booking & Room Substitution Policy").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Assistant Tone").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Property Policy Notes (Plain Text)").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Quick Slash Commands").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("/today").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("/rates").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("/arrivals").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("/book").performScrollTo().assertIsDisplayed()

        assertEquals(0, composeTestRule.onAllNodesWithText("Automatic Translations (Inbound & Outbound)").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText("Sentiment & Escalation Actions").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText("Add Custom Keyword Rule").fetchSemanticsNodes().size)

        // 2. Toggling master switch off disables dependent booking controls
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_HIGHER_PRICED").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("admin_auto_book_toggle").performScrollTo().assertIsEnabled()

        composeTestRule.onNodeWithTag("admin_automations_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertFalse(viewModel.uiState.value.adminSettings.automationsEnabled)
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_HIGHER_PRICED").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_LOWEST_AVAILABLE").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("admin_policy_NOTIFY_ONLY").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("admin_auto_book_toggle").performScrollTo().assertIsNotEnabled()

        // 3. Property Policy Notes enforces 500-char limit and shows inline URL warning
        val longText = "a".repeat(520)
        composeTestRule.onNodeWithTag("admin_knowledge_input").performScrollTo().performTextInput(longText)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_policy_char_count").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("500 / 500").assertIsDisplayed()

        composeTestRule.onNodeWithTag("admin_knowledge_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("admin_knowledge_input").performTextInput("See https://hotel.example.com/policies")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_policy_url_warning").performScrollTo().assertIsDisplayed()

        // 4. Selecting tone + tapping Reset restores defaults and persists
        composeTestRule.onNodeWithTag("admin_tone_EXECUTIVE_CONCISE").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(AssistantTone.EXECUTIVE_CONCISE, viewModel.uiState.value.adminSettings.assistantTone)

        composeTestRule.onNodeWithTag("admin_reset_defaults_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val reloaded = store.load()
        assertTrue(reloaded.automationsEnabled)
        assertEquals(RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED, reloaded.roomSubstitutionPolicy)
        assertFalse(reloaded.autoBookExactMatches)
        assertEquals(AssistantTone.PROFESSIONAL, reloaded.assistantTone)
        assertEquals("", reloaded.propertyKnowledgeSource)
    }

    @Test
    fun `disabling booking automations forces NOTIFY_ONLY and prevents auto-submission while keeping slash commands active`() {
        val fakeRepo = FakeCloudbedsRepository(
            customRoomTypes = listOf(
                RoomTypeInfo(
                    roomTypeId = "RT-KING",
                    roomTypeName = "Deluxe King",
                    description = "1 King Bed",
                    maxGuests = 2,
                    roomsAvailable = 0,
                    defaultRate = 189.0
                ),
                RoomTypeInfo(
                    roomTypeId = "RT-DQ",
                    roomTypeName = "Double Queen Suite",
                    description = "2 Queen Beds",
                    maxGuests = 4,
                    roomsAvailable = 2,
                    defaultRate = 259.0
                )
            )
        )
        val fakeAi = FakeAiOrchestrator(
            planQueue = ArrayDeque(
                listOf(
                    // 1. Unavailable 1-bed request with automations OFF -> must NOT auto-select substitute room
                    BedDeskActionPlan(
                        intent = PmsIntent.CREATE_RESERVATION_GUIDE,
                        assistantMessage = "Checking availability.",
                        draftAdults = 2,
                        draftNights = 2,
                        draftBedPreference = "1 bed",
                        draftCheckInDate = "2026-11-23",
                        draftCheckOutDate = "2026-11-25"
                    ),
                    // 2. Complete exact-match submit request with automations OFF -> must NOT auto-submit
                    BedDeskActionPlan(
                        intent = PmsIntent.SUBMIT_NEW_RESERVATION,
                        assistantMessage = "Ready to book.",
                        draftFirstName = "Alex",
                        draftLastName = "Rivera",
                        draftEmail = "alex@example.com",
                        draftRoomTypeName = "Double Queen Suite",
                        draftCheckInDate = "2026-11-23",
                        draftCheckOutDate = "2026-11-25",
                        readyToCreateBooking = true
                    )
                )
            )
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)
        viewModel.updateAdminSettings(
            AdminAutomationSettings(
                automationsEnabled = false,
                roomSubstitutionPolicy = RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED,
                autoBookExactMatches = true
            )
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Step 1: 1-bed unavailable -> forced NOTIFY_ONLY means roomTypeId stays blank
        composeTestRule.onNodeWithTag("chat_input_field")
            .performTextInput("book a room for 2 people in 1 bed")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        val draftAfterQuote = viewModel.uiState.value.activeBookingDraft!!
        assertEquals("", draftAfterQuote.roomTypeId)
        assertTrue(draftAfterQuote.substitutionNote.contains("Choose an available room below"))

        // Step 2: SUBMIT_NEW_RESERVATION with readyToCreateBooking = true -> must NOT auto-submit
        composeTestRule.onNodeWithTag("chat_input_field")
            .performTextInput("Book Double Queen Suite for Alex Rivera alex@example.com")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        assertFalse(fakeRepo.reservations.any { it.reservationId == "RES-999" })
        assertTrue(viewModel.uiState.value.activeBookingDraft?.isReadyToCreate == true)

        // Step 3: Built-in slash command /rates still works when automationsEnabled is false
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("/rates")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rate_plans_list_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `natural language prompt with late checkout and urgent sentiment routes to PMS without FAQ or escalation notice`() {
        val fakeRepo = FakeCloudbedsRepository()
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.SEARCH_RESERVATIONS,
                assistantMessage = "Checking Maria Lopez reservation for late checkout.",
                guestNameQuery = "Lopez",
                sentiment = "urgent"
            )
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field")
            .performTextInput("Guest Lopez is upset and requesting late checkout")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // Routes straight to Cloudbeds reservation search with zero ErrorNotice escalation cards
        composeTestRule.onNodeWithTag("reservation_card_RES-101").performScrollTo().assertIsDisplayed()
        assertFalse(
            viewModel.uiState.value.messages.any { it.attachment is ChatAttachment.ErrorNotice }
        )
        assertFalse(
            viewModel.uiState.value.messages.any { it.toolBadge == "Sentiment Escalation" }
        )
    }

    @Test
    fun `AdminSettingsStore safely loads legacy SharedPreferences JSON with removed guest-chatbot keys`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("beddesk_admin_settings", Context.MODE_PRIVATE)
        prefs.edit().putString(
            "automation_settings_v1",
            """
            {
              "automationsEnabled": false,
              "roomSubstitutionPolicy": "QUOTE_LOWEST_AVAILABLE",
              "autoBookExactMatches": false,
              "assistantTone": "WARM_HOSPITALITY",
              "autoTranslateEnabled": true,
              "preferredLanguage": "Spanish",
              "propertyKnowledgeSource": "Check-in 3 PM.",
              "sentimentEscalationEnabled": true,
              "keywordRules": [
                {"trigger": "late checkout", "replyOrAction": "Static FAQ", "isBuiltIn": false}
              ]
            }
            """.trimIndent()
        ).commit()

        val loaded = AdminSettingsStore(context).load()
        assertFalse(loaded.automationsEnabled)
        assertEquals(RoomSubstitutionPolicy.QUOTE_LOWEST_AVAILABLE, loaded.roomSubstitutionPolicy)
        assertFalse(loaded.autoBookExactMatches)
        assertEquals(AssistantTone.WARM_HOSPITALITY, loaded.assistantTone)
        assertEquals("Check-in 3 PM.", loaded.propertyKnowledgeSource)
    }

    @Test
    fun `admin settings store persists and reloads settings round-trip`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = AdminSettingsStore(context)
        val customSettings = AdminAutomationSettings(
            automationsEnabled = false,
            roomSubstitutionPolicy = RoomSubstitutionPolicy.QUOTE_LOWEST_AVAILABLE,
            autoBookExactMatches = false,
            assistantTone = AssistantTone.EXECUTIVE_CONCISE,
            propertyKnowledgeSource = "Pool closes at 10 PM."
        )

        store.save(customSettings)

        val reloaded = AdminSettingsStore(context).load()
        assertEquals(customSettings, reloaded)
    }

    @Test
    fun `admin settings store handles null context safely and returns defaults`() {
        val store = AdminSettingsStore(null)
        val customSettings = AdminAutomationSettings(
            automationsEnabled = false,
            propertyKnowledgeSource = "Unsaved note."
        )

        store.save(customSettings)

        assertEquals(AdminAutomationSettings(), store.load())
    }

    @Test
    fun `pms chat screen creates default viewModel using KTX factory and loads persisted admin settings`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = AdminSettingsStore(context)
        store.save(AdminAutomationSettings(propertyKnowledgeSource = "Guest Wi-Fi network is BedDesk-Guest."))

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").assertIsDisplayed()
        composeTestRule.onNodeWithTag("topbar_admin_settings_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_knowledge_input")
            .performScrollTo()
            .assertTextContains("Guest Wi-Fi network is BedDesk-Guest.")
    }

    @Test
    fun `admin settings sheet selects tone chips`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("topbar_admin_settings_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_tone_EXECUTIVE_CONCISE").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_tone_EXECUTIVE_CONCISE").assertIsSelected()
        assertEquals(AssistantTone.EXECUTIVE_CONCISE, viewModel.uiState.value.adminSettings.assistantTone)
    }

    @Test
    fun `active context ribbon renders rate plan and booking draft pills with expected click and dismiss behavior`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clearRatePlanCd = context.getString(R.string.cd_clear_rate_plan)
        val clearBookingCd = context.getString(R.string.cd_clear_booking_draft)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Activate rate plan context pill
        composeTestRule.onNodeWithTag("quick_rate_plans_chip").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("select_rate_plan_button_RP-BAR").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Activate booking draft context pill
        composeTestRule.onNodeWithTag("quick_new_booking_chip").performClick()
        composeTestRule.waitForIdle()

        // Rate plan pill is displayed and non-clickable
        composeTestRule.onNodeWithText("Rate Plan: Best Available Rate")
            .assertIsDisplayed()
            .assertHasNoClickAction()

        // Booking draft pill is displayed, clickable, and opens the booking editor sheet
        composeTestRule.onNodeWithText("Booking Draft (1/4)")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHasClickAction()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(ActiveSheet.GuidedBookingEditor, viewModel.uiState.value.activeSheet)
        composeTestRule.onNodeWithText("New Reservation Details").performScrollTo().assertIsDisplayed()

        // Dismiss the booking editor sheet and clear both context pills via their close buttons
        viewModel.closeSheet()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(clearRatePlanCd).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Rate Plan: Best Available Rate").assertDoesNotExist()

        composeTestRule.onNodeWithContentDescription(clearBookingCd).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Booking Draft (1/4)").assertDoesNotExist()
    }

    @Test
    fun `typing in composer causes zero recompositions of top bar, dashboard, messages, context ribbon, and quick chips`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())
        // Activate context ribbon so ActiveContextRibbon is also mounted and verified
        viewModel.selectRatePlan(
            RatePlan(
                rateId = "RP-BAR",
                name = "Best Available Rate"
            )
        )
        val recompositionCounts = mutableMapOf<String, Int>()

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalRecompositionTracker provides { tag ->
                    recompositionCounts[tag] = (recompositionCounts[tag] ?: 0) + 1
                }
            ) {
                BedDeskTheme {
                    PmsChatScreen(viewModel = viewModel)
                }
            }
        }
        composeTestRule.waitForIdle()

        val initialTopBar = recompositionCounts["TopOperationsBar"] ?: 0
        val initialDashboard = recompositionCounts["OperationsSummaryDashboard"] ?: 0
        val initialMessages = recompositionCounts["ChatMessageRow"] ?: 0
        val initialContextRibbon = recompositionCounts["ActiveContextRibbon"] ?: 0
        val initialQuickChips = recompositionCounts["QuickActionChipsRow"] ?: 0
        val initialComposer = recompositionCounts["ChatComposer"] ?: 0

        assertTrue("Expected TopOperationsBar to compose initially", initialTopBar > 0)
        assertTrue("Expected OperationsSummaryDashboard to compose initially", initialDashboard > 0)
        assertTrue("Expected ChatMessageRow to compose initially", initialMessages > 0)
        assertTrue("Expected ActiveContextRibbon to compose initially", initialContextRibbon > 0)
        assertTrue("Expected QuickActionChipsRow to compose initially", initialQuickChips > 0)
        assertTrue("Expected ChatComposer to compose initially", initialComposer > 0)

        val uiStateBeforeTyping = viewModel.uiState.value

        listOf("F", "i", "n", "d", " ", "L", "o", "p", "e", "z").forEach { ch ->
            composeTestRule.onNodeWithTag("chat_input_field").performTextInput(ch)
            composeTestRule.waitForIdle()
        }

        assertEquals("Find Lopez", viewModel.inputText.value)
        assertSame(
            "Typing must not copy or emit a new PmsChatUiState instance",
            uiStateBeforeTyping,
            viewModel.uiState.value
        )

        assertEquals(
            "TopOperationsBar must not recompose on keystrokes",
            initialTopBar,
            recompositionCounts["TopOperationsBar"] ?: 0
        )
        assertEquals(
            "OperationsSummaryDashboard must not recompose on keystrokes",
            initialDashboard,
            recompositionCounts["OperationsSummaryDashboard"] ?: 0
        )
        assertEquals(
            "ChatMessageRow must not recompose on keystrokes",
            initialMessages,
            recompositionCounts["ChatMessageRow"] ?: 0
        )
        assertEquals(
            "ActiveContextRibbon must not recompose on keystrokes",
            initialContextRibbon,
            recompositionCounts["ActiveContextRibbon"] ?: 0
        )
        assertEquals(
            "QuickActionChipsRow must not recompose on keystrokes",
            initialQuickChips,
            recompositionCounts["QuickActionChipsRow"] ?: 0
        )
        assertTrue(
            "ChatComposer should recompose when typing",
            (recompositionCounts["ChatComposer"] ?: 0) > initialComposer
        )
    }

    @Test
    fun `ime send clears composer while override prompt preserves unsent draft text`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Type draft text, then trigger an override prompt without clearing the draft
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Unsent draft note")
        composeTestRule.waitForIdle()
        assertEquals("Unsent draft note", viewModel.inputText.value)

        viewModel.sendUserMessage(overrideText = "Check property details")
        composeTestRule.waitForIdle()

        assertEquals("Unsent draft note", viewModel.inputText.value)
        composeTestRule.onNodeWithTag("chat_input_field").assertTextContains("Unsent draft note")

        // Submit the draft via IME Send action
        composeTestRule.onNodeWithTag("chat_input_field").performImeAction()
        composeTestRule.waitForIdle()

        assertEquals("", viewModel.inputText.value)
        composeTestRule.onNodeWithText("Unsent draft note").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `dashboard KPI tiles filter queues, display balance badges, open payment sheet, and trigger check-out`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Arrivals is selected by default
        composeTestRule.onNodeWithTag("dashboard_kpi_arrivals").performScrollTo().assertIsSelected()
        composeTestRule.onNodeWithTag("dashboard_kpi_departures").assertIsNotSelected()
        composeTestRule.onNodeWithTag("dashboard_queue_heading").assertTextContains("ARRIVALS TODAY (1)")
        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-101").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_balance_badge_RES-101", useUnmergedTree = true)
            .assertTextContains("$140.00 due")
        composeTestRule.onNodeWithTag("dashboard_pay_btn_RES-101").assertIsDisplayed()

        // Tap Departures KPI tile
        composeTestRule.onNodeWithTag("dashboard_kpi_departures").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_kpi_departures").assertIsSelected()
        composeTestRule.onNodeWithTag("dashboard_kpi_arrivals").assertIsNotSelected()
        composeTestRule.onNodeWithTag("dashboard_queue_heading").assertTextContains("DEPARTURES TODAY (2)")
        composeTestRule.onNodeWithTag("dashboard_departure_row_RES-103").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_balance_badge_RES-103", useUnmergedTree = true)
            .assertTextContains("$240.00 due")
        composeTestRule.onNodeWithTag("dashboard_pay_btn_RES-103").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_departure_row_RES-102").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_balance_badge_RES-102", useUnmergedTree = true)
            .assertTextContains("Paid")
        composeTestRule.onNodeWithTag("dashboard_pay_btn_RES-102").assertDoesNotExist()

        // Tap Pay on unpaid departure opens ProcessPaymentSheet prefilled with reservation
        composeTestRule.onNodeWithTag("dashboard_pay_btn_RES-103").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_reservation_id_input").assertTextContains("RES-103")
        composeTestRule.onNodeWithTag("payment_amount_input").assertTextContains("240.00")

        // Close sheet and tap Check Out on departing guest
        viewModel.closeSheet()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_checkout_btn_RES-103").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Check Out is guarded by the confirmation dialog
        composeTestRule.onNodeWithTag("reservation_confirmation_dialog").assertIsDisplayed()
        assertEquals(ReservationStatus.CHECKED_IN, fakeRepo.reservations.first { it.reservationId == "RES-103" }.status)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(ReservationStatus.CHECKED_OUT, fakeRepo.reservations.first { it.reservationId == "RES-103" }.status)
        composeTestRule.onNodeWithText("Checked out reservation #RES-103 (Elena Rostova).").performScrollTo().assertIsDisplayed()

        // Tap In-House KPI tile
        composeTestRule.onNodeWithTag("dashboard_kpi_in_house").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_kpi_in_house").assertIsSelected()
        composeTestRule.onNodeWithTag("dashboard_queue_heading").assertTextContains("IN-HOUSE GUESTS (1)")
        composeTestRule.onNodeWithTag("dashboard_inhouse_row_RES-102").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_checkout_btn_RES-102").assertIsDisplayed()
    }

    @Test
    fun `dashboard View All expands queues over four items and toggles back to Show Less`() {
        val extraArrivals = (1..6).map { idx ->
            ReservationSummary(
                reservationId = "ARR-$idx",
                guestName = "Guest $idx",
                status = ReservationStatus.CONFIRMED,
                checkInDate = "2026-12-29",
                checkOutDate = "2026-12-31",
                roomTypeName = "Deluxe King",
                balanceDue = if (idx % 2 == 0) 0.0 else 50.0,
                currency = "USD"
            )
        }
        val fakeRepo = FakeCloudbedsRepository(customReservations = extraArrivals)
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Preview shows first 4 items and View All (2 more)
        composeTestRule.onNodeWithTag("dashboard_checkin_row_ARR-1").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_checkin_row_ARR-4").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_checkin_row_ARR-5").assertDoesNotExist()
        composeTestRule.onNodeWithTag("dashboard_view_all_toggle").performScrollTo().assertTextContains("View All (2 more)")

        // Expand all
        composeTestRule.onNodeWithTag("dashboard_view_all_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_checkin_row_ARR-5").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_checkin_row_ARR-6").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_view_all_toggle").performScrollTo().assertTextContains("Show Less")

        // Collapse back to preview
        composeTestRule.onNodeWithTag("dashboard_view_all_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_checkin_row_ARR-5").assertDoesNotExist()
        composeTestRule.onNodeWithTag("dashboard_view_all_toggle").assertTextContains("View All (2 more)")
    }

    @Test
    fun `dashboard empty queue shows clear message naming active tab and date`() {
        val fakeRepo = FakeCloudbedsRepository(customReservations = emptyList())
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val dateLabel = viewModel.uiState.value.dashboardSummary!!.dateLabel
        composeTestRule.onNodeWithTag("dashboard_queue_empty_state").performScrollTo()
            .assertTextContains("No arrivals scheduled for today ($dateLabel).")

        composeTestRule.onNodeWithTag("dashboard_kpi_departures").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_queue_empty_state").performScrollTo()
            .assertTextContains("No departures scheduled for today ($dateLabel).")

        composeTestRule.onNodeWithTag("dashboard_kpi_in_house").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_queue_empty_state").performScrollTo()
            .assertTextContains("No in-house guests currently checked in ($dateLabel).")
    }

    @Test
    fun `edit reservation sheet renders edit labels updates fields and dismisses`() {
        val reservation = ReservationSummary(
            reservationId = "RES-101",
            guestName = "Maria Lopez",
            guestFirstName = "Maria",
            guestLastName = "Lopez",
            guestEmail = "maria@example.com",
            guestPhone = "+1-555-0100",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-19"
        )
        var dismissed = false
        var savedFirstName: String? = null
        var savedLastName: String? = null
        var savedEmail: String? = null
        var savedPhone: String? = null
        var savedStartDate: String? = null
        var savedEndDate: String? = null

        composeTestRule.setContent {
            BedDeskTheme {
                EditReservationSheet(
                    reservation = reservation,
                    onDismiss = { dismissed = true },
                    onSave = { _, first, last, email, phone, start, end, _ ->
                        savedFirstName = first
                        savedLastName = last
                        savedEmail = email
                        savedPhone = phone
                        savedStartDate = start
                        savedEndDate = end
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Reservation #RES-101").assertIsDisplayed()
        composeTestRule.onNodeWithText("First Name").assertIsDisplayed()
        composeTestRule.onNodeWithText("Last Name").assertIsDisplayed()
        composeTestRule.onNodeWithText("Guest Email").assertIsDisplayed()
        composeTestRule.onNodeWithText("Guest Phone").assertIsDisplayed()
        composeTestRule.onNodeWithText("Check-in").assertIsDisplayed()
        composeTestRule.onNodeWithText("Check-out").assertIsDisplayed()
        composeTestRule.onNodeWithText("First Name *").assertDoesNotExist()
        composeTestRule.onNodeWithText("Check-in *").assertDoesNotExist()

        composeTestRule.onNodeWithText("First Name").performTextReplacement("Elena")
        composeTestRule.onNodeWithText("Last Name").performTextReplacement("Vega")
        composeTestRule.onNodeWithText("Guest Email").performTextReplacement("elena@example.com")
        composeTestRule.onNodeWithText("Guest Phone").performTextReplacement("+1-555-0199")
        composeTestRule.onNodeWithTag("edit_date_checkin_picker_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("November 18, 2026", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("edit_date_checkout_picker_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("November 22, 2026", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals("Elena", savedFirstName)
        assertEquals("Vega", savedLastName)
        assertEquals("elena@example.com", savedEmail)
        assertEquals("+1-555-0199", savedPhone)
        assertEquals("2026-11-18", savedStartDate)
        assertEquals("2026-11-22", savedEndDate)

        composeTestRule.onNodeWithContentDescription("Close panel").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun `guided booking editor sheet renders required labels updates fields and dismisses`() {
        val roomTypes = listOf(
            RoomTypeInfo(
                roomTypeId = "RT-KING",
                roomTypeName = "Deluxe King",
                maxGuests = 2,
                roomsAvailable = 5,
                defaultRate = 189.0
            )
        )
        val ratePlans = listOf(
            RatePlan(
                rateId = "RP-BAR",
                name = "Best Available Rate",
                roomTypeId = "RT-KING",
                roomTypeName = "Deluxe King",
                baseRate = 189.0,
                currency = "USD"
            )
        )
        var dismissed = false
        var savedDraft: BookingDraft? = null
        var submittedDraft: BookingDraft? = null

        composeTestRule.setContent {
            BedDeskTheme {
                GuidedBookingEditorSheet(
                    initialDraft = BookingDraft(),
                    roomTypes = roomTypes,
                    ratePlans = ratePlans,
                    onDismiss = { dismissed = true },
                    onSaveDraft = { savedDraft = it },
                    onSubmitBooking = { submittedDraft = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("New Reservation Details").assertIsDisplayed()
        composeTestRule.onNodeWithText("First Name *").assertIsDisplayed()
        composeTestRule.onNodeWithText("Last Name *").assertIsDisplayed()
        composeTestRule.onNodeWithText("Guest Email").assertIsDisplayed()
        composeTestRule.onNodeWithText("Guest Phone").assertIsDisplayed()
        composeTestRule.onNodeWithText("Check-in *").assertIsDisplayed()
        composeTestRule.onNodeWithText("Check-out *").assertIsDisplayed()
        composeTestRule.onNodeWithText("Check-in").assertDoesNotExist()
        composeTestRule.onNodeWithText("Check-out").assertDoesNotExist()

        composeTestRule.onNodeWithText("First Name *").performTextInput("Devon")
        composeTestRule.onNodeWithText("Last Name *").performTextInput("Brooks")
        composeTestRule.onNodeWithText("Guest Email").performTextInput("devon@example.com")
        composeTestRule.onNodeWithText("Guest Phone").performTextInput("+1-555-0144")
        composeTestRule.onNodeWithTag("booking_date_checkin_picker_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(" 22,", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("booking_date_checkout_picker_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(" 25,", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Deluxe King").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Update Draft").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Devon", savedDraft?.guestFirstName)
        assertEquals("Brooks", savedDraft?.guestLastName)
        assertEquals("devon@example.com", savedDraft?.guestEmail)
        assertEquals("+1-555-0144", savedDraft?.guestPhone)
        assertTrue(PmsDateUtils.isValidIsoDate(savedDraft?.checkInDate.orEmpty()))
        assertTrue(PmsDateUtils.isValidIsoDate(savedDraft?.checkOutDate.orEmpty()))
        assertTrue(savedDraft?.checkInDate?.endsWith("-22") == true)
        assertTrue(savedDraft?.checkOutDate?.endsWith("-25") == true)

        composeTestRule.onNodeWithTag("sheet_create_booking_button").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("sheet_create_booking_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Devon", submittedDraft?.guestFirstName)
        assertEquals("Brooks", submittedDraft?.guestLastName)
        assertEquals("RT-KING", submittedDraft?.roomTypeId)

        composeTestRule.onNodeWithContentDescription("Close panel").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun `processing indicator auto-scrolls chat list to last item`() {
        val fakeRepo = FakeCloudbedsRepository()
        val planGate = CompletableDeferred<Unit>()
        val fakeAi = FakeAiOrchestrator(
            planGate = planGate,
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "All set."
            )
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Initial welcome view with one message stays at the top
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertIsDisplayed()

        // Send a multi-line prompt while the AI planner is suspended so processing_indicator mounts below the fold
        val prompt = (1..12).joinToString("\n") { "Check room status item $it for today's shift." }
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput(prompt)
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // processing_indicator should be scrolled into view automatically without performScrollTo()
        composeTestRule.onNodeWithTag("processing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertDoesNotExist()

        planGate.complete(Unit)
        composeTestRule.waitForIdle()
    }

    @Test
    fun `streaming reply updates auto-scroll to bottom and respect manual scroll away`() {
        val fakeRepo = FakeCloudbedsRepository()
        val streamChunks = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Starting live summary..."
            ),
            customStreamFlow = streamChunks.take(3)
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Give me a detailed shift briefing")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // Emit growing multi-line streaming delta chunks without changing messages.size
        val delta1 = (1..10).joinToString("\n") { "Briefing line $it: Room 10$it ready for arrival." }
        streamChunks.tryEmit(delta1)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()

        val delta2 = "\n" + (11..20).joinToString("\n") { "Briefing line $it: VIP amenity scheduled." }
        streamChunks.tryEmit(delta2)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()

        // The list should stay scrolled to the bottom item (processing_indicator) automatically
        composeTestRule.onNodeWithTag("processing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertDoesNotExist()

        // Scroll away to the top of the list and emit another streaming delta chunk
        composeTestRule.onNodeWithTag("chat_message_list").performScrollToIndex(0)
        composeTestRule.waitForIdle()

        val delta3 = "\nFinal shift note: Night audit begins at 11 PM."
        streamChunks.tryEmit(delta3)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()

        // Auto-scroll should skip while scrolled away, keeping the top operations summary bar visible
        composeTestRule.onNodeWithTag("dashboard_expand_toggle").assertIsDisplayed()
    }

    @Test
    fun `connection status button meets 48dp minimum touch target, exposes button role, and opens status sheet`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        val statusNode = composeTestRule.onNodeWithTag("connection_status_button")
        statusNode.assertIsDisplayed()
        statusNode.assertHeightIsAtLeast(48.dp)
        statusNode.assertWidthIsAtLeast(48.dp)
        statusNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertNoNestedClickables(statusNode.fetchSemanticsNode())

        statusNode.performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("connection_property_id_input").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `active context ribbon controls meet 48dp targets, avoid nested clickables, and invoke handlers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Activate both context chips: Rate Plan and Booking Draft
        composeTestRule.onNodeWithTag("quick_rate_plans_chip").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("select_rate_plan_button_RP-BAR").performScrollTo().performClick()
        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Devon",
                guestLastName = "Brooks",
                guestEmail = "devon@example.com",
                checkInDate = "2026-11-22",
                checkOutDate = "2026-11-25"
            )
        )
        composeTestRule.waitForIdle()

        val clearRatePlanCd = context.getString(R.string.cd_clear_rate_plan)
        val clearBookingCd = context.getString(R.string.cd_clear_booking_draft)

        val clearRatePlanNode = composeTestRule.onNodeWithContentDescription(clearRatePlanCd)
        clearRatePlanNode.performScrollTo().assertIsDisplayed()
        clearRatePlanNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val clearRatePlanSemantics = clearRatePlanNode.fetchSemanticsNode()
        assertTouchTargetAtLeast48dp(clearRatePlanSemantics, "Clear rate plan button")
        assertNoNestedClickables(clearRatePlanSemantics)

        val bookingDraftTriggerNode = composeTestRule.onNodeWithText("Booking Draft", substring = true)
        bookingDraftTriggerNode.performScrollTo().assertIsDisplayed()
        bookingDraftTriggerNode.assertHeightIsAtLeast(48.dp)
        bookingDraftTriggerNode.assertWidthIsAtLeast(48.dp)
        bookingDraftTriggerNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val triggerSemantics = bookingDraftTriggerNode.fetchSemanticsNode()
        assertTouchTargetAtLeast48dp(triggerSemantics, "Booking draft trigger")
        assertNoNestedClickables(triggerSemantics)

        val clearBookingNode = composeTestRule.onNodeWithContentDescription(clearBookingCd)
        clearBookingNode.performScrollTo().assertIsDisplayed()
        clearBookingNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val clearBookingSemantics = clearBookingNode.fetchSemanticsNode()
        assertTouchTargetAtLeast48dp(clearBookingSemantics, "Clear booking draft button")
        assertNoNestedClickables(clearBookingSemantics)

        // Verify booking draft trigger and clear button touch targets do not overlap
        val triggerBounds = triggerSemantics.touchBoundsInRoot
        val clearBounds = clearBookingSemantics.touchBoundsInRoot
        assertTrue(
            "Expected booking draft trigger (${triggerBounds.right}) not to overlap clear button (${clearBounds.left})",
            triggerBounds.right <= clearBounds.left + 0.5f
        )

        // Clicking booking draft trigger opens the booking editor sheet
        bookingDraftTriggerNode.performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sheet_create_booking_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.cd_close_sheet)).performClick()
        composeTestRule.waitForIdle()

        // Clicking clear booking draft removes only the booking draft chip
        clearBookingNode.performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Booking Draft", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Rate Plan: Best Available Rate").assertIsDisplayed()

        // Clicking clear rate plan removes the rate plan chip
        clearRatePlanNode.performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Rate Plan: Best Available Rate").assertDoesNotExist()
    }

    @Test
    fun `general reply coalesces rapid delta chunks without per-chunk uiState list copies and commits final text`() {
        val fakeRepo = FakeCloudbedsRepository()
        val deltas = listOf("Occupancy ", "is ", "75% ", "with ", "5 rooms available.")
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Checking occupancy…"
            ),
            streamDeltas = deltas
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        val messageListUpdates = mutableListOf<List<String>>()
        val collectorJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            var lastMessagesRef: Any? = null
            viewModel.uiState.collect { state ->
                if (state.messages !== lastMessagesRef) {
                    lastMessagesRef = state.messages
                    messageListUpdates.add(state.messages.map { "${it.text}|${it.isStreaming}" })
                }
            }
        }
        messageListUpdates.clear()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("What is our occupancy today?")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()
        collectorJob.cancel()

        val finalMessage = viewModel.uiState.value.messages.last()
        assertEquals("Occupancy is 75% with 5 rooms available.", finalMessage.text)
        assertFalse(finalMessage.isStreaming)
        assertEquals(StreamingReplyState(), viewModel.streamingReplyState.value)

        // Expected message list mutations: user message, assistant placeholder (isStreaming=true), final commit (isStreaming=false)
        assertEquals(3, messageListUpdates.size)
        composeTestRule.onNodeWithText("Occupancy is 75% with 5 rooms available.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `general reply throttles live updates in streamingReplyState and renders live text before final commit`() {
        val fakeRepo = FakeCloudbedsRepository()
        val deltaChannel = Channel<String>(Channel.UNLIMITED)
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Drafting reply…"
            ),
            streamFlowProvider = { deltaChannel.consumeAsFlow() }
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Summarize arrivals")
        composeTestRule.onNodeWithTag("send_message_button").performClick()

        // Wait until placeholder message is inserted and streaming starts
        composeTestRule.waitUntil(timeoutMillis = 3_000) {
            viewModel.streamingReplyState.value.messageId != null
        }
        val activeMsgId = viewModel.streamingReplyState.value.messageId
        assertNotNull(activeMsgId)

        // Emit rapid delta chunks; they should coalesce and stay buffered until the 50ms flush window elapses
        deltaChannel.trySend("Two arrivals ")
        deltaChannel.trySend("scheduled today.")
        ShadowLooper.idleMainLooper()
        assertEquals("Drafting reply…", viewModel.streamingReplyState.value.text)

        // Advance Robolectric main looper by 50ms to trigger the throttled flush
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()

        assertEquals("Two arrivals scheduled today.", viewModel.streamingReplyState.value.text)
        assertEquals(activeMsgId, viewModel.streamingReplyState.value.messageId)
        assertTrue(viewModel.uiState.value.messages.last().isStreaming)
        // uiState message text still holds placeholder until final commit
        assertEquals("Drafting reply…", viewModel.uiState.value.messages.last().text)
        // PmsChatScreen binds live streaming text from streamingReplyState
        composeTestRule.onNodeWithText("Two arrivals scheduled today.")
            .performScrollTo()
            .assertIsDisplayed()

        // Send a trailing delta and close immediately (< 50ms) to verify trailing flush on completion
        deltaChannel.trySend(" All rooms ready.")
        deltaChannel.close()
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        val committed = viewModel.uiState.value.messages.last()
        assertEquals("Two arrivals scheduled today. All rooms ready.", committed.text)
        assertFalse(committed.isStreaming)
        assertNull(viewModel.streamingReplyState.value.messageId)
        composeTestRule.onNodeWithText("Two arrivals scheduled today. All rooms ready.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `general reply stream error after partial chunks commits accumulated text and clears streaming state`() {
        val fakeRepo = FakeCloudbedsRepository()
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Initial fallback."
            ),
            streamFlowProvider = {
                flow {
                    emit("Partial ")
                    emit("response")
                    throw RuntimeException("Stream interrupted")
                }
            }
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Check house status")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        val finalMessage = viewModel.uiState.value.messages.last()
        assertEquals("Partial response", finalMessage.text)
        assertFalse(finalMessage.isStreaming)
        assertEquals(StreamingReplyState(), viewModel.streamingReplyState.value)
    }

    @Test
    fun `general reply stream error before any chunks preserves assistantMessage and clears streaming state`() {
        val fakeRepo = FakeCloudbedsRepository()
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Fallback assistant reply."
            ),
            streamFlowProvider = {
                flow {
                    throw RuntimeException("Timeout before first token")
                }
            }
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Check house status")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        val finalMessage = viewModel.uiState.value.messages.last()
        assertEquals("Fallback assistant reply.", finalMessage.text)
        assertFalse(finalMessage.isStreaming)
        assertEquals(StreamingReplyState(), viewModel.streamingReplyState.value)
    }

    @Test
    fun `search reservations sheet calendar picker populates dates clears filters and blocks reversed range`() {
        var submittedFilter: ReservationSearchFilter? = null

        composeTestRule.setContent {
            BedDeskTheme {
                SearchReservationsSheet(
                    onDismiss = {},
                    onSearch = { submittedFilter = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Blank bounds are valid
        composeTestRule.onNodeWithTag("execute_search_button").assertIsEnabled()

        // Open Check-in From calendar picker by tapping the field and pick day 20
        composeTestRule.onNodeWithTag("search_date_from_input").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pms_date_picker_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText(" 20,", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        // Single-sided bound is allowed
        composeTestRule.onNodeWithTag("search_date_from_input").assertTextContains("-20", substring = true)
        composeTestRule.onNodeWithTag("execute_search_button").assertIsEnabled()

        // Pick an earlier Check-in To date (day 15) via the CalendarMonth icon button
        composeTestRule.onNodeWithTag("search_date_to_picker_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pms_date_picker_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText(" 15,", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        // Reversed search range shows inline error and disables search submission
        composeTestRule.onNodeWithTag("search_date_error_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("execute_search_button").assertIsNotEnabled()

        // Clear dates restores valid empty filter
        composeTestRule.onNodeWithTag("search_clear_dates_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("search_date_error_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("execute_search_button").assertIsEnabled()

        // Select a valid range (day 15 to day 20) and submit
        composeTestRule.onNodeWithTag("search_date_from_picker_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(" 15,", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_date_to_picker_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(" 20,", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("execute_search_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        val filter = submittedFilter
        assertNotNull(filter)
        assertTrue(PmsDateUtils.isValidIsoDate(filter!!.checkInFrom))
        assertTrue(PmsDateUtils.isValidIsoDate(filter.checkInTo))
        assertTrue(filter.checkInFrom.endsWith("-15"))
        assertTrue(filter.checkInTo.endsWith("-20"))
    }

    @Test
    fun `edit reservation sheet handles malformed dates safely and blocks reversed stay range`() {
        var savedStart: String? = null
        var savedEnd: String? = null
        val reservation = ReservationSummary(
            reservationId = "RES-201",
            guestName = "Maria Lopez",
            guestFirstName = "Maria",
            guestLastName = "Lopez",
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-19"
        )

        composeTestRule.setContent {
            BedDeskTheme {
                EditReservationSheet(
                    reservation = reservation,
                    onDismiss = {},
                    onSave = { _, _, _, _, _, start, end, _ ->
                        savedStart = start
                        savedEnd = end
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_date_checkin_input").assertTextContains("2026-11-16")
        composeTestRule.onNodeWithTag("edit_date_checkout_input").assertTextContains("2026-11-19")
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().assertIsEnabled()

        // Pick check-out before check-in (2026-11-15) -> shows error and disables Save
        composeTestRule.onNodeWithTag("edit_date_checkout_picker_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("November 15, 2026", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_date_checkout_input").assertTextContains("2026-11-15")
        composeTestRule.onNodeWithTag("edit_date_error_text").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().assertIsNotEnabled()

        // Pick valid check-out (2026-11-20) -> enables Save and passes ISO dates
        composeTestRule.onNodeWithTag("edit_date_checkout_picker_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("November 20, 2026", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertEquals("2026-11-16", savedStart)
        assertEquals("2026-11-20", savedEnd)
    }

    @Test
    fun `edit reservation sheet opens picker safely when stored date is malformed`() {
        val malformedReservation = ReservationSummary(
            reservationId = "RES-BAD",
            guestName = "Sam Patel",
            guestFirstName = "Sam",
            guestLastName = "Patel",
            checkInDate = "2026-02-30",
            checkOutDate = "2026-03-02"
        )

        composeTestRule.setContent {
            BedDeskTheme {
                EditReservationSheet(
                    reservation = malformedReservation,
                    onDismiss = {},
                    onSave = { _, _, _, _, _, _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_date_error_text").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().assertIsNotEnabled()

        composeTestRule.onNodeWithTag("edit_date_checkin_picker_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pms_date_picker_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("date_picker_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pms_date_picker_dialog").assertDoesNotExist()
    }

    @Test
    fun `guided booking editor sheet picks dates via calendar and blocks reversed ranges`() {
        var submittedDraft: BookingDraft? = null
        val draft = BookingDraft(
            guestFirstName = "Devon",
            guestLastName = "Brooks",
            guestEmail = "devon@example.com",
            checkInDate = "2026-11-20",
            checkOutDate = "2026-11-23",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King"
        )

        composeTestRule.setContent {
            BedDeskTheme {
                GuidedBookingEditorSheet(
                    initialDraft = draft,
                    roomTypes = listOf(RoomTypeInfo("RT-KING", "Deluxe King", 2, 4, 189.0)),
                    ratePlans = emptyList(),
                    onDismiss = {},
                    onSaveDraft = {},
                    onSubmitBooking = { submittedDraft = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("sheet_create_booking_button").performScrollTo().assertIsEnabled()

        // Pick check-out earlier than check-in (2026-11-18)
        composeTestRule.onNodeWithTag("booking_date_checkout_input").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("November 18, 2026", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("booking_date_error_text").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("sheet_create_booking_button").performScrollTo().assertIsNotEnabled()

        // Pick valid check-out (2026-11-24) and submit
        composeTestRule.onNodeWithTag("booking_date_checkout_picker_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("November 24, 2026", substring = true).performClick()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("sheet_create_booking_button").performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertNotNull(submittedDraft)
        assertEquals("2026-11-20", submittedDraft!!.checkInDate)
        assertEquals("2026-11-24", submittedDraft!!.checkOutDate)
    }

    @Test
    fun `pms chat screen at 200 percent font scale keeps top bar status and input placeholder without overflow`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedPlaceholder = context.getString(R.string.hint_chat_input)

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                BedDeskTheme {
                    PmsChatScreen(viewModel = viewModel)
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("Grand Harbor Hotel · Connected", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertNoTextOverflow()

        composeTestRule
            .onNodeWithTag("chat_input_field")
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText(expectedPlaceholder, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertNoTextOverflow()
    }

    @Test
    fun `operations summary dashboard at 200 percent font scale scales gauge and wraps text without overflow`() {
        val longGuestName = "Alexandria Montgomery-Fitzgerald"
        val longRoomDetails = "Presidential Oceanfront Corner Suite"
        val summary = DailyDashboardSummary(
            dateLabel = "2026-11-16",
            occupancyPercent = 75f,
            occupiedRooms = 15,
            totalRooms = 20,
            availableRooms = 5,
            inHouseCount = 15,
            arrivalsCount = 2,
            departuresCount = 3,
            upcomingCheckIns = listOf(
                ReservationSummary(
                    reservationId = "RES-LONG",
                    guestName = longGuestName,
                    guestFirstName = "Alexandria",
                    guestLastName = "Montgomery-Fitzgerald",
                    status = ReservationStatus.CONFIRMED,
                    checkInDate = "2026-11-16",
                    checkOutDate = "2026-11-20",
                    roomTypeName = longRoomDetails
                )
            )
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                BedDeskTheme {
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        OperationsSummaryDashboard(
                            summary = summary,
                            apiKeyConfigured = true,
                            isLoading = false,
                            errorMessage = null,
                            expanded = true,
                            onToggleExpand = {},
                            onRefresh = {},
                            onCheckIn = {},
                            onInspectReservation = {},
                            onOpenConnectionSheet = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val gaugeBounds = composeTestRule
            .onNodeWithTag("occupancy_ring_gauge")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Expected OccupancyRingGauge width (${gaugeBounds.width}) to scale above 92.dp at 200% font scale",
            gaugeBounds.width > 92.dp
        )
        assertTrue(
            "Expected OccupancyRingGauge width (${gaugeBounds.width}) to stay within 360.dp viewport",
            gaugeBounds.width <= 360.dp
        )

        val percentBounds = composeTestRule
            .onNodeWithText("75%", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
            .getUnclippedBoundsInRoot()
        val ratioBounds = composeTestRule
            .onNodeWithText("15/20", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
            .getUnclippedBoundsInRoot()
        val strokeInset = 9.dp
        assertTrue(
            "Expected 75% top (${percentBounds.top}) to clear gauge top stroke (${gaugeBounds.top + strokeInset})",
            percentBounds.top >= gaugeBounds.top + strokeInset
        )
        assertTrue(
            "Expected 15/20 bottom (${ratioBounds.bottom}) to clear gauge bottom stroke (${gaugeBounds.bottom - strokeInset})",
            ratioBounds.bottom <= gaugeBounds.bottom - strokeInset
        )
        assertTrue(
            "Expected 75% horizontal bounds (${percentBounds.left}..${percentBounds.right}) to clear gauge ring",
            percentBounds.left >= gaugeBounds.left + strokeInset &&
                percentBounds.right <= gaugeBounds.right - strokeInset
        )
        composeTestRule
            .onNodeWithText("2026-11-16 • 75% Occupied • 2 Arrivals", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
        composeTestRule.onNodeWithText("In-House").performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule.onNodeWithText("Arrivals").performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule.onNodeWithText("Departures").performScrollTo().assertIsDisplayed().assertNoTextOverflow()

        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-LONG").performScrollTo().assertIsDisplayed()
        composeTestRule
            .onNodeWithText(longGuestName, useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
        composeTestRule
            .onNodeWithText("#RES-LONG", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
        composeTestRule
            .onNodeWithText("$longRoomDetails • 2026-11-16 → 2026-11-20", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
    }

    @Test
    fun `reservation card at 200 percent font scale wraps guest name and contact details without overflow`() {
        val longGuestName = "Alexandria Montgomery-Fitzgerald"
        val longEmail = "alexandria.montgomery@grandharborhospitality.example.com"
        val phone = "+1 (415) 555-0199"
        val reservation = ReservationSummary(
            reservationId = "RES-202",
            guestName = longGuestName,
            guestFirstName = "Alexandria",
            guestLastName = "Montgomery-Fitzgerald",
            guestEmail = longEmail,
            guestPhone = phone,
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-20",
            roomTypeName = "Deluxe King",
            ratePlanName = "Best Available Rate",
            totalAmount = 756.0,
            balanceDue = 256.0,
            currency = "USD"
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                BedDeskTheme {
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        ReservationCard(
                            reservation = reservation,
                            onCheckIn = {},
                            onCheckOut = {},
                            onEdit = {},
                            onPay = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-202").assertIsDisplayed()
        composeTestRule.onNodeWithText("#RES-202").performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule.onNodeWithText(longGuestName).performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule.onNodeWithText("Confirmed").performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule
            .onNodeWithText("$longEmail • $phone")
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
    }

    @Test
    fun `booking field row at 200 percent font scale stacks label above value without overflow`() {
        val longValue = "Flexible Best Available Corporate Rate Plan With Breakfast Included And Late Checkout"

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                BedDeskTheme {
                    Column(modifier = Modifier.width(360.dp)) {
                        BookingFieldRow(
                            label = "Rate Plan",
                            value = longValue,
                            complete = true
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val labelNode = composeTestRule.onNodeWithText("Rate Plan:")
        val valueNode = composeTestRule.onNodeWithText(longValue)

        labelNode.assertIsDisplayed().assertNoTextOverflow()
        valueNode.assertIsDisplayed().assertNoTextOverflow()

        val labelBounds = labelNode.getUnclippedBoundsInRoot()
        val valueBounds = valueNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected value top (${valueBounds.top}) to stack below label bottom (${labelBounds.bottom}) at 200% font scale",
            valueBounds.top >= labelBounds.bottom
        )
    }

    @Test
    fun `top operations bar announces configured api status and renders text cue`() {
        val fakeRepo = FakeCloudbedsRepository(apiConfigured = true, mcpReachable = true)
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("connection_status_button")
            .assertIsDisplayed()
            .assertTextContains("Connected", substring = true)
            .assertContentDescriptionEquals("Connection status: Grand Harbor Hotel, Connected")
    }

    @Test
    fun `top operations bar announces missing api key status and renders text cue`() {
        val fakeRepo = FakeCloudbedsRepository(apiConfigured = false, mcpReachable = false)
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("connection_status_button")
            .assertIsDisplayed()
            .assertTextContains("Connection needed", substring = true)
            .assertContentDescriptionEquals("Connection status: Grand Harbor Hotel, Connection needed")
    }

    @Test
    fun `guided booking field rows expose complete and pending accessibility states`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_new_booking_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("guided_booking_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Stay pending").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Room pending").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Guest pending").performScrollTo().assertIsDisplayed()

        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Devon",
                guestLastName = "Brooks",
                guestEmail = "devon@example.com",
                checkInDate = "2026-11-22",
                checkOutDate = "2026-11-25"
            )
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("Stay complete").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Guest complete").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Room pending").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("room_type_chip_RT-KING").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("Room complete").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `occupancy ring gauge exposes merged content description and progress bar range info`() {
        val fakeRepo = FakeCloudbedsRepository(
            occupancyPercent = 75f,
            occupiedRooms = 15,
            totalRooms = 20
        )
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("occupancy_ring_gauge")
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Room occupancy: 75%, 15 of 20 rooms occupied")
            .assertRangeInfoEquals(ProgressBarRangeInfo(75f, 0f..100f))
    }

    @Test
    fun `occupancy ring gauge clamps out of range occupancy percentage`() {
        val fakeRepo = FakeCloudbedsRepository(
            occupancyPercent = 120f,
            occupiedRooms = 20,
            totalRooms = 20
        )
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("occupancy_ring_gauge")
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Room occupancy: 100%, 20 of 20 rooms occupied")
            .assertRangeInfoEquals(ProgressBarRangeInfo(100f, 0f..100f))
    }

    @Test
    fun `occupancy ring gauge handles zero total rooms cleanly`() {
        val fakeRepo = FakeCloudbedsRepository(
            occupancyPercent = 120f,
            occupiedRooms = 0,
            totalRooms = 0
        )
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("occupancy_ring_gauge")
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Room occupancy: 0%, no rooms configured")
            .assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..100f))
    }

    @Test
    fun `reservations card shows loaded and total counts, loads page 2 in place, and warns on partial fallback scan`() {
        val page1 = ReservationSearchPage(
            reservations = listOf(
                ReservationSummary(
                    reservationId = "RES-201",
                    guestName = "Clara Oswald",
                    status = ReservationStatus.CONFIRMED,
                    checkInDate = "2026-12-01",
                    checkOutDate = "2026-12-03"
                )
            ),
            pageNumber = 1,
            pageSize = 1,
            pageCount = 1,
            totalCount = 2,
            isLocalFilterFallback = false
        )
        val page2 = ReservationSearchPage(
            reservations = listOf(
                ReservationSummary(
                    reservationId = "RES-202",
                    guestName = "River Song",
                    status = ReservationStatus.CONFIRMED,
                    checkInDate = "2026-12-02",
                    checkOutDate = "2026-12-04"
                )
            ),
            pageNumber = 2,
            pageSize = 1,
            pageCount = 1,
            totalCount = 2,
            isLocalFilterFallback = false
        )
        val fallbackEmptyPage = ReservationSearchPage(
            reservations = emptyList(),
            pageNumber = 1,
            pageSize = 50,
            pageCount = 50,
            totalCount = 150,
            isLocalFilterFallback = true
        )

        val fakeRepo = FakeCloudbedsRepository(
            customSearchPageHandler = { filter, pageNumber, _ ->
                if (filter.guestName == "MissingGuest") {
                    Result.success(fallbackEmptyPage)
                } else {
                    Result.success(if (pageNumber == 1) page1 else page2)
                }
            }
        )
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // 1. Broad paginated search
        viewModel.searchReservations(ReservationSearchFilter(status = "confirmed"))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("RESERVATION RESULTS (1 OF 2)").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("reservation_card_RES-201").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("load_more_reservations_button").performScrollTo().assertIsEnabled()

        // Tap Load More to append page 2 in place
        composeTestRule.onNodeWithTag("load_more_reservations_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-202").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("RESERVATION RESULTS (2)").performScrollTo().assertIsDisplayed()

        // 2. Fallback zero-match partial scan shows warning + Load More
        viewModel.searchReservations(ReservationSearchFilter(guestName = "MissingGuest"))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservations_partial_scan_warning").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("load_more_reservations_button").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `startup loads saved admin settings asynchronously after rendering defaults immediately`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = AdminSettingsStore(context)
        val persisted = AdminAutomationSettings(
            automationsEnabled = false,
            roomSubstitutionPolicy = RoomSubstitutionPolicy.NOTIFY_ONLY,
            assistantTone = AssistantTone.EXECUTIVE_CONCISE,
            propertyKnowledgeSource = "Check-out is 11 AM."
        )
        store.save(persisted)

        val ioDispatcher = StandardTestDispatcher()
        val viewModel = PmsChatViewModel(
            repository = FakeCloudbedsRepository(),
            aiOrchestrator = FakeAiOrchestrator(),
            adminSettingsStore = AdminSettingsStore(context),
            ioDispatcher = ioDispatcher
        )

        // Immediately exposes defaults before background I/O executes
        assertEquals(AdminAutomationSettings(), viewModel.uiState.value.adminSettings)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(AdminAutomationSettings(), viewModel.uiState.value.adminSettings)

        // Run deferred IO work and flush main looper
        ioDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()

        assertEquals(persisted, viewModel.uiState.value.adminSettings)
    }

    @Test
    fun `startup async settings load does not overwrite user edits made before loading finishes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val persisted = AdminAutomationSettings(
            assistantTone = AssistantTone.EXECUTIVE_CONCISE,
            propertyKnowledgeSource = "Persisted policy note"
        )
        AdminSettingsStore(context).save(persisted)

        val ioDispatcher = StandardTestDispatcher()
        val viewModel = PmsChatViewModel(
            repository = FakeCloudbedsRepository(),
            aiOrchestrator = FakeAiOrchestrator(),
            adminSettingsStore = AdminSettingsStore(context),
            ioDispatcher = ioDispatcher
        )

        val userEdit = AdminAutomationSettings(
            assistantTone = AssistantTone.WARM_HOSPITALITY,
            autoBookExactMatches = true,
            propertyKnowledgeSource = "Updated policy note"
        )
        viewModel.updateAdminSettings(userEdit)
        assertEquals(userEdit, viewModel.uiState.value.adminSettings)

        ioDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()

        assertEquals(userEdit, viewModel.uiState.value.adminSettings)
    }

    @Test
    fun `AdminSettingsStore opens SharedPreferences lazily on first access`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        var sharedPrefsLookups = 0
        val trackingContext = object : ContextWrapper(baseContext) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                sharedPrefsLookups++
                return super.getSharedPreferences(name, mode)
            }
        }

        val store = AdminSettingsStore(trackingContext)
        assertEquals(0, sharedPrefsLookups)

        store.load()
        assertEquals(1, sharedPrefsLookups)

        // Subsequent calls reuse the lazy instance
        store.load()
        assertEquals(1, sharedPrefsLookups)
    }

    private fun SemanticsNodeInteraction.assertNoTextOverflow(): SemanticsNodeInteraction {
        val node = fetchSemanticsNode("Expected text node for overflow check")
        val layoutResults = mutableListOf<TextLayoutResult>()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)
        assertNotNull("Expected GetTextLayoutResult semantics action on text node", action)
        action!!.action?.invoke(layoutResults)
        assertTrue("Expected at least one TextLayoutResult", layoutResults.isNotEmpty())
        layoutResults.forEach { result ->
            assertFalse(
                "Text '${result.layoutInput.text}' overflowed vertically (lineCount=${result.lineCount}, maxLines=${result.layoutInput.maxLines})",
                result.didOverflowHeight
            )
            for (lineIndex in 0 until result.lineCount) {
                assertFalse(
                    "Text '${result.layoutInput.text}' was ellipsized on line $lineIndex",
                    result.isLineEllipsized(lineIndex)
                )
            }
            val visibleEnd = result.getLineEnd(result.lineCount - 1, visibleEnd = true)
            val expectedLength = result.layoutInput.text.trimEnd().length
            assertTrue(
                "Text '${result.layoutInput.text}' was truncated at index $visibleEnd of $expectedLength",
                visibleEnd >= expectedLength
            )
        }
        return this
    }

    private fun assertTouchTargetAtLeast48dp(node: SemanticsNode, label: String) {
        val touchBounds = node.touchBoundsInRoot
        with(composeTestRule.density) {
            val widthDp = touchBounds.width.toDp()
            val heightDp = touchBounds.height.toDp()
            assertTrue(
                "$label touch width was $widthDp, expected at least 48.dp",
                widthDp >= 47.5.dp
            )
            assertTrue(
                "$label touch height was $heightDp, expected at least 48.dp",
                heightDp >= 47.5.dp
            )
        }
    }

    private fun assertNoNestedClickables(node: SemanticsNode) {
        var ancestor = node.parent
        while (ancestor != null) {
            assertFalse(
                "Interactive node ${node.id} should not be nested inside clickable ancestor ${ancestor.id}",
                ancestor.config.getOrNull(SemanticsActions.OnClick) != null
            )
            ancestor = ancestor.parent
        }
        fun checkDescendants(children: List<SemanticsNode>) {
            for (child in children) {
                assertFalse(
                    "Interactive node ${node.id} should not contain nested clickable descendant ${child.id}",
                    child.config.getOrNull(SemanticsActions.OnClick) != null
                )
                checkDescendants(child.children)
            }
        }
        checkDescendants(node.children)
    }
}

private class FakeAiOrchestrator(
    private val nextPlan: BedDeskActionPlan = BedDeskActionPlan(
        intent = PmsIntent.GENERAL_REPLY,
        assistantMessage = "Ready to assist."
    ),
    private val planQueue: ArrayDeque<BedDeskActionPlan> = ArrayDeque(),
    private val planGate: CompletableDeferred<Unit>? = null,
    private val streamDeltas: List<String>? = null,
    private val customStreamFlow: Flow<String>? = null,
    private val streamFlowProvider: ((String) -> Flow<String>)? = null
) : BedDeskAiOrchestrator() {
    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> {
        planGate?.await()
        return Result.success(
            if (planQueue.isNotEmpty()) planQueue.removeFirst() else nextPlan
        )
    }

    override fun streamConciseReply(prompt: String): Flow<String> =
        streamFlowProvider?.invoke(prompt)
            ?: customStreamFlow
            ?: (streamDeltas ?: listOf(nextPlan.assistantMessage)).asFlow()
}

private class FakeCloudbedsRepository(
    customRoomTypes: List<RoomTypeInfo>? = null,
    customReservations: List<ReservationSummary>? = null,
    private val apiConfigured: Boolean = true,
    private val mcpReachable: Boolean = true,
    private val occupancyPercent: Float = 75f,
    private val occupiedRooms: Int = 15,
    private val totalRooms: Int = 20,
    private val customSearchPageHandler: (suspend (ReservationSearchFilter, Int, Int) -> Result<ReservationSearchPage>)? = null
) : CloudbedsRepository() {
    val reservations = (customReservations ?: listOf(
        ReservationSummary(
            reservationId = "RES-101",
            guestName = "Maria Lopez",
            guestFirstName = "Maria",
            guestLastName = "Lopez",
            guestEmail = "maria@example.com",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-19",
            roomTypeName = "Deluxe King",
            ratePlanName = "Best Available Rate",
            totalAmount = 540.0,
            balanceDue = 140.0,
            currency = "USD"
        ),
        ReservationSummary(
            reservationId = "RES-102",
            guestName = "Liam Carter",
            guestFirstName = "Liam",
            guestLastName = "Carter",
            guestEmail = "liam@example.com",
            status = ReservationStatus.CHECKED_IN,
            checkInDate = "2026-11-15",
            checkOutDate = "2026-11-18",
            roomTypeName = "Ocean Suite",
            roomName = "214",
            totalAmount = 920.0,
            balanceDue = 0.0,
            currency = "USD"
        ),
        ReservationSummary(
            reservationId = "RES-103",
            guestName = "Elena Rostova",
            guestFirstName = "Elena",
            guestLastName = "Rostova",
            guestEmail = "elena@example.com",
            status = ReservationStatus.CHECKED_IN,
            checkInDate = "2026-11-15",
            checkOutDate = "2026-11-18",
            roomTypeName = "Ocean Suite",
            roomName = "402",
            totalAmount = 1200.0,
            balanceDue = 240.0,
            currency = "USD"
        )
    )).toMutableList()

    private val ratePlans = listOf(
        RatePlan(
            rateId = "RP-BAR",
            name = "Best Available Rate",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 189.0,
            currency = "USD",
            cancellationPolicy = "24h Free Cancel",
            mealPlan = "Breakfast Included"
        )
    )

    private val roomTypes = customRoomTypes ?: listOf(
        RoomTypeInfo(
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            maxGuests = 2,
            roomsAvailable = 5,
            defaultRate = 189.0
        )
    )

    override fun isApiKeyConfigured(): Boolean = apiConfigured
    override fun maskedApiKey(): String = if (apiConfigured) "cbat_…hdFH" else ""

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = apiConfigured,
            maskedApiKey = maskedApiKey(),
            property = PropertySummary("PROP-1", "Grand Harbor Hotel", "USD", "$", "America/Los_Angeles"),
            mcpReachable = mcpReachable,
            mcpStatusMessage = if (mcpReachable) "Connected (2 MCP tools discovered)" else "Not connected",
            mcpTools = if (mcpReachable) listOf(McpToolInfo("search_docs", "Search Cloudbeds docs")) else emptyList()
        )

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> {
        val arrivals = reservations.filter { it.status == ReservationStatus.CONFIRMED }
        val inHouse = reservations.filter { it.status == ReservationStatus.CHECKED_IN }
        val departures = reservations.filter {
            it.status == ReservationStatus.CHECKED_IN || it.status == ReservationStatus.CHECKED_OUT
        }
        return Result.success(
            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = occupancyPercent,
                occupiedRooms = occupiedRooms,
                totalRooms = totalRooms,
                availableRooms = (totalRooms - occupiedRooms).coerceAtLeast(0),
                inHouseCount = inHouse.size,
                arrivalsCount = arrivals.size,
                departuresCount = departures.size,
                upcomingCheckIns = arrivals,
                departures = departures,
                inHouseGuests = inHouse
            )
        )
    }

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        val filtered = reservations.filter { res ->
            (filter.guestName.isBlank() || res.guestName.contains(filter.guestName, ignoreCase = true)) &&
                (filter.reservationId.isBlank() || res.reservationId.contains(filter.reservationId, ignoreCase = true))
        }
        return Result.success(filtered)
    }

    override suspend fun searchReservationsPage(
        filter: ReservationSearchFilter,
        pageNumber: Int,
        pageSize: Int
    ): Result<ReservationSearchPage> {
        customSearchPageHandler?.let { handler ->
            return handler(filter, pageNumber, pageSize)
        }
        return searchReservations(filter).map { list ->
            ReservationSearchPage(
                reservations = list,
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = list.size,
                totalCount = list.size,
                isLocalFilterFallback = false
            )
        }
    }

    override suspend fun getReservationDetails(reservationId: String): Result<ReservationSummary> {
        val found = reservations.firstOrNull { it.reservationId == reservationId }
            ?: return Result.failure(IllegalArgumentException("Not found"))
        return Result.success(found)
    }

    override suspend fun updateReservation(
        reservationId: String,
        status: String?,
        guestFirstName: String?,
        guestLastName: String?,
        guestEmail: String?,
        guestPhone: String?,
        startDate: String?,
        endDate: String?,
        notes: String?
    ): Result<ReservationSummary> {
        val index = reservations.indexOfFirst { it.reservationId == reservationId }
        if (index < 0) return Result.failure(IllegalArgumentException("Not found"))
        val existing = reservations[index]
        val updated = existing.copy(
            status = status?.let { ReservationStatus.fromApi(it) } ?: existing.status,
            guestEmail = guestEmail ?: existing.guestEmail
        )
        reservations[index] = updated
        return Result.success(updated)
    }

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> =
        Result.success(ratePlans)

    override suspend fun getRoomTypes(startDate: String?, endDate: String?): Result<List<RoomTypeInfo>> =
        Result.success(roomTypes)

    override suspend fun createReservation(draft: BookingDraft): Result<ReservationSummary> {
        val created = ReservationSummary(
            reservationId = "RES-999",
            guestName = "${draft.guestFirstName} ${draft.guestLastName}".trim(),
            guestFirstName = draft.guestFirstName,
            guestLastName = draft.guestLastName,
            guestEmail = draft.guestEmail,
            status = ReservationStatus.CONFIRMED,
            checkInDate = draft.checkInDate,
            checkOutDate = draft.checkOutDate,
            roomTypeName = draft.roomTypeName,
            ratePlanName = draft.ratePlanName
        )
        reservations.add(created)
        return Result.success(created)
    }

    override suspend fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ): Result<PaymentReceipt> = Result.success(
        PaymentReceipt(
            transactionId = "TXN-123",
            reservationId = reservationId,
            amount = amount,
            currency = "USD",
            paymentType = paymentType,
            isDeposit = isDeposit,
            note = description.orEmpty()
        )
    )
}
