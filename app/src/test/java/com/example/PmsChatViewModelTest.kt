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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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

@OptIn(ExperimentalCoroutinesApi::class)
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
    fun `launchProcessingAction runs synchronous pre-launch steps and guards concurrent actions`() = runTest(testDispatcher) {
        val searchGate = CompletableDeferred<Result<List<ReservationSummary>>>()
        val repo = TestCloudbedsRepository(
            apiKeyConfigured = false,
            searchHandler = { searchGate.await() }
        )
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        viewModel.openSheet(ActiveSheet.SearchReservations)
        assertEquals(ActiveSheet.SearchReservations, viewModel.uiState.value.activeSheet)

        val filter = ReservationSearchFilter(guestName = "Lopez")
        viewModel.searchReservations(filter)

        // Synchronous pre-launch steps execute before coroutine body runs
        assertNull(viewModel.uiState.value.activeSheet)
        assertEquals(MessageSender.USER, viewModel.uiState.value.messages.last().sender)
        assertEquals("Search reservations (${filter.describe()})", viewModel.uiState.value.messages.last().text)

        // Start coroutine so isProcessing becomes true and suspends on searchGate
        runCurrent()
        assertTrue(viewModel.uiState.value.isProcessing)

        // Overlapping direct actions must be ignored while isProcessing is true
        viewModel.openSheet(ActiveSheet.ConnectionStatus)
        viewModel.loadRatePlans()
        viewModel.checkInReservation("RES-101")
        viewModel.checkOutReservation("RES-102")
        viewModel.editReservation("RES-101", "confirmed", null, null, null, null, null, null, "VIP")
        viewModel.processPayment("RES-101", 50.0, "credit", null, false)
        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Alex",
                guestLastName = "Rivera",
                guestEmail = "alex@example.com",
                checkInDate = "2026-11-22",
                checkOutDate = "2026-11-24",
                roomTypeId = "RT-KING",
                roomTypeName = "Deluxe King"
            )
        )
        viewModel.submitBookingDraft()
        runCurrent()

        assertEquals(ActiveSheet.ConnectionStatus, viewModel.uiState.value.activeSheet)
        assertEquals(0, repo.ratePlansCalls)
        assertEquals(0, repo.checkInCalls)
        assertEquals(0, repo.checkOutCalls)
        assertEquals(0, repo.updateReservationCalls)
        assertEquals(0, repo.processPaymentCalls)
        assertEquals(0, repo.createReservationCalls)

        // Complete search and verify isProcessing resets to false
        searchGate.complete(Result.success(listOf(repo.confirmedReservation)))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        val lastMessage = viewModel.uiState.value.messages.last()
        assertEquals("Cloudbeds · getReservations", lastMessage.toolBadge)
        assertTrue(lastMessage.attachment is ChatAttachment.ReservationsList)
    }

    @Test
    fun `launchProcessingAction resets isProcessing on API failure and cancellation`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository(
            apiKeyConfigured = false,
            searchHandler = { Result.failure(IllegalStateException("Search timed out")) },
            processPaymentHandler = { throw CancellationException("Cancelled mid-flight") }
        )
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        viewModel.searchReservations(ReservationSearchFilter(guestName = "Lopez"))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        val errorAttachment = viewModel.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("getReservations Failed", errorAttachment.title)
        assertEquals("Search timed out", errorAttachment.message)

        // CancellationException inside block still resets isProcessing in finally
        viewModel.processPayment("RES-101", 100.0, "credit", "Deposit", true)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
    }

    @Test
    fun `checkInReservation and checkOutReservation share status transition success and error behavior`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository(apiKeyConfigured = false)
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        viewModel.checkInReservation("RES-101")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertEquals(1, repo.checkInCalls)
        assertEquals(1, repo.dashboardCalls)
        assertTrue(viewModel.uiState.value.recentReservations.any {
            it.reservationId == "RES-101" && it.status == ReservationStatus.CHECKED_IN
        })
        val checkInMsg = viewModel.uiState.value.messages.last()
        assertEquals("Checked in reservation #RES-101 (Maria Lopez).", checkInMsg.text)
        assertEquals("Cloudbeds · putReservation", checkInMsg.toolBadge)
        assertTrue(checkInMsg.attachment is ChatAttachment.ReservationDetail)

        viewModel.checkOutReservation("RES-102")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertEquals(1, repo.checkOutCalls)
        assertEquals(2, repo.dashboardCalls)
        assertTrue(viewModel.uiState.value.recentReservations.any {
            it.reservationId == "RES-102" && it.status == ReservationStatus.CHECKED_OUT
        })
        val checkOutMsg = viewModel.uiState.value.messages.last()
        assertEquals("Checked out reservation #RES-102 (Liam Carter).", checkOutMsg.text)
        assertEquals("Cloudbeds · putReservation", checkOutMsg.toolBadge)
        assertTrue(checkOutMsg.attachment is ChatAttachment.ReservationDetail)

        // Verify error labels for both transitions
        repo.failCheckIn = true
        viewModel.checkInReservation("RES-101")
        advanceUntilIdle()
        val checkInErr = viewModel.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("putReservation (Check-In) Failed", checkInErr.title)

        repo.failCheckOut = true
        viewModel.checkOutReservation("RES-102")
        advanceUntilIdle()
        val checkOutErr = viewModel.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("putReservation (Check-Out) Failed", checkOutErr.title)
    }

    @Test
    fun `startGuidedBooking preserves synchronous state updates and delegates catalog loading`() = runTest(testDispatcher) {
        val roomTypesGate = CompletableDeferred<Result<List<RoomTypeInfo>>>()
        val repo = TestCloudbedsRepository(
            apiKeyConfigured = false,
            roomTypesHandler = { start, end ->
                lastRoomTypesDates = start to end
                roomTypesGate.await()
            }
        )
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        viewModel.selectRatePlan(repo.defaultRatePlan)
        viewModel.openSheet(ActiveSheet.SearchReservations)

        viewModel.startGuidedBooking()

        // Synchronous updates before coroutine execution
        assertNull(viewModel.uiState.value.activeSheet)
        assertTrue(viewModel.uiState.value.isProcessing)
        assertNotNull(viewModel.uiState.value.activeBookingDraft)
        assertEquals("RP-BAR", viewModel.uiState.value.activeBookingDraft?.ratePlanId)
        assertEquals("New booking", viewModel.uiState.value.messages.last().text)

        roomTypesGate.complete(Result.success(listOf(repo.defaultRoomType)))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertEquals(null to null, repo.lastRoomTypesDates)
        assertEquals(listOf(repo.defaultRoomType), viewModel.uiState.value.cachedRoomTypes)
        assertEquals(listOf(repo.defaultRatePlan), viewModel.uiState.value.cachedRatePlans)
        val msg = viewModel.uiState.value.messages.last()
        assertEquals("Conversational Booking", msg.toolBadge)
        assertTrue(msg.text.contains("check live availability, match the room, and quote the rate"))
        assertTrue(msg.attachment is ChatAttachment.GuidedBookingCard)
    }

    @Test
    fun `ACTION_BOOK keyword command uses shared guided booking catalog helper`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository(apiKeyConfigured = false)
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        viewModel.sendUserMessage("/book")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertNotNull(viewModel.uiState.value.activeBookingDraft)
        assertEquals(null to null, repo.lastRoomTypesDates)
        assertEquals(listOf(repo.defaultRoomType), viewModel.uiState.value.cachedRoomTypes)
        assertEquals(listOf(repo.defaultRatePlan), viewModel.uiState.value.cachedRatePlans)
        val msg = viewModel.uiState.value.messages.last()
        assertEquals("Command · /book", msg.toolBadge)
        assertTrue(msg.text.contains("match availability and quote the rate"))
        val card = msg.attachment as ChatAttachment.GuidedBookingCard
        assertEquals(listOf(repo.defaultRoomType), card.availableRoomTypes)
        assertEquals(listOf(repo.defaultRatePlan), card.availableRatePlans)
    }

    @Test
    fun `refreshDashboard manages loading flag, cached property fallback, and arrivals summary`() = runTest(testDispatcher) {
        val dashboardGate = CompletableDeferred<Result<DailyDashboardSummary>>()
        val cachedProp = PropertySummary("PROP-9", "Harbor Inn", "USD", "$", "America/Los_Angeles")
        val repo = TestCloudbedsRepository(
            apiKeyConfigured = false,
            cachedProperty = cachedProp,
            dashboardHandler = { dashboardGate.await() }
        )
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.connectionStatus.property)
        // Collapse dashboard first so we can verify refreshDashboard leaves it collapsed
        if (viewModel.uiState.value.isDashboardExpanded) {
            viewModel.toggleDashboardExpanded()
        }
        assertFalse(viewModel.uiState.value.isDashboardExpanded)

        viewModel.refreshDashboard(postToChat = true)
        runCurrent()

        assertTrue(viewModel.uiState.value.isDashboardLoading)
        // Duplicate refresh while loading is ignored
        viewModel.refreshDashboard(postToChat = true)
        runCurrent()
        assertEquals(1, repo.dashboardCalls)

        val summary = repo.sampleDashboard("2026-11-20")
        dashboardGate.complete(Result.success(summary))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isDashboardLoading)
        assertFalse(viewModel.uiState.value.isDashboardExpanded)
        assertEquals(summary, viewModel.uiState.value.dashboardSummary)
        assertEquals(cachedProp, viewModel.uiState.value.connectionStatus.property)
        assertTrue(viewModel.uiState.value.recentReservations.any { it.reservationId == "RES-101" })
        val msg = viewModel.uiState.value.messages.last()
        assertEquals("Cloudbeds · Dashboard", msg.toolBadge)
        assertTrue(msg.text.contains("with 4 arrivals today."))
        assertTrue(msg.attachment is ChatAttachment.DashboardSummaryCard)
    }

    @Test
    fun `VIEW_DASHBOARD expands dashboard without toggling loading flag or cached property fallback`() = runTest(testDispatcher) {
        val cachedProp = PropertySummary("PROP-9", "Harbor Inn", "USD", "$", "America/Los_Angeles")
        val repo = TestCloudbedsRepository(
            apiKeyConfigured = false,
            cachedProperty = cachedProp
        )
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        // Collapse dashboard first so we can verify VIEW_DASHBOARD expands it
        if (viewModel.uiState.value.isDashboardExpanded) {
            viewModel.toggleDashboardExpanded()
        }
        assertFalse(viewModel.uiState.value.isDashboardExpanded)

        viewModel.sendUserMessage("/today")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isDashboardLoading)
        assertTrue(viewModel.uiState.value.isDashboardExpanded)
        assertNull(viewModel.uiState.value.connectionStatus.property)
        assertNotNull(viewModel.uiState.value.dashboardSummary)
        val msg = viewModel.uiState.value.messages.last()
        assertEquals("Cloudbeds · Dashboard", msg.toolBadge)
        assertTrue(msg.text.contains("with 1 check-in(s) scheduled today."))
        assertTrue(msg.attachment is ChatAttachment.DashboardSummaryCard)

        // Failure path still sets dashboardError, expands dashboard, and posts API error
        viewModel.toggleDashboardExpanded()
        assertFalse(viewModel.uiState.value.isDashboardExpanded)
        repo.failDashboard = true
        viewModel.sendUserMessage("/today")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isDashboardExpanded)
        assertEquals("Dashboard unavailable", viewModel.uiState.value.dashboardError)
        val errNotice = viewModel.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("getDashboard Failed", errNotice.title)
    }
}

