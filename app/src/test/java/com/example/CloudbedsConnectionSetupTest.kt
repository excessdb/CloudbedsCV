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
import com.example.data.model.AesGcmApiKeyCipher
import com.example.data.model.AesGcmKeyProvider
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
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class CloudbedsConnectionSetupTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var softwareCipher: AesGcmApiKeyCipher

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(CloudbedsConnectionStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        softwareCipher = AesGcmApiKeyCipher(InMemoryAesKeyProvider())
    }

    @Test
    fun `encrypted connection store round-trips api key and property metadata without storing plaintext`() {
        val store = CloudbedsConnectionStore(context, softwareCipher)
        val rawKey = "cbat_live_secret_9481029384756102"
        val property = PropertySummary(
            propertyId = "31200",
            propertyName = "Grand Harbor Hotel",
            currencyCode = "USD",
            currencySymbol = "$",
            timezone = "America/New_York"
        )

        store.save(apiKey = rawKey, propertyId = "31200", verifiedProperty = property)

        // Verify raw SharedPreferences does not store the plaintext API key
        val rawPrefs = context.getSharedPreferences(CloudbedsConnectionStore.PREFS_NAME, Context.MODE_PRIVATE)
        val storedCiphertext = rawPrefs.getString(CloudbedsConnectionStore.KEY_ENCRYPTED_API_KEY, null)
        assertNotNull(storedCiphertext)
        assertTrue(storedCiphertext!!.startsWith("v1:"))
        assertFalse("Plaintext API key must not appear in prefs", storedCiphertext.contains(rawKey))
        assertNotEquals(rawKey, storedCiphertext)

        // Verify decryption round-trip via a fresh store instance using the same cipher
        val reloadedStore = CloudbedsConnectionStore(context, softwareCipher)
        val loaded = reloadedStore.load()
        assertEquals(rawKey, loaded.apiKey)
        assertEquals("31200", loaded.propertyId)
        assertEquals(property, loaded.verifiedProperty)
        assertTrue(reloadedStore.hasSavedApiKey())
        assertEquals(rawKey, reloadedStore.resolveActiveApiKey { "build_config_fallback_key" })

        // Verify tampered ciphertext fails safely without throwing
        assertNull(softwareCipher.decrypt("v1:AAAA_tampered_ciphertext"))

        // Verify clear removes credentials and suppresses BuildConfig fallback
        reloadedStore.clear()
        val afterClear = reloadedStore.load()
        assertEquals("", afterClear.apiKey)
        assertEquals("", afterClear.propertyId)
        assertNull(afterClear.verifiedProperty)
        assertEquals("", reloadedStore.resolveActiveApiKey { "build_config_fallback_key" })
    }

    @Test
    fun `runtime key falls back to BuildConfig only when no runtime key is saved`() {
        val store = CloudbedsConnectionStore(context, softwareCipher)
        assertEquals("build_config_key_123", store.resolveActiveApiKey { "build_config_key_123" })

        store.save(apiKey = "runtime_key_456", propertyId = "31200", verifiedProperty = null)
        assertEquals("runtime_key_456", store.resolveActiveApiKey { "build_config_key_123" })
    }

    @Test
    fun `property ID and encrypted key persist across ViewModel recreation without reverting to 177810`() = runBlocking {
        val store = CloudbedsConnectionStore(context, softwareCipher)
        val httpClient = buildMockCloudbedsHttpClient(
            validKey = "cbat_live_valid_9999",
            allowedPropertyId = "31200",
            propertyName = "Grand Harbor Hotel"
        )

        val repo1 = buildRepository(store, httpClient)
        assertEquals("", repo1.getOverridePropertyId())
        assertFalse(repo1.isApiKeyConfigured())

        val connectResult = repo1.testAndConnect(apiKey = "cbat_live_valid_9999", propertyId = "31200")
        assertTrue("Expected testAndConnect success, got ${connectResult.exceptionOrNull()}", connectResult.isSuccess)
        assertEquals("Grand Harbor Hotel", connectResult.getOrThrow().propertyName)

        // Simulate cold restart by creating fresh repository and ViewModel backed by same store
        val repo2 = buildRepository(CloudbedsConnectionStore(context, softwareCipher), httpClient)
        val recreatedViewModel = PmsChatViewModel(
            repository = repo2,
            aiOrchestrator = NoOpAiOrchestrator()
        )

        val state = recreatedViewModel.uiState.value
        assertTrue(state.connectionStatus.apiKeyConfigured)
        assertTrue(state.connectionStatus.isEncryptedOnDevice)
        assertEquals("31200", state.connectionStatus.overridePropertyId)
        assertEquals("Grand Harbor Hotel", state.connectionStatus.property?.propertyName)
        assertNotEquals("177810", state.connectionStatus.overridePropertyId)
    }

    @Test
    fun `invalid key or unauthorized property ID is rejected without overwriting saved credentials`() = runBlocking {
        val store = CloudbedsConnectionStore(context, softwareCipher)
        val httpClient = buildMockCloudbedsHttpClient(
            validKey = "cbat_live_valid_9999",
            allowedPropertyId = "31200",
            propertyName = "Grand Harbor Hotel"
        )
        val repo = buildRepository(store, httpClient)

        // 1. Connect valid property first
        val firstConnect = repo.testAndConnect(apiKey = "cbat_live_valid_9999", propertyId = "31200")
        assertTrue(firstConnect.isSuccess)

        // 2. Attempt invalid API key
        val invalidKeyResult = repo.testAndConnect(apiKey = "cbat_bad_key_0000", propertyId = "31200")
        assertTrue(invalidKeyResult.isFailure)
        assertEquals("cbat_live_valid_9999", store.loadApiKey())
        assertEquals("31200", repo.getOverridePropertyId())
        assertEquals("Grand Harbor Hotel", repo.getCachedProperty()?.propertyName)

        // 3. Attempt unauthorized Property ID
        val unauthorizedPropResult = repo.testAndConnect(apiKey = "", propertyId = "99999")
        assertTrue(unauthorizedPropResult.isFailure)
        assertEquals("cbat_live_valid_9999", store.loadApiKey())
        assertEquals("31200", repo.getOverridePropertyId())
        assertEquals("Grand Harbor Hotel", repo.getCachedProperty()?.propertyName)
    }

    @Test
    fun `fresh install shows Connect Property UI without Secrets panel copy and supports connect, error retry, and disconnect`() {
        val store = CloudbedsConnectionStore(context, softwareCipher)
        val httpClient = buildMockCloudbedsHttpClient(
            validKey = "cbat_live_valid_9999",
            allowedPropertyId = "31200",
            propertyName = "Grand Harbor Hotel"
        )
        val repo = buildRepository(store, httpClient)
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

        // Submit an invalid key -> sheet stays open, inline error + Retry shown, input preserved
        composeTestRule.onNodeWithTag("connection_api_key_input").performScrollTo().performTextInput("cbat_bad_key_0000")
        composeTestRule.onNodeWithTag("connection_property_id_input").performScrollTo().performTextInput("31200")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("test_and_connect_button").performScrollTo().performClick()
        val deadline1 = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline1) {
            composeTestRule.waitForIdle()
            val s = viewModel.uiState.value
            if (s.connectionError != null && !s.isTestingConnection) break
            Thread.sleep(25)
        }
        val afterBadKey = viewModel.uiState.value
        assertNotNull(
            "Expected connectionError after invalid key, state=$afterBadKey",
            afterBadKey.connectionError
        )
        assertFalse(afterBadKey.isTestingConnection)

        composeTestRule.onNodeWithTag("connection_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("connection_retry_button").performScrollTo().assertIsDisplayed()
        // Raw key must not be echoed in the error banner
        assertFalse(viewModel.uiState.value.connectionError.orEmpty().contains("cbat_bad_key_0000"))

        // Replace with valid API key and toggle visibility
        composeTestRule.onNodeWithTag("toggle_api_key_visibility_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("connection_api_key_input").performScrollTo().performTextReplacement("cbat_live_valid_9999")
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
        composeTestRule.onNodeWithText("ENCRYPTED ON DEVICE").performScrollTo().assertIsDisplayed()

        // Tap Disconnect Property -> clears saved key, Property ID, and dashboard summary
        composeTestRule.onNodeWithTag("disconnect_property_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertFalse(viewModel.uiState.value.connectionStatus.apiKeyConfigured)
        assertNull(viewModel.uiState.value.dashboardSummary)
        assertEquals("", store.loadApiKey())
        assertEquals("", store.load().propertyId)
        composeTestRule.onNodeWithText("Connect Your Cloudbeds Property").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `disconnecting drops staged actions, late replies, and never sends the key to the docs server`() {
        val store = CloudbedsConnectionStore(context, softwareCipher)
        store.save(apiKey = "cbat_live_valid_9999", propertyId = "31200", verifiedProperty = null)
        val dashboardRequested = CountDownLatch(1)
        val releaseDashboard = CountDownLatch(1)
        val mcpRequests = CopyOnWriteArrayList<Request>()
        val httpClient = buildMockCloudbedsHttpClient(
            validKey = "cbat_live_valid_9999",
            allowedPropertyId = "31200",
            propertyName = "Grand Harbor Hotel",
            onRequest = { request ->
                val url = request.url.toString()
                if (url.contains("developers.cloudbeds.com/mcp")) mcpRequests += request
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

        viewModel.disconnectProperty()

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
            assertNull(it.header("Authorization"))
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
        httpClient: OkHttpClient
    ): CloudbedsRepository {
        val keyProvider = { store.resolveActiveApiKey { "" } }
        return CloudbedsRepository(
            apiClient = CloudbedsApiClient(
                httpClient = httpClient,
                baseUrl = "https://api.cloudbeds.com/api/v1.3",
                apiKeyProvider = keyProvider
            ),
            mcpClient = CloudbedsMcpClient(httpClient = httpClient),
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
                onRequest(req)
                if (url.contains("developers.cloudbeds.com/mcp")) {
                    return@Interceptor jsonResponse(
                        req,
                        200,
                        """{"jsonrpc":"2.0","id":1,"result":{"tools":[{"name":"search_docs","description":"Docs"}]}}"""
                    )
                }

                val headerKey = req.header("x-api-key")
                    ?: req.header("Authorization")?.removePrefix("Bearer ")?.trim()
                if (headerKey != validKey) {
                    return@Interceptor jsonResponse(
                        req,
                        401,
                        """{"success":false,"message":"Invalid API key $headerKey"}"""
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

    private class InMemoryAesKeyProvider : AesGcmKeyProvider {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun getOrCreateSecretKey(): SecretKey = key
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
            BedDeskActionPlan(intent = PmsIntent.GENERAL_REPLY, assistantMessage = "Ready.")
        )

        override fun streamConciseReply(prompt: String): Flow<String> = flowOf("Ready.")
    }
}
