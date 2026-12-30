package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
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
import com.example.data.model.McpToolInfo
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.repository.CloudbedsRepository
import com.example.ui.components.AdminSettingsSheet
import com.example.ui.components.GuidedBookingAttachmentCard
import com.example.ui.components.OperationsSummaryDashboard
import com.example.ui.components.PaymentReceiptAttachmentCard
import com.example.ui.components.RatePlansListAttachmentCard
import com.example.ui.components.ReservationsListAttachmentCard
import com.example.ui.components.SearchReservationsSheet
import com.example.ui.components.SimpleInfoAttachmentCard
import com.example.ui.screens.PmsChatScreen
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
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
class AccessibilitySemanticsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun hasButtonRole(): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun hasClickLabel(expectedLabel: String): SemanticsMatcher =
        SemanticsMatcher("OnClick label equals '$expectedLabel'") { node ->
            node.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == expectedLabel
        }

    private fun hasStateDescription(expected: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected)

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

    private val sampleSummary = DailyDashboardSummary(
        dateLabel = "2026-11-16",
        occupancyPercent = 75f,
        occupiedRooms = 15,
        totalRooms = 20,
        availableRooms = 5,
        inHouseCount = 15,
        arrivalsCount = 1,
        departuresCount = 3,
        upcomingCheckIns = listOf(sampleReservation)
    )

    @Test
    fun `dashboard header exposes single toggle button with stateDescription and heading semantics`() {
        var expanded by mutableStateOf(true)
        var refreshClicks = 0
        var inspectClicks = 0
        var checkInClicks = 0

        composeTestRule.setContent {
            BedDeskTheme {
                OperationsSummaryDashboard(
                    summary = sampleSummary,
                    apiKeyConfigured = true,
                    isLoading = false,
                    errorMessage = null,
                    expanded = expanded,
                    onToggleExpand = { expanded = !expanded },
                    onRefresh = { refreshClicks++ },
                    onCheckIn = { checkInClicks++ },
                    onInspectReservation = { inspectClicks++ },
                    onOpenConnectionSheet = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Single expand toggle with Role.Button, heading(), action label, and "Expanded" state
        composeTestRule.onNodeWithTag("dashboard_expand_toggle")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .assert(isHeading())
            .assert(hasStateDescription("Expanded"))
            .assert(hasClickLabel("Collapse summary dashboard"))

        // Chevron is decorative (no duplicate focus stop with contentDescription)
        composeTestRule.onAllNodesWithContentDescription("Collapse summary dashboard").assertCountEquals(0)
        composeTestRule.onAllNodesWithContentDescription("Expand summary dashboard").assertCountEquals(0)

        // Heading inside expanded dashboard content
        composeTestRule.onNodeWithText("UPCOMING CHECK-INS TODAY (1)")
            .assertIsDisplayed()
            .assert(isHeading())

        // Refresh button is an independent sibling control
        composeTestRule.onNodeWithTag("dashboard_refresh_button")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .performClick()
        assertEquals(1, refreshClicks)

        // UpcomingCheckInRow exposes Role.Button + actionLabel while preserving child Check In button
        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-101")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .assert(hasClickLabel("Inspect reservation for Maria Lopez"))
            .performClick()
        assertEquals(1, inspectClicks)

        composeTestRule.onNodeWithTag("dashboard_checkin_btn_RES-101")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .performClick()
        assertEquals(1, checkInClicks)

        // Clicking toggle switches stateDescription to "Collapsed" and updates click label
        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_expand_toggle")
            .assert(hasStateDescription("Collapsed"))
            .assert(hasClickLabel("Expand summary dashboard"))
    }

    @Test
    fun `dashboard unconfigured api key card exposes button role and action label`() {
        var openConnectionClicks = 0

        composeTestRule.setContent {
            BedDeskTheme {
                OperationsSummaryDashboard(
                    summary = null,
                    apiKeyConfigured = false,
                    isLoading = false,
                    errorMessage = null,
                    expanded = true,
                    onToggleExpand = {},
                    onRefresh = {},
                    onCheckIn = {},
                    onInspectReservation = {},
                    onOpenConnectionSheet = { openConnectionClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Add CLOUDBEDS_API_KEY", substring = true)
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .assert(hasClickLabel("Open connection status"))
            .performClick()
        assertEquals(1, openConnectionClicks)
    }

    @Test
    fun `chat screen titles expose heading semantics and custom clickable targets expose button roles`() {
        val fakeRepo = UnconfiguredCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, NoOpAiOrchestrator())
        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Devon",
                guestLastName = "Brooks",
                guestEmail = "devon@example.com",
                checkInDate = "2026-11-22",
                checkOutDate = "2026-11-25"
            )
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Screen titles expose heading()
        composeTestRule.onNodeWithText("BedDesk")
            .assertIsDisplayed()
            .assert(isHeading())
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk")
            .assertIsDisplayed()
            .assert(isHeading())

        // Secrets warning banner exposes Role.Button and actionLabel
        composeTestRule.onNodeWithTag("secrets_warning_banner")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .assert(hasClickLabel("Open connection status"))

        // Connection status button exposes Role.Button and actionLabel
        composeTestRule.onNodeWithTag("connection_status_button")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .assert(hasClickLabel("Open connection status"))

        // Quick prompt chip exposes Role.Button and actionLabel
        composeTestRule.onNodeWithText("Show confirmed arrivals today")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .assert(hasClickLabel("Send quick prompt"))

        // Booking draft chip exposes Role.Button and actionLabel while keeping Close IconButton separate
        composeTestRule.onNodeWithText("Booking Draft (2/4)")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .assert(hasClickLabel("Edit booking draft"))

        composeTestRule.onNodeWithContentDescription("Clear selected context")
            .assertIsDisplayed()
            .assert(hasButtonRole())
            .assertHasClickAction()
    }

    @Test
    fun `all five chat attachment card headers expose heading semantics`() {
        val sampleRatePlan = RatePlan(
            rateId = "RP-BAR",
            name = "Best Available Rate",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 189.0,
            currency = "USD"
        )
        val sampleReceipt = PaymentReceipt(
            transactionId = "TXN-123",
            reservationId = "RES-101",
            amount = 140.0,
            currency = "USD",
            paymentType = "card",
            isDeposit = false,
            note = "Paid at front desk",
            statusMessage = "Posted"
        )

        composeTestRule.setContent {
            BedDeskTheme {
                androidx.compose.foundation.layout.Column {
                    ReservationsListAttachmentCard(
                        reservations = listOf(sampleReservation),
                        filter = ReservationSearchFilter(guestName = "Lopez"),
                        onCheckIn = {},
                        onCheckOut = {},
                        onEdit = {},
                        onPay = {},
                        onRefineSearch = {}
                    )
                    GuidedBookingAttachmentCard(
                        draft = BookingDraft(),
                        roomTypes = emptyList(),
                        ratePlans = emptyList(),
                        isSubmitting = false,
                        onSelectRoomType = {},
                        onSelectRatePlan = {},
                        onOpenDetailsEditor = {},
                        onConfirmCreate = {}
                    )
                    RatePlansListAttachmentCard(
                        ratePlans = listOf(sampleRatePlan),
                        selectedRateId = null,
                        onSelectRatePlan = {}
                    )
                    PaymentReceiptAttachmentCard(receipt = sampleReceipt)
                    SimpleInfoAttachmentCard(
                        title = "Property Notice",
                        body = "Pool closes at 10 PM."
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("RESERVATION RESULTS (1)").assert(isHeading())
        composeTestRule.onNodeWithText("CONVERSATIONAL BOOKING").assert(isHeading())
        composeTestRule.onNodeWithText("AVAILABLE RATE PLANS (1)").assert(isHeading())
        composeTestRule.onNodeWithText("PAYMENT POSTED").assert(isHeading())
        composeTestRule.onNodeWithText("Property Notice").assert(isHeading())
    }

    @Test
    fun `admin settings sheet title and section headers expose heading semantics`() {
        composeTestRule.setContent {
            BedDeskTheme {
                AdminSettingsSheet(
                    settings = AdminAutomationSettings(),
                    onDismiss = {},
                    onUpdateSettings = {},
                    onAddKeywordRule = { _, _ -> },
                    onRemoveKeywordRule = {},
                    onResetDefaults = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Advanced Admin Settings")
            .assertIsDisplayed()
            .assert(isHeading())
        composeTestRule.onNodeWithText("Booking & Room Substitution Policy")
            .performScrollTo()
            .assert(isHeading())
        composeTestRule.onNodeWithText("Tone, Translations & Content Source")
            .performScrollTo()
            .assert(isHeading())
        composeTestRule.onNodeWithText("Sentiment & Escalation Actions")
            .performScrollTo()
            .assert(isHeading())
        composeTestRule.onNodeWithText("Keywords & Quick Commands")
            .performScrollTo()
            .assert(isHeading())
    }

    @Test
    fun `modal action sheet header exposes heading semantics`() {
        var dismissed = false
        composeTestRule.setContent {
            BedDeskTheme {
                SearchReservationsSheet(
                    onDismiss = { dismissed = true },
                    onSearch = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Search Cloudbeds Reservations")
            .assertIsDisplayed()
            .assert(isHeading())

        composeTestRule.onNodeWithContentDescription("Close panel")
            .assert(hasButtonRole())
            .performClick()
        assertTrue(dismissed)
    }
}

private class NoOpAiOrchestrator : BedDeskAiOrchestrator() {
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
            assistantMessage = "Ready."
        )
    )

    override fun streamConciseReply(prompt: String): Flow<String> = flowOf("Ready.")
}

private class UnconfiguredCloudbedsRepository : CloudbedsRepository() {
    override fun isApiKeyConfigured(): Boolean = false
    override fun maskedApiKey(): String = ""

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = false,
            maskedApiKey = "",
            property = PropertySummary("PROP-1", "Grand Harbor Hotel", "USD", "$", "America/Los_Angeles"),
            mcpReachable = false,
            mcpStatusMessage = "API key missing",
            mcpTools = listOf(McpToolInfo("search_docs", "Search Cloudbeds docs"))
        )

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> =
        Result.failure(IllegalStateException("API key missing"))

    override suspend fun getRoomTypes(startDate: String?, endDate: String?): Result<List<RoomTypeInfo>> =
        Result.success(emptyList())

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> =
        Result.success(emptyList())
}
