package com.example

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.activity.ComponentDialog
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.AdminSettingsStore
import com.example.data.model.AssistantTone
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.KeywordCommandRule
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
import com.example.ui.components.EditReservationSheet
import com.example.ui.components.GuidedBookingEditorSheet
import com.example.ui.screens.PmsChatScreen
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
        composeTestRule.onNodeWithTag("occupancy_ring_gauge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("75%").assertIsDisplayed()
        composeTestRule.onNodeWithText("15/20").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-101").performScrollTo().assertIsDisplayed()

        // Tap Check In directly from the dashboard row
        composeTestRule.onNodeWithTag("dashboard_checkin_btn_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(ReservationStatus.CHECKED_IN, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)
        composeTestRule.onNodeWithText("Checked in reservation #RES-101 (Maria Lopez).").performScrollTo().assertIsDisplayed()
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

        // Complete booking purely in natural language without opening any form
        composeTestRule.onNodeWithTag("chat_input_field")
            .performTextInput("Alex Rivera, alex@example.com — sounds good, book it")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-999").performScrollTo().assertIsDisplayed()
        val created = fakeRepo.reservations.first { it.reservationId == "RES-999" }
        assertEquals("Double Queen Suite", created.roomTypeName)
        assertEquals("2026-11-23", created.checkInDate)
        assertEquals("2026-11-25", created.checkOutDate)
    }

    @Test
    fun `admin settings sheet adds custom keyword rule that triggers instantly in chat`() {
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

        composeTestRule.onNodeWithTag("admin_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_keyword_trigger_input").performScrollTo().performTextInput("late checkout")
        composeTestRule.onNodeWithTag("admin_keyword_reply_input").performScrollTo().performTextInput("Late checkout until 1 PM is $40.")
        composeTestRule.onNodeWithTag("admin_add_keyword_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("admin_settings_done_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Can I get a late checkout?")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Late checkout until 1 PM is $40.").performScrollTo().assertIsDisplayed()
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
            autoTranslateEnabled = true,
            preferredLanguage = "Spanish",
            propertyKnowledgeSource = "Pool closes at 10 PM.",
            sentimentEscalationEnabled = false,
            keywordRules = AdminAutomationSettings.defaultKeywordRules() + KeywordCommandRule(
                trigger = "parking",
                replyOrAction = "Valet parking is $35/night.",
                isBuiltIn = false
            )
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
            preferredLanguage = "French"
        )

        store.save(customSettings)

        assertEquals(AdminAutomationSettings(), store.load())
    }

    @Test
    fun `pms chat screen creates default viewModel using KTX factory and loads persisted admin settings`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = AdminSettingsStore(context)
        store.save(
            AdminAutomationSettings(
                keywordRules = AdminAutomationSettings.defaultKeywordRules() + KeywordCommandRule(
                    trigger = "wifi",
                    replyOrAction = "Guest Wi-Fi network is BedDesk-Guest.",
                    isBuiltIn = false
                )
            )
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("What is the wifi password?")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Guest Wi-Fi network is BedDesk-Guest.")
            .performScrollTo()
            .assertIsDisplayed()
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
        composeTestRule.onNodeWithText("Check-in (YYYY-MM-DD)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Check-out (YYYY-MM-DD)").assertIsDisplayed()
        composeTestRule.onNodeWithText("First Name *").assertDoesNotExist()
        composeTestRule.onNodeWithText("Check-in *").assertDoesNotExist()

        composeTestRule.onNodeWithText("First Name").performTextReplacement("Elena")
        composeTestRule.onNodeWithText("Last Name").performTextReplacement("Vega")
        composeTestRule.onNodeWithText("Guest Email").performTextReplacement("elena@example.com")
        composeTestRule.onNodeWithText("Guest Phone").performTextReplacement("+1-555-0199")
        composeTestRule.onNodeWithText("Check-in (YYYY-MM-DD)").performTextReplacement("2026-12-01")
        composeTestRule.onNodeWithText("Check-out (YYYY-MM-DD)").performTextReplacement("2026-12-05")

        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals("Elena", savedFirstName)
        assertEquals("Vega", savedLastName)
        assertEquals("elena@example.com", savedEmail)
        assertEquals("+1-555-0199", savedPhone)
        assertEquals("2026-12-01", savedStartDate)
        assertEquals("2026-12-05", savedEndDate)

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
        composeTestRule.onNodeWithText("Check-in (YYYY-MM-DD)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Check-out (YYYY-MM-DD)").assertDoesNotExist()

        composeTestRule.onNodeWithText("First Name *").performTextInput("Devon")
        composeTestRule.onNodeWithText("Last Name *").performTextInput("Brooks")
        composeTestRule.onNodeWithText("Guest Email").performTextInput("devon@example.com")
        composeTestRule.onNodeWithText("Guest Phone").performTextInput("+1-555-0144")
        composeTestRule.onNodeWithText("Check-in *").performTextInput("2026-11-22")
        composeTestRule.onNodeWithText("Check-out *").performTextInput("2026-11-25")
        composeTestRule.onNodeWithText("Deluxe King").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Update Draft").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Devon", savedDraft?.guestFirstName)
        assertEquals("Brooks", savedDraft?.guestLastName)
        assertEquals("devon@example.com", savedDraft?.guestEmail)
        assertEquals("+1-555-0144", savedDraft?.guestPhone)
        assertEquals("2026-11-22", savedDraft?.checkInDate)
        assertEquals("2026-11-25", savedDraft?.checkOutDate)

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

        // Auto-scroll should skip while scrolled away, keeping the top hero banner visible
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertIsDisplayed()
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
            .assertTextContains("API Ready", substring = true)
            .assertContentDescriptionEquals("Connection status: Grand Harbor Hotel, API Ready, MCP Live")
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
            .assertTextContains("API Key Missing", substring = true)
            .assertContentDescriptionEquals("Connection status: Grand Harbor Hotel, API Key Missing, Cloudbeds API")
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
            preferredLanguage = "Spanish",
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
            preferredLanguage = "French"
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
            preferredLanguage = "Japanese",
            autoTranslateEnabled = true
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
    private val apiConfigured: Boolean = true,
    private val mcpReachable: Boolean = true,
    private val occupancyPercent: Float = 75f,
    private val occupiedRooms: Int = 15,
    private val totalRooms: Int = 20,
    private val customSearchPageHandler: (suspend (ReservationSearchFilter, Int, Int) -> Result<ReservationSearchPage>)? = null
) : CloudbedsRepository() {
    val reservations = mutableListOf(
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
            totalAmount = 920.0,
            balanceDue = 0.0,
            currency = "USD"
        )
    )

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

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> =
        Result.success(
            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = occupancyPercent,
                occupiedRooms = occupiedRooms,
                totalRooms = totalRooms,
                availableRooms = (totalRooms - occupiedRooms).coerceAtLeast(0),
                inHouseCount = occupiedRooms,
                arrivalsCount = reservations.count { it.status == ReservationStatus.CONFIRMED },
                departuresCount = 3,
                upcomingCheckIns = reservations.filter { it.status == ReservationStatus.CONFIRMED }
            )
        )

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
