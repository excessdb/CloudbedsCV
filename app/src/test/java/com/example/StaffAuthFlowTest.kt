package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSummary
import com.example.data.repository.CloudbedsRepository
import com.example.ui.components.ConnectionStatusSheet
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class StaffAuthFlowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `viewModel signInStaff authenticates staff and refreshes dashboard then signOutStaff clears state`() =
        runTest {
            val testDispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            try {
                val repo = FakeStaffAuthRepository(proxyConfigured = true)
                val viewModel = PmsChatViewModel(repo, NoOpAiOrchestrator())
                advanceUntilIdle()

                assertFalse(viewModel.uiState.value.connectionStatus.staffSignedIn)
                assertFalse(viewModel.uiState.value.connectionStatus.apiKeyConfigured)
                assertNull(viewModel.uiState.value.dashboardSummary)

                viewModel.signInStaff("desk@hotel.com", "valid-pass")
                advanceUntilIdle()

                val signedInStatus = viewModel.uiState.value.connectionStatus
                assertTrue(signedInStatus.staffSignedIn)
                assertTrue(signedInStatus.apiKeyConfigured)
                assertEquals("desk@hotel.com", signedInStatus.staffEmail)
                assertNull(signedInStatus.authErrorMessage)
                assertEquals(78f, viewModel.uiState.value.dashboardSummary?.occupancyPercent)

                viewModel.signOutStaff()
                advanceUntilIdle()

                val signedOutStatus = viewModel.uiState.value.connectionStatus
                assertFalse(signedOutStatus.staffSignedIn)
                assertFalse(signedOutStatus.apiKeyConfigured)
                assertNull(signedOutStatus.staffEmail)
                assertNull(signedOutStatus.property)
                assertNull(viewModel.uiState.value.dashboardSummary)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `viewModel signInStaff surfaces sanitized error on failure and rejects blank input`() =
        runTest {
            val testDispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            try {
                val repo = FakeStaffAuthRepository(
                    proxyConfigured = true,
                    signInFailureMessage = "Invalid credentials for secret-pass-123"
                )
                val viewModel = PmsChatViewModel(repo, NoOpAiOrchestrator())
                advanceUntilIdle()

                viewModel.signInStaff("", "")
                assertEquals(
                    "Enter both your staff email and password to sign in.",
                    viewModel.uiState.value.connectionStatus.authErrorMessage
                )

                viewModel.signInStaff("desk@hotel.com", "secret-pass-123")
                advanceUntilIdle()

                val err = viewModel.uiState.value.connectionStatus.authErrorMessage.orEmpty()
                assertTrue(err.isNotBlank())
                assertFalse("Error message must never echo password", err.contains("secret-pass-123"))
                assertFalse(viewModel.uiState.value.connectionStatus.staffSignedIn)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `ConnectionStatusSheet renders staff sign-in form and submits email and password`() {
        var submittedEmail: String? = null
        var submittedPassword: String? = null

        composeTestRule.setContent {
            BedDeskTheme {
                ConnectionStatusSheet(
                    status = CloudbedsConnectionStatus(
                        apiKeyConfigured = false,
                        maskedApiKey = "Staff sign-in required",
                        proxyConfigured = true,
                        staffSignedIn = false,
                        authErrorMessage = "Invalid staff credentials"
                    ),
                    onDismiss = {},
                    onRefresh = {},
                    onSignIn = { email, password ->
                        submittedEmail = email
                        submittedPassword = password
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Staff Sign-In Required").assertIsDisplayed()
        composeTestRule.onNodeWithTag("staff_auth_error").assertIsDisplayed()
        composeTestRule.onNodeWithTag("staff_sign_in_button").performScrollTo().assertIsNotEnabled()

        composeTestRule.onNodeWithTag("staff_email_input").performScrollTo().performTextInput("frontdesk@hotel.com")
        composeTestRule.onNodeWithTag("staff_password_input").performScrollTo().performTextInput("s3cr3t!")
        composeTestRule.onNodeWithTag("staff_sign_in_button").performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertEquals("frontdesk@hotel.com", submittedEmail)
        assertEquals("s3cr3t!", submittedPassword)
    }

    @Test
    fun `ConnectionStatusSheet renders signed-in staff email and sign-out action`() {
        var signedOut = false

        composeTestRule.setContent {
            BedDeskTheme {
                ConnectionStatusSheet(
                    status = CloudbedsConnectionStatus(
                        apiKeyConfigured = true,
                        maskedApiKey = "Proxy Auth (manager@hotel.com)",
                        proxyBaseUrl = "https://proxy.hotel.example/api/v1.3",
                        proxyConfigured = true,
                        staffSignedIn = true,
                        staffEmail = "manager@hotel.com"
                    ),
                    onDismiss = {},
                    onRefresh = {},
                    onSignOut = { signedOut = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Authenticated PMS Proxy Active").assertIsDisplayed()
        composeTestRule.onNodeWithTag("staff_signed_in_email").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("staff_sign_out_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(signedOut)
    }

    private class FakeStaffAuthRepository(
        private val proxyConfigured: Boolean,
        private val signInFailureMessage: String? = null
    ) : CloudbedsRepository() {
        private var signedInEmail: String? = null

        override fun isProxyConfigured(): Boolean = proxyConfigured
        override fun isStaffSignedIn(): Boolean = signedInEmail != null
        override fun currentStaffEmail(): String? = signedInEmail
        override fun isApiKeyConfigured(): Boolean = proxyConfigured && signedInEmail != null
        override fun proxyEndpointLabel(): String =
            if (proxyConfigured) "https://proxy.hotel.example/api/v1.3" else "Not configured"
        override fun maskedApiKey(): String =
            signedInEmail?.let { "Proxy Auth ($it)" } ?: "Staff sign-in required"

        override suspend fun signInStaff(email: String, password: String): Result<String> {
            signInFailureMessage?.let { return Result.failure(IllegalStateException(it)) }
            signedInEmail = email.trim()
            return Result.success(email.trim())
        }

        override fun signOutStaff() {
            signedInEmail = null
        }

        override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus {
            return CloudbedsConnectionStatus(
                apiKeyConfigured = isApiKeyConfigured(),
                maskedApiKey = maskedApiKey(),
                property = if (isApiKeyConfigured()) {
                    PropertySummary(
                        propertyId = "177810",
                        propertyName = "Grand Harbor Hotel",
                        currencyCode = "USD",
                        timezone = "America/Los_Angeles"
                    )
                } else {
                    null
                },
                proxyBaseUrl = proxyEndpointLabel(),
                mcpEndpointUrl = "https://proxy.hotel.example/mcp",
                proxyConfigured = proxyConfigured,
                staffSignedIn = isStaffSignedIn(),
                staffEmail = signedInEmail
            )
        }

        override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> {
            return Result.success(
                DailyDashboardSummary(
                    dateLabel = todayDate,
                    occupancyPercent = 78f,
                    occupiedRooms = 39,
                    totalRooms = 50,
                    availableRooms = 11,
                    arrivalsCount = 6,
                    departuresCount = 4,
                    inHouseCount = 39,
                    upcomingCheckIns = emptyList()
                )
            )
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
            BedDeskActionPlan(intent = PmsIntent.GENERAL_REPLY, assistantMessage = "OK")
        )

        override fun streamConciseReply(prompt: String): Flow<String> = flowOf("OK")
    }
}
