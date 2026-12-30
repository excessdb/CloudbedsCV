package com.example

import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import android.os.Looper
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStore
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSummary
import com.example.data.remote.CloudbedsApiClient
import com.example.data.remote.CloudbedsMcpClient
import com.example.data.repository.CloudbedsRepository
import com.example.ui.screens.PmsChatScreen
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class CloudbedsConnectionSetupTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(CloudbedsConnectionStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun legacyKeyIsRemovedWithoutLosingPropertySelection() {
        val prefs = context.getSharedPreferences(CloudbedsConnectionStore.PREFS_NAME, Context.MODE_PRIVATE)
        val property = PropertySummary("31200", "Grand Harbor Hotel", "USD", "$", "America/New_York")
        CloudbedsConnectionStore(context).savePropertySelection("31200", property)
        for (legacy in listOf("v1:QUJDRA==", "v1:AAAA_tampered_ciphertext")) {
            prefs.edit().putString(CloudbedsConnectionStore.KEY_ENCRYPTED_API_KEY, legacy).commit()
            val store = CloudbedsConnectionStore(context)
            assertFalse(prefs.contains(CloudbedsConnectionStore.KEY_ENCRYPTED_API_KEY))
            assertEquals("31200", store.load().propertyId)
            assertEquals(property, store.load().verifiedProperty)
        }
        val store = CloudbedsConnectionStore(context)
        store.clear()
        assertEquals("", store.load().propertyId)
        assertNull(store.load().verifiedProperty)
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun legacyCredentialsCannotSubstituteForStaffSignIn() = runBlocking {
        val prefs = context.getSharedPreferences(CloudbedsConnectionStore.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(CloudbedsConnectionStore.KEY_ENCRYPTED_API_KEY, "v1:QUJDRA==").commit()
        val client = OkHttpClient.Builder().addInterceptor { error("Unexpected HTTP request") }.build()
        val repo = buildRepository(CloudbedsConnectionStore(context), client, StaffProxyFixture(false))
        assertFalse(repo.isApiKeyConfigured())
        assertTrue(repo.testAndConnect("31200").isFailure)
        assertFalse(prefs.contains(CloudbedsConnectionStore.KEY_ENCRYPTED_API_KEY))
    }

    @Test
    fun `property ID and authenticated proxy status persist across ViewModel recreation without reverting to 177810`() = runBlocking {
        val store = CloudbedsConnectionStore(context)
        val httpClient = buildMockCloudbedsHttpClient(
            validKey = "synthetic-staff-token",
            allowedPropertyId = "31200",
            propertyName = "Grand Harbor Hotel"
        )

        val repo1 = buildRepository(store, httpClient)
        assertEquals("", repo1.getOverridePropertyId())
        assertTrue(repo1.isApiKeyConfigured())

        val connectResult = repo1.testAndConnect(propertyId = "31200")
        assertTrue("Expected testAndConnect success, got ${connectResult.exceptionOrNull()}", connectResult.isSuccess)
        assertEquals("Grand Harbor Hotel", connectResult.getOrThrow().propertyName)

        // Simulate cold restart by creating fresh repository and ViewModel backed by same store
        val repo2 = buildRepository(CloudbedsConnectionStore(context), httpClient)
        val recreatedViewModel = PmsChatViewModel(
            repository = repo2,
            aiOrchestrator = NoOpAiOrchestrator()
        )

        val state = recreatedViewModel.uiState.value
        assertTrue(state.connectionStatus.apiKeyConfigured)
        assertTrue(state.connectionStatus.staffSignedIn)
        assertEquals("31200", state.connectionStatus.overridePropertyId)
        assertEquals("Grand Harbor Hotel", state.connectionStatus.property?.propertyName)
        assertNotEquals("177810", state.connectionStatus.overridePropertyId)
    }

    @Test
    fun `invalid staff token or unauthorized property ID cannot overwrite the verified property`() = runBlocking {
        val store = CloudbedsConnectionStore(context)
        val httpClient = buildMockCloudbedsHttpClient(
            validKey = "synthetic-staff-token",
            allowedPropertyId = "31200",
            propertyName = "Grand Harbor Hotel"
        )
        val auth = StaffProxyFixture()
        val repo = buildRepository(store, httpClient, auth)

        // 1. Connect valid property first
        val firstConnect = repo.testAndConnect(propertyId = "31200")
        assertTrue(firstConnect.isSuccess)

        // 2. An invalid Firebase session must fail even after a refresh.
        auth.token = "invalid-staff-token"
        val invalidKeyResult = repo.testAndConnect(propertyId = "31200")
        assertTrue(invalidKeyResult.isFailure)
        assertEquals("31200", store.load().propertyId)
        assertEquals("31200", repo.getOverridePropertyId())
        assertEquals("Grand Harbor Hotel", repo.getCachedProperty()?.propertyName)

        // 3. Attempt unauthorized Property ID
        auth.token = "synthetic-staff-token"
        val unauthorizedPropResult = repo.testAndConnect(propertyId = "99999")
        assertTrue(unauthorizedPropResult.isFailure)
        assertEquals("31200", store.load().propertyId)
        assertEquals("31200", repo.getOverridePropertyId())
        assertEquals("Grand Harbor Hotel", repo.getCachedProperty()?.propertyName)
    }

    @Test
    fun `fresh install shows Connect Property UI without Secrets panel copy and supports connect, error retry, and disconnect`() {
        val store = CloudbedsConnectionStore(context)
        val httpClient = buildMockCloudbedsHttpClient(
            validKey = "synthetic-staff-token",
            allowedPropertyId = "31200",
            propertyName = "Grand Harbor Hotel"
        )
        val repo = buildRepository(store, httpClient, StaffProxyFixture(false))
        val viewModel = PmsChatViewModel(
            repository = repo,
            aiOrchestrator = NoOpAiOrchestrator()
        )

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Fresh install: no AI Studio Secrets / CLOUDBEDS_API_KEY / BuildConfig copy
        assertEquals(0, composeTestRule.onAllNodesWithText("AI Studio Secrets", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText("CLOUDBEDS_API_KEY", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText("BuildConfig", substring = true).fetchSemanticsNodes().size)

        // Top warning banner and dashboard Connect Property CTA are visible
        composeTestRule.onNodeWithTag("secrets_warning_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat_message_list").performScrollToKey("operations_dashboard")
        composeTestRule.onNodeWithTag("dashboard_expand_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_connect_property_button").performScrollTo().assertIsDisplayed()

        // Open Property Connection sheet from dashboard button
        composeTestRule.onNodeWithTag("dashboard_connect_property_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("connection_status_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Property Connection").assertIsDisplayed()

        composeTestRule.onNodeWithTag("staff_email_input").performScrollTo().performTextInput("desk@example.test")
        composeTestRule.onNodeWithTag("staff_password_input").performScrollTo().performTextInput("synthetic-password")
        composeTestRule.onNodeWithTag("staff_sign_in_button").performScrollTo().performClick()
        val signInDeadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < signInDeadline) {
            composeTestRule.waitForIdle()
            val s = viewModel.uiState.value
            if (s.dashboardSummary != null && s.connectionStatus.property != null) break
            Thread.sleep(25)
        }
        composeTestRule.waitForIdle()
        val afterSignIn = viewModel.uiState.value
        assertNotNull("Expected dashboardSummary after sign-in, state=$afterSignIn", afterSignIn.dashboardSummary)
        assertNotNull("Expected property after sign-in, state=$afterSignIn", afterSignIn.connectionStatus.property)
        composeTestRule.onNodeWithTag("connection_property_id_input").performScrollTo().performTextReplacement("99999")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("test_and_connect_button").performScrollTo().performClick()
        val deadline1 = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline1) {
            composeTestRule.waitForIdle()
            val s = viewModel.uiState.value
            if (s.connectionError != null && !s.isTestingConnection) break
            Thread.sleep(25)
        }
        val afterDeniedProperty = viewModel.uiState.value
        assertNotNull(
            "Expected connectionError after denied property, state=$afterDeniedProperty",
            afterDeniedProperty.connectionError
        )
        assertFalse(afterDeniedProperty.isTestingConnection)

        composeTestRule.onNodeWithTag("connection_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("connection_retry_button").performScrollTo().assertIsDisplayed()
        assertFalse(viewModel.uiState.value.connectionError.orEmpty().contains("synthetic-staff-token"))
        composeTestRule.onNodeWithTag("connection_property_id_input").performScrollTo().performTextReplacement("31200")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("test_and_connect_button").performScrollTo().performClick()
        val deadline2 = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline2) {
            composeTestRule.waitForIdle()
            val s = viewModel.uiState.value
            if (!s.isTestingConnection && (s.connectionError != null || (s.connectionStatus.apiKeyConfigured && s.dashboardSummary != null))) {
                break
            }
            Thread.sleep(25)
        }
        composeTestRule.waitForIdle()
        val afterConnectState = viewModel.uiState.value
        assertNull("Unexpected connectionError: ${afterConnectState.connectionError}", afterConnectState.connectionError)
        assertTrue("Expected apiKeyConfigured=true", afterConnectState.connectionStatus.apiKeyConfigured)
        assertNotNull("Expected dashboardSummary, dashboardError=${afterConnectState.dashboardError}", afterConnectState.dashboardSummary)

        // Verified Sage Emerald property card is shown
        composeTestRule.onNodeWithText("Connected to Live Property").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Grand Harbor Hotel · Property ID 31200 · USD · America/New_York")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("staff_signed_in_email").performScrollTo().assertIsDisplayed()

        // Tap Disconnect Property -> clears saved key, Property ID, and dashboard summary
        composeTestRule.onNodeWithTag("staff_sign_out_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertFalse(viewModel.uiState.value.connectionStatus.apiKeyConfigured)
        assertNull(viewModel.uiState.value.dashboardSummary)
        assertFalse(context.getSharedPreferences(CloudbedsConnectionStore.PREFS_NAME, Context.MODE_PRIVATE).contains(CloudbedsConnectionStore.KEY_ENCRYPTED_API_KEY))
        assertEquals("", store.load().propertyId)
        composeTestRule.onNodeWithText("Staff Sign-In Required").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `disconnecting drops staged actions, late replies, and never sends the key to the docs server`() {
        val store = CloudbedsConnectionStore(context)
        store.savePropertySelection(propertyId = "31200", verifiedProperty = null)
        val dashboardRequested = CountDownLatch(1)
        val releaseDashboard = CountDownLatch(1)
        val mcpRequests = CopyOnWriteArrayList<Request>()
        val httpClient = buildMockCloudbedsHttpClient(
            validKey = "synthetic-staff-token",
            allowedPropertyId = "31200",
            propertyName = "Grand Harbor Hotel",
            onRequest = { request ->
                val url = request.url.toString()
                if (url.contains("proxy.example.test/mcp")) mcpRequests += request
                if (url.contains("getDashboard")) {
                    dashboardRequested.countDown()
                    releaseDashboard.await(5, TimeUnit.SECONDS)
                }
            }
        )
        val viewModel = PmsChatViewModel(
            repository = buildRepository(store, httpClient),
            aiOrchestrator = StagingAiOrchestrator()
        )
        pumpUntil { dashboardRequested.count == 0L && mcpRequests.isNotEmpty() }

        viewModel.sendUserMessage("Run the payment tool")
        pumpUntil { viewModel.uiState.value.pendingAction != null && !viewModel.uiState.value.isProcessing }

        viewModel.signOutStaff()

        assertTrue(viewModel.uiState.value.messages.isEmpty())
        assertNull(viewModel.uiState.value.pendingAction)
        assertNull(viewModel.uiState.value.pendingConfirmation)

        // The old property's dashboard answers only now
        releaseDashboard.countDown()
        pumpUntil { !viewModel.uiState.value.isDashboardLoading }
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertNull(viewModel.uiState.value.dashboardSummary)
        assertNull(viewModel.uiState.value.dashboardError)
        assertTrue(viewModel.uiState.value.recentReservations.isEmpty())
        mcpRequests.forEach {
            assertNull(it.header("x-api-key"))
            assertEquals("proxy.example.test", it.url.host)
            assertEquals("Bearer synthetic-staff-token", it.header("Authorization"))
            assertEquals("synthetic-app-check", it.header("X-Firebase-AppCheck"))
        }
    }

    private fun pumpUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Timed out waiting for state", condition())
    }

    private class StagingAiOrchestrator : BedDeskAiOrchestrator() {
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
                intent = PmsIntent.MCP_TOOL_CALL,
                assistantMessage = "Staging.",
                mcpToolName = "post_payment"
            )
        )
    }

    private fun buildRepository(
        store: CloudbedsConnectionStore,
        httpClient: OkHttpClient,
        auth: StaffProxyFixture = StaffProxyFixture()
    ): CloudbedsRepository {
        return CloudbedsRepository(
            apiClient = CloudbedsApiClient(
                httpClient = httpClient,
                baseUrl = "https://proxy.example.test/api/v1.3",
                authProvider = auth
            ),
            mcpClient = CloudbedsMcpClient(httpClient, "https://proxy.example.test/mcp", auth),
            connectionStore = store
        )
    }

    private fun buildMockCloudbedsHttpClient(
        validKey: String,
        allowedPropertyId: String,
        propertyName: String,
        onRequest: (Request) -> Unit = {}
    ): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                check(req.url.host == "proxy.example.test")
                check(req.header("x-api-key") == null)
                check(req.header("X-Firebase-AppCheck") == "synthetic-app-check")
                onRequest(req)
                if (url.contains("proxy.example.test/mcp")) {
                    return@Interceptor jsonResponse(
                        req,
                        200,
                        """{"jsonrpc":"2.0","id":1,"result":{"tools":[{"name":"search_docs","description":"Docs"}]}}"""
                    )
                }

                val headerKey = req.header("Authorization")?.removePrefix("Bearer ")?.trim()
                if (headerKey != validKey) {
                    return@Interceptor jsonResponse(
                        req,
                        401,
                        """{"success":false,"message":"Invalid staff token"}"""
                    )
                }

                val requestedPropId = req.url.queryParameter("propertyID")
                if (!requestedPropId.isNullOrBlank() && requestedPropId != allowedPropertyId) {
                    return@Interceptor jsonResponse(
                        req,
                        403,
                        """{"success":false,"message":"User does not have access to property $requestedPropId"}"""
                    )
                }

                when {
                    url.contains("getHotels") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"$allowedPropertyId","propertyName":"$propertyName","propertyCurrency":{"currencyCode":"USD","currencySymbol":"$"},"propertyTimezone":"America/New_York"}]}"""
                    )
                    url.contains("getHotelDetails") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"$allowedPropertyId","propertyName":"$propertyName","propertyCurrency":{"currencyCode":"USD","currencySymbol":"$"},"propertyTimezone":"America/New_York"}}"""
                    )
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"occupiedRooms":18,"totalRooms":20,"availableRooms":2,"occupancyRate":"90.0%","arrivalsToday":4,"departuresToday":3,"inHouseCount":18}}"""
                    )
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[]}"""
                    )
                    url.contains("getReservations") -> jsonResponse(
                        req,
                        200,
                        """{"success":false,"message":"No reservations found."}"""
                    )
                    else -> jsonResponse(req, 404, """{"success":false,"message":"Unhandled $url"}""")
                }
            })
            .build()
    }

    private fun jsonResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .header("Content-Type", "application/json")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()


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
            BedDeskActionPlan(intent = PmsIntent.GENERAL_REPLY, assistantMessage = "Ready.")
        )

        override fun streamConciseReply(prompt: String): Flow<String> = flowOf("Ready.")
    }
}
