package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.repository.CloudbedsRepository
import com.example.ui.components.ProcessPaymentSheet
import com.example.ui.screens.PmsChatScreen
import com.example.ui.state.ActiveSheet
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ActionSheetsRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `search sheet supports M3 date picker, check-out range, and Pending or No Show filters`() {
        val repo = RecordingCloudbedsRepository()
        val viewModel = PmsChatViewModel(repo, ActionSheetsStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_search_chip").performClick()
        composeTestRule.waitForIdle()

        // Tap Check-in Date Range field to verify M3 DateRangePicker opens
        composeTestRule.onNodeWithTag("search_checkin_date_range_field").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("m3_date_range_picker").assertIsDisplayed()
        composeTestRule.onNodeWithTag("date_range_picker_cancel").performClick()
        composeTestRule.waitForIdle()

        // Pick a quick preset for Check-in
        composeTestRule.onNodeWithTag("search_checkin_preset_tonight").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Expand Check-out Date Range and select a quick preset
        composeTestRule.onNodeWithTag("toggle_checkout_date_range").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("search_checkout_preset_weekend").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Select Pending and then No Show chips
        composeTestRule.onNodeWithTag("search_status_chip_confirmation_pending").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("search_status_chip_no_show").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("execute_search_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val captured = repo.lastSearchFilter
        assertNotNull(captured)
        assertTrue(captured!!.checkInFrom.isNotBlank())
        assertTrue(captured.checkInTo.isNotBlank())
        assertTrue(captured.checkOutFrom.isNotBlank())
        assertTrue(captured.checkOutTo.isNotBlank())
        assertEquals("no_show", captured.status)
    }

    @Test
    fun `payment chip does not silently prefill and allows selecting guest with context banner`() {
        val repo = RecordingCloudbedsRepository()
        val viewModel = PmsChatViewModel(repo, ActionSheetsStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Open payment sheet from quick Payment chip
        composeTestRule.onNodeWithTag("quick_payment_chip").performClick()
        composeTestRule.waitForIdle()

        // No guest should be silently pre-filled and submit must be disabled
        composeTestRule.onNodeWithTag("payment_selected_guest_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("submit_payment_button").performScrollTo().assertIsNotEnabled()

        // Select Elena Vance from recent reservations
        composeTestRule.onNodeWithTag("payment_reservation_option_849201").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Selected guest banner is visible with guest details and balance due
        composeTestRule.onNodeWithTag("payment_selected_guest_banner").assertIsDisplayed()
        composeTestRule.onNode(
            hasText("Elena Vance") and hasAnyAncestor(hasTestTag("payment_selected_guest_banner")),
            useUnmergedTree = true
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText("Balance Due: $420.00").assertIsDisplayed()

        // Submit payment is now enabled and posts to Cloudbeds
        composeTestRule.onNodeWithTag("submit_payment_button").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("submit_payment_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals("849201", repo.lastPaymentReservationId)
        assertEquals(420.0, repo.lastPaymentAmount ?: 0.0, 0.01)
    }

    @Test
    fun `payment sheet supports live search fallback when guest is not in recent list`() {
        val repo = RecordingCloudbedsRepository()
        val viewModel = PmsChatViewModel(repo, ActionSheetsStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_payment_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payment_reservation_search_input").performTextInput("Kato")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_live_search_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payment_reservation_option_990011").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payment_selected_guest_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Kenji Kato").assertIsDisplayed()
        composeTestRule.onNodeWithTag("submit_payment_button").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `guided booking editor fetches room types with retry, accepts phone-only guest, and updates ribbon`() {
        val repo = RecordingCloudbedsRepository(failRoomTypesOnce = true)
        val viewModel = PmsChatViewModel(repo, ActionSheetsStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Create a partial draft so ActiveContextRibbon shows x/3 required
        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Maya",
                guestLastName = "Lin",
                guestPhone = "+15550199"
            )
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Booking Draft (1/3 required)").assertIsDisplayed()

        // Open editor directly while cachedRoomTypes is empty (first fetch fails)
        composeTestRule.onNodeWithTag("active_booking_draft_ribbon").performClick()
        composeTestRule.waitForIdle()
        assertEquals(ActiveSheet.GuidedBookingEditor, viewModel.uiState.value.activeSheet)

        // Contact label states email or phone is required; raw Room Type ID field is NOT shown
        composeTestRule.onNodeWithTag("booking_contact_group_label").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Room Type ID *").assertDoesNotExist()
        composeTestRule.onNodeWithTag("retry_room_types_button").performScrollTo().assertIsDisplayed()

        // Tap Retry -> room types load cleanly
        composeTestRule.onNodeWithTag("retry_room_types_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("booking_stay_preset_weekend").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("sheet_room_type_chip_RT-KING").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Phone-only guest + dates + room type -> Create Booking is enabled
        composeTestRule.onNodeWithTag("sheet_create_booking_button").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("sheet_create_booking_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals("+15550199", repo.lastCreatedDraft?.guestPhone)
        assertEquals("", repo.lastCreatedDraft?.guestEmail)
        assertEquals("RT-KING", repo.lastCreatedDraft?.roomTypeId)
    }

    @Test
    fun `rate plan card Edit Rate opens EditRatePlanSheet and submits rate, minLos, maxLos, and stopSell`() {
        val repo = RecordingCloudbedsRepository()
        val viewModel = PmsChatViewModel(repo, ActionSheetsStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_rate_plans_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_rate_plan_button_RP-BAR").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_rate_plan_context_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_rate_preset_weekend").performScrollTo().performClick()

        composeTestRule.onNodeWithTag("edit_rate_amount_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("edit_rate_amount_input").performTextInput("245.00")
        composeTestRule.onNodeWithTag("edit_rate_min_los_input").performScrollTo().performTextInput("2")
        composeTestRule.onNodeWithTag("edit_rate_max_los_input").performScrollTo().performTextInput("5")
        composeTestRule.onNodeWithTag("edit_rate_stop_sell_on").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("submit_rate_plan_update_button").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("submit_rate_plan_update_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals("RP-BAR", repo.lastUpdatedRateId)
        assertEquals(245.0, repo.lastUpdatedRateAmount ?: 0.0, 0.01)
        assertEquals(2, repo.lastUpdatedMinLos)
        assertEquals(5, repo.lastUpdatedMaxLos)
        assertEquals(true, repo.lastUpdatedStopSell)
    }

    @Test
    fun `rate plan editor sends only entered fields with an inclusive end date`() {
        val repo = RecordingCloudbedsRepository()
        val viewModel = PmsChatViewModel(repo, ActionSheetsStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.openSheet(
            ActiveSheet.EditRatePlan(
                RatePlan(rateId = "RP-BAR", name = "Best Available Rate", baseRate = 189.0, minLos = 2, maxLos = 7)
            )
        )
        composeTestRule.waitForIdle()

        // Nothing is pre-filled, so there is nothing to send yet
        composeTestRule.onNodeWithTag("submit_rate_plan_update_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("edit_rate_preset_tomorrow").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("edit_rate_amount_input").performScrollTo().performTextInput("199")
        composeTestRule.onNodeWithTag("submit_rate_plan_update_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(199.0, repo.lastUpdatedRateAmount ?: 0.0, 0.01)
        assertNull(repo.lastUpdatedMinLos)
        assertNull(repo.lastUpdatedMaxLos)
        assertNull(repo.lastUpdatedStopSell)
        // A one night selection starts and ends on the same date in Cloudbeds
        assertNotNull(repo.lastUpdatedStartDate)
        assertEquals(repo.lastUpdatedStartDate, repo.lastUpdatedEndDate)
    }

    @Test
    fun `switching to a guest with no balance clears the previous guest's amount`() {
        val owing = ReservationSummary(reservationId = "111", guestName = "Ana Ruiz", balanceDue = 420.0)
        val paidUp = ReservationSummary(reservationId = "222", guestName = "Ben Ode", balanceDue = 0.0)

        composeTestRule.setContent {
            BedDeskTheme {
                ProcessPaymentSheet(
                    reservation = null,
                    recentReservations = listOf(owing, paidUp),
                    onDismiss = {},
                    onSubmitPayment = { _, _, _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payment_reservation_option_111").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("payment_amount_input").performScrollTo().assertTextContains("420.00")
        composeTestRule.onNodeWithTag("payment_change_reservation_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("payment_reservation_option_222").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("420.00").assertDoesNotExist()
        composeTestRule.onNodeWithTag("submit_payment_button").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `edit reservation sheet uses StayDateRangeField presets and saves updated dates`() {
        val repo = RecordingCloudbedsRepository()
        val viewModel = PmsChatViewModel(repo, ActionSheetsStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.openSheet(ActiveSheet.EditReservation(repo.recentReservation))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_stay_date_range_field").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_stay_preset_tomorrow").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertNotNull(repo.lastEditedStartDate)
        assertNotNull(repo.lastEditedEndDate)
        assertTrue(repo.lastEditedEndDate!! > repo.lastEditedStartDate!!)
    }

    @Test
    fun `BedDeskAiOrchestrator parsePlanJson extracts minLos maxLos and stopSell`() {
        val orchestrator = BedDeskAiOrchestrator()
        val json = """
            {
              "intent": "UPDATE_RATE_PLAN",
              "assistantMessage": "Updating weekend rate and restrictions.",
              "ratePlan": "RP-BAR",
              "startDate": "2026-05-15",
              "endDate": "2026-05-17",
              "amount": 249.50,
              "minLos": 2,
              "maxLos": 5,
              "stopSell": true
            }
        """.trimIndent()
        val plan = orchestrator.parsePlanJson(json)
        assertEquals(PmsIntent.UPDATE_RATE_PLAN, plan.intent)
        assertEquals("RP-BAR", plan.rateId)
        assertEquals("2026-05-15", plan.rateStartDate)
        assertEquals("2026-05-17", plan.rateEndDate)
        assertEquals(249.50, plan.rateAmount ?: 0.0, 0.001)
        assertEquals(2, plan.minLos)
        assertEquals(5, plan.maxLos)
        assertEquals(true, plan.stopSell)

        val minimalJson = """
            {
              "intent": "UPDATE_RATE_PLAN",
              "assistantMessage": "Updating rate.",
              "ratePlan": "RP-BAR",
              "startDate": "2026-05-15",
              "endDate": "2026-05-17",
              "amount": 199.0
            }
        """.trimIndent()
        val minimalPlan = orchestrator.parsePlanJson(minimalJson)
        assertEquals(null, minimalPlan.minLos)
        assertEquals(null, minimalPlan.maxLos)
        assertEquals(null, minimalPlan.stopSell)
    }
}

private class ActionSheetsStubAiOrchestrator : BedDeskAiOrchestrator() {
    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> = Result.success(
        BedDeskActionPlan(intent = PmsIntent.GENERAL_REPLY, assistantMessage = "Ready.")
    )

    override fun streamConciseReply(prompt: String): Flow<String> = flowOf("Ready.")
}

private class RecordingCloudbedsRepository(
    private var failRoomTypesOnce: Boolean = false
) : CloudbedsRepository() {
    val recentReservation = ReservationSummary(
        reservationId = "849201",
        guestName = "Elena Vance",
        guestFirstName = "Elena",
        guestLastName = "Vance",
        guestEmail = "elena@example.com",
        status = ReservationStatus.CONFIRMED,
        checkInDate = "2026-05-14",
        checkOutDate = "2026-05-16",
        roomTypeName = "Deluxe King",
        totalAmount = 420.0,
        balanceDue = 420.0,
        currency = "USD"
    )

    private val remoteReservation = ReservationSummary(
        reservationId = "990011",
        guestName = "Kenji Kato",
        guestFirstName = "Kenji",
        guestLastName = "Kato",
        guestEmail = "kenji@example.com",
        status = ReservationStatus.CONFIRMED,
        checkInDate = "2026-05-18",
        checkOutDate = "2026-05-20",
        roomTypeName = "Ocean Suite",
        totalAmount = 610.0,
        balanceDue = 310.0,
        currency = "USD"
    )

    var lastSearchFilter: ReservationSearchFilter? = null
    var lastPaymentReservationId: String? = null
    var lastPaymentAmount: Double? = null
    var lastCreatedDraft: BookingDraft? = null
    var lastUpdatedRateId: String? = null
    var lastUpdatedStartDate: String? = null
    var lastUpdatedEndDate: String? = null
    var lastUpdatedRateAmount: Double? = null
    var lastUpdatedMinLos: Int? = null
    var lastUpdatedMaxLos: Int? = null
    var lastUpdatedStopSell: Boolean? = null
    var lastEditedStartDate: String? = null
    var lastEditedEndDate: String? = null

    override fun isApiKeyConfigured(): Boolean = true
    override fun maskedApiKey(): String = "cbat_…test"

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = true,
            maskedApiKey = "cbat_…test",
            property = PropertySummary("PROP-1", "Grand Harbor Hotel", "USD", "$", "UTC"),
            mcpReachable = true,
            mcpStatusMessage = "Connected"
        )

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> =
        Result.success(
            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = 70f,
                occupiedRooms = 14,
                totalRooms = 20,
                availableRooms = 6,
                inHouseCount = 14,
                arrivalsCount = 1,
                departuresCount = 2,
                upcomingCheckIns = listOf(recentReservation)
            )
        )

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        lastSearchFilter = filter
        val all = listOf(recentReservation, remoteReservation)
        val filtered = all.filter { res ->
            (filter.guestName.isBlank() || res.guestName.contains(filter.guestName, ignoreCase = true)) &&
                (filter.reservationId.isBlank() || res.reservationId.contains(filter.reservationId, ignoreCase = true))
        }
        return Result.success(filtered)
    }

    override suspend fun searchReservationsPage(
        filter: ReservationSearchFilter,
        pageNumber: Int,
        pageSize: Int
    ): Result<com.example.data.model.ReservationSearchPage> {
        return searchReservations(filter).map { list ->
            com.example.data.model.ReservationSearchPage(
                reservations = list,
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = list.size,
                totalCount = list.size,
                isLocalFilterFallback = false
            )
        }
    }

    override suspend fun getRoomTypes(startDate: String?, endDate: String?): Result<List<RoomTypeInfo>> {
        if (failRoomTypesOnce) {
            failRoomTypesOnce = false
            return Result.failure(IllegalStateException("Network timeout"))
        }
        return Result.success(
            listOf(
                RoomTypeInfo(
                    roomTypeId = "RT-KING",
                    roomTypeName = "Deluxe King",
                    maxGuests = 2,
                    roomsAvailable = 4,
                    defaultRate = 210.0
                )
            )
        )
    }

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> =
        Result.success(
            listOf(
                RatePlan(
                    rateId = "RP-BAR",
                    name = "Best Available Rate",
                    roomTypeId = "RT-KING",
                    roomTypeName = "Deluxe King",
                    baseRate = 189.0,
                    currency = "USD"
                )
            )
        )

    override suspend fun createReservation(draft: BookingDraft): Result<ReservationSummary> {
        lastCreatedDraft = draft
        return Result.success(
            ReservationSummary(
                reservationId = "RES-NEW",
                guestName = "${draft.guestFirstName} ${draft.guestLastName}".trim(),
                guestFirstName = draft.guestFirstName,
                guestLastName = draft.guestLastName,
                guestPhone = draft.guestPhone,
                checkInDate = draft.checkInDate,
                checkOutDate = draft.checkOutDate,
                roomTypeName = draft.roomTypeName
            )
        )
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
        lastEditedStartDate = startDate
        lastEditedEndDate = endDate
        return Result.success(
            recentReservation.copy(
                checkInDate = startDate ?: recentReservation.checkInDate,
                checkOutDate = endDate ?: recentReservation.checkOutDate
            )
        )
    }

    override suspend fun updateRatePlan(
        rateId: String,
        startDate: String,
        endDate: String,
        rateAmount: Double?,
        minLos: Int?,
        maxLos: Int?,
        stopSell: Boolean?
    ): Result<String> {
        lastUpdatedRateId = rateId
        lastUpdatedStartDate = startDate
        lastUpdatedEndDate = endDate
        lastUpdatedRateAmount = rateAmount
        lastUpdatedMinLos = minLos
        lastUpdatedMaxLos = maxLos
        lastUpdatedStopSell = stopSell
        return Result.success("Updated $rateId")
    }

    override suspend fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ): Result<PaymentReceipt> {
        lastPaymentReservationId = reservationId
        lastPaymentAmount = amount
        return Result.success(
            PaymentReceipt(
                transactionId = "TXN-555",
                reservationId = reservationId,
                amount = amount,
                currency = "USD",
                paymentType = paymentType,
                isDeposit = isDeposit,
                note = description.orEmpty()
            )
        )
    }
}
