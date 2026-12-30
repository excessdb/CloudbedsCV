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
                        note = desc.orEmpty(),
                        statusMessage = "Posted"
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
                        note = desc.orEmpty(),
                        statusMessage = "Posted"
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

    private class FakeCloudbedsRepository(
        private val onGetRoomTypes: suspend (String?, String?) -> Result<List<RoomTypeInfo>>,
        private val onGetRatePlans: suspend (String?, String?) -> Result<List<RatePlan>>,
        private val onSearchReservations: suspend (ReservationSearchFilter) -> Result<List<ReservationSummary>> = { Result.success(emptyList()) },
        private val onGetReservationDetails: suspend (String) -> Result<ReservationSummary> = { Result.failure(UnsupportedOperationException()) },
        private val onGetTransactions: suspend (String) -> Result<List<FolioTransaction>> = { Result.success(emptyList()) },
        private val onProcessPayment: suspend (String, Double, String, String?, Boolean) -> Result<PaymentReceipt> = { _, _, _, _, _ -> Result.failure(UnsupportedOperationException()) }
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
