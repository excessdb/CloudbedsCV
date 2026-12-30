package com.example

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.example.data.repository.CloudbedsRepository
import com.example.ui.components.OperationsSummaryDashboard
import com.example.ui.components.PaymentReceiptAttachmentCard
import com.example.ui.components.SimpleInfoAttachmentCard
import com.example.ui.screens.ChatMessageRow
import com.example.ui.screens.PmsChatScreen
import com.example.ui.state.ChatMessage
import com.example.ui.state.MessageSender
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class AccessibilitySemanticsRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `PaymentReceiptAttachmentCard exposes polite live region`() {
        composeTestRule.setContent {
            BedDeskTheme {
                PaymentReceiptAttachmentCard(
                    receipt = PaymentReceipt(
                        transactionId = "TXN-555",
                        reservationId = "RES-101",
                        amount = 140.0,
                        currency = "USD",
                        paymentType = "credit",
                        isDeposit = true,
                        note = "Front desk Visa"
                    )
                )
            }
        }

        composeTestRule.onNodeWithTag("payment_receipt_card")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun `SimpleInfoAttachmentCard uses assertive live region for errors and polite for info`() {
        composeTestRule.setContent {
            BedDeskTheme {
                androidx.compose.foundation.layout.Column {
                    SimpleInfoAttachmentCard(
                        title = "Sync Error",
                        body = "Could not reach Cloudbeds API.",
                        isError = true
                    )
                    SimpleInfoAttachmentCard(
                        title = "Rate Plan Updated",
                        body = "Best Available Rate updated to $199.",
                        isError = false
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("error_info_card")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))

        composeTestRule.onNodeWithTag("info_card")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun `OperationsSummaryDashboard exposes refresh loading semantics, polite subtitle, and assertive sync error`() {
        composeTestRule.setContent {
            BedDeskTheme {
                OperationsSummaryDashboard(
                    summary = null,
                    apiKeyConfigured = true,
                    isLoading = true,
                    errorMessage = "Cloudbeds API timeout",
                    expanded = true,
                    onToggleExpand = {},
                    onRefresh = {},
                    onCheckIn = {},
                    onInspectReservation = {},
                    onOpenConnectionSheet = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("dashboard_status_subtitle")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))

        val refreshNode = composeTestRule.onNodeWithTag("dashboard_refresh_button")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "Refreshing daily dashboard"
                )
            )
            .fetchSemanticsNode()

        val refreshContentDescription = refreshNode.config.getOrNull(SemanticsProperties.ContentDescription)
        assertEquals(listOf("Refresh daily dashboard"), refreshContentDescription)

        composeTestRule.onNodeWithTag("error_info_card")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
    }

    @Test
    fun `OperationsSummaryDashboard refresh button clears loading stateDescription when idle`() {
        composeTestRule.setContent {
            BedDeskTheme {
                OperationsSummaryDashboard(
                    summary = null,
                    apiKeyConfigured = true,
                    isLoading = false,
                    errorMessage = null,
                    expanded = false,
                    onToggleExpand = {},
                    onRefresh = {},
                    onCheckIn = {},
                    onInspectReservation = {},
                    onOpenConnectionSheet = {}
                )
            }
        }

        val refreshNode = composeTestRule.onNodeWithTag("dashboard_refresh_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .fetchSemanticsNode()

        assertEquals(
            listOf("Refresh daily dashboard"),
            refreshNode.config.getOrNull(SemanticsProperties.ContentDescription)
        )
        assertNull(refreshNode.config.getOrNull(SemanticsProperties.StateDescription))
    }

    @Test
    fun `PmsChatScreen processing indicator exposes polite live region while processing`() {
        val gate = CompletableDeferred<BedDeskActionPlan>()
        val viewModel = PmsChatViewModel(
            repository = A11yFakeCloudbedsRepository(),
            aiOrchestrator = SuspendingAiOrchestrator(gate)
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Check arrivals")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("processing_indicator")
            .performScrollTo()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))

        gate.complete(
            BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "There are 2 arrivals today."
            )
        )
        composeTestRule.waitForIdle()
    }

    @Test
    fun `PmsChatScreen merges sender semantics for user and assistant turns without toolBadge and keeps card actions separate`() {
        val ai = QueueAiOrchestrator(
            ArrayDeque(
                listOf(
                    BedDeskActionPlan(
                        intent = PmsIntent.GENERAL_REPLY,
                        assistantMessage = "All 20 rooms are inspected and ready."
                    ),
                    BedDeskActionPlan(
                        intent = PmsIntent.SEARCH_RESERVATIONS,
                        assistantMessage = "Found Maria Lopez.",
                        guestNameQuery = "Lopez"
                    )
                )
            )
        )
        val viewModel = PmsChatViewModel(
            repository = A11yFakeCloudbedsRepository(),
            aiOrchestrator = ai
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Turn 1: User message + assistant GENERAL_REPLY (null toolBadge)
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Housekeeping status?")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        val messagesAfterTurn1 = viewModel.uiState.value.messages
        val userMessage = messagesAfterTurn1.last { it.sender == MessageSender.USER }
        val assistantMessage = messagesAfterTurn1.last { it.sender == MessageSender.ASSISTANT }

        // Verify user bubble merged node has "You", text, timestamp, and no liveRegion
        val userBubbleNode = composeTestRule.onNodeWithTag("chat_message_bubble_${userMessage.id}")
            .performScrollTo()
            .assertIsDisplayed()
            .fetchSemanticsNode()
        assertEquals(listOf("You"), userBubbleNode.config.getOrNull(SemanticsProperties.ContentDescription))
        val userTexts = userBubbleNode.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertTrue(userTexts.contains("Housekeeping status?"))
        assertTrue(userTexts.contains(userMessage.timestampLabel))
        assertNull(userBubbleNode.config.getOrNull(SemanticsProperties.LiveRegion))

        // Verify assistant bubble has "BedDesk", toolBadge, timestamp, message text, and no liveRegion
        val assistantBubbleNode = composeTestRule.onNodeWithTag("chat_message_bubble_${assistantMessage.id}")
            .performScrollTo()
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val assistantCd = assistantBubbleNode.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertEquals(listOf("BedDesk"), assistantCd)
        val assistantTexts = assistantBubbleNode.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertTrue(assistantTexts.contains("All 20 rooms are inspected and ready."))
        assertTrue(assistantTexts.contains(assistantMessage.timestampLabel))
        assertNull(assistantBubbleNode.config.getOrNull(SemanticsProperties.LiveRegion))

        // Verify dedicated polite live-region host announced the new assistant reply
        val liveRegionNodeAfterTurn1 = composeTestRule.onNodeWithTag("assistant_reply_live_region")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .fetchSemanticsNode()
        val announcement1 = liveRegionNodeAfterTurn1.config
            .getOrNull(SemanticsProperties.ContentDescription)
            ?.firstOrNull()
            .orEmpty()
        assertTrue(announcement1.contains("BedDesk"))
        assertTrue(announcement1.contains("All 20 rooms are inspected and ready."))

        // Turn 2: Assistant reply with interactive ReservationCard attachment
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Find Maria Lopez")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        val reservationReply = viewModel.uiState.value.messages.last { it.sender == MessageSender.ASSISTANT }
        composeTestRule.onNodeWithTag("chat_message_bubble_${reservationReply.id}")
            .performScrollTo()
            .assertIsDisplayed()
        // Attachment card interactive button remains separately focusable/clickable outside bubble
        composeTestRule.onNodeWithTag("reservation_card_RES-101")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("checkin_button_RES-101")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()

        val announcementAfterTurn2 = composeTestRule.onNodeWithTag("assistant_reply_live_region")
            .fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.ContentDescription)
            ?.firstOrNull()
            .orEmpty()
        assertTrue(announcementAfterTurn2.contains("BedDesk"))

        // Scrolling back up to historical dashboard does not change the live-region announcement
        composeTestRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("operations_summary_dashboard"))
        composeTestRule.onNodeWithTag("operations_summary_dashboard").assertIsDisplayed()
        composeTestRule.waitForIdle()
        val announcementAfterScroll = composeTestRule.onNodeWithTag("assistant_reply_live_region")
            .fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.ContentDescription)
            ?.firstOrNull()
            .orEmpty()
        assertEquals(announcementAfterTurn2, announcementAfterScroll)
    }

    @Test
    fun `PmsChatScreen chat ErrorNotice renders assertive live region`() {
        val viewModel = PmsChatViewModel(
            repository = A11yFakeCloudbedsRepository(failSearch = true),
            aiOrchestrator = QueueAiOrchestrator(
                ArrayDeque(
                    listOf(
                        BedDeskActionPlan(
                            intent = PmsIntent.SEARCH_RESERVATIONS,
                            assistantMessage = "Searching reservations.",
                            guestNameQuery = "Lopez"
                        )
                    )
                )
            )
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Search Lopez")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("error_info_card")
            .performScrollTo()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
    }

    @Test
    fun `ChatMessageRow exposes BedDesk sender and timestamp even when toolBadge is null or blank`() {
        val nullBadgeMsg = ChatMessage(
            id = "msg-null-badge",
            sender = MessageSender.ASSISTANT,
            text = "Guest checkout is complete.",
            timestampLabel = "10:42 AM",
            toolBadge = null
        )
        val blankBadgeMsg = ChatMessage(
            id = "msg-blank-badge",
            sender = MessageSender.ASSISTANT,
            text = "Room 204 is clean.",
            timestampLabel = "10:45 AM",
            toolBadge = "   "
        )
        val userMsg = ChatMessage(
            id = "msg-user",
            sender = MessageSender.USER,
            text = "Thanks!",
            timestampLabel = "10:46 AM",
            toolBadge = null
        )

        composeTestRule.setContent {
            BedDeskTheme {
                androidx.compose.foundation.layout.Column {
                    listOf(nullBadgeMsg, blankBadgeMsg, userMsg).forEach { msg ->
                        ChatMessageRow(
                            message = msg,
                            isProcessing = false,
                            onCheckIn = {},
                            onCheckOut = {},
                            onEditReservation = {},
                            onPayReservation = {},
                            onViewFolio = {},
                            onRetryRefreshBalance = {},
                            onRefineSearch = {},
                            onLoadMoreReservations = {},
                            onSelectRoomType = {},
                            onSelectBookingRatePlan = {},
                            onOpenBookingEditor = {},
                            onConfirmCreateBooking = {},
                            onSelectRatePlan = {},
                            onConfirmPendingAction = {},
                            onCancelPendingAction = {}
                        )
                    }
                }
            }
        }

        val nullBadgeNode = composeTestRule.onNodeWithTag("chat_message_bubble_msg-null-badge")
            .assertIsDisplayed()
            .fetchSemanticsNode()
        assertEquals(
            listOf("BedDesk", "10:42 AM"),
            nullBadgeNode.config.getOrNull(SemanticsProperties.ContentDescription)
        )
        assertEquals(
            listOf("Guest checkout is complete."),
            nullBadgeNode.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        )
        assertNull(nullBadgeNode.config.getOrNull(SemanticsProperties.LiveRegion))

        val blankBadgeNode = composeTestRule.onNodeWithTag("chat_message_bubble_msg-blank-badge")
            .assertIsDisplayed()
            .fetchSemanticsNode()
        assertEquals(
            listOf("BedDesk", "10:45 AM"),
            blankBadgeNode.config.getOrNull(SemanticsProperties.ContentDescription)
        )
        assertEquals(
            listOf("Room 204 is clean."),
            blankBadgeNode.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        )
        assertNull(blankBadgeNode.config.getOrNull(SemanticsProperties.LiveRegion))

        val userNode = composeTestRule.onNodeWithTag("chat_message_bubble_msg-user")
            .assertIsDisplayed()
            .fetchSemanticsNode()
        assertEquals(
            listOf("You"),
            userNode.config.getOrNull(SemanticsProperties.ContentDescription)
        )
        assertEquals(
            listOf("Thanks!", "10:46 AM"),
            userNode.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        )
        assertNull(userNode.config.getOrNull(SemanticsProperties.LiveRegion))
    }
}

