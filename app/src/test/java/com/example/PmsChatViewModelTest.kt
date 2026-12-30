package com.example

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
import com.example.ui.state.ActiveSheet
import com.example.ui.state.ChatAttachment
import com.example.ui.state.MessageSender
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PmsChatViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `runGuardedAction blocks concurrent direct actions and resets isProcessing on completion`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val repo = TestCloudbedsRepository(searchGate = gate)
        val vm = PmsChatViewModel(repo, TestAiOrchestrator())
        advanceUntilIdle()

        vm.openSheet(ActiveSheet.SearchReservations)
        vm.searchReservations(ReservationSearchFilter(guestName = "Maria"))

        // Guard should immediately close sheet and set isProcessing = true before coroutine finishes
        assertNull(vm.uiState.value.activeSheet)
        assertTrue(vm.uiState.value.isProcessing)

        // Concurrent direct actions must be dropped while processing
        vm.checkInReservation("RES-101")
        vm.loadRatePlans()
        advanceUntilIdle()

        assertEquals(1, repo.searchCalls)
        assertEquals(0, repo.checkInCalls)
        assertEquals(0, repo.ratePlanCalls)
        assertTrue(vm.uiState.value.isProcessing)

        // Completing the first action resets isProcessing = false
        gate.complete(Unit)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isProcessing)
        assertEquals(1, repo.searchCalls)
    }

    @Test
    fun `checkInReservation and checkOutReservation preserve activeSheet while sheet actions close it`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository()
        val vm = PmsChatViewModel(repo, TestAiOrchestrator())
        advanceUntilIdle()

        vm.openSheet(ActiveSheet.ConnectionStatus)
        vm.checkInReservation("RES-101")
        advanceUntilIdle()
        assertEquals(ActiveSheet.ConnectionStatus, vm.uiState.value.activeSheet)

        vm.checkOutReservation("RES-102")
        advanceUntilIdle()
        assertEquals(ActiveSheet.ConnectionStatus, vm.uiState.value.activeSheet)

        vm.processPayment("RES-101", 50.0, "credit", "Deposit", true)
        advanceUntilIdle()
        assertNull(vm.uiState.value.activeSheet)
    }

    @Test
    fun `check-in and check-out transitions update cache, refresh dashboard, and report success or errors`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository()
        val vm = PmsChatViewModel(repo, TestAiOrchestrator())
        advanceUntilIdle()

        val initialDashboardCalls = repo.dashboardCalls

        // Direct check-in
        vm.checkInReservation("RES-101")
        advanceUntilIdle()

        val checkInMsg = vm.uiState.value.messages.last()
        assertEquals("Checked in reservation #RES-101 (Maria Lopez).", checkInMsg.text)
        assertEquals("Cloudbeds · putReservation", checkInMsg.toolBadge)
        assertTrue(checkInMsg.attachment is ChatAttachment.ReservationDetail)
        assertEquals(
            ReservationStatus.CHECKED_IN,
            vm.uiState.value.recentReservations.first { it.reservationId == "RES-101" }.status
        )
        assertEquals(initialDashboardCalls + 1, repo.dashboardCalls)

        // Direct check-out
        vm.checkOutReservation("RES-102")
        advanceUntilIdle()

        val checkOutMsg = vm.uiState.value.messages.last()
        assertEquals("Checked out reservation #RES-102 (Liam Carter).", checkOutMsg.text)
        assertEquals("Cloudbeds · putReservation", checkOutMsg.toolBadge)
        assertTrue(checkOutMsg.attachment is ChatAttachment.ReservationDetail)
        assertEquals(
            ReservationStatus.CHECKED_OUT,
            vm.uiState.value.recentReservations.first { it.reservationId == "RES-102" }.status
        )
        assertEquals(initialDashboardCalls + 2, repo.dashboardCalls)

        // Failure path preserves distinct error operation labels
        vm.checkInReservation("MISSING-IN")
        advanceUntilIdle()
        val checkInErr = vm.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("putReservation (Check-In) Failed", checkInErr.title)

        vm.checkOutReservation("MISSING-OUT")
        advanceUntilIdle()
        val checkOutErr = vm.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("putReservation (Check-Out) Failed", checkOutErr.title)
    }

    @Test
    fun `VIEW_DASHBOARD matches refreshDashboard property backfill, summary wording, error handling, and awaits completion`() = runTest(testDispatcher) {
        val backfilledProperty = PropertySummary("PROP-99", "Harbor View", "USD", "$", "America/Los_Angeles")
        val dashboardGate = CompletableDeferred<Unit>()
        val repo = TestCloudbedsRepository(
            apiKeyConfigured = false,
            connectionProperty = null,
            cachedPropertyOnDashboard = backfilledProperty,
            dashboardGate = dashboardGate
        )
        val ai = TestAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.VIEW_DASHBOARD,
                assistantMessage = "Loading dashboard."
            )
        )
        val vm = PmsChatViewModel(repo, ai)
        advanceUntilIdle()

        assertNull(vm.uiState.value.connectionStatus.property)
        if (vm.uiState.value.isDashboardExpanded) {
            vm.toggleDashboardExpanded()
        }
        assertFalse(vm.uiState.value.isDashboardExpanded)

        // Trigger VIEW_DASHBOARD through sendUserMessage
        vm.sendUserMessage("show me today's dashboard")
        testDispatcher.scheduler.runCurrent()

        // While suspended on dashboard fetch, sendUserMessage must still be processing
        assertTrue(vm.uiState.value.isProcessing)

        dashboardGate.complete(Unit)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isProcessing)
        assertTrue(vm.uiState.value.isDashboardExpanded)
        assertEquals(backfilledProperty, vm.uiState.value.connectionStatus.property)
        val chatDashboardMsg = vm.uiState.value.messages.last()
        assertEquals("Cloudbeds · Dashboard", chatDashboardMsg.toolBadge)
        assertTrue(chatDashboardMsg.attachment is ChatAttachment.DashboardSummaryCard)

        // Compare wording with direct refreshDashboard(postToChat = true)
        vm.refreshDashboard(postToChat = true)
        advanceUntilIdle()
        val directDashboardMsg = vm.uiState.value.messages.last()
        assertEquals(directDashboardMsg.text, chatDashboardMsg.text)
        assertEquals(directDashboardMsg.toolBadge, chatDashboardMsg.toolBadge)
        assertTrue(chatDashboardMsg.text.contains("with 4 arrivals today."))

        // Verify failure parity and that VIEW_DASHBOARD re-expands dashboard even on failure
        vm.toggleDashboardExpanded()
        assertFalse(vm.uiState.value.isDashboardExpanded)
        repo.failDashboard = true
        vm.sendUserMessage("show me today's dashboard")
        advanceUntilIdle()
        val chatError = vm.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("getDashboard Failed", chatError.title)
        assertEquals("Dashboard unavailable", vm.uiState.value.dashboardError)
        assertTrue(vm.uiState.value.isDashboardExpanded)
    }

    @Test
    fun `ACTION_BOOK slash command shares guided booking setup with startGuidedBooking and runs inside sendUserMessage`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository(apiKeyConfigured = false)
        val vm = PmsChatViewModel(repo, TestAiOrchestrator())
        advanceUntilIdle()

        val selectedPlan = RatePlan(
            rateId = "RP-CORP",
            name = "Corporate Rate",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 175.0,
            currency = "USD"
        )
        vm.selectRatePlan(selectedPlan)

        // Trigger ACTION_BOOK via /book inside sendUserMessage (must not be dropped by isProcessing)
        vm.sendUserMessage("/book")
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isProcessing)
        val slashMsg = vm.uiState.value.messages.last { it.sender == MessageSender.ASSISTANT }
        assertEquals("Command · /book", slashMsg.toolBadge)
        val slashCard = slashMsg.attachment as? ChatAttachment.GuidedBookingCard
        assertNotNull(slashCard)
        assertEquals("RP-CORP", slashCard!!.draft.ratePlanId)
        assertEquals("Corporate Rate", slashCard.draft.ratePlanName)
        assertEquals(1, slashCard.availableRoomTypes.size)
        assertEquals(1, slashCard.availableRatePlans.size)
        assertEquals(1, vm.uiState.value.cachedRoomTypes.size)
        assertEquals(1, vm.uiState.value.cachedRatePlans.size)

        // Clear draft and compare with direct startGuidedBooking()
        vm.clearBookingDraft()
        vm.startGuidedBooking()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isProcessing)
        val directMsg = vm.uiState.value.messages.last { it.sender == MessageSender.ASSISTANT }
        assertEquals("Conversational Booking", directMsg.toolBadge)
        val directCard = directMsg.attachment as? ChatAttachment.GuidedBookingCard
        assertNotNull(directCard)
        assertEquals(slashCard.draft, directCard!!.draft)
        assertEquals(slashCard.availableRoomTypes, directCard.availableRoomTypes)
        assertEquals(slashCard.availableRatePlans, directCard.availableRatePlans)
        assertEquals(slashMsg.text, directMsg.text)
    }
}

