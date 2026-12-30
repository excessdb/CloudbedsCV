package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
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
import com.example.data.model.ReservationSummary
import com.example.data.model.ReservationSearchFilter
import com.example.data.repository.CloudbedsRepository
import com.example.ui.screens.PmsChatScreen
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class PlainLanguagePresenterUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `strings xml secrets_missing_banner contains no developer identifiers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val banner = context.getString(R.string.secrets_missing_banner)
        assertFalse(banner.contains("CLOUDBEDS_API_KEY"))
        assertFalse(banner.contains("AI Studio Secrets"))
        assertFalse(banner.contains("BuildConfig"))
    }

    @Test
    fun `top bar and connection sheet hide developer identifiers and collapse technical details by default`() {
        val fakeRepo = PresenterFakeRepository(apiConfigured = true)
        val viewModel = PmsChatViewModel(fakeRepo, PresenterFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Header shows plain-language property subtitle instead of MCP Live / Cloudbeds API
        composeTestRule.onNodeWithText("Grand Harbor Hotel · Connected").assertIsDisplayed()
        composeTestRule.onNodeWithText("MCP Live", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Cloudbeds API & MCP", substring = true).assertDoesNotExist()

        // Open Property Connection sheet
        composeTestRule.onNodeWithTag("connection_status_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Property Connection").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connected to Live Property").assertIsDisplayed()
        composeTestRule.onNodeWithText("BuildConfig", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("CLOUDBEDS_API_KEY", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("AI Studio Secrets", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("developers.cloudbeds.com/mcp", substring = true).assertDoesNotExist()

        // Technical details are collapsed by default
        composeTestRule.onNodeWithTag("connection_technical_details_content").assertDoesNotExist()

        // Expanding Technical details reveals masked key and discovered tools
        composeTestRule.onNodeWithTag("connection_technical_details_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("connection_technical_details_content").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("cbat_…hdFH", substring = true).assertIsDisplayed()
    }

    @Test
    fun `payment sheet shows human-readable labels, submits raw master key, and renders Mastercard receipt with PAYMENT UPDATE badge`() {
        val fakeRepo = PresenterFakeRepository(apiConfigured = true)
        val viewModel = PmsChatViewModel(fakeRepo, PresenterFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_payment_chip").performClick()
        composeTestRule.waitForIdle()

        // Human-readable payment method chips
        composeTestRule.onNodeWithText("Mastercard").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Credit Card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Bank Transfer").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("American Express").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("payment_reservation_search_input").performScrollTo().performTextInput("48219")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_live_search_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_reservation_option_48219").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("payment_amount_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("payment_amount_input").performTextInput("240.00")
        composeTestRule.onNodeWithText("Mastercard").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("submit_payment_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Underlying API still receives raw "master" key
        assertEquals("master", fakeRepo.lastSubmittedPaymentType)

        // Chat badge and receipt card display plain-language labels
        composeTestRule.onNodeWithText("PAYMENT UPDATE").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("postPayment", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("$240.00 via Mastercard").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `payment failure renders plain-language error card with collapsed Technical details that expands on tap`() {
        val fakeRepo = PresenterFakeRepository(
            apiConfigured = true,
            paymentError = IllegalStateException("Payment gateway declined (402)")
        )
        val viewModel = PmsChatViewModel(fakeRepo, PresenterFakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        viewModel.processPayment(
            reservationId = "48219",
            amount = 240.0,
            paymentType = "master",
            description = null,
            isDeposit = false
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("PAYMENT UPDATE").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Could not record payment").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Show technical details").performScrollTo().assertIsDisplayed()

        // Raw diagnostic message is hidden by default
        composeTestRule.onNodeWithText("Payment gateway declined (402)", substring = true).assertDoesNotExist()

        // Tapping Technical details reveals raw diagnostic message
        composeTestRule.onNodeWithTag("technical_details_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Hide technical details").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Payment gateway declined (402)", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `ai failure hides Gemini AI Logic and AI Orchestration Error and puts raw cause in Technical details`() {
        val fakeRepo = PresenterFakeRepository(apiConfigured = true)
        val failingAi = PresenterFakeAiOrchestrator(
            failure = IllegalStateException("Vertex backend 503 unavailable")
        )
        val viewModel = PmsChatViewModel(fakeRepo, failingAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Hello BedDesk")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Assistant temporarily unavailable").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Gemini AI Logic", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("AI Orchestration Error", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Vertex backend 503 unavailable", substring = true).assertDoesNotExist()

        composeTestRule.onNodeWithTag("technical_details_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Vertex backend 503 unavailable", substring = true).performScrollTo().assertIsDisplayed()
    }
}

private class PresenterFakeAiOrchestrator(
    private val failure: Throwable? = null
) : BedDeskAiOrchestrator() {
    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> {
        failure?.let { return Result.failure(it) }
        return Result.success(
            BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Ready to assist."
            )
        )
    }

    override fun streamConciseReply(prompt: String): Flow<String> = flowOf("Ready to assist.")
}

private class PresenterFakeRepository(
    private val apiConfigured: Boolean = true,
    private val paymentError: Throwable? = null
) : CloudbedsRepository() {

    var lastSubmittedPaymentType: String? = null

    override fun isApiKeyConfigured(): Boolean = apiConfigured
    override fun maskedApiKey(): String = if (apiConfigured) "cbat_…hdFH" else "Not configured"

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = apiConfigured,
            maskedApiKey = maskedApiKey(),
            property = if (apiConfigured) {
                PropertySummary("PROP-1", "Grand Harbor Hotel", "USD", "$", "America/Los_Angeles")
            } else {
                null
            },
            mcpReachable = apiConfigured,
            mcpStatusMessage = if (apiConfigured) "Connected (1 tool discovered)" else "Not connected",
            mcpTools = if (apiConfigured) listOf(McpToolInfo("search_docs", "Search docs")) else emptyList()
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
                upcomingCheckIns = emptyList()
            )
        )

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> =
        Result.success(
            listOf(ReservationSummary(reservationId = "48219", guestName = "Jordan Blake", balanceDue = 240.0))
        )

    override suspend fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ): Result<PaymentReceipt> {
        lastSubmittedPaymentType = paymentType
        paymentError?.let { return Result.failure(it) }
        return Result.success(
            PaymentReceipt(
                transactionId = "TXN-48219",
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
