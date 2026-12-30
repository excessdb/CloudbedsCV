package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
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
import com.example.data.model.McpToolInfo
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.repository.CloudbedsRepository
import com.example.ui.components.AdminSettingsSheet
import com.example.ui.components.EditReservationSheet
import com.example.ui.components.GuidedBookingEditorSheet
import com.example.ui.components.ProcessPaymentSheet
import com.example.ui.components.SearchReservationsSheet
import com.example.ui.screens.PmsChatScreen
import com.example.ui.state.ActiveSheet
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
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
class ErrorRecoveryRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `edit reservation sheet stays open on failure preserves edits and succeeds on retry`() {
        val fakeRepo = RecoverableFakeRepository().apply {
            failNextUpdateReservation = "Cloudbeds timed out while updating check-out dates."
        }
        val viewModel = PmsChatViewModel(fakeRepo, RecoverableFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.openSheet(ActiveSheet.EditReservation(fakeRepo.reservations.first()))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_notes_input").performScrollTo().performTextInput("Late arrival requested")
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Sheet remains open with inline error banner and preserved notes
        assertTrue(viewModel.uiState.value.activeSheet is ActiveSheet.EditReservation)
        composeTestRule.onNodeWithTag("sheet_inline_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("sheet_technical_details_toggle").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Cloudbeds timed out while updating check-out dates.", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("sheet_error_retry_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sheet_error_connection_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_notes_input").performScrollTo()
            .assertTextContains("Late arrival requested")

        // Retry after backend recovers closes sheet and appends updated card
        fakeRepo.failNextUpdateReservation = null
        composeTestRule.onNodeWithTag("sheet_error_retry_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertNull(viewModel.uiState.value.activeSheet)
        composeTestRule.onNodeWithText("Updated reservation #RES-101 in Cloudbeds.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `process payment sheet stays open on failure preserves fields and prevents double submission`() {
        val gate = CompletableDeferred<Unit>()
        val fakeRepo = RecoverableFakeRepository().apply {
            failNextPayment = "Payment gateway declined timeout."
            paymentGate = gate
        }
        val viewModel = PmsChatViewModel(fakeRepo, RecoverableFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.openSheet(ActiveSheet.ProcessPayment(fakeRepo.reservations.first()))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payment_note_input").performScrollTo().performTextInput("Front desk terminal #2")
        composeTestRule.onNodeWithTag("submit_payment_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // While request is in flight, button is disabled to prevent double charges
        composeTestRule.onNodeWithTag("submit_payment_button").assertIsNotEnabled()
        assertEquals(1, fakeRepo.paymentAttempts)

        // Release gate -> failure keeps sheet open with inline error and preserved note
        gate.complete(Unit)
        composeTestRule.waitForIdle()

        assertTrue(viewModel.uiState.value.activeSheet is ActiveSheet.ProcessPayment)
        composeTestRule.onNodeWithTag("sheet_inline_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("payment_note_input").performScrollTo()
            .assertTextContains("Front desk terminal #2")

        // Retry after recovery closes sheet and posts receipt
        fakeRepo.failNextPayment = null
        fakeRepo.paymentGate = null
        composeTestRule.onNodeWithTag("sheet_error_retry_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertNull(viewModel.uiState.value.activeSheet)
        composeTestRule.onNodeWithTag("payment_receipt_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `search reservations sheet stays open on failure preserves query and succeeds on retry`() {
        val fakeRepo = RecoverableFakeRepository().apply {
            failNextSearch = "Search service temporarily unavailable."
        }
        val viewModel = PmsChatViewModel(fakeRepo, RecoverableFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_search_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_guest_name_input").performTextInput("Lopez")
        composeTestRule.onNodeWithTag("execute_search_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(ActiveSheet.SearchReservations, viewModel.uiState.value.activeSheet)
        composeTestRule.onNodeWithTag("sheet_inline_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("search_guest_name_input").performScrollTo().assertTextContains("Lopez")

        fakeRepo.failNextSearch = null
        composeTestRule.onNodeWithTag("sheet_error_retry_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertNull(viewModel.uiState.value.activeSheet)
        composeTestRule.onNodeWithTag("reservation_card_RES-101").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `guided booking editor sheet stays open on failure preserves draft and succeeds on retry`() {
        val fakeRepo = RecoverableFakeRepository().apply {
            failNextCreateReservation = "Room inventory lock expired."
        }
        val viewModel = PmsChatViewModel(fakeRepo, RecoverableFakeAiOrchestrator())
        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Elena",
                guestLastName = "Vance",
                guestEmail = "elena@example.com",
                checkInDate = "2026-12-29",
                checkOutDate = "2027-01-02",
                roomTypeId = "RT-KING",
                roomTypeName = "Deluxe King"
            )
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.openSheet(ActiveSheet.GuidedBookingEditor)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("sheet_create_booking_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(ActiveSheet.GuidedBookingEditor, viewModel.uiState.value.activeSheet)
        composeTestRule.onNodeWithTag("sheet_inline_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("booking_first_name_input").performScrollTo().assertTextContains("Elena")

        fakeRepo.failNextCreateReservation = null
        composeTestRule.onNodeWithTag("sheet_error_retry_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertNull(viewModel.uiState.value.activeSheet)
        composeTestRule.onNodeWithTag("reservation_card_RES-999").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `rememberSaveable preserves form inputs across configuration restoration in action and admin sheets`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        val sampleReservation = RecoverableFakeRepository().reservations.first()

        restorationTester.setContent {
            BedDeskTheme {
                EditReservationSheet(
                    reservation = sampleReservation,
                    onDismiss = {},
                    onSave = { _, _, _, _, _, _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_first_name_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("edit_first_name_input").performTextInput("Elena")
        composeTestRule.onNodeWithTag("edit_notes_input").performScrollTo().performTextInput("Upper floor")
        composeTestRule.waitForIdle()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_first_name_input").performScrollTo().assertTextContains("Elena")
        composeTestRule.onNodeWithTag("edit_notes_input").performScrollTo().assertTextContains("Upper floor")
    }

    @Test
    fun `rememberSaveable preserves admin settings unsaved inputs across configuration restoration`() {
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            BedDeskTheme {
                AdminSettingsSheet(
                    settings = AdminAutomationSettings(),
                    onDismiss = {},
                    onUpdateSettings = {},
                    onResetDefaults = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_knowledge_input").performScrollTo().performTextInput("Pool open 7am-10pm")
        composeTestRule.waitForIdle()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_knowledge_input").performScrollTo().assertTextContains("Pool open 7am-10pm")
    }

    @Test
    fun `chat error notice renders retry edit draft and check connection actions and recovers`() {
        val fakeRepo = RecoverableFakeRepository().apply {
            failNextCreateReservation = "Cloudbeds API 502 Bad Gateway"
        }
        val viewModel = PmsChatViewModel(fakeRepo, RecoverableFakeAiOrchestrator())
        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Devon",
                guestLastName = "Brooks",
                guestEmail = "devon@example.com",
                checkInDate = "2026-11-22",
                checkOutDate = "2026-11-25",
                roomTypeId = "RT-KING",
                roomTypeName = "Deluxe King"
            )
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Submit directly from chat (no sheet open) -> produces recoverable ErrorNotice in chat
        viewModel.submitBookingDraft()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("error_info_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("error_card_retry_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("error_card_edit_draft_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("error_card_connection_button").performScrollTo().assertIsDisplayed()

        // Retrying a write only asks for confirmation
        fakeRepo.failNextCreateReservation = null
        composeTestRule.onNodeWithTag("error_card_retry_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, fakeRepo.createAttempts)

        composeTestRule.onNodeWithTag("pending_action_confirm_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(2, fakeRepo.createAttempts)
        composeTestRule.onNodeWithTag("reservation_card_RES-999").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `connection status sheet surfaces sync error banner and recovers on retry sync`() {
        val fakeRepo = RecoverableFakeRepository().apply {
            failNextConnectionRefresh = "MCP endpoint unreachable (503)"
        }
        val viewModel = PmsChatViewModel(fakeRepo, RecoverableFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.openSheet(ActiveSheet.ConnectionStatus)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("connection_sync_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "Could not check the property connection. Check your internet connection and try again.",
            substring = true
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag("connection_retry_sync_button").assertIsDisplayed()

        // Retry Sync clears error once connection succeeds
        fakeRepo.failNextConnectionRefresh = null
        composeTestRule.onNodeWithTag("connection_retry_sync_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertNull(viewModel.uiState.value.connectionRefreshError)
        composeTestRule.onNodeWithTag("connection_technical_details_toggle").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Connected (2 MCP tools discovered)", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `mid-stream ai exception attaches recoverable error notice that succeeds on retry`() {
        val fakeRepo = RecoverableFakeRepository()
        val fakeAi = RecoverableFakeAiOrchestrator(
            failNextStream = "Network dropped mid-stream"
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("What is our pet policy?")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("error_info_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Reply interrupted").assertIsDisplayed()
        composeTestRule.onNodeWithTag("technical_details_toggle").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Network dropped mid-stream", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("error_card_retry_button").performScrollTo().assertIsDisplayed()

        // Retry stream recovers and renders completed reply
        fakeAi.failNextStream = null
        composeTestRule.onNodeWithTag("error_card_retry_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Pets up to 25 lbs are welcome for $35/night.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `failed room type and rate lookups emit recoverable warning notice with retry`() {
        val fakeRepo = RecoverableFakeRepository().apply {
            failNextRoomTypes = "Room types endpoint timed out"
            failNextRatePlans = "Rate plans endpoint 500"
        }
        val viewModel = PmsChatViewModel(fakeRepo, RecoverableFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_new_booking_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("error_info_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Rooms or rates not loaded").assertIsDisplayed()
        composeTestRule.onNodeWithTag("technical_details_toggle").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Room types endpoint timed out", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("error_card_retry_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("error_card_edit_draft_button").performScrollTo().assertIsDisplayed()

        // Retry catalog lookup succeeds
        fakeRepo.failNextRoomTypes = null
        fakeRepo.failNextRatePlans = null
        composeTestRule.onNodeWithTag("error_card_retry_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Loaded 1 room type(s) and 1 rate plan(s) from Cloudbeds.")
            .performScrollTo()
            .assertIsDisplayed()
        assertNotNull(viewModel.uiState.value.cachedRoomTypes.firstOrNull())
    }
}

private class RecoverableFakeAiOrchestrator(
    var failNextStream: String? = null
) : BedDeskAiOrchestrator() {
    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> = Result.success(
        BedDeskActionPlan(
            intent = PmsIntent.GENERAL_REPLY,
            assistantMessage = "Checking policy…"
        )
    )

    override fun streamConciseReply(prompt: String): Flow<String> {
        val err = failNextStream
        return if (err != null) {
            flow {
                emit("Pets up to 25 lbs")
                throw IllegalStateException(err)
            }
        } else {
            flowOf("Pets up to 25 lbs are welcome for $35/night.")
        }
    }
}

private class RecoverableFakeRepository : CloudbedsRepository() {
    var failNextConnectionRefresh: String? = null
    var failNextSearch: String? = null
    var failNextUpdateReservation: String? = null
    var failNextCreateReservation: String? = null
    var failNextPayment: String? = null
    var failNextRoomTypes: String? = null
    var failNextRatePlans: String? = null
    var paymentGate: CompletableDeferred<Unit>? = null
    var paymentAttempts: Int = 0
    var createAttempts: Int = 0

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
        )
    )

    private val ratePlans = listOf(
        RatePlan(
            rateId = "RP-BAR",
            name = "Best Available Rate",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 189.0,
            currency = "USD"
        )
    )

    private val roomTypes = listOf(
        RoomTypeInfo(
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            maxGuests = 2,
            roomsAvailable = 5,
            defaultRate = 189.0
        )
    )

    override fun isApiKeyConfigured(): Boolean = true
    override fun maskedApiKey(): String = "cbat_…hdFH"

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus {
        failNextConnectionRefresh?.let { throw IllegalStateException(it) }
        return CloudbedsConnectionStatus(
            apiKeyConfigured = true,
            maskedApiKey = "cbat_…hdFH",
            property = PropertySummary("PROP-1", "Grand Harbor Hotel", "USD", "$", "America/Los_Angeles"),
            mcpReachable = true,
            mcpStatusMessage = "Connected (2 MCP tools discovered)",
            mcpTools = listOf(McpToolInfo("search_docs", "Search Cloudbeds docs"))
        )
    }

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> =
        Result.success(
            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = 75f,
                occupiedRooms = 15,
                totalRooms = 20,
                availableRooms = 5,
                inHouseCount = 15,
                arrivalsCount = 1,
                departuresCount = 2,
                upcomingCheckIns = reservations
            )
        )

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        return searchReservationsPage(filter, pageNumber = 1).map { it.reservations }
    }

    override suspend fun searchReservationsPage(
        filter: ReservationSearchFilter,
        pageNumber: Int,
        pageSize: Int
    ): Result<ReservationSearchPage> {
        failNextSearch?.let { return Result.failure(IllegalStateException(it)) }
        val filtered = reservations.filter { res ->
            filter.guestName.isBlank() || res.guestName.contains(filter.guestName, ignoreCase = true)
        }
        return Result.success(
            ReservationSearchPage(
                reservations = filtered,
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = filtered.size,
                totalCount = filtered.size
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
        failNextUpdateReservation?.let { return Result.failure(IllegalStateException(it)) }
        val idx = reservations.indexOfFirst { it.reservationId == reservationId }
        if (idx < 0) return Result.failure(IllegalArgumentException("Not found"))
        val updated = reservations[idx].copy(
            guestFirstName = guestFirstName ?: reservations[idx].guestFirstName,
            guestLastName = guestLastName ?: reservations[idx].guestLastName,
            notes = notes ?: reservations[idx].notes
        )
        reservations[idx] = updated
        return Result.success(updated)
    }

    override suspend fun createReservation(draft: BookingDraft): Result<ReservationSummary> {
        createAttempts += 1
        failNextCreateReservation?.let { return Result.failure(IllegalStateException(it)) }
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
    ): Result<PaymentReceipt> {
        paymentAttempts += 1
        paymentGate?.await()
        failNextPayment?.let { return Result.failure(IllegalStateException(it)) }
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

    override suspend fun getRoomTypes(startDate: String?, endDate: String?): Result<List<RoomTypeInfo>> {
        failNextRoomTypes?.let { return Result.failure(IllegalStateException(it)) }
        return Result.success(roomTypes)
    }

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> {
        failNextRatePlans?.let { return Result.failure(IllegalStateException(it)) }
        return Result.success(ratePlans)
    }
}
