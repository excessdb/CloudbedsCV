package com.example

import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.FolioTransaction
import com.example.data.model.FolioTransactionType
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.repository.CloudbedsRepository
import com.example.ui.state.PendingActionStatus
import com.example.ui.state.PendingPmsAction
import com.example.ui.state.ErrorRecoveryAction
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

        // SearchReservationsSheet stays open while submitting and closes only on success
        assertEquals(ActiveSheet.SearchReservations, viewModel.uiState.value.activeSheet)

        // Start coroutine so isProcessing and isSheetSubmitting become true and suspend on searchGate
        runCurrent()
        assertTrue(viewModel.uiState.value.isProcessing)
        assertTrue(viewModel.uiState.value.isSheetSubmitting)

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

        // Complete search and verify isProcessing resets to false and sheet closes on success
        searchGate.complete(Result.success(listOf(repo.confirmedReservation)))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertFalse(viewModel.uiState.value.isSheetSubmitting)
        // Finishing the search must not close a different sheet opened in the meantime
        assertEquals(ActiveSheet.ConnectionStatus, viewModel.uiState.value.activeSheet)
        assertTrue(viewModel.uiState.value.messages.any {
            it.sender == MessageSender.USER && it.text == "Search reservations (${filter.describe()})"
        })
        val lastMessage = viewModel.uiState.value.messages.last()
        assertEquals("Reservation Search", lastMessage.toolBadge)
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
        assertEquals("Could not search reservations", errorAttachment.title)
        assertTrue(errorAttachment.technicalDetails.orEmpty().contains("Search timed out"))
        assertTrue(errorAttachment.technicalDetails.orEmpty().contains("getReservations"))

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
        assertEquals("Guest Check-In", checkInMsg.toolBadge)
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
        assertEquals("Guest Check-Out", checkOutMsg.toolBadge)
        assertTrue(checkOutMsg.attachment is ChatAttachment.ReservationDetail)

        // Verify error labels for both transitions
        repo.failCheckIn = true
        viewModel.checkInReservation("RES-101")
        advanceUntilIdle()
        val checkInErr = viewModel.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("Could not check in guest", checkInErr.title)
        assertTrue(checkInErr.technicalDetails.orEmpty().contains("putReservation (Check-In)"))

        repo.failCheckOut = true
        viewModel.checkOutReservation("RES-102")
        advanceUntilIdle()
        val checkOutErr = viewModel.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("Could not check out guest", checkOutErr.title)
        assertTrue(checkOutErr.technicalDetails.orEmpty().contains("putReservation (Check-Out)"))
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
        assertEquals("Daily Summary", msg.toolBadge)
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
        assertEquals("Daily Summary", msg.toolBadge)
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
        assertEquals("Could not load daily summary", errNotice.title)
        assertTrue(errNotice.technicalDetails.orEmpty().contains("getDashboard"))
    }

    @Test
    fun `retrying a failed write asks for confirmation before sending it again`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository(
            apiKeyConfigured = false,
            processPaymentHandler = { Result.failure(IllegalStateException("Card declined")) }
        )
        repo.failCheckIn = true
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        fun lastError() = viewModel.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice

        viewModel.processPayment("RES-101", 50.0, "cash", null, false)
        advanceUntilIdle()
        viewModel.retryErrorAction(lastError().retryAction!!)
        advanceUntilIdle()
        assertEquals(1, repo.processPaymentCalls)
        val payment = viewModel.uiState.value.pendingAction as PendingPmsAction.ProcessPayment
        viewModel.confirmPendingAction(payment.actionId)
        advanceUntilIdle()
        assertEquals(2, repo.processPaymentCalls)

        viewModel.checkInReservation("RES-101")
        advanceUntilIdle()
        viewModel.retryErrorAction(lastError().retryAction!!)
        advanceUntilIdle()
        assertEquals(1, repo.checkInCalls)
        assertTrue(viewModel.uiState.value.pendingAction is PendingPmsAction.CheckIn)
    }

    @Test
    fun `payment with an unknown outcome offers a balance check instead of a resubmit`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository(
            apiKeyConfigured = false,
            processPaymentHandler = {
                Result.failure(IllegalStateException("Cloudbeds postPayment failed (HTTP 504): timeout"))
            }
        )
        val viewModel = PmsChatViewModel(repo, StubAiOrchestrator())
        advanceUntilIdle()

        viewModel.openSheet(ActiveSheet.ProcessPayment(repo.confirmedReservation))
        viewModel.processPayment("RES-101", 50.0, "cash", null, false)
        advanceUntilIdle()

        // The sheet closes so its button cannot post the same charge again
        assertNull(viewModel.uiState.value.activeSheet)
        assertNull(viewModel.uiState.value.sheetError)
        val notice = viewModel.uiState.value.messages.last().attachment as ChatAttachment.ErrorNotice
        assertEquals("Payment status unknown", notice.title)
        assertEquals(ErrorRecoveryAction.RetryGetReservation("RES-101"), notice.retryAction)
        assertEquals("Check balance", notice.retryLabel)
    }

    @Test
    fun `direct payment cancels the matching assistant card so it cannot post twice`() = runTest(testDispatcher) {
        val repo = TestCloudbedsRepository(apiKeyConfigured = false)
        val viewModel = PmsChatViewModel(repo, PaymentPlanOrchestrator())
        advanceUntilIdle()

        viewModel.sendUserMessage("Charge RES-101 50 dollars cash")
        advanceUntilIdle()
        val staged = viewModel.uiState.value.pendingAction as PendingPmsAction.ProcessPayment

        viewModel.processPayment("RES-101", 50.0, "cash", null, false)
        advanceUntilIdle()
        viewModel.confirmPendingAction(staged.actionId)
        advanceUntilIdle()

        assertEquals(1, repo.processPaymentCalls)
        assertNull(viewModel.uiState.value.pendingAction)
        val card = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.PendingActionConfirmationCard }
            .single()
        assertEquals(PendingActionStatus.CANCELED, card.status)
    }

    private class PaymentPlanOrchestrator : BedDeskAiOrchestrator() {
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
                intent = PmsIntent.PROCESS_PAYMENT,
                assistantMessage = "",
                reservationId = "RES-101",
                paymentAmount = 50.0,
                paymentType = "cash"
            )
        )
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

    override suspend fun searchReservationsPage(
        filter: ReservationSearchFilter,
        pageNumber: Int,
        pageSize: Int
    ): Result<ReservationSearchPage> {
        return searchReservations(filter).map { reservations ->
            ReservationSearchPage(
                reservations = reservations,
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = reservations.size,
                totalCount = reservations.size
            )
        }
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
                note = description.orEmpty()
            )
        )
    }
}

    @Test
    fun `startGuidedBooking fetches room types and rate plans in parallel and resets isProcessing`() = runTest(testDispatcher) {
        val roomTypesStarted = CompletableDeferred<Unit>()
        val ratePlansStarted = CompletableDeferred<Unit>()
        val roomTypesGate = CompletableDeferred<Result<List<RoomTypeInfo>>>()
        val ratePlansGate = CompletableDeferred<Result<List<RatePlan>>>()

        val freshRooms = listOf(RoomTypeInfo(roomTypeId = "RT-1", roomTypeName = "King Deluxe", roomsAvailable = 3, defaultRate = 210.0))
        val freshPlans = listOf(RatePlan(rateId = "RP-1", name = "Best Available", roomTypeId = "RT-1", baseRate = 210.0))

        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ ->
                roomTypesStarted.complete(Unit)
                roomTypesGate.await()
            },
            onGetRatePlans = { _, _ ->
                ratePlansStarted.complete(Unit)
                ratePlansGate.await()
            }
        )
        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        viewModel.startGuidedBooking()
        runCurrent()

        assertTrue("Expected isProcessing=true while requests are in flight", viewModel.uiState.value.isProcessing)
        assertTrue("Expected getRoomTypes to be started concurrently", roomTypesStarted.isCompleted)
        assertTrue("Expected getRatePlans to be started concurrently before getRoomTypes completes", ratePlansStarted.isCompleted)

        // Complete rate plans first, then room types
        ratePlansGate.complete(Result.success(freshPlans))
        runCurrent()
        assertTrue("Expected isProcessing=true until both requests finish", viewModel.uiState.value.isProcessing)

        roomTypesGate.complete(Result.success(freshRooms))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse("Expected isProcessing=false after completion", state.isProcessing)
        assertEquals(freshRooms, state.cachedRoomTypes)
        assertEquals(freshPlans, state.cachedRatePlans)
        val card = state.messages.last().attachment as ChatAttachment.GuidedBookingCard
        assertEquals(freshRooms, card.availableRoomTypes)
        assertEquals(freshPlans, card.availableRatePlans)
    }

    @Test
    fun `book keyword rule fetches room types and rate plans in parallel and resets isProcessing`() = runTest(testDispatcher) {
        val roomTypesStarted = CompletableDeferred<Unit>()
        val ratePlansStarted = CompletableDeferred<Unit>()
        val roomTypesGate = CompletableDeferred<Result<List<RoomTypeInfo>>>()
        val ratePlansGate = CompletableDeferred<Result<List<RatePlan>>>()

        val freshRooms = listOf(RoomTypeInfo(roomTypeId = "RT-2", roomTypeName = "Queen Suite", roomsAvailable = 2, defaultRate = 260.0))
        val freshPlans = listOf(RatePlan(rateId = "RP-2", name = "Flexible Rate", roomTypeId = "RT-2", baseRate = 260.0))

        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ ->
                roomTypesStarted.complete(Unit)
                roomTypesGate.await()
            },
            onGetRatePlans = { _, _ ->
                ratePlansStarted.complete(Unit)
                ratePlansGate.await()
            }
        )
        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        viewModel.sendUserMessage("/book")
        runCurrent()

        assertTrue(viewModel.uiState.value.isProcessing)
        assertTrue("Expected /book to start getRoomTypes concurrently", roomTypesStarted.isCompleted)
        assertTrue("Expected /book to start getRatePlans concurrently", ratePlansStarted.isCompleted)

        roomTypesGate.complete(Result.success(freshRooms))
        ratePlansGate.complete(Result.success(freshPlans))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isProcessing)
        assertEquals(freshRooms, state.cachedRoomTypes)
        assertEquals(freshPlans, state.cachedRatePlans)
        val lastMessage = state.messages.last()
        assertEquals("Command · /book", lastMessage.toolBadge)
        val card = lastMessage.attachment as ChatAttachment.GuidedBookingCard
        assertEquals(freshRooms, card.availableRoomTypes)
        assertEquals(freshPlans, card.availableRatePlans)
    }

    @Test
    fun `handleGuidedBookingPlan dispatches room types and rate plans in parallel and honors selective cache guards`() = runTest(testDispatcher) {
        val roomTypesStarted = CompletableDeferred<Unit>()
        val ratePlansStarted = CompletableDeferred<Unit>()
        val roomTypesGate = CompletableDeferred<Result<List<RoomTypeInfo>>>()
        val ratePlansGate = CompletableDeferred<Result<List<RatePlan>>>()

        val rooms = listOf(RoomTypeInfo(roomTypeId = "RT-10", roomTypeName = "Standard King", roomsAvailable = 4, defaultRate = 180.0))
        val plans = listOf(RatePlan(rateId = "RP-10", name = "Standard Rate", roomTypeId = "RT-10", baseRate = 180.0))

        var roomCalls = 0
        var rateCalls = 0
        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ ->
                roomCalls++
                if (roomCalls == 1) {
                    roomTypesStarted.complete(Unit)
                    roomTypesGate.await()
                } else {
                    Result.success(rooms)
                }
            },
            onGetRatePlans = { _, _ ->
                rateCalls++
                if (rateCalls == 1) {
                    ratePlansStarted.complete(Unit)
                    ratePlansGate.await()
                } else {
                    Result.success(plans)
                }
            }
        )

        var nextPlan = BedDeskActionPlan(
            intent = PmsIntent.CREATE_RESERVATION_GUIDE,
            assistantMessage = "Checking availability.",
            draftCheckInDate = "2026-12-30",
            draftCheckOutDate = "2027-01-01",
            draftAdults = 2
        )
        val orchestrator = FakeAiOrchestrator { Result.success(nextPlan) }
        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = orchestrator)
        advanceUntilIdle()

        // 1. Initial guided booking with empty caches: both calls must run concurrently.
        // Simulate partial failure where room types succeed and rate plans fail so only room types are cached.
        viewModel.sendUserMessage("Book a room for 2 guests Dec 30 to Jan 1")
        runCurrent()

        assertTrue(viewModel.uiState.value.isProcessing)
        assertTrue(roomTypesStarted.isCompleted)
        assertTrue(ratePlansStarted.isCompleted)

        roomTypesGate.complete(Result.success(rooms))
        ratePlansGate.complete(Result.failure(RuntimeException("Temporary rate plan error")))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertEquals(rooms, viewModel.uiState.value.cachedRoomTypes)
        assertTrue(viewModel.uiState.value.cachedRatePlans.isEmpty())
        assertEquals(1, roomCalls)
        assertEquals(1, rateCalls)

        // 2. Follow-up with unchanged dates: only the empty rate plan cache should be fetched.
        nextPlan = BedDeskActionPlan(
            intent = PmsIntent.CREATE_RESERVATION_GUIDE,
            assistantMessage = "Updated guest name.",
            draftFirstName = "Alex"
        )
        viewModel.sendUserMessage("Guest name is Alex")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertEquals("Expected room types not to be re-fetched when cached and dates unchanged", 1, roomCalls)
        assertEquals("Expected only missing rate plans to be fetched", 2, rateCalls)
        assertEquals(rooms, viewModel.uiState.value.cachedRoomTypes)
        assertEquals(plans, viewModel.uiState.value.cachedRatePlans)

        // 3. Follow-up with both caches populated and dates unchanged: neither endpoint should be called.
        nextPlan = BedDeskActionPlan(
            intent = PmsIntent.CREATE_RESERVATION_GUIDE,
            assistantMessage = "Updated email.",
            draftEmail = "alex@example.com"
        )
        viewModel.sendUserMessage("alex@example.com")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertEquals(1, roomCalls)
        assertEquals(2, rateCalls)
    }

    @Test
    fun `partial failure keeps fresh result and falls back to cached list without aborting sibling`() = runTest(testDispatcher) {
        val cachedRooms = listOf(RoomTypeInfo(roomTypeId = "RT-OLD", roomTypeName = "Cached Room", roomsAvailable = 1, defaultRate = 150.0))
        val cachedPlans = listOf(RatePlan(rateId = "RP-OLD", name = "Cached Plan", roomTypeId = "RT-OLD", baseRate = 150.0))
        val freshRooms = listOf(RoomTypeInfo(roomTypeId = "RT-NEW", roomTypeName = "Fresh Room", roomsAvailable = 5, defaultRate = 220.0))
        val freshPlans = listOf(RatePlan(rateId = "RP-NEW", name = "Fresh Plan", roomTypeId = "RT-NEW", baseRate = 220.0))

        var roomBehavior: suspend (String?, String?) -> Result<List<RoomTypeInfo>> = { _, _ -> Result.success(cachedRooms) }
        var rateBehavior: suspend (String?, String?) -> Result<List<RatePlan>> = { _, _ -> Result.success(cachedPlans) }

        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { start, end -> roomBehavior(start, end) },
            onGetRatePlans = { start, end -> rateBehavior(start, end) }
        )
        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        // Seed caches
        viewModel.startGuidedBooking()
        advanceUntilIdle()
        assertEquals(cachedRooms, viewModel.uiState.value.cachedRoomTypes)
        assertEquals(cachedPlans, viewModel.uiState.value.cachedRatePlans)

        // Room types return Result.failure while rate plans succeed
        roomBehavior = { _, _ -> Result.failure(RuntimeException("Room types 503")) }
        rateBehavior = { _, _ -> Result.success(freshPlans) }
        viewModel.startGuidedBooking()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertEquals(cachedRooms, viewModel.uiState.value.cachedRoomTypes)
        assertEquals(freshPlans, viewModel.uiState.value.cachedRatePlans)

        // Rate plans throw an exception while room types succeed
        roomBehavior = { _, _ -> Result.success(freshRooms) }
        rateBehavior = { _, _ -> throw IllegalStateException("Unexpected rate plan crash") }
        viewModel.startGuidedBooking()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProcessing)
        assertEquals(freshRooms, viewModel.uiState.value.cachedRoomTypes)
        assertEquals(freshPlans, viewModel.uiState.value.cachedRatePlans)
    }

    @Test
    fun `startGuidedBooking resets isProcessing when both endpoints fail`() = runTest(testDispatcher) {
        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ -> Result.failure(RuntimeException("Room types down")) },
            onGetRatePlans = { _, _ -> throw IllegalStateException("Rate plans down") }
        )
        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        viewModel.startGuidedBooking()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse("Expected isProcessing=false after errors", state.isProcessing)
        assertTrue(state.cachedRoomTypes.isEmpty())
        assertTrue(state.cachedRatePlans.isEmpty())
        assertTrue(state.messages.last().attachment is ChatAttachment.GuidedBookingCard)
    }

    @Test
    fun `processPayment refreshes reservation balance, syncs chat attachments and recentReservations, and enriches receipt`() = runTest(testDispatcher) {
        val initialReservation = ReservationSummary(
            reservationId = "RES-100",
            guestName = "Elena Alvarez",
            status = ReservationStatus.CHECKED_IN,
            checkInDate = "2026-12-28",
            checkOutDate = "2026-12-30",
            totalAmount = 320.0,
            paidAmount = 100.0,
            balanceDue = 220.0,
            currency = "USD"
        )
        val refreshedReservation = initialReservation.copy(
            paidAmount = 320.0,
            balanceDue = 0.0
        )

        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ -> Result.success(emptyList()) },
            onGetRatePlans = { _, _ -> Result.success(emptyList()) },
            onSearchReservations = { Result.success(listOf(initialReservation)) },
            onGetReservationDetails = { Result.success(refreshedReservation) },
            onProcessPayment = { resId, amt, method, desc, isDeposit ->
                Result.success(
                    PaymentReceipt(
                        transactionId = "TXN-777",
                        reservationId = resId,
                        amount = amt,
                        currency = "USD",
                        paymentType = method,
                        isDeposit = isDeposit,
                        note = desc.orEmpty()
                    )
                )
            }
        )
        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        // Populate both ReservationsList attachment and recentReservations
        viewModel.searchReservations(ReservationSearchFilter(guestName = "Elena"))
        advanceUntilIdle()

        val beforeList = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationsList }
            .last()
        assertEquals(220.0, beforeList.reservations.first().balanceDue, 0.01)

        // Post full remaining balance
        viewModel.processPayment(
            reservationId = "RES-100",
            amount = 220.0,
            paymentType = "visa",
            description = "Checkout balance",
            isDeposit = false
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isProcessing)

        // 1. recentReservations updated
        val cached = state.recentReservations.first { it.reservationId == "RES-100" }
        assertEquals(320.0, cached.paidAmount, 0.01)
        assertEquals(0.0, cached.balanceDue, 0.01)

        // 2. Prior ReservationsList chat attachment updated in place
        val afterList = state.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationsList }
            .last()
        assertEquals(320.0, afterList.reservations.first().paidAmount, 0.01)
        assertEquals(0.0, afterList.reservations.first().balanceDue, 0.01)

        // 3. PaymentReceiptCard enriched with guestName, propertyName, remainingBalance
        val receiptCard = state.messages.last().attachment as ChatAttachment.PaymentReceiptCard
        assertEquals("Elena Alvarez", receiptCard.receipt.guestName)
        assertEquals("Test Hotel", receiptCard.receipt.propertyName)
        assertEquals(0.0, receiptCard.receipt.remainingBalance ?: -1.0, 0.01)
        assertFalse(receiptCard.receipt.isBalanceRefreshFailed)
    }

    @Test
    fun `processPayment marks receipt unverified when balance refresh fails and recovers on retryRefreshBalanceForReceipt`() = runTest(testDispatcher) {
        val initialReservation = ReservationSummary(
            reservationId = "RES-200",
            guestName = "Marcus Cole",
            totalAmount = 200.0,
            paidAmount = 0.0,
            balanceDue = 200.0,
            currency = "USD"
        )
        val refreshedReservation = initialReservation.copy(
            paidAmount = 200.0,
            balanceDue = 0.0
        )

        var shouldFailRefresh = true
        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ -> Result.success(emptyList()) },
            onGetRatePlans = { _, _ -> Result.success(emptyList()) },
            onSearchReservations = { Result.success(listOf(initialReservation)) },
            onGetReservationDetails = {
                if (shouldFailRefresh) {
                    Result.failure(RuntimeException("Timeout fetching reservation"))
                } else {
                    Result.success(refreshedReservation)
                }
            },
            onProcessPayment = { resId, amt, method, desc, isDeposit ->
                Result.success(
                    PaymentReceipt(
                        transactionId = "TXN-888",
                        reservationId = resId,
                        amount = amt,
                        currency = "USD",
                        paymentType = method,
                        isDeposit = isDeposit,
                        note = desc.orEmpty()
                    )
                )
            }
        )
        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        viewModel.searchReservations(ReservationSearchFilter(reservationId = "RES-200"))
        advanceUntilIdle()

        viewModel.processPayment(
            reservationId = "RES-200",
            amount = 200.0,
            paymentType = "cash",
            description = null,
            isDeposit = false
        )
        advanceUntilIdle()

        val unverifiedCard = viewModel.uiState.value.messages.last().attachment as ChatAttachment.PaymentReceiptCard
        assertEquals("Marcus Cole", unverifiedCard.receipt.guestName)
        assertTrue(unverifiedCard.receipt.isBalanceRefreshFailed)
        assertEquals(null, unverifiedCard.receipt.remainingBalance)

        // Now network recovers; clerk taps Retry Refresh
        shouldFailRefresh = false
        viewModel.retryRefreshBalanceForReceipt("RES-200", "TXN-888")
        advanceUntilIdle()

        val recoveredCard = viewModel.uiState.value.messages.last().attachment as ChatAttachment.PaymentReceiptCard
        assertFalse(recoveredCard.receipt.isBalanceRefreshFailed)
        assertEquals(0.0, recoveredCard.receipt.remainingBalance ?: -1.0, 0.01)

        val updatedList = viewModel.uiState.value.messages
            .mapNotNull { it.attachment as? ChatAttachment.ReservationsList }
            .last()
        assertEquals(0.0, updatedList.reservations.first().balanceDue, 0.01)
    }

    @Test
    fun `openFolioSheet loads transactions, sanitizes errors, and supports retry`() = runTest(testDispatcher) {
        val reservation = ReservationSummary(
            reservationId = "RES-300",
            guestName = "Priya Patel",
            totalAmount = 250.0,
            paidAmount = 50.0,
            balanceDue = 200.0,
            currency = "USD"
        )
        val sampleTxns = listOf(
            FolioTransaction(
                transactionId = "T-1",
                reservationId = "RES-300",
                dateTime = "2026-12-28 14:00:00",
                description = "Room Charge",
                category = "Room Revenue",
                amount = 250.0,
                currency = "USD",
                transactionType = FolioTransactionType.CHARGE,
                isDebit = true
            )
        )
        var failFolio = true
        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ -> Result.success(emptyList()) },
            onGetRatePlans = { _, _ -> Result.success(emptyList()) },
            onGetTransactions = {
                if (failFolio) {
                    Result.failure(RuntimeException("Auth failed for cbat_secret_token_999"))
                } else {
                    Result.success(sampleTxns)
                }
            }
        )
        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        viewModel.openFolioSheet(reservation)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.activeSheet is ActiveSheet.ViewFolio)
        val errorState = viewModel.uiState.value.folioState!!
        assertFalse(errorState.isLoading)
        assertTrue(errorState.errorMessage != null)
        assertFalse(
            "Error message must not leak API key",
            errorState.errorMessage!!.contains("cbat_secret_token_999")
        )

        failFolio = false
        viewModel.retryLoadFolio()
        advanceUntilIdle()

        val loadedState = viewModel.uiState.value.folioState!!
        assertFalse(loadedState.isLoading)
        assertEquals(null, loadedState.errorMessage)
        assertEquals(sampleTxns, loadedState.transactions)
    }

    @Test
    fun `searchReservations populates pagination metadata and loadMoreReservations appends unique rows in place`() = runTest(testDispatcher) {
        val requestedPages = mutableListOf<Pair<ReservationSearchFilter, Int>>()
        val page1Rows = listOf(
            ReservationSummary(reservationId = "RES-1", guestName = "Maria Lopez"),
            ReservationSummary(reservationId = "RES-2", guestName = "Maria Lopez", balanceDue = 200.0)
        )
        val page2Rows = listOf(
            ReservationSummary(reservationId = "RES-2", guestName = "Maria Lopez", balanceDue = 500.0), // stale duplicate
            ReservationSummary(reservationId = "RES-3", guestName = "Maria Lopez")
        )

        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ -> Result.success(emptyList()) },
            onGetRatePlans = { _, _ -> Result.success(emptyList()) },
            onSearchReservationsPage = { filter, pageNumber, _ ->
                requestedPages += filter to pageNumber
                when (pageNumber) {
                    1 -> Result.success(
                        ReservationSearchPage(
                            reservations = page1Rows,
                            pageNumber = 1,
                            pageSize = 2,
                            pageCount = 2,
                            totalCount = 3,
                            isLocalFilterFallback = false
                        )
                    )
                    2 -> Result.success(
                        ReservationSearchPage(
                            reservations = page2Rows,
                            pageNumber = 2,
                            pageSize = 2,
                            pageCount = 2,
                            totalCount = 3,
                            isLocalFilterFallback = false
                        )
                    )
                    else -> error("Unexpected page $pageNumber")
                }
            }
        )

        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        val filter = ReservationSearchFilter(guestName = "Maria Lopez", status = "confirmed")
        viewModel.searchReservations(filter)
        advanceUntilIdle()

        val listMessage = viewModel.uiState.value.messages.last()
        val page1Card = listMessage.attachment as ChatAttachment.ReservationsList
        assertEquals(listOf("RES-1", "RES-2"), page1Card.reservations.map { it.reservationId })
        assertEquals(1, page1Card.pageNumber)
        assertEquals(3, page1Card.totalCount)
        assertTrue(page1Card.hasMorePages)
        assertFalse(page1Card.isLoadingMore)
        assertEquals(filter, page1Card.filter)

        val messageCountBeforeLoadMore = viewModel.uiState.value.messages.size
        viewModel.loadMoreReservations(listMessage.id)
        advanceUntilIdle()

        assertEquals("Load More must update the card in place without adding a new chat message", messageCountBeforeLoadMore, viewModel.uiState.value.messages.size)
        val updatedCard = viewModel.uiState.value.messages.first { it.id == listMessage.id }.attachment as ChatAttachment.ReservationsList
        assertEquals(listOf("RES-1", "RES-2", "RES-3"), updatedCard.reservations.map { it.reservationId })
        assertEquals(200.0, updatedCard.reservations.first { it.reservationId == "RES-2" }.balanceDue, 0.01)
        assertEquals(200.0, viewModel.uiState.value.recentReservations.first { it.reservationId == "RES-2" }.balanceDue, 0.01)
        assertEquals(2, updatedCard.pageNumber)
        assertEquals(3, updatedCard.totalCount)
        assertFalse(updatedCard.hasMorePages)
        assertFalse(updatedCard.isLoadingMore)
        assertEquals(listOf(filter to 1, filter to 2), requestedPages)
    }

    @Test
    fun `loadMoreReservations ignores duplicate requests while page fetch is active`() = runTest(testDispatcher) {
        val page2Gate = CompletableDeferred<Result<ReservationSearchPage>>()
        var page2Calls = 0

        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ -> Result.success(emptyList()) },
            onGetRatePlans = { _, _ -> Result.success(emptyList()) },
            onSearchReservationsPage = { _, pageNumber, _ ->
                if (pageNumber == 1) {
                    Result.success(
                        ReservationSearchPage(
                            reservations = listOf(ReservationSummary(reservationId = "RES-10", guestName = "Ava Chen")),
                            pageNumber = 1,
                            pageSize = 1,
                            pageCount = 1,
                            totalCount = 2
                        )
                    )
                } else {
                    page2Calls++
                    page2Gate.await()
                }
            }
        )

        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        viewModel.searchReservations(ReservationSearchFilter(status = "confirmed"))
        advanceUntilIdle()
        val messageId = viewModel.uiState.value.messages.last().id

        // Trigger Load More twice back-to-back while page 2 is still in flight
        viewModel.loadMoreReservations(messageId)
        viewModel.loadMoreReservations(messageId)
        runCurrent()

        val inFlightCard = viewModel.uiState.value.messages.first { it.id == messageId }.attachment as ChatAttachment.ReservationsList
        assertTrue(inFlightCard.isLoadingMore)
        assertEquals("Expected only a single in-flight page 2 fetch", 1, page2Calls)

        page2Gate.complete(
            Result.success(
                ReservationSearchPage(
                    reservations = listOf(ReservationSummary(reservationId = "RES-11", guestName = "Ben Fox")),
                    pageNumber = 2,
                    pageSize = 1,
                    pageCount = 1,
                    totalCount = 2
                )
            )
        )
        advanceUntilIdle()

        val finalCard = viewModel.uiState.value.messages.first { it.id == messageId }.attachment as ChatAttachment.ReservationsList
        assertFalse(finalCard.isLoadingMore)
        assertFalse(finalCard.hasMorePages)
        assertEquals(listOf("RES-10", "RES-11"), finalCard.reservations.map { it.reservationId })
    }

    @Test
    fun `searchReservations exposes fallback partial-scan warning on zero-match page 1 and finds match on page 2`() = runTest(testDispatcher) {
        val repo = FakeCloudbedsRepository(
            onGetRoomTypes = { _, _ -> Result.success(emptyList()) },
            onGetRatePlans = { _, _ -> Result.success(emptyList()) },
            onSearchReservationsPage = { _, pageNumber, _ ->
                if (pageNumber == 1) {
                    Result.success(
                        ReservationSearchPage(
                            reservations = emptyList(),
                            pageNumber = 1,
                            pageSize = 50,
                            pageCount = 50,
                            totalCount = 120,
                            isLocalFilterFallback = true
                        )
                    )
                } else {
                    Result.success(
                        ReservationSearchPage(
                            reservations = listOf(ReservationSummary(reservationId = "RES-88", guestName = "Elena Vance")),
                            pageNumber = 2,
                            pageSize = 50,
                            pageCount = 50,
                            totalCount = 120,
                            isLocalFilterFallback = true
                        )
                    )
                }
            }
        )

        val viewModel = PmsChatViewModel(repository = repo, aiOrchestrator = FakeAiOrchestrator())
        advanceUntilIdle()

        viewModel.searchReservations(ReservationSearchFilter(guestName = "Elena Vance"))
        advanceUntilIdle()

        val message = viewModel.uiState.value.messages.last()
        assertTrue(
            "Expected partial-scan warning in assistant text, got: ${message.text}",
            message.text.contains("50 of 120") && message.text.contains("Load More")
        )
        val page1Card = message.attachment as ChatAttachment.ReservationsList
        assertTrue(page1Card.reservations.isEmpty())
        assertTrue(page1Card.isLocalFilterFallback)
        assertTrue(page1Card.hasMorePages)
        assertEquals(50, page1Card.scannedCount)
        assertEquals(120, page1Card.totalCount)

        viewModel.loadMoreReservations(message.id)
        advanceUntilIdle()

        val page2Card = viewModel.uiState.value.messages.first { it.id == message.id }.attachment as ChatAttachment.ReservationsList
        assertEquals(listOf("RES-88"), page2Card.reservations.map { it.reservationId })
        assertEquals(100, page2Card.scannedCount)
        assertTrue(page2Card.hasMorePages)
    }

    private class FakeCloudbedsRepository(
        private val onGetRoomTypes: suspend (String?, String?) -> Result<List<RoomTypeInfo>>,
        private val onGetRatePlans: suspend (String?, String?) -> Result<List<RatePlan>>,
        private val onSearchReservations: suspend (ReservationSearchFilter) -> Result<List<ReservationSummary>> = { Result.success(emptyList()) },
        private val onGetReservationDetails: suspend (String) -> Result<ReservationSummary> = { Result.failure(UnsupportedOperationException()) },
        private val onGetTransactions: suspend (String) -> Result<List<FolioTransaction>> = { Result.success(emptyList()) },
        private val onProcessPayment: suspend (String, Double, String, String?, Boolean) -> Result<PaymentReceipt> = { _, _, _, _, _ -> Result.failure(UnsupportedOperationException()) },
        private val onSearchReservationsPage: (suspend (ReservationSearchFilter, Int, Int) -> Result<ReservationSearchPage>)? = null
    ) : CloudbedsRepository() {
        private val testProperty = PropertySummary(
            propertyId = "177810",
            propertyName = "Test Hotel",
            currencyCode = "USD",
            currencySymbol = "$",
            timezone = "UTC"
        )

        override fun isApiKeyConfigured(): Boolean = false

        override fun maskedApiKey(): String = "test"

        override fun getCachedProperty(): PropertySummary? = testProperty

        override fun getOverridePropertyId(): String = "177810"

        override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
            CloudbedsConnectionStatus(
                apiKeyConfigured = false,
                maskedApiKey = "test",
                property = testProperty,
                overridePropertyId = "177810"
            )

        override suspend fun getRoomTypes(
            startDate: String?,
            endDate: String?
        ): Result<List<RoomTypeInfo>> = onGetRoomTypes(startDate, endDate)

        override suspend fun getRatePlans(
            startDate: String?,
            endDate: String?
        ): Result<List<RatePlan>> = onGetRatePlans(startDate, endDate)

        override suspend fun searchReservations(
            filter: ReservationSearchFilter
        ): Result<List<ReservationSummary>> = onSearchReservations(filter)

        override suspend fun searchReservationsPage(
            filter: ReservationSearchFilter,
            pageNumber: Int,
            pageSize: Int
        ): Result<ReservationSearchPage> {
            val pagedSearch = onSearchReservationsPage
            if (pagedSearch != null) return pagedSearch(filter, pageNumber, pageSize)
            return onSearchReservations(filter).map { reservations ->
                ReservationSearchPage(
                    reservations = reservations,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                    pageCount = reservations.size,
                    totalCount = reservations.size
                )
            }
        }

        override suspend fun getReservationDetails(
            reservationId: String
        ): Result<ReservationSummary> = onGetReservationDetails(reservationId)

        override suspend fun getTransactions(
            reservationId: String
        ): Result<List<FolioTransaction>> = onGetTransactions(reservationId)

        override suspend fun processPayment(
            reservationId: String,
            amount: Double,
            paymentType: String,
            description: String?,
            isDeposit: Boolean
        ): Result<PaymentReceipt> = onProcessPayment(reservationId, amount, paymentType, description, isDeposit)
    }

    private class FakeAiOrchestrator(
        private val onPlan: suspend (String) -> Result<BedDeskActionPlan> = {
            Result.success(
                BedDeskActionPlan(
                    intent = PmsIntent.GENERAL_REPLY,
                    assistantMessage = "OK"
                )
            )
        }
    ) : BedDeskAiOrchestrator() {
        override suspend fun planManagerAction(
            userMessage: String,
            recentHistory: List<Pair<String, String>>,
            property: PropertySummary?,
            selectedRatePlan: RatePlan?,
            activeDraft: BookingDraft?,
            recentReservations: List<ReservationSummary>,
            adminSettings: AdminAutomationSettings
        ): Result<BedDeskActionPlan> = onPlan(userMessage)
    }
}
