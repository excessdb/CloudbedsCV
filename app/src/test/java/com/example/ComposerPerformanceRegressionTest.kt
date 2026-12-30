package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.PmsDateUtils
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.repository.CloudbedsRepository
import com.example.ui.screens.PmsChatScreen
import com.example.ui.state.LocalRecompositionTracker
import com.example.ui.state.PmsChatUiState
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h2400dp")
class ComposerPerformanceRegressionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun hasTestTagPrefix(prefix: String): SemanticsMatcher =
        SemanticsMatcher("TestTag starts with '$prefix'") { node ->
            val tag = node.config.getOrElse(SemanticsProperties.TestTag) { "" }
            tag.startsWith(prefix)
        }

    @Test
    fun `PmsChatUiState does not contain inputText`() {
        val declaredFieldNames = PmsChatUiState::class.java.declaredFields.map { it.name }
        assertFalse(
            "inputText must stay isolated from PmsChatUiState to prevent root screen recompositions",
            declaredFieldNames.contains("inputText")
        )
    }

    @Test
    fun `typing 20 characters causes zero recompositions of screen content, dashboard, and message rows while bounding 50 reservations to 5 initially`() {
        val fakeRepo = PerfFakeCloudbedsRepository(reservationCount = 50, ratePlanCount = 12)
        val viewModel = PmsChatViewModel(fakeRepo, PerfFakeAiOrchestrator())

        val counts = mutableMapOf<String, Int>()

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalRecompositionTracker provides { name ->
                    counts[name] = (counts[name] ?: 0) + 1
                }
            ) {
                BedDeskTheme {
                    PmsChatScreen(viewModel = viewModel)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Populate 10+ messages (welcome + 4 user/assistant pairs + 50-item reservation search)
        repeat(4) { i ->
            viewModel.sendUserMessage("Status check #$i")
            composeTestRule.waitForIdle()
        }
        viewModel.searchReservations(ReservationSearchFilter())
        composeTestRule.waitForIdle()

        assertTrue(
            "Expected at least 10 messages loaded",
            viewModel.uiState.value.messages.size >= 10
        )

        // Confirm only 5 ReservationCard nodes compose initially when 50 are returned
        val initialReservationNodes = composeTestRule
            .onAllNodes(hasTestTagPrefix("reservation_card_"))
            .fetchSemanticsNodes()
            .size
        assertEquals(5, initialReservationNodes)

        // Reset counters right before typing 20 characters
        counts.clear()
        val inputNode = composeTestRule.onNodeWithTag("chat_input_field")
        val typed = "Check arrival guests" // 20 characters
        assertEquals(20, typed.length)
        typed.forEach { ch ->
            inputNode.performTextInput(ch.toString())
            composeTestRule.waitForIdle()
        }

        val screenRecompositions = counts["PmsChatScreenContent"] ?: 0
        val dashboardRecompositions = counts["OperationsSummaryDashboard"] ?: 0
        val messageRowRecompositions = counts["ChatMessageRow"] ?: 0

        println(
            "POST_FIX_METRICS: PmsChatScreenContent=$screenRecompositions, " +
                "OperationsSummaryDashboard=$dashboardRecompositions, " +
                "ChatMessageRow=$messageRowRecompositions, " +
                "InitialReservationCards=$initialReservationNodes, " +
                "MessagesLoaded=${viewModel.uiState.value.messages.size}"
        )

        assertEquals(typed, viewModel.inputText.value)
        assertEquals("PmsChatScreenContent must not recompose on keystrokes", 0, screenRecompositions)
        assertEquals("OperationsSummaryDashboard must not recompose on keystrokes", 0, dashboardRecompositions)
        assertEquals("ChatMessageRow must not recompose on keystrokes", 0, messageRowRecompositions)

        // Expand all 50 reservation cards on demand
        composeTestRule.onNodeWithTag("reservations_toggle_expand_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        val expandedReservationNodes = composeTestRule
            .onAllNodes(hasTestTagPrefix("reservation_card_"))
            .fetchSemanticsNodes()
            .size
        assertEquals(50, expandedReservationNodes)

        // Collapse back to 5
        composeTestRule.onNodeWithTag("reservations_toggle_expand_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        val collapsedReservationNodes = composeTestRule
            .onAllNodes(hasTestTagPrefix("reservation_card_"))
            .fetchSemanticsNodes()
            .size
        assertEquals(5, collapsedReservationNodes)
    }

    @Test
    fun `rate plans attachment caps initial cards to 5 and expands on toggle`() {
        val fakeRepo = PerfFakeCloudbedsRepository(reservationCount = 5, ratePlanCount = 12)
        val viewModel = PmsChatViewModel(fakeRepo, PerfFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.loadRatePlans()
        composeTestRule.waitForIdle()

        val initialRatePlans = composeTestRule
            .onAllNodes(hasTestTagPrefix("rate_plan_card_"))
            .fetchSemanticsNodes()
            .size
        assertEquals(5, initialRatePlans)

        composeTestRule.onNodeWithTag("rate_plans_toggle_expand_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        val expandedRatePlans = composeTestRule
            .onAllNodes(hasTestTagPrefix("rate_plan_card_"))
            .fetchSemanticsNodes()
            .size
        assertEquals(12, expandedRatePlans)
    }

    @Test
    fun `no expand toggle shown when reservation or rate plan lists have 5 or fewer items`() {
        val fakeRepo = PerfFakeCloudbedsRepository(reservationCount = 5, ratePlanCount = 5)
        val viewModel = PmsChatViewModel(fakeRepo, PerfFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.searchReservations(ReservationSearchFilter())
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodes(hasTestTagPrefix("reservations_toggle_expand_button"))
                .fetchSemanticsNodes().size
        )
        assertEquals(
            5,
            composeTestRule.onAllNodes(hasTestTagPrefix("reservation_card_"))
                .fetchSemanticsNodes().size
        )

        viewModel.loadRatePlans()
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodes(hasTestTagPrefix("rate_plans_toggle_expand_button"))
                .fetchSemanticsNodes().size
        )
        assertEquals(
            5,
            composeTestRule.onAllNodes(hasTestTagPrefix("rate_plan_card_"))
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun `sendUserMessage clears inputText only when overrideText is null`() {
        val fakeRepo = PerfFakeCloudbedsRepository(reservationCount = 2, ratePlanCount = 2)
        val viewModel = PmsChatViewModel(fakeRepo, PerfFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.updateInputText("Draft message")
        assertEquals("Draft message", viewModel.inputText.value)

        // Override text should not clear draft inputText
        viewModel.sendUserMessage(overrideText = "Quick prompt")
        composeTestRule.waitForIdle()
        assertEquals("Draft message", viewModel.inputText.value)

        // Sending without override should read and clear inputText
        viewModel.sendUserMessage()
        composeTestRule.waitForIdle()
        assertEquals("", viewModel.inputText.value)
    }

    @Test
    fun `PmsDateUtils ThreadLocal formatters isolate timezones and compute nights accurately`() {
        val fixedInstant = Date(1794873600000L) // 2026-11-17T00:00:00Z
        assertEquals("2026-11-17", PmsDateUtils.todayIso("UTC", fixedInstant))
        assertEquals("2026-11-16", PmsDateUtils.todayIso("America/Los_Angeles", fixedInstant))
        assertEquals("2026-11-17 (Tuesday)", PmsDateUtils.todayWithWeekday("UTC", fixedInstant))
        assertEquals("2026-11-16 (Monday)", PmsDateUtils.todayWithWeekday("America/Los_Angeles", fixedInstant))
        assertEquals(3, PmsDateUtils.calculateNights("2026-11-16", "2026-11-19"))
        assertEquals("2026-11-20", PmsDateUtils.addDaysIso("2026-11-17", 3))
    }
}

private class PerfFakeAiOrchestrator : BedDeskAiOrchestrator() {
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
            assistantMessage = "Acknowledged: $userMessage"
        )
    )

    override fun streamConciseReply(prompt: String): Flow<String> = flowOf("Ready.")
}

private class PerfFakeCloudbedsRepository(
    reservationCount: Int = 50,
    ratePlanCount: Int = 12
) : CloudbedsRepository() {
    private val reservations = (1..reservationCount).map { i ->
        ReservationSummary(
            reservationId = "RES-${1000 + i}",
            guestName = "Guest $i",
            guestFirstName = "Guest",
            guestLastName = "$i",
            guestEmail = "guest$i@example.com",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-19",
            roomTypeName = "Deluxe King",
            ratePlanName = "Best Available Rate",
            totalAmount = 540.0,
            balanceDue = 140.0,
            currency = "USD"
        )
    }

    private val ratePlans = (1..ratePlanCount).map { i ->
        RatePlan(
            rateId = "RP-$i",
            name = "Rate Plan $i",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 180.0 + i,
            currency = "USD",
            cancellationPolicy = "24h Free Cancel",
            mealPlan = "Breakfast Included"
        )
    }

    override fun isApiKeyConfigured(): Boolean = true
    override fun maskedApiKey(): String = "cbat_…perf"

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = true,
            maskedApiKey = "cbat_…perf",
            property = PropertySummary("PROP-1", "Grand Harbor Hotel", "USD", "$", "America/Los_Angeles"),
            mcpReachable = true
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
                arrivalsCount = 5,
                departuresCount = 3,
                upcomingCheckIns = reservations.take(2)
            )
        )

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> =
        Result.success(reservations)

    override suspend fun searchReservationsPage(
        filter: ReservationSearchFilter,
        pageNumber: Int,
        pageSize: Int
    ): Result<ReservationSearchPage> = Result.success(
        ReservationSearchPage(
            reservations = reservations,
            pageNumber = pageNumber,
            pageSize = maxOf(pageSize, reservations.size),
            pageCount = reservations.size,
            totalCount = reservations.size
        )
    )

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> =
        Result.success(ratePlans)
}