private class SuspendingAiOrchestrator(
    private val deferred: CompletableDeferred<BedDeskActionPlan>
) : BedDeskAiOrchestrator() {
    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> = Result.success(deferred.await())

    override fun streamConciseReply(prompt: String): Flow<String> = flowOf("")
}

private class QueueAiOrchestrator(
    private val plans: ArrayDeque<BedDeskActionPlan>
) : BedDeskAiOrchestrator() {
    private var lastPlan: BedDeskActionPlan = BedDeskActionPlan(
        intent = PmsIntent.GENERAL_REPLY,
        assistantMessage = "Ready."
    )

    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> {
        if (plans.isNotEmpty()) {
            lastPlan = plans.removeFirst()
        }
        return Result.success(lastPlan)
    }

    override fun streamConciseReply(prompt: String): Flow<String> = flowOf(lastPlan.assistantMessage)
}

private class A11yFakeCloudbedsRepository(
    private val failSearch: Boolean = false
) : CloudbedsRepository() {
    private val sampleReservation = ReservationSummary(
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
                upcomingCheckIns = listOf(sampleReservation)
            )
        )

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        if (failSearch) {
            return Result.failure(IllegalStateException("Cloudbeds service unavailable"))
        }
        return Result.success(listOf(sampleReservation))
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
}
