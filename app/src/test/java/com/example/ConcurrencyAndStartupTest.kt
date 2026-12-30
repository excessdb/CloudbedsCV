package com.example

import android.content.Context
import android.content.Intent
import android.os.StrictMode
import androidx.test.core.app.ApplicationProvider
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.AdminSettingsStore
import com.example.data.model.AssistantTone
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSummary
import com.example.data.remote.CloudbedsApiClient
import com.example.data.remote.CloudbedsMcpClient
import com.example.data.remote.ProxyAuthProvider
import com.example.data.remote.ProxyAuthTokens
import com.example.data.repository.CloudbedsRepository
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConcurrencyAndStartupTest {

    private fun fakeProxyAuthProvider(): ProxyAuthProvider = object : ProxyAuthProvider {
        override fun isSignedIn(): Boolean = true
        override fun currentUserEmail(): String = "staff@harborinn.example"
        override suspend fun getAuthTokens(forceRefresh: Boolean): ProxyAuthTokens =
            ProxyAuthTokens(idToken = "test_id_token", appCheckToken = "test_app_check_token")
    }

    @Test
    fun `concurrent startup calls coalesce into a single getHotelDetails request`() = runBlocking {
        val hotelDetailsCalls = AtomicInteger(0)
        val firstCallArrived = CountDownLatch(1)
        val releaseHotelDetails = CountDownLatch(1)

        val apiHttpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("getHotelDetails") -> {
                        hotelDetailsCalls.incrementAndGet()
                        firstCallArrived.countDown()
                        releaseHotelDetails.await(3, TimeUnit.SECONDS)
                        jsonResponse(
                            req,
                            200,
                            """{"success":true,"data":{"propertyID":"177810","propertyName":"Harbor Resort","propertyCurrency":"USD","propertyTimezone":"America/Los_Angeles"}}"""
                        )
                    }
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"occupiedRooms":12,"totalRooms":20,"availableRooms":8,"occupancyRate":"60%","arrivalsToday":3,"departuresToday":1,"inHouseCount":12}}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val mcpHttpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                jsonResponse(
                    chain.request(),
                    200,
                    """{"jsonrpc":"2.0","id":1,"result":{"tools":[]}}"""
                )
            })
            .build()

        val repository = CloudbedsRepository(
            apiClient = CloudbedsApiClient(
                httpClient = apiHttpClient,
                baseUrl = "https://proxy.beddesk.example/api/v1.3",
                authProvider = fakeProxyAuthProvider()
            ),
            mcpClient = CloudbedsMcpClient(
                httpClient = mcpHttpClient,
                mcpEndpoint = "https://proxy.beddesk.example/mcp",
                authProvider = fakeProxyAuthProvider()
            )
        )
        repository.setOverridePropertyId("177810")

        val statusDeferred = async(Dispatchers.Default) { repository.refreshConnectionStatus() }
        val dashboardDeferred = async(Dispatchers.Default) { repository.getDailyDashboard("2026-12-29") }
        val extraPropDeferred = async(Dispatchers.Default) { repository.getPropertyDetails() }

        assertTrue("Expected first getHotelDetails call to start", firstCallArrived.await(2, TimeUnit.SECONDS))
        // Allow concurrent callers to join the in-flight CompletableDeferred
        Thread.sleep(50L)
        releaseHotelDetails.countDown()

        val status = statusDeferred.await()
        val dashboard = dashboardDeferred.await()
        val extraProp = extraPropDeferred.await()

        assertEquals("Concurrent startup calls must coalesce into 1 getHotelDetails HTTP call", 1, hotelDetailsCalls.get())
        assertEquals("Harbor Resort", status.property?.propertyName)
        assertTrue("Expected dashboard success", dashboard.isSuccess)
        assertEquals("Harbor Resort", extraProp.getOrThrow().propertyName)
    }

    @Test
    fun `cancelling all waiters in resolvePropertyDetails cancels underlying OkHttp call and clears in-flight slot`() = runBlocking {
        val attempts = AtomicInteger(0)
        val firstAttemptStarted = CountDownLatch(1)
        val firstAttemptCanceled = CountDownLatch(1)

        val apiHttpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val attempt = attempts.incrementAndGet()
                val req = chain.request()
                if (attempt == 1) {
                    firstAttemptStarted.countDown()
                    val deadline = System.currentTimeMillis() + 3000L
                    while (!chain.call().isCanceled() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(10L)
                    }
                    firstAttemptCanceled.countDown()
                    throw java.io.IOException("Canceled")
                }
                jsonResponse(
                    req,
                    200,
                    """{"success":true,"data":{"propertyID":"177810","propertyName":"Recovered Hotel","propertyCurrency":"USD"}}"""
                )
            })
            .build()

        val repository = CloudbedsRepository(
            apiClient = CloudbedsApiClient(
                httpClient = apiHttpClient,
                baseUrl = "https://proxy.beddesk.example/api/v1.3",
                authProvider = fakeProxyAuthProvider()
            )
        )
        repository.setOverridePropertyId("177810")

        val caller1 = launch(Dispatchers.Default) {
            repository.getPropertyDetails()
        }
        assertTrue(firstAttemptStarted.await(2, TimeUnit.SECONDS))

        val caller2 = launch(Dispatchers.Default) {
            repository.getPropertyDetails()
        }
        // Give caller2 time to attach to the in-flight lookup
        Thread.sleep(50L)

        // Cancelling only caller1 must not cancel the shared OkHttp call while caller2 is still waiting
        caller1.cancel()
        caller1.join()
        assertFalse("Shared OkHttp call must stay active while caller2 is still waiting", firstAttemptCanceled.await(50, TimeUnit.MILLISECONDS))

        // Cancelling the last waiter must cancel the underlying OkHttp call and clear the in-flight slot
        caller2.cancel()
        caller2.join()
        assertTrue("Underlying OkHttp call must be cancelled once all waiters cancel", firstAttemptCanceled.await(2, TimeUnit.SECONDS))

        // Subsequent call must not be stuck on a stale slot and should succeed
        val recovered = repository.getPropertyDetails()
        assertTrue("Expected subsequent fetch to succeed, got ${recovered.exceptionOrNull()}", recovered.isSuccess)
        assertEquals("Recovered Hotel", recovered.getOrThrow().propertyName)
        assertEquals(2, attempts.get())
    }

    @Test
    fun `setOverridePropertyId during in-flight fetch skips caching stale property response`() = runBlocking {
        val requestStarted = CountDownLatch(1)
        val releaseRequest = CountDownLatch(1)

        val apiHttpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestStarted.countDown()
                releaseRequest.await(3, TimeUnit.SECONDS)
                jsonResponse(
                    chain.request(),
                    200,
                    """{"success":true,"data":{"propertyID":"177810","propertyName":"Old Property","propertyCurrency":"USD"}}"""
                )
            })
            .build()

        val repository = CloudbedsRepository(
            apiClient = CloudbedsApiClient(
                httpClient = apiHttpClient,
                baseUrl = "https://proxy.beddesk.example/api/v1.3",
                authProvider = fakeProxyAuthProvider()
            )
        )
        repository.setOverridePropertyId("177810")

        val inFlight = async(Dispatchers.Default) { repository.getPropertyDetails() }
        assertTrue(requestStarted.await(2, TimeUnit.SECONDS))

        // User changes override property ID while fetch for 177810 is in flight
        repository.setOverridePropertyId("999999")
        releaseRequest.countDown()

        val result = inFlight.await()
        assertTrue(result.isSuccess)
        assertNull(
            "Stale 177810 response must not be cached after override changed to 999999",
            repository.getCachedProperty()
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `back-to-back refreshDashboard calls are deduplicated atomically`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        try {
            val dashboardGate = CompletableDeferred<Unit>()
            val dashboardCalls = AtomicInteger(0)
            val repo = object : CloudbedsRepository() {
                override fun isApiKeyConfigured(): Boolean = true
                override fun maskedApiKey(): String = "cbat_…test"
                override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
                    CloudbedsConnectionStatus(apiKeyConfigured = true, maskedApiKey = "cbat_…test")

                override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> {
                    dashboardCalls.incrementAndGet()
                    dashboardGate.await()
                    return Result.success(
                        DailyDashboardSummary(
                            dateLabel = todayDate,
                            occupancyPercent = 80f,
                            occupiedRooms = 16,
                            totalRooms = 20,
                            availableRooms = 4,
                            inHouseCount = 16,
                            arrivalsCount = 2,
                            departuresCount = 1,
                            upcomingCheckIns = emptyList()
                        )
                    )
                }
            }

            val viewModel = PmsChatViewModel(
                repository = repo,
                aiOrchestrator = NoOpAiOrchestrator(),
                ioDispatcher = testDispatcher
            )

            // init already triggered refreshDashboard(); isDashboardLoading must be synchronously true
            assertTrue(viewModel.uiState.value.isDashboardLoading)

            // Rapid back-to-back refresh calls before the coroutine completes must be deduplicated
            viewModel.refreshDashboard(postToChat = false)
            viewModel.refreshDashboard(postToChat = false)
            viewModel.refreshDashboard(postToChat = true)

            dashboardGate.complete(Unit)
            advanceUntilIdle()

            assertEquals("Expected exactly 1 dashboard fetch across back-to-back calls", 1, dashboardCalls.get())
            assertFalse(viewModel.uiState.value.isDashboardLoading)
            assertNotNull(viewModel.uiState.value.dashboardSummary)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `PmsChatViewModel loads admin settings off constructor thread and preserves earlier user edits`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        try {
            val loadCalls = AtomicInteger(0)
            val persisted = AdminAutomationSettings(
                assistantTone = AssistantTone.EXECUTIVE_CONCISE,
                preferredLanguage = "Spanish",
                propertyKnowledgeSource = "Persisted policy"
            )
            val store = object : AdminSettingsStore(null) {
                override fun load(): AdminAutomationSettings {
                    loadCalls.incrementAndGet()
                    return persisted
                }
            }

            val repo = object : CloudbedsRepository() {
                override fun isApiKeyConfigured(): Boolean = false
                override fun maskedApiKey(): String = ""
                override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
                    CloudbedsConnectionStatus(apiKeyConfigured = false, maskedApiKey = "")
            }

            // 1. Verify load() is NOT called synchronously during construction
            val viewModel = PmsChatViewModel(
                repository = repo,
                aiOrchestrator = NoOpAiOrchestrator(),
                adminSettingsStore = store,
                ioDispatcher = testDispatcher
            )
            assertEquals("AdminSettingsStore.load() must not run synchronously in constructor", 0, loadCalls.get())
            assertEquals(AdminAutomationSettings(), viewModel.uiState.value.adminSettings)

            // User edits settings before async disk load finishes
            val userEdit = AdminAutomationSettings(
                assistantTone = AssistantTone.WARM_HOSPITALITY,
                preferredLanguage = "French",
                propertyKnowledgeSource = "Fresh user edit"
            )
            viewModel.updateAdminSettings(userEdit)

            // Now let async init load run
            advanceUntilIdle()
            assertEquals(1, loadCalls.get())
            assertEquals(
                "Stale disk load must not overwrite newer user edit",
                userEdit,
                viewModel.uiState.value.adminSettings
            )

            // 2. Verify async load applies persisted settings when no local edit occurred
            val viewModel2 = PmsChatViewModel(
                repository = repo,
                aiOrchestrator = NoOpAiOrchestrator(),
                adminSettingsStore = store,
                ioDispatcher = testDispatcher
            )
            assertEquals(AdminAutomationSettings(), viewModel2.uiState.value.adminSettings)
            advanceUntilIdle()
            assertEquals(persisted, viewModel2.uiState.value.adminSettings)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `startup AdminSettingsStore construction and SharedPreferences apply produce zero StrictMode violations`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val diskViolations = mutableListOf<String>()
        val previousPolicy = StrictMode.getThreadPolicy()
        try {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .penaltyListener({ it.run() }) { violation ->
                        diskViolations += violation.javaClass.simpleName
                    }
                    .build()
            )

            // Constructing AdminSettingsStore on main thread must be lazy and perform zero disk I/O
            val store = AdminSettingsStore(context)
            assertNotNull(store)

            // AppCheck debug token persistence via apply() keeps immediate in-memory visibility
            val prefs = context.getSharedPreferences("com.google.firebase.appcheck.debug.store.test", Context.MODE_PRIVATE)
            prefs.edit().putString("com.google.firebase.appcheck.debug.DEBUG_SECRET", "debug-token-123").apply()
            assertEquals(
                "debug-token-123",
                prefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
            )
        } finally {
            StrictMode.setThreadPolicy(previousPolicy)
        }

        assertTrue("Expected zero main-thread StrictMode disk violations, found: $diskViolations", diskViolations.isEmpty())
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

    private fun jsonResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}