private class TestAiOrchestrator(
    private val nextPlan: BedDeskActionPlan = BedDeskActionPlan(
        intent = PmsIntent.GENERAL_REPLY,
        assistantMessage = "Ready."
    )
) : BedDeskAiOrchestrator() {
    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> = Result.success(nextPlan)

    override fun streamConciseReply(prompt: String): Flow<String> = flowOf(nextPlan.assistantMessage)
}

private class TestCloudbedsRepository(
    private val apiKeyConfigured: Boolean = true,
    private val connectionProperty: PropertySummary? = PropertySummary(
        "PROP-1",
        "Grand Harbor Hotel",
        "USD",
        "$",
        "America/Los_Angeles"
    ),
    private val cachedPropertyOnDashboard: PropertySummary? = connectionProperty,
    private val searchGate: CompletableDeferred<Unit>? = null,
    private val dashboardGate: CompletableDeferred<Unit>? = null
) : CloudbedsRepository() {
    var searchCalls = 0
    var checkInCalls = 0
    var checkOutCalls = 0
    var ratePlanCalls = 0
    var dashboardCalls = 0
    var failDashboard = false
    private var resolvedCachedProperty: PropertySummary? = null

    private val reservations = mutableListOf(
        ReservationSummary(
            reservationId = "RES-101",
            guestName = "Maria Lopez",
            guestFirstName = "Maria",
            guestLastName = "Lopez",
            guestEmail = "maria@example.com",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-19",
            roomTypeName = "Deluxe King"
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
            roomTypeName = "Ocean Suite"
        )
    )

    override fun isApiKeyConfigured(): Boolean = apiKeyConfigured
    override fun maskedApiKey(): String = if (apiKeyConfigured) "cbat_…test" else "Not configured"
    override fun getCachedProperty(): PropertySummary? = resolvedCachedProperty

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = apiKeyConfigured,
            maskedApiKey = maskedApiKey(),
            property = connectionProperty,
            mcpReachable = true
        )

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> {
        dashboardCalls++
        dashboardGate?.await()
        resolvedCachedProperty = cachedPropertyOnDashboard
        if (failDashboard) {
            return Result.failure(IllegalStateException("Dashboard unavailable"))
        }
        return Result.success(
            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = 75f,
                occupiedRooms = 15,
                totalRooms = 20,
                availableRooms = 5,
                inHouseCount = 15,
                arrivalsCount = 4,
                departuresCount = 2,
                upcomingCheckIns = reservations.filter { it.status == ReservationStatus.CONFIRMED }
            )
        )
    }

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        searchCalls++
        searchGate?.await()
        return Result.success(reservations.toList())
    }

    override suspend fun checkInReservation(reservationId: String): Result<ReservationSummary> {
        checkInCalls++
        return updateStatus(reservationId, ReservationStatus.CHECKED_IN)
    }

    override suspend fun checkOutReservation(reservationId: String): Result<ReservationSummary> {
        checkOutCalls++
        return updateStatus(reservationId, ReservationStatus.CHECKED_OUT)
    }

    private fun updateStatus(reservationId: String, status: ReservationStatus): Result<ReservationSummary> {
        val idx = reservations.indexOfFirst { it.reservationId == reservationId }
        if (idx < 0) return Result.failure(IllegalArgumentException("Reservation $reservationId not found"))
        val updated = reservations[idx].copy(status = status)
        reservations[idx] = updated
        return Result.success(updated)
    }

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> {
        ratePlanCalls++
        return Result.success(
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
    }

    override suspend fun getRoomTypes(startDate: String?, endDate: String?): Result<List<RoomTypeInfo>> =
        Result.success(
            listOf(
                RoomTypeInfo(
                    roomTypeId = "RT-KING",
                    roomTypeName = "Deluxe King",
                    maxGuests = 2,
                    roomsAvailable = 3,
                    defaultRate = 189.0
                )
            )
        )

    override suspend fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ): Result<PaymentReceipt> = Result.success(
        PaymentReceipt(
            transactionId = "TXN-1",
            reservationId = reservationId,
            amount = amount,
            currency = "USD",
            paymentType = paymentType,
            isDeposit = isDeposit,
            note = description.orEmpty(),
            statusMessage = "Posted"
        )
    )
}
