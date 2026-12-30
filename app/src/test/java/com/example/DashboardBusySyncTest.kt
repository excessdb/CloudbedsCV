package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.example.ui.components.EditReservationSheet
import com.example.ui.components.GuidedBookingEditorSheet
import com.example.ui.components.ProcessPaymentSheet
import com.example.ui.components.SearchReservationsSheet
import com.example.ui.screens.PmsChatScreen
import com.example.ui.state.ChatAttachment
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class DashboardBusySyncTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `dashboard displays loading skeleton while summary is loading and swaps to live metrics`() {
        val dashboardGate = CompletableDeferred<Unit>()
        val fakeRepo = ControllableFakeRepository(dashboardGate = dashboardGate)
        val viewModel = PmsChatViewModel(fakeRepo, DashboardBusyStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Expand dashboard (collapsed by default) and verify skeleton is visible before live metrics arrive
        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_loading_skeleton").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_skeleton_ring").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_skeleton_kpi_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_skeleton_kpi_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_skeleton_kpi_2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_skeleton_arrival_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_skeleton_arrival_1").assertIsDisplayed()

        // Release dashboard load and verify live metrics replace skeleton
        dashboardGate.complete(Unit)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("occupancy_ring_gauge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("75%").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("dashboard_loading_skeleton").fetchSemanticsNodes().size)
    }

    @Test
    fun `tapping check-in disables conflicting controls and shows inline spinner until completion`() {
        val checkInGate = CompletableDeferred<Unit>()
        val fakeRepo = ControllableFakeRepository(checkInGate = checkInGate)
        val viewModel = PmsChatViewModel(fakeRepo, DashboardBusyStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Load reservation card into chat stream
        viewModel.searchReservations(ReservationSearchFilter(guestName = "Elena"))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("checkin_button_RES-101").performScrollTo().assertIsEnabled()

        // Tap Check In -> confirm in dialog -> request suspends on checkInGate
        composeTestRule.onNodeWithTag("checkin_button_RES-101").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        composeTestRule.waitForIdle()

        // Active reservation shows inline spinner + busy label and is disabled
        assertTrue(viewModel.uiState.value.isProcessing)
        assertTrue("RES-101" in viewModel.uiState.value.pendingReservationIds)
        composeTestRule.onNodeWithTag("reservation_action_progress_RES-101").performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Checking in…").onFirst().assertIsDisplayed()
        composeTestRule.onNodeWithTag("checkin_button_RES-101").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("edit_res_button_RES-101").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("pay_res_button_RES-101").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("refine_search_button").assertIsNotEnabled()

        // Quick-action chips and top bar controls are disabled while processing
        composeTestRule.onNodeWithTag("quick_search_chip").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("quick_new_booking_chip").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("quick_rate_plans_chip").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("quick_payment_chip").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("connection_status_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("topbar_admin_settings_button").assertIsNotEnabled()

        // Complete check-in and verify controls re-enable
        checkInGate.complete(Unit)
        composeTestRule.waitForIdle()

        assertEquals(false, viewModel.uiState.value.isProcessing)
        assertTrue(viewModel.uiState.value.pendingReservationIds.isEmpty())
        composeTestRule.onNodeWithTag("quick_search_chip").assertIsEnabled()
        composeTestRule.onNodeWithTag("topbar_admin_settings_button").assertIsEnabled()
    }

    @Test
    fun `dashboard row shows check-in progress and disables its pay button`() {
        val checkInGate = CompletableDeferred<Unit>()
        val viewModel = PmsChatViewModel(
            ControllableFakeRepository(checkInGate = checkInGate),
            DashboardBusyStubAiOrchestrator()
        )
        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_checkin_btn_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_checkin_progress_RES-101", useUnmergedTree = true)
            .assertExists()
        composeTestRule.onNodeWithTag("dashboard_checkin_btn_RES-101").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("dashboard_pay_btn_RES-101").assertIsNotEnabled()

        checkInGate.complete(Unit)
        composeTestRule.waitForIdle()

        val spinners = composeTestRule
            .onAllNodesWithTag("dashboard_checkin_progress_RES-101", useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertEquals(0, spinners.size)
    }

    @Test
    fun `payment in progress on a confirmed booking is not labelled as a check-in`() {
        val paymentGate = CompletableDeferred<Unit>()
        val viewModel = PmsChatViewModel(
            ControllableFakeRepository(paymentGate = paymentGate),
            DashboardBusyStubAiOrchestrator()
        )
        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()
        viewModel.searchReservations(ReservationSearchFilter(guestName = "Elena"))
        composeTestRule.waitForIdle()

        viewModel.processPayment("RES-101", 140.0, "cash", null, false)
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithText("Updating…").onFirst().performScrollTo().assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("Checking in…").fetchSemanticsNodes().size)

        paymentGate.complete(Unit)
        composeTestRule.waitForIdle()
        assertTrue(viewModel.uiState.value.pendingReservationIds.isEmpty())
    }

    @Test
    fun `check-in, edit, payment, and check-out sync earlier ReservationsList and ReservationDetail cards in place`() {
        val fakeRepo = ControllableFakeRepository()
        val viewModel = PmsChatViewModel(fakeRepo, DashboardBusyStubAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // 1. Search populates an earlier ReservationsList card with CONFIRMED status and $140.00 balance
        viewModel.searchReservations(ReservationSearchFilter(guestName = "Elena"))
        composeTestRule.waitForIdle()

        // 2. Check in RES-101 -> earlier ReservationsList card updates to CHECKED_IN and new ReservationDetail is appended
        viewModel.checkInReservation("RES-101")
        composeTestRule.waitForIdle()

        val afterCheckInLists = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationsList }
        assertEquals(
            ReservationStatus.CHECKED_IN,
            afterCheckInLists.first().reservations.first { it.reservationId == "RES-101" }.status
        )
        // Older card now shows Check Out instead of Check In
        assertEquals(0, composeTestRule.onAllNodesWithTag("checkin_button_RES-101").fetchSemanticsNodes().size)
        assertTrue(composeTestRule.onAllNodesWithTag("checkout_button_RES-101").fetchSemanticsNodes().isNotEmpty())

        // 3. Edit RES-101 -> earlier ReservationsList and ReservationDetail cards both reflect updated email
        viewModel.editReservation(
            reservationId = "RES-101",
            status = null,
            guestFirstName = null,
            guestLastName = null,
            guestEmail = "elena.updated@example.com",
            guestPhone = null,
            startDate = null,
            endDate = null,
            notes = "VIP arrival"
        )
        composeTestRule.waitForIdle()

        val afterEditDetails = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationDetail }
            .filter { it.reservation.reservationId == "RES-101" }
        assertTrue(afterEditDetails.size >= 2)
        assertTrue(afterEditDetails.all { it.reservation.guestEmail == "elena.updated@example.com" })
        assertEquals(
            "elena.updated@example.com",
            viewModel.uiState.value.messages
                .mapNotNull { it.attachment as? ChatAttachment.ReservationsList }
                .first().reservations.first { it.reservationId == "RES-101" }.guestEmail
        )

        // 4. Process payment of $140.00 -> earlier ReservationsList and ReservationDetail cards reflect $0.00 balance
        viewModel.processPayment(
            reservationId = "RES-101",
            amount = 140.0,
            paymentType = "visa",
            description = "Settled at desk",
            isDeposit = false
        )
        composeTestRule.waitForIdle()

        val afterPaymentListRes = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationsList }
            .first().reservations.first { it.reservationId == "RES-101" }
        assertEquals(0.0, afterPaymentListRes.balanceDue, 0.01)
        val afterPaymentDetails = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationDetail }
            .filter { it.reservation.reservationId == "RES-101" }
        assertTrue(afterPaymentDetails.all { it.reservation.balanceDue == 0.0 })

        // 5. Check out RES-101 -> all earlier cards update to CHECKED_OUT
        viewModel.checkOutReservation("RES-101")
        composeTestRule.waitForIdle()

        val afterCheckOutListRes = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationsList }
            .first().reservations.first { it.reservationId == "RES-101" }
        assertEquals(ReservationStatus.CHECKED_OUT, afterCheckOutListRes.status)
        val afterCheckOutDetails = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationDetail }
            .filter { it.reservation.reservationId == "RES-101" }
        assertTrue(afterCheckOutDetails.all { it.reservation.status == ReservationStatus.CHECKED_OUT })
    }

    @Test
    fun `modal sheets disable primary submit buttons with busy labels when isProcessing is true`() {
        val sampleReservation = ReservationSummary(
            reservationId = "RES-101",
            guestName = "Elena Rostova",
            guestFirstName = "Elena",
            guestLastName = "Rostova",
            guestEmail = "elena@example.com",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-12-29",
            checkOutDate = "2026-12-31",
            roomTypeName = "Deluxe King",
            totalAmount = 640.0,
            balanceDue = 140.0,
            currency = "USD"
        )
        val readyDraft = BookingDraft(
            guestFirstName = "Elena",
            guestLastName = "Rostova",
            guestEmail = "elena@example.com",
            checkInDate = "2026-12-29",
            checkOutDate = "2026-12-31",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King"
        )

        var activeSheetIndex by mutableIntStateOf(0)
        composeTestRule.setContent {
            BedDeskTheme {
                when (activeSheetIndex) {
                    0 -> SearchReservationsSheet(
                        isProcessing = true,
                        onDismiss = {},
                        onSearch = {}
                    )
                    1 -> EditReservationSheet(
                        reservation = sampleReservation,
                        isProcessing = true,
                        onDismiss = {},
                        onSave = { _, _, _, _, _, _, _, _ -> }
                    )
                    2 -> ProcessPaymentSheet(
                        reservation = sampleReservation,
                        isProcessing = true,
                        onDismiss = {},
                        onSubmitPayment = { _, _, _, _, _ -> }
                    )
                    else -> GuidedBookingEditorSheet(
                        initialDraft = readyDraft,
                        roomTypes = emptyList(),
                        ratePlans = emptyList(),
                        isProcessing = true,
                        onDismiss = {},
                        onSaveDraft = {},
                        onSubmitBooking = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("execute_search_button").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Searching…").assertIsDisplayed()

        // Verify EditReservationSheet
        activeSheetIndex = 1
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("save_reservation_edit_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithText("Saving…").assertIsDisplayed()

        // Verify ProcessPaymentSheet
        activeSheetIndex = 2
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("submit_payment_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithText("Processing…").assertIsDisplayed()

        // Verify GuidedBookingEditorSheet
        activeSheetIndex = 3
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sheet_create_booking_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithText("Booking…").assertIsDisplayed()
    }
}

private class DashboardBusyStubAiOrchestrator : BedDeskAiOrchestrator() {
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

private class ControllableFakeRepository(
    private val dashboardGate: CompletableDeferred<Unit>? = null,
    private val checkInGate: CompletableDeferred<Unit>? = null,
    private val paymentGate: CompletableDeferred<Unit>? = null
) : CloudbedsRepository() {

    val reservations = mutableListOf(
        ReservationSummary(
            reservationId = "RES-101",
            guestName = "Elena Rostova",
            guestFirstName = "Elena",
            guestLastName = "Rostova",
            guestEmail = "elena@example.com",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-12-29",
            checkOutDate = "2026-12-31",
            roomTypeName = "Deluxe King",
            ratePlanName = "Best Available Rate",
            totalAmount = 640.0,
            paidAmount = 500.0,
            balanceDue = 140.0,
            currency = "USD"
        )
    )

    override fun isApiKeyConfigured(): Boolean = true
    override fun maskedApiKey(): String = "cbat_…hdFH"

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = true,
            maskedApiKey = "cbat_…hdFH",
            property = PropertySummary("PROP-1", "Grand Harbor Hotel", "USD", "$", "America/Los_Angeles"),
            mcpReachable = true,
            mcpStatusMessage = "Connected"
        )

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> {
        dashboardGate?.await()
        return Result.success(
            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = 75f,
                occupiedRooms = 15,
                totalRooms = 20,
                availableRooms = 5,
                inHouseCount = 15,
                arrivalsCount = reservations.count { it.status == ReservationStatus.CONFIRMED },
                departuresCount = 2,
                upcomingCheckIns = reservations.filter { it.status == ReservationStatus.CONFIRMED }
            )
        )
    }

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        val filtered = reservations.filter { res ->
            filter.guestName.isBlank() || res.guestName.contains(filter.guestName, ignoreCase = true)
        }
        return Result.success(filtered)
    }

    override suspend fun searchReservationsPage(
        filter: ReservationSearchFilter,
        pageNumber: Int,
        pageSize: Int
    ): Result<com.example.data.model.ReservationSearchPage> {
        val filtered = reservations.filter { res ->
            filter.guestName.isBlank() || res.guestName.contains(filter.guestName, ignoreCase = true)
        }
        return Result.success(
            com.example.data.model.ReservationSearchPage(
                reservations = filtered,
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = filtered.size,
                totalCount = filtered.size
            )
        )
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
        if (status == "checked_in") {
            checkInGate?.await()
        }
        val index = reservations.indexOfFirst { it.reservationId == reservationId }
        if (index < 0) return Result.failure(IllegalArgumentException("Not found"))
        val existing = reservations[index]
        val updated = existing.copy(
            status = status?.let { ReservationStatus.fromApi(it) } ?: existing.status,
            guestFirstName = guestFirstName ?: existing.guestFirstName,
            guestLastName = guestLastName ?: existing.guestLastName,
            guestEmail = guestEmail ?: existing.guestEmail,
            guestPhone = guestPhone ?: existing.guestPhone,
            checkInDate = startDate ?: existing.checkInDate,
            checkOutDate = endDate ?: existing.checkOutDate,
            notes = notes ?: existing.notes
        )
        reservations[index] = updated
        return Result.success(updated)
    }

    override suspend fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ): Result<PaymentReceipt> {
        paymentGate?.await()
        val index = reservations.indexOfFirst { it.reservationId == reservationId }
        if (index >= 0) {
            val existing = reservations[index]
            reservations[index] = existing.copy(
                paidAmount = existing.paidAmount + amount,
                balanceDue = (existing.balanceDue - amount).coerceAtLeast(0.0)
            )
        }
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

    override suspend fun getRoomTypes(startDate: String?, endDate: String?): Result<List<RoomTypeInfo>> =
        Result.success(emptyList())

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> =
        Result.success(emptyList())
}