private class StubAiOrchestrator : BedDeskAiOrchestrator() {
    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> = Result.success(
        BedDeskActionPlan(intent = PmsIntent.GENERAL_REPLY, assistantMessage = "OK")
    )

    override fun streamConciseReply(prompt: String): Flow<String> = flowOf("OK")
}

private class TestCloudbedsRepository(
    private val apiKeyConfigured: Boolean = true,
    private val cachedProperty: PropertySummary? = null,
    private val searchHandler: (suspend (ReservationSearchFilter) -> Result<List<ReservationSummary>>)? = null,
    private val processPaymentHandler: (suspend () -> Result<PaymentReceipt>)? = null,
    private val roomTypesHandler: (suspend TestCloudbedsRepository.(String?, String?) -> Result<List<RoomTypeInfo>>)? = null,
    private val dashboardHandler: (suspend (String) -> Result<DailyDashboardSummary>)? = null
) : CloudbedsRepository() {

    val confirmedReservation = ReservationSummary(
        reservationId = "RES-101",
        guestName = "Maria Lopez",
        guestFirstName = "Maria",
        guestLastName = "Lopez",
        guestEmail = "maria@example.com",
        status = ReservationStatus.CONFIRMED,
        checkInDate = "2026-11-20",
        checkOutDate = "2026-11-22",
        roomTypeName = "Deluxe King"
    )

    val checkedInReservation = ReservationSummary(
        reservationId = "RES-102",
        guestName = "Liam Carter",
        guestFirstName = "Liam",
        guestLastName = "Carter",
        guestEmail = "liam@example.com",
        status = ReservationStatus.CHECKED_IN,
        checkInDate = "2026-11-19",
        checkOutDate = "2026-11-21",
        roomTypeName = "Ocean Suite"
    )

    val defaultRatePlan = RatePlan(
        rateId = "RP-BAR",
        name = "Best Available Rate",
        roomTypeId = "RT-KING",
        roomTypeName = "Deluxe King",
        baseRate = 189.0,
        currency = "USD"
    )

    val defaultRoomType = RoomTypeInfo(
        roomTypeId = "RT-KING",
        roomTypeName = "Deluxe King",
        maxGuests = 2,
        roomsAvailable = 5,
        defaultRate = 189.0
    )

    var ratePlansCalls = 0
    var checkInCalls = 0
    var checkOutCalls = 0
    var updateReservationCalls = 0
    var processPaymentCalls = 0
    var createReservationCalls = 0
    var dashboardCalls = 0
    var failCheckIn = false
    var failCheckOut = false
    var failDashboard = false
    var lastRoomTypesDates: Pair<String?, String?>? = null

    var upcomingCheckIns: List<ReservationSummary> = listOf(confirmedReservation)

    fun sampleDashboard(todayDate: String) = DailyDashboardSummary(
        dateLabel = todayDate,
        occupancyPercent = 75f,
        occupiedRooms = 15,
        totalRooms = 20,
        availableRooms = 5,
        inHouseCount = 15,
        arrivalsCount = 4,
        departuresCount = 2,
        upcomingCheckIns = upcomingCheckIns
    )

    override fun isApiKeyConfigured(): Boolean = apiKeyConfigured
    override fun maskedApiKey(): String = "cbat_…test"
    override fun getCachedProperty(): PropertySummary? = cachedProperty

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = apiKeyConfigured,
            maskedApiKey = maskedApiKey(),
            property = null
        )

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> {
        dashboardCalls++
        if (dashboardHandler != null) return dashboardHandler.invoke(todayDate)
        if (failDashboard) return Result.failure(IllegalStateException("Dashboard unavailable"))
        return Result.success(sampleDashboard(todayDate))
    }

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        if (searchHandler != null) return searchHandler.invoke(filter)
        return Result.success(listOf(confirmedReservation))
    }

    override suspend fun checkInReservation(reservationId: String): Result<ReservationSummary> {
        checkInCalls++
        if (failCheckIn) return Result.failure(IllegalStateException("Check-in failed"))
        val updated = confirmedReservation.copy(reservationId = reservationId, status = ReservationStatus.CHECKED_IN)
        upcomingCheckIns = upcomingCheckIns.filterNot { it.reservationId == reservationId }
        return Result.success(updated)
    }

    override suspend fun checkOutReservation(reservationId: String): Result<ReservationSummary> {
        checkOutCalls++
        if (failCheckOut) return Result.failure(IllegalStateException("Check-out failed"))
        return Result.success(checkedInReservation.copy(reservationId = reservationId, status = ReservationStatus.CHECKED_OUT))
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
        updateReservationCalls++
        return Result.success(confirmedReservation.copy(reservationId = reservationId))
    }

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> {
        ratePlansCalls++
        return Result.success(listOf(defaultRatePlan))
    }

    override suspend fun getRoomTypes(startDate: String?, endDate: String?): Result<List<RoomTypeInfo>> {
        lastRoomTypesDates = startDate to endDate
        if (roomTypesHandler != null) return roomTypesHandler.invoke(this, startDate, endDate)
        return Result.success(listOf(defaultRoomType))
    }

    override suspend fun createReservation(draft: BookingDraft): Result<ReservationSummary> {
        createReservationCalls++
        return Result.success(confirmedReservation.copy(reservationId = "RES-999"))
    }

    override suspend fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ): Result<PaymentReceipt> {
        processPaymentCalls++
        if (processPaymentHandler != null) return processPaymentHandler.invoke()
        return Result.success(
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
}
