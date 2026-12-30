package com.example

import com.example.data.model.ReservationSearchFilter
import com.example.data.remote.CloudbedsApiClient
import com.example.data.remote.CloudbedsMcpClient
import com.example.data.remote.ProxyAuthException
import com.example.data.remote.ProxyAuthProvider
import com.example.data.remote.ProxyAuthTokens
import com.example.data.repository.CloudbedsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CloudbedsApiClientTest {

    private class FakeProxyAuthProvider(
        private val signedIn: Boolean = true,
        private val email: String? = "staff@harborinn.example",
        private val tokenGenerator: (Boolean) -> ProxyAuthTokens = { forceRefresh ->
            ProxyAuthTokens(
                idToken = if (forceRefresh) "firebase_id_token_refreshed" else "firebase_id_token_initial",
                appCheckToken = if (forceRefresh) "app_check_token_refreshed" else "app_check_token_initial"
            )
        }
    ) : ProxyAuthProvider {
        private val refreshCount = AtomicInteger()
        val refreshCalls: Int get() = refreshCount.get()

        override fun isSignedIn(): Boolean = signedIn

        override fun currentUserEmail(): String? = email

        override suspend fun getAuthTokens(forceRefresh: Boolean): ProxyAuthTokens {
            if (!signedIn) {
                throw ProxyAuthException(
                    message = "Staff sign-in required.",
                    reason = ProxyAuthException.Reason.NOT_SIGNED_IN
                )
            }
            if (forceRefresh) refreshCount.incrementAndGet()
            return tokenGenerator(forceRefresh)
        }
    }

    private fun assertProxyHeadersAndNoApiKey(req: Request, expectedBearer: String, expectedAppCheck: String) {
        assertNull("Client must never emit X-API-KEY", req.header("X-API-KEY"))
        assertNull("Client must never emit x-api-key", req.header("x-api-key"))
        assertEquals("Bearer $expectedBearer", req.header("Authorization"))
        assertEquals(expectedAppCheck, req.header(CloudbedsApiClient.HEADER_APP_CHECK))
        assertTrue(
            "Expected request to target proxy host, got ${req.url}",
            req.url.host == "proxy.beddesk.example"
        )
    }

    @Test
    fun `getDailyDashboardSummary targets proxy with Firebase auth headers, queries v1_3 directly, and tolerates empty reservations`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertProxyHeadersAndNoApiKey(req, "firebase_id_token_initial", "app_check_token_initial")
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getHotelDetails") -> jsonResponse(
                        req,
                        400,
                        """{"success":false,"message":"Missing propertyID"}"""
                    )
                    url.contains("getHotels") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"31200","propertyName":"Harbor Inn","propertyCurrency":"USD","propertyTimezone":"America/Los_Angeles"}]}"""
                    )
                    url.contains("/api/v1.3/getDashboard") && url.contains("propertyID=31200") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"occupiedRooms":16,"totalRooms":20,"availableRooms":4,"occupancyRate":"80.0%","arrivalsToday":3,"departuresToday":2,"inHouseCount":16}}"""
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

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = null)
        assertTrue("Expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(80.0f, summary.occupancyPercent, 0.01f)
        assertEquals(16, summary.occupiedRooms)
        assertEquals(20, summary.totalRooms)
        assertEquals(4, summary.availableRooms)
        assertEquals(3, summary.arrivalsCount)
        assertEquals(2, summary.departuresCount)
        assertEquals(16, summary.inHouseCount)
        assertTrue(summary.upcomingCheckIns.isEmpty())
        assertTrue(requestedUrls.any { it.contains("https://proxy.beddesk.example/api/v1.3/getDashboard") && it.contains("propertyID=31200") })
        assertFalse(requestedUrls.any { it.contains("/api/v1.2") || it.contains("hotels.cloudbeds.com") })
    }

    @Test
    fun `HTTP 401 from proxy triggers automatic Firebase token refresh and retries once`() = runBlocking {
        val authProvider = FakeProxyAuthProvider()
        val seenAuthHeaders = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertNull(req.header("X-API-KEY"))
                assertNull(req.header("x-api-key"))
                val auth = req.header("Authorization").orEmpty()
                seenAuthHeaders += auth
                if (auth != "Bearer firebase_id_token_refreshed") {
                    return@Interceptor jsonResponse(req, 401, """{"success":false,"message":"Expired Firebase ID token"}""")
                }
                val url = req.url.toString()
                when {
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"occupiedRooms":10,"totalRooms":20,"availableRooms":10,"occupancyRate":"50.0%","arrivalsToday":1,"departuresToday":1,"inHouseCount":10}}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = authProvider
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "99")
        assertTrue("Expected success after token refresh, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(50.0f, result.getOrThrow().occupancyPercent, 0.01f)
        // Three concurrent initial calls and two follow-up queues each refresh once.
        assertEquals(5, authProvider.refreshCalls)
        assertEquals(5, seenAuthHeaders.count { it == "Bearer firebase_id_token_initial" })
        assertEquals(5, seenAuthHeaders.count { it == "Bearer firebase_id_token_refreshed" })
    }

    @Test
    fun `getDailyDashboardSummary refreshes proxy credentials on 401 and computes occupancy when getDashboard is unavailable`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val auth = req.header("Authorization")
                assertNull(req.header("X-API-KEY"))
                if (auth != "Bearer firebase_id_token_refreshed") {
                    return@Interceptor jsonResponse(req, 401, """{"success":false,"message":"Unauthorized"}""")
                }
                val url = req.url.toString()
                when {
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        403,
                        """{"success":false,"message":"Insufficient scope for getDashboard"}"""
                    )
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"99","rooms":[{"roomID":"1"},{"roomID":"2"},{"roomID":"3"},{"roomID":"4"}]}]}"""
                    )
                    url.contains("checkInFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-10","guestFirstName":"Ava","guestLastName":"Chen","status":"confirmed","startDate":"2026-11-17","endDate":"2026-11-19","roomTypeName":"King"}]}"""
                    )
                    url.contains("status=checked_in") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-01","guestFirstName":"Noah","guestLastName":"Kim","status":"checked_in","startDate":"2026-11-16","endDate":"2026-11-18"},{"reservationID":"R-02","guestFirstName":"Zoe","guestLastName":"Ray","status":"checked_in","startDate":"2026-11-15","endDate":"2026-11-18"}]}"""
                    )
                    url.contains("checkOutFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-03","guestFirstName":"Ben","guestLastName":"Fox","status":"checked_in","startDate":"2026-11-14","endDate":"2026-11-17"}]}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "99")
        assertTrue("Expected fallback dashboard success, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(2, summary.occupiedRooms)
        assertEquals(4, summary.totalRooms)
        assertEquals(2, summary.availableRooms)
        assertEquals(50.0f, summary.occupancyPercent, 0.01f)
        assertEquals(1, summary.arrivalsCount)
        assertEquals(1, summary.departuresCount)
        assertEquals(1, summary.upcomingCheckIns.size)
        assertEquals("R-10", summary.upcomingCheckIns.first().reservationId)
        assertEquals(1, summary.departures.size)
        assertEquals("R-03", summary.departures.first().reservationId)
        assertEquals(2, summary.inHouseGuests.size)
        assertEquals(listOf("R-01", "R-02"), summary.inHouseGuests.map { it.reservationId })
    }

    @Test
    fun `getDailyDashboardSummary always fetches departures, excludes canceled and no-show, and returns sorted queues`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"occupiedRooms":2,"totalRooms":10,"availableRooms":8,"percentageOccupied":20.0,"arrivalsToday":2,"departuresToday":2,"inHouseCount":2}}"""
                    )
                    url.contains("getRooms") -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                    url.contains("checkInFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[
                            {"reservationID":"A-2","guestName":"Zara West","status":"checked_in","startDate":"2026-12-29","endDate":"2026-12-31"},
                            {"reservationID":"A-1","guestName":"Liam Ortiz","status":"confirmed","startDate":"2026-12-29","endDate":"2026-12-30"},
                            {"reservationID":"A-3","guestName":"Canceled Guest","status":"canceled","startDate":"2026-12-29","endDate":"2026-12-30"}
                        ]}"""
                    )
                    url.contains("status=checked_in") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[
                            {"reservationID":"IH-2","guestName":"Marcus Vance","status":"checked_in","startDate":"2026-12-27","endDate":"2026-12-30","roomName":"214"},
                            {"reservationID":"IH-1","guestName":"Elena Rostova","status":"checked_in","startDate":"2026-12-26","endDate":"2026-12-29","roomName":"402","balance":240.0}
                        ]}"""
                    )
                    url.contains("checkOutFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[
                            {"reservationID":"D-4","guestName":"No Show Guest","status":"no_show","startDate":"2026-12-28","endDate":"2026-12-29"},
                            {"reservationID":"D-3","guestName":"Canceled Departure","status":"canceled","startDate":"2026-12-28","endDate":"2026-12-29"},
                            {"reservationID":"D-2","guestName":"Daniel Cho","status":"checked_out","startDate":"2026-12-27","endDate":"2026-12-29"},
                            {"reservationID":"D-1","guestName":"Priya Nair","status":"checked_in","startDate":"2026-12-27","endDate":"2026-12-29","balance":85.0}
                        ]}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-12-29", propertyId = "55")
        assertTrue("Expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()

        assertTrue("Expected departures query even when getDashboard provided departuresToday", requestedUrls.any { it.contains("checkOutFrom=2026-12-29") })
        assertEquals(listOf("A-1", "A-2"), summary.upcomingCheckIns.map { it.reservationId })
        assertEquals(listOf("D-1", "D-2"), summary.departures.map { it.reservationId })
        assertEquals(listOf("IH-1", "IH-2"), summary.inHouseGuests.map { it.reservationId })
    }

    @Test
    fun `getDailyDashboardSummary surfaces explicit getDashboard error when credentials are rejected`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                jsonResponse(chain.request(), 401, """{"success":false,"message":"Invalid API key"}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "99")
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected getDashboard HTTP 401 detail, got: $msg", msg.contains("getDashboard") && msg.contains("401"))
    }

    @Test
    fun `getDailyDashboardSummary falls back to rooms and reservations without v1_2 or hotels host fallback`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertProxyHeadersAndNoApiKey(req, "firebase_id_token_initial", "app_check_token_initial")
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getHotels") -> jsonResponse(
                        req,
                        404,
                        """{"success":false,"message":"getHotels unavailable"}"""
                    )
                    url.contains("getHotelDetails") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"777","propertyName":"Coastal Lodge"}}"""
                    )
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        404,
                        """{"success":false,"message":"Dashboard endpoint disabled"}"""
                    )
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"777","rooms":[{"roomID":"1"},{"roomID":"2"}]}]}"""
                    )
                    url.contains("getReservations") && url.contains("checkInFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-200","guestName":"Sam Taylor","status":"confirmed","startDate":"2026-11-18","endDate":"2026-11-20"}]}"""
                    )
                    url.contains("getReservations") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[]}"""
                    )
                    else -> jsonResponse(req, 404, """{"success":false,"message":"Unhandled $url"}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-18", propertyId = null)
        assertTrue("Expected success via rooms/reservations fallback, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(2, summary.totalRooms)
        assertEquals(1, summary.arrivalsCount)
        assertEquals("R-200", summary.upcomingCheckIns.first().reservationId)
        assertTrue(requestedUrls.all { it.startsWith("https://proxy.beddesk.example/api/v1.3/") })
        assertFalse(requestedUrls.any { it.contains("/api/v1.2") || it.contains("hotels.cloudbeds.com") })
    }

    @Test
    fun `getDailyDashboardSummary stops early on 401 without hammering all fallback hosts`() = runBlocking {
        val callCount = AtomicInteger(0)
        val requestedUrls = CopyOnWriteArrayList<String>()
        val authProvider = FakeProxyAuthProvider()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertNull(req.header("X-API-KEY"))
                assertNull(req.header("x-api-key"))
                callCount.incrementAndGet()
                requestedUrls += req.url.toString()
                jsonResponse(req, 401, """{"success":false,"message":"Invalid Firebase ID token"}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = authProvider
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-19", propertyId = "99")
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected HTTP 401 message, got $msg", msg.contains("401") && msg.contains("Invalid Firebase ID token"))
        // The 3 concurrent initial endpoints (getDashboard, getRooms, arrivals) should each refresh their token
        // once on the primary host and immediately abort without hitting fallback hosts or follow-up queries.
        assertEquals(3, authProvider.refreshCalls)
        assertEquals(6, callCount.get())
        assertEquals(3, requestedUrls.distinct().size)
        assertTrue(requestedUrls.groupingBy { it }.eachCount().values.all { it == 2 })
        assertFalse("Should not hit fallback v1.2 host", requestedUrls.any { it.contains("/api/v1.2/") })
        assertFalse("Should not hit fallback hotels host", requestedUrls.any { it.contains("hotels.cloudbeds.com") })
        assertFalse("Should not query checked_in after 401", requestedUrls.any { it.contains("status=checked_in") })
        assertFalse("Should not query departures after 401", requestedUrls.any { it.contains("checkOutFrom=") })
    }

    @Test
    fun `HTTP 403 property authorization failure surfaces clear terminal error without retrying`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestedUrls += chain.request().url.toString()
                jsonResponse(
                    chain.request(),
                    403,
                    """{"success":false,"error":"property_access_denied","message":"Staff account is not authorized to access propertyID 999."}"""
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-20", propertyId = "999")
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected 403 property access denial message, got: $msg", msg.contains("403") && msg.contains("authorized"))
        // No retry or additional queries after the three parallel requests return.
        assertEquals(3, requestedUrls.size)
        assertEquals(1, requestedUrls.count { it.contains("getDashboard") })
        assertEquals(1, requestedUrls.count { it.contains("getRooms") })
        assertEquals(1, requestedUrls.count { it.contains("checkInFrom=") })
    }

    @Test
    fun `unreachable proxy returns ProxyAuthException with PROXY_UNREACHABLE`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw IOException("Connection refused") })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-20", propertyId = "99")
        assertTrue(result.isFailure)
        val err = result.exceptionOrNull()
        assertTrue("Expected ProxyAuthException, got $err", err is ProxyAuthException)
        assertEquals(ProxyAuthException.Reason.PROXY_UNREACHABLE, (err as ProxyAuthException).reason)
    }

    @Test
    fun `invalid proxy targets are rejected before fetching tokens or sending any request`() = runBlocking {
        val tokenCalls = AtomicInteger()
        val requests = AtomicInteger()
        val auth = FakeProxyAuthProvider {
            tokenCalls.incrementAndGet()
            ProxyAuthTokens("synthetic-id", "synthetic-app")
        }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            jsonResponse(chain.request(), 200, """{"success":true,"data":[]}""")
        }.build()
        for (url in listOf(
            "http://proxy.beddesk.example",
            "https://cloudbeds.com",
            "https://developers.cloudbeds.com./mcp",
            "https://API.CLOUDBEDS.COM/api/v1.3",
            "https://user:pass@proxy.beddesk.example",
            "https://proxy.beddesk.example?token=synthetic",
            "https://your-pms-proxy.example.com/api/v1.3"
        )) {
            val api = CloudbedsApiClient(httpClient = client, baseUrl = url, authProvider = auth)
            assertFalse(api.isProxyConfigured())
            assertTrue(api.getHotels().exceptionOrNull() is ProxyAuthException)
            assertEquals("", CloudbedsApiClient.resolveProxyMcpUrl(url))
        }
        assertEquals(0, tokenCalls.get())
        assertEquals(0, requests.get())
    }

    @Test
    fun `proxy requests cannot forward authentication headers across redirects`() {
        assertFalse(CloudbedsApiClient().httpClientForTesting().followRedirects)
        val client = OkHttpClient.Builder().followRedirects(true).build()
        assertFalse(CloudbedsApiClient(httpClient = client).httpClientForTesting().followRedirects)
        assertFalse(CloudbedsMcpClient().httpClientForTesting().followRedirects)
    }

    @Test
    fun `proxy mutations are never replayed automatically on auth or rate limit errors`() = runBlocking {
        for (code in listOf(401, 429)) {
            val sent = CopyOnWriteArrayList<Request>()
            val httpClient = OkHttpClient.Builder().addInterceptor { chain ->
                sent += chain.request()
                jsonResponse(chain.request(), code, """{"success":false,"message":"Rejected"}""")
            }.build()
            val auth = FakeProxyAuthProvider()
            val client = CloudbedsApiClient(httpClient, "https://proxy.beddesk.example/api/v1.3", auth)
            assertTrue(client.postPayment("test-id", 2.5, "cash", propertyId = "99").isFailure)
            assertTrue(client.putReservation("test-id", propertyId = "99", status = "confirmed").isFailure)
            assertEquals(listOf("POST", "PUT"), sent.map { it.method })
            assertEquals(0, auth.refreshCalls)
            for (request in sent) {
                assertTrue(request.body?.isOneShot() == true)
                assertProxyHeadersAndNoApiKey(request, "firebase_id_token_initial", "app_check_token_initial")
            }
        }
    }

    @Test
    fun `signed out staff user fails cleanly without issuing network requests`() = runBlocking {
        var networkCalls = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                networkCalls++
                jsonResponse(chain.request(), 200, """{"success":true,"data":{}}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider(signedIn = false, email = null)
        )

        assertEquals(false, apiClient.isApiKeyConfigured())
        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-20", propertyId = "99")
        assertTrue(result.isFailure)
        val err = result.exceptionOrNull()
        assertTrue(err is ProxyAuthException)
        assertEquals(ProxyAuthException.Reason.NOT_SIGNED_IN, (err as ProxyAuthException).reason)
        assertEquals(0, networkCalls)
    }

    @Test
    fun `getDailyDashboardSummary handles HTTP 429 Retry-After cleanly`() = runBlocking {
        var dashboardHits = 0
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertProxyHeadersAndNoApiKey(req, "firebase_id_token_initial", "app_check_token_initial")
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.startsWith("https://proxy.beddesk.example/api/v1.3/") && url.contains("getDashboard") -> {
                        dashboardHits++
                        if (dashboardHits == 1) {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(429)
                                .message("Too Many Requests")
                                .header("Retry-After", "0")
                                .body("""{"success":false,"message":"Rate limit"}""".toResponseBody("application/json".toMediaType()))
                                .build()
                        } else {
                            jsonResponse(
                                req,
                                200,
                                """{"success":true,"data":{"occupiedRooms":10,"totalRooms":20,"availableRooms":10,"percentageOccupied":50.0,"arrivalsToday":2,"departuresToday":1,"inHouseCount":10}}"""
                            )
                        }
                    }
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-19", propertyId = "55")
        assertTrue("Expected 429 retry recovery success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(50.0f, result.getOrThrow().occupancyPercent, 0.01f)
        assertFalse(requestedUrls.any { it.contains("/api/v1.2") || it.contains("hotels.cloudbeds.com") })
    }

    @Test
    fun `failed GET request issues single call to configured baseUrl without v1_2 or hotels host fallback`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requestedUrls += req.url.toString()
                jsonResponse(req, 500, """{"success":false,"message":"Internal Server Error"}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getHotels()
        assertTrue(result.isFailure)
        assertEquals(1, requestedUrls.size)
        assertEquals("https://proxy.beddesk.example/api/v1.3/getHotels", requestedUrls.single())
        assertFalse(requestedUrls.any { it.contains("/api/v1.2") || it.contains("hotels.cloudbeds.com") })
    }

    @Test
    fun `getDailyDashboardSummary retries getDashboard once without date on HTTP 400 against same baseUrl`() = runBlocking {
        val dashboardUrls = CopyOnWriteArrayList<String>()
        val allUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                allUrls += url
                when {
                    url.contains("getDashboard") -> {
                        dashboardUrls += url
                        if (req.url.queryParameter("date") != null) {
                            jsonResponse(req, 400, """{"success":false,"message":"Invalid date parameter"}""")
                        } else {
                            jsonResponse(
                                req,
                                200,
                                """{"success":true,"data":{"occupiedRooms":8,"totalRooms":10,"availableRooms":2,"percentageOccupied":80.0,"arrivalsToday":1,"departuresToday":1,"inHouseCount":8}}"""
                            )
                        }
                    }
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-20", propertyId = "42")
        assertTrue("Expected no-date retry success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(80.0f, result.getOrThrow().occupancyPercent, 0.01f)
        assertEquals(2, dashboardUrls.size)
        assertTrue(dashboardUrls[0].startsWith("https://proxy.beddesk.example/api/v1.3/getDashboard"))
        assertTrue(dashboardUrls[0].contains("date=2026-11-20"))
        assertTrue(dashboardUrls[1].startsWith("https://proxy.beddesk.example/api/v1.3/getDashboard"))
        assertFalse(dashboardUrls[1].contains("date="))
        assertFalse(allUrls.any { it.contains("/api/v1.2") || it.contains("hotels.cloudbeds.com") })
    }

    @Test
    fun `custom baseUrl override routes read, dashboard, and form write requests exclusively to custom URL`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val customBaseUrl = "https://proxy.example.test/api/v1.3"
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getHotels") -> jsonResponse(
                        req,
                        500,
                        """{"success":false,"message":"Simulated read error"}"""
                    )
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"occupiedRooms":5,"totalRooms":10,"availableRooms":5,"percentageOccupied":50.0,"arrivalsToday":1,"departuresToday":0,"inHouseCount":5}}"""
                    )
                    url.contains("postRate") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"message":"Updated"}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = customBaseUrl,
            authProvider = FakeProxyAuthProvider()
        )

        val readFailure = apiClient.getHotels()
        assertTrue(readFailure.isFailure)

        val dashResult = apiClient.getDailyDashboardSummary(todayDate = "2026-11-21", propertyId = "77")
        assertTrue("Expected dashboard success, got ${dashResult.exceptionOrNull()}", dashResult.isSuccess)

        val writeResult = apiClient.postRateUpdate(
            rateId = "RP-1",
            startDate = "2026-11-21",
            endDate = "2026-11-22",
            rateAmount = 199.0,
            propertyId = "77"
        )
        assertTrue("Expected postRateUpdate success, got ${writeResult.exceptionOrNull()}", writeResult.isSuccess)

        assertTrue("Expected non-empty requests", requestedUrls.isNotEmpty())
        assertTrue(
            "Expected all requests to target $customBaseUrl, got: $requestedUrls",
            requestedUrls.all { it.startsWith("$customBaseUrl/") }
        )
        assertFalse(requestedUrls.any { it.contains("/api/v1.2") || it.contains("hotels.cloudbeds.com") })
        assertTrue(requestedUrls.any { it == "$customBaseUrl/getHotels" })
        assertTrue(requestedUrls.any { it.startsWith("$customBaseUrl/getDashboard") })
        assertTrue(requestedUrls.any { it == "$customBaseUrl/postRate" })
    }

    @Test
    fun `HTTP 200 access_token property rejection stops with guidance and no API key fallback`() = runBlocking {
        var callCount = 0
        val seenHeaders = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertProxyHeadersAndNoApiKey(req, "firebase_id_token_initial", "app_check_token_initial")
                callCount++
                seenHeaders += if (req.header("Authorization") != null) "Bearer" else "x-api-key"
                jsonResponse(
                    req,
                    200,
                    """{"success":false,"message":"User associated with access_token does not have access to provided (or any) properties"}"""
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-20", propertyId = null)
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected property access message, got: $msg", msg.contains("does not have access to provided (or any) properties"))
        assertTrue("Expected actionable guidance, got: $msg", msg.contains("backend proxy"))
        assertEquals(listOf("Bearer"), seenHeaders)
        assertEquals(1, callCount)
    }

    @Test
    fun `proxy token refresh recovers access without exposing an API key`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertNull(req.header("x-api-key"))
                if (req.header("Authorization") != "Bearer firebase_id_token_refreshed") {
                    return@Interceptor jsonResponse(
                        req,
                        401,
                        """{"success":false,"message":"Expired Firebase ID token"}"""
                    )
                }
                val url = req.url.toString()
                when {
                    url.contains("getHotels") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"500","propertyName":"Summit Inn","propertyCurrency":"USD","propertyTimezone":"UTC"}]}"""
                    )
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"occupiedRooms":12,"totalRooms":20,"availableRooms":8,"percentageOccupied":60.0,"arrivalsToday":4,"departuresToday":2,"inHouseCount":12}}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-20", propertyId = null)
        assertTrue("Expected proxy refresh success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(60.0f, result.getOrThrow().occupancyPercent, 0.01f)
    }

    @Test
    fun `getRatePlans defaults startDate and endDate to today through tomorrow and parses nested detailed rates`() = runBlocking {
        var capturedStart: String? = null
        var capturedEnd: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertProxyHeadersAndNoApiKey(req, "firebase_id_token_initial", "app_check_token_initial")
                capturedStart = req.url.queryParameter("startDate")
                capturedEnd = req.url.queryParameter("endDate")
                if (capturedStart.isNullOrBlank() || capturedEnd.isNullOrBlank()) {
                    return@Interceptor jsonResponse(
                        req,
                        200,
                        """{"success":false,"message":"Parameter startDate is required"}"""
                    )
                }
                jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "data": [
                        {
                          "ratePlanID": "RP-STD",
                          "ratePlanNamePublic": "Standard Nightly",
                          "roomTypeID": "RT-1",
                          "roomTypeName": "Deluxe King",
                          "currency": "USD",
                          "rates": [
                            {"date": "$capturedStart", "rate": 215.5, "minLos": 2, "maxLos": 14, "stopSell": false}
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getRatePlans(propertyId = "500", startDate = null, endDate = null)
        assertTrue("Expected getRatePlans success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertTrue("Expected non-blank startDate", !capturedStart.isNullOrBlank())
        assertTrue("Expected endDate strictly after startDate", !capturedEnd.isNullOrBlank() && capturedEnd!! > capturedStart!!)

        val plan = result.getOrThrow().single()
        assertEquals("RP-STD", plan.rateId)
        assertEquals("Standard Nightly", plan.name)
        assertEquals(215.5, plan.baseRate ?: 0.0, 0.01)
        assertEquals(2, plan.minLos)
        assertEquals(14, plan.maxLos)
        assertTrue(plan.isActive)
    }

    @Test
    fun `getRatePlans advances endDate by one day when startDate equals endDate`() = runBlocking {
        var capturedStart: String? = null
        var capturedEnd: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertProxyHeadersAndNoApiKey(req, "firebase_id_token_initial", "app_check_token_initial")
                capturedStart = req.url.queryParameter("startDate")
                capturedEnd = req.url.queryParameter("endDate")
                jsonResponse(req, 200, """{"success":true,"data":[]}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getRatePlans(propertyId = "500", startDate = "2026-11-22", endDate = "2026-11-22")
        assertTrue(result.isSuccess)
        assertEquals("2026-11-22", capturedStart)
        assertEquals("2026-11-23", capturedEnd)
    }

    @Test
    fun `BookingRoomMatcher notes missing 1-bed room and quotes higher-priced 2-bed room`() {
        val rooms = listOf(
            com.example.data.model.RoomTypeInfo(
                roomTypeId = "RT-KING",
                roomTypeName = "Deluxe King",
                description = "1 King Bed",
                maxGuests = 2,
                roomsAvailable = 0,
                defaultRate = 189.0
            ),
            com.example.data.model.RoomTypeInfo(
                roomTypeId = "RT-TWIN",
                roomTypeName = "Standard Twin",
                description = "2 Twin Beds",
                maxGuests = 2,
                roomsAvailable = 3,
                defaultRate = 199.0
            ),
            com.example.data.model.RoomTypeInfo(
                roomTypeId = "RT-DQ",
                roomTypeName = "Double Queen Suite",
                description = "2 Queen Beds with balcony",
                maxGuests = 4,
                roomsAvailable = 2,
                defaultRate = 259.0
            )
        )

        val quote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = emptyList(),
            adults = 2,
            checkInDate = "2026-11-23",
            checkOutDate = "2026-11-25",
            bedPreference = "1 bed"
        )

        assertTrue("Expected a quote match", quote != null)
        assertEquals("RT-DQ", quote!!.roomType.roomTypeId)
        assertTrue("Expected substitution flag", quote.isSubstitution)
        assertEquals(259.0, quote.nightlyRate ?: 0.0, 0.01)
        assertEquals(518.0, quote.totalAmount ?: 0.0, 0.01)
        assertEquals(2, quote.nights)
        assertTrue(
            "Expected substitution note mentioning 2-bed and higher-priced room, got: ${quote.substitutionNote}",
            quote.substitutionNote.contains("2-bed", ignoreCase = true) &&
                quote.substitutionNote.contains("Double Queen Suite")
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `HTTP 429 retry suspends on virtual time without sleeping threads`() = runTest {
        val attempts = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .dispatcher(Dispatcher(directExecutorService()))
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                if (attempts.incrementAndGet() == 1) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "2")
                        .body("""{"success":false,"message":"Rate limited"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"500","propertyName":"Virtual Time Inn","propertyCurrency":"USD"}}"""
                    )
                }
            })
            .build()

        val testDispatcher = StandardTestDispatcher(testScheduler)
        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider(),
            ioDispatcher = testDispatcher
        )

        val wallStartMs = System.nanoTime() / 1_000_000L
        val deferred = async { apiClient.getHotelDetails("500") }
        runCurrent()
        assertEquals(1, attempts.get())
        assertTrue(!deferred.isCompleted)

        advanceTimeBy(1499L)
        runCurrent()
        assertEquals(1, attempts.get())

        advanceTimeBy(1L)
        runCurrent()
        val result = deferred.await()
        val wallElapsedMs = (System.nanoTime() / 1_000_000L) - wallStartMs

        assertTrue("Expected retry success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals("Virtual Time Inn", result.getOrThrow().propertyName)
        assertEquals(2, attempts.get())
        assertEquals(1500L, testScheduler.currentTime)
        assertTrue("Expected virtual-time completion without real sleep, took ${wallElapsedMs}ms", wallElapsedMs < 1000L)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `cancelling during HTTP 429 retry wait aborts immediately without issuing retry request`() = runTest {
        val attempts = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .dispatcher(Dispatcher(directExecutorService()))
            .addInterceptor(Interceptor { chain ->
                attempts.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "2")
                    .body("""{"success":false,"message":"Rate limited"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val testDispatcher = StandardTestDispatcher(testScheduler)
        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider(),
            ioDispatcher = testDispatcher
        )

        var caughtCancellation = false
        val job = launch {
            try {
                apiClient.getHotelDetails("500")
            } catch (e: CancellationException) {
                caughtCancellation = true
                throw e
            }
        }
        runCurrent()
        assertEquals(1, attempts.get())

        advanceTimeBy(100L)
        job.cancel()
        advanceTimeBy(2000L)
        runCurrent()

        assertTrue("Expected CancellationException to propagate", caughtCancellation)
        assertEquals("Retry request must not be issued after cancellation", 1, attempts.get())
    }

    @Test
    fun `cancelling in-flight HTTP call cancels OkHttp call and closes late response body`() = runBlocking {
        val requestStarted = CountDownLatch(1)
        val callCanceledObserved = CountDownLatch(1)
        val lateBodyClosed = AtomicBoolean(false)
        val responseDelivered = CountDownLatch(1)

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestStarted.countDown()
                val deadline = System.currentTimeMillis() + 3000L
                while (!chain.call().isCanceled() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(10L)
                }
                if (chain.call().isCanceled()) {
                    callCanceledObserved.countDown()
                }
                val trackedBody = object : ResponseBody() {
                    private val content = """{"success":true,"data":{"propertyID":"500","propertyName":"Late"}}"""
                    override fun contentType() = "application/json".toMediaType()
                    override fun contentLength() = content.length.toLong()
                    override fun source(): BufferedSource = Buffer().writeUtf8(content)
                    override fun close() {
                        lateBodyClosed.set(true)
                        responseDelivered.countDown()
                    }
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(trackedBody)
                    .build()
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        var caughtCancellation = false
        val job = launch(Dispatchers.Default) {
            try {
                apiClient.getHotelDetails("500")
            } catch (e: CancellationException) {
                caughtCancellation = true
                throw e
            }
        }

        assertTrue("HTTP call did not start in time", requestStarted.await(2, TimeUnit.SECONDS))
        job.cancel()
        job.join()

        assertTrue("Expected CancellationException", caughtCancellation)
        assertTrue("Expected OkHttp Call.cancel() to be invoked", callCanceledObserved.await(2, TimeUnit.SECONDS))
        assertTrue("Expected late response body to be closed safely", responseDelivered.await(2, TimeUnit.SECONDS))
        assertTrue("Expected lateBodyClosed to be true", lateBodyClosed.get())
    }

    @Test
    fun `CloudbedsMcpClient shares OkHttpClient connection pool and dispatcher with CloudbedsApiClient`() {
        val apiClient = CloudbedsApiClient()
        val mcpClient = CloudbedsMcpClient()

        assertSame(apiClient.httpClientForTesting().connectionPool, mcpClient.httpClientForTesting().connectionPool)
        assertSame(apiClient.httpClientForTesting().dispatcher, mcpClient.httpClientForTesting().dispatcher)
    }

    @Test
    fun `sameRootCause matches colon-prefixed messages case-insensitively and rejects blanks`() {
        assertTrue(
            CloudbedsApiClient.sameRootCause(
                "Cloudbeds getDashboard failed (HTTP 401): Invalid API key",
                "Cloudbeds getHotelDetails failed (HTTP 401):  invalid api key "
            )
        )
        assertTrue(CloudbedsApiClient.sameRootCause("Invalid API key", "invalid api key"))
        assertFalse(
            CloudbedsApiClient.sameRootCause(
                "Cloudbeds getDashboard failed (HTTP 401): Invalid API key",
                "Cloudbeds getHotelDetails failed (HTTP 400): Missing propertyID"
            )
        )
        assertFalse(CloudbedsApiClient.sameRootCause("", ""))
        assertFalse(CloudbedsApiClient.sameRootCause("getDashboard:   ", "getHotelDetails:   "))
    }

    @Test
    fun `getDailyDashboardSummary dispatches getDashboard, getRooms, and arrivals concurrently and keeps dashboard totals while loading the tab queues`() = runBlocking {
        val allThreeStarted = CountDownLatch(3)
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getDashboard") -> {
                        allThreeStarted.countDown()
                        assertTrue(
                            "Expected getDashboard, getRooms, and arrivals to run concurrently",
                            allThreeStarted.await(5, TimeUnit.SECONDS)
                        )
                        jsonResponse(
                            req,
                            200,
                            """{"success":true,"data":{"roomsOccupied":14,"percentageOccupied":70.0,"arrivals":3,"departures":2,"inHouse":14}}"""
                        )
                    }
                    url.contains("getRooms") -> {
                        allThreeStarted.countDown()
                        assertTrue(
                            "Expected getDashboard, getRooms, and arrivals to run concurrently",
                            allThreeStarted.await(5, TimeUnit.SECONDS)
                        )
                        jsonResponse(
                            req,
                            200,
                            """{"success":true,"data":[{"propertyID":"177810","rooms":[{"roomID":"1"},{"roomID":"2"},{"roomID":"3"},{"roomID":"4"},{"roomID":"5"},{"roomID":"6"},{"roomID":"7"},{"roomID":"8"},{"roomID":"9"},{"roomID":"10"},{"roomID":"11"},{"roomID":"12"},{"roomID":"13"},{"roomID":"14"},{"roomID":"15"},{"roomID":"16"},{"roomID":"17"},{"roomID":"18"},{"roomID":"19"},{"roomID":"20"}]}]}"""
                        )
                    }
                    url.contains("getReservations") && url.contains("checkInFrom=") -> {
                        allThreeStarted.countDown()
                        assertTrue(
                            "Expected getDashboard, getRooms, and arrivals to run concurrently",
                            allThreeStarted.await(5, TimeUnit.SECONDS)
                        )
                        jsonResponse(
                            req,
                            200,
                            """{"success":true,"data":[{"reservationID":"R-301","guestFirstName":"Mia","guestLastName":"Park","status":"confirmed","startDate":"2026-11-24","endDate":"2026-11-26"}]}"""
                        )
                    }
                    url.contains("getReservations") && url.contains("status=checked_in") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-302","guestFirstName":"Nora","guestLastName":"Vance","status":"checked_in","startDate":"2026-11-22","endDate":"2026-11-26"}]}"""
                    )
                    url.contains("getReservations") && url.contains("checkOutFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-303","guestFirstName":"Theo","guestLastName":"Reyes","status":"checked_in","startDate":"2026-11-22","endDate":"2026-11-24"}]}"""
                    )
                    else -> jsonResponse(req, 404, """{"success":false,"message":"Unexpected call: $url"}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-24", propertyId = "177810")
        assertTrue("Expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(14, summary.occupiedRooms)
        assertEquals(20, summary.totalRooms)
        assertEquals(6, summary.availableRooms)
        assertEquals(70.0f, summary.occupancyPercent, 0.01f)
        assertEquals(14, summary.inHouseCount)
        assertEquals(3, summary.arrivalsCount)
        assertEquals(2, summary.departuresCount)
        assertEquals(1, summary.upcomingCheckIns.size)
        assertEquals("R-301", summary.upcomingCheckIns.first().reservationId)
        assertEquals(listOf("R-302"), summary.inHouseGuests.map { it.reservationId })
        assertEquals(listOf("R-303"), summary.departures.map { it.reservationId })
        assertEquals(1, requestedUrls.count { it.contains("status=checked_in") })
        assertEquals(1, requestedUrls.count { it.contains("checkOutFrom=") })
    }

    @Test
    fun `getDailyDashboardSummary queries checked_in fallback when getDashboard omits inHouse`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"roomsOccupied":5,"arrivals":1,"departures":1}}"""
                    )
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"177810","rooms":[{"roomID":"1"},{"roomID":"2"},{"roomID":"3"},{"roomID":"4"},{"roomID":"5"},{"roomID":"6"},{"roomID":"7"},{"roomID":"8"},{"roomID":"9"},{"roomID":"10"}]}]}"""
                    )
                    url.contains("checkInFrom=") -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                    url.contains("status=checked_in") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-1","guestName":"Guest One","status":"checked_in"},{"reservationID":"R-2","guestName":"Guest Two","status":"checked_in"}]}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-24", propertyId = "177810")
        assertTrue("Expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(5, summary.occupiedRooms)
        assertEquals(2, summary.inHouseCount)
        assertTrue(
            "Expected checked_in fallback query when getDashboard omits inHouse",
            requestedUrls.any { it.contains("status=checked_in") }
        )
    }

    @Test
    fun `getDailyDashboardSummary surfaces terminal HTTP 429 without follow-up reservation queries`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getDashboard") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "0")
                        .body("""{"success":false,"message":"Rate limit exceeded"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-24", propertyId = "177810")
        assertTrue("Expected failure on persistent 429", result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected HTTP 429 detail, got: $msg", msg.contains("429") && msg.contains("Rate limit exceeded"))
        assertFalse("Should not query checked_in after terminal 429", requestedUrls.any { it.contains("status=checked_in") })
        assertFalse("Should not query departures after terminal 429", requestedUrls.any { it.contains("checkOutFrom=") })
        assertFalse("Should not hammer fallback hosts on 429", requestedUrls.any { it.contains("hotels.cloudbeds.com") })
    }

    @Test
    fun `CloudbedsRepository getDailyDashboard starts dashboard without waiting for getHotelDetails when manualPropertyId is set`() = runBlocking {
        val dashboardStarted = CountDownLatch(1)
        val hotelDetailsStarted = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("getHotelDetails") -> {
                        hotelDetailsStarted.countDown()
                        // Block getHotelDetails until getDashboard has already started; would deadlock if serial
                        assertTrue(
                            "Expected getDailyDashboardSummary to start before getHotelDetails completes",
                            dashboardStarted.await(5, TimeUnit.SECONDS)
                        )
                        jsonResponse(
                            req,
                            200,
                            """{"success":true,"data":{"propertyID":"177810","propertyName":"Harbor View","propertyCurrency":"USD","propertyTimezone":"America/Los_Angeles"}}"""
                        )
                    }
                    url.contains("getDashboard") -> {
                        dashboardStarted.countDown()
                        jsonResponse(
                            req,
                            200,
                            """{"success":true,"data":{"roomsOccupied":8,"totalRooms":10,"availableRooms":2,"percentageOccupied":80.0,"arrivals":2,"departures":1,"inHouse":8}}"""
                        )
                    }
                    url.contains("getRooms") -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                    url.contains("getReservations") -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                    else -> jsonResponse(req, 404, """{"success":false,"message":"Unhandled $url"}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )
        val repository = CloudbedsRepository(apiClient = apiClient)
        repository.setOverridePropertyId("177810")

        val result = repository.getDailyDashboard("2026-11-24")
        assertTrue("Expected dashboard success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(8, result.getOrThrow().occupiedRooms)
        assertTrue("Expected getHotelDetails to be launched concurrently", hotelDetailsStarted.await(2, TimeUnit.SECONDS))
        val cached = repository.getCachedProperty()
        assertNotNull("Expected cachedProperty to be populated concurrently", cached)
        assertEquals("177810", cached?.propertyId)
        assertEquals("Harbor View", cached?.propertyName)
    }

    @Test
    fun `combineDistinctErrorMessages deduplicates matching root causes, contained messages, and blank inputs`() {
        assertEquals(
            "Cloudbeds getDashboard failed (HTTP 401): Invalid API key",
            CloudbedsApiClient.combineDistinctErrorMessages(
                null to "Cloudbeds getDashboard failed (HTTP 401): Invalid API key",
                "arrivals" to "Cloudbeds getReservations failed (HTTP 401): invalid api key",
                "property" to "Cloudbeds getHotels failed (HTTP 401): INVALID API KEY",
                fallback = "Fallback"
            )
        )

        assertEquals(
            "Cloudbeds getDashboard failed (HTTP 500): timeout | property: Cloudbeds getHotels failed (HTTP 502): bad gateway",
            CloudbedsApiClient.combineDistinctErrorMessages(
                null to "Cloudbeds getDashboard failed (HTTP 500): timeout | property: Cloudbeds getHotels failed (HTTP 502): bad gateway",
                "property" to "Cloudbeds getHotels failed (HTTP 502): bad gateway",
                fallback = "Fallback"
            )
        )

        assertEquals(
            "Cloudbeds getDashboard failed (HTTP 404): Not found | arrivals: Cloudbeds getReservations failed (HTTP 500): Server error | property: Cloudbeds getHotels failed (HTTP 503): Unavailable",
            CloudbedsApiClient.combineDistinctErrorMessages(
                null to "Cloudbeds getDashboard failed (HTTP 404): Not found",
                "arrivals" to "Cloudbeds getReservations failed (HTTP 500): Server error",
                "property" to "Cloudbeds getHotels failed (HTTP 503): Unavailable",
                fallback = "Fallback"
            )
        )

        assertEquals(
            "Fallback",
            CloudbedsApiClient.combineDistinctErrorMessages(
                null to "",
                "arrivals" to "   ",
                "property" to null,
                fallback = "Fallback"
            )
        )
    }

    @Test
    fun `getDailyDashboardSummary stops host fallback on HTTP 403 for getDashboard but still runs room and reservation fallback`() = runBlocking {
        val dashboardUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("getDashboard") -> {
                        dashboardUrls += url
                        jsonResponse(req, 403, """{"success":false,"message":"Insufficient scope for getDashboard"}""")
                    }
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"99","rooms":[{"roomID":"1"},{"roomID":"2"}]}]}"""
                    )
                    url.contains("status=checked_in") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-1","guestFirstName":"Alex","guestLastName":"Lee","status":"checked_in","startDate":"2026-11-16","endDate":"2026-11-18"}]}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.test/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "99")
        assertTrue("Expected fallback dashboard success on 403, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(1, result.getOrThrow().occupiedRooms)
        assertEquals(2, result.getOrThrow().totalRooms)
        // Only the primary host should be attempted for getDashboard (no alternate hosts on 403)
        assertTrue(
            "Expected getDashboard to stop host fallback on 403, got urls: $dashboardUrls",
            dashboardUrls.isNotEmpty() && dashboardUrls.all { it.startsWith("https://proxy.beddesk.test/api/v1.3/") }
        )
    }

    @Test
    fun `getDailyDashboardSummary aborts immediately on persistent HTTP 429 without running fallback queries`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requestedUrls += req.url.toString()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "0")
                    .body("""{"success":false,"message":"Rate limit exceeded"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.test/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "99")
        assertTrue("Expected failure on persistent 429", result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected HTTP 429 message, got: $msg", msg.contains("429") && msg.contains("Rate limit exceeded"))
        // The 3 concurrent initial endpoints (getDashboard, getRooms, arrivals) should each run initial + 1 rate-limit retry
        // on the primary host and never cascade to fallback hosts or follow-up checked_in/departures queries.
        assertEquals(2, requestedUrls.count { it.contains("/getDashboard") })
        assertEquals(6, requestedUrls.size)
        assertFalse("Should not hit fallback v1.2 host", requestedUrls.any { it.contains("/api/v1.2/") })
        assertFalse("Should not hit fallback hotels host", requestedUrls.any { it.contains("hotels.cloudbeds.com") })
        assertFalse("Should not query checked_in after 429", requestedUrls.any { it.contains("status=checked_in") })
        assertFalse("Should not query departures after 429", requestedUrls.any { it.contains("checkOutFrom=") })
    }

    @Test
    fun `getReservations omits includeGuestsDetails by default, forwards pageSize, and caches HTTP 400 fallback per property`() = runBlocking {
        val requests = mutableListOf<okhttp3.HttpUrl>()
        var http400Count = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requests += req.url
                val propId = req.url.queryParameter("propertyID")
                val includeGuests = req.url.queryParameter("includeGuestsDetails")
                when {
                    propId == "777" && includeGuests == "true" -> {
                        http400Count++
                        jsonResponse(req, 400, """{"success":false,"message":"Invalid parameter includeGuestsDetails"}""")
                    }
                    propId == "888" && includeGuests == "true" -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-888","guestName":"Maya Lin","guestEmail":"maya@example.com","guestPhone":"555-0188","status":"confirmed"}]}"""
                    )
                    else -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-777","guestName":"Sam Taylor","status":"confirmed"}]}"""
                    )
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        // Default call omits includeGuestsDetails and honors custom pageSize
        val defaultRes = apiClient.getReservations(
            filter = ReservationSearchFilter(status = "checked_in"),
            propertyId = "777",
            pageSize = 20
        )
        assertTrue(defaultRes.isSuccess)
        assertNull(requests.last().queryParameter("includeGuestsDetails"))
        assertEquals("20", requests.last().queryParameter("pageSize"))
        assertEquals(0, http400Count)

        // First includeGuestsDetails=true call for property 777 hits HTTP 400 and falls back
        val firstDetailed = apiClient.getReservations(
            filter = ReservationSearchFilter(status = "confirmed"),
            propertyId = " 777 ",
            includeGuestsDetails = true
        )
        assertTrue(firstDetailed.isSuccess)
        assertEquals("R-777", firstDetailed.getOrThrow().single().reservationId)
        val firstFailure400Count = http400Count
        assertTrue("Expected at least one HTTP 400 before caching", firstFailure400Count > 0)

        // Second includeGuestsDetails=true call for normalized property 777 skips includeGuestsDetails=true (0 new 400s)
        val countBeforeSecond = requests.size
        val secondDetailed = apiClient.getReservations(
            filter = ReservationSearchFilter(status = "confirmed"),
            propertyId = "777",
            includeGuestsDetails = true
        )
        assertTrue(secondDetailed.isSuccess)
        assertEquals(firstFailure400Count, http400Count)
        assertEquals(countBeforeSecond + 1, requests.size)
        assertNull(requests.last().queryParameter("includeGuestsDetails"))

        // Different property 888 still sends includeGuestsDetails=true and receives full guest details
        val otherProp = apiClient.getReservations(
            filter = ReservationSearchFilter(status = "confirmed"),
            propertyId = "888",
            includeGuestsDetails = true
        )
        assertTrue(otherProp.isSuccess)
        assertEquals("true", requests.last().queryParameter("includeGuestsDetails"))
        assertEquals("maya@example.com", otherProp.getOrThrow().single().guestEmail)
        assertEquals("555-0188", otherProp.getOrThrow().single().guestPhone)
    }

    @Test
    fun `getReservations forwards firstName and lastName for multi-word names and falls back on HTTP 400 or empty list`() = runBlocking {
        val requests = mutableListOf<okhttp3.HttpUrl>()
        var rejectNameParams = false
        var returnEmptyOnNameParams = false

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requests += req.url
                val firstName = req.url.queryParameter("firstName")
                val lastName = req.url.queryParameter("lastName")
                when {
                    rejectNameParams && (!firstName.isNullOrBlank() || !lastName.isNullOrBlank()) ->
                        jsonResponse(req, 400, """{"success":false,"message":"Unsupported filter firstName"}""")
                    returnEmptyOnNameParams && (!firstName.isNullOrBlank() || !lastName.isNullOrBlank()) ->
                        jsonResponse(req, 200, """{"success":true,"data":[]}""")
                    firstName == "Ava" && lastName == "Chen" ->
                        jsonResponse(
                            req,
                            200,
                            """{"success":true,"data":[{"reservationID":"R-1","guestFirstName":"Ava","guestLastName":"Chen","guestName":"Ava Chen","guestEmail":"ava@example.com","status":"confirmed"}]}"""
                        )
                    else ->
                        jsonResponse(
                            req,
                            200,
                            """{"success":true,"data":[{"reservationID":"R-1","guestFirstName":"Ava","guestLastName":"Chen","guestName":"Ava Chen","guestEmail":"ava@example.com","status":"confirmed"},{"reservationID":"R-2","guestFirstName":"Ana Maria","guestLastName":"Silva","guestName":"Ana Maria Silva","guestEmail":"ana@example.com","status":"confirmed"}]}"""
                        )
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        // 1. Multi-word name forwards firstName & lastName
        val exactMatch = apiClient.getReservations(
            filter = ReservationSearchFilter(guestName = "  Ava   Chen  "),
            propertyId = "500",
            includeGuestsDetails = true
        )
        assertTrue(exactMatch.isSuccess)
        assertEquals("R-1", exactMatch.getOrThrow().single().reservationId)
        assertEquals("Ava", requests.last().queryParameter("firstName"))
        assertEquals("Chen", requests.last().queryParameter("lastName"))
        assertEquals("true", requests.last().queryParameter("includeGuestsDetails"))

        // 2. Single-word query skips firstName/lastName so last-name-only match works
        val singleWord = apiClient.getReservations(
            filter = ReservationSearchFilter(guestName = "Chen"),
            propertyId = "500",
            includeGuestsDetails = true
        )
        assertTrue(singleWord.isSuccess)
        assertEquals("R-1", singleWord.getOrThrow().single().reservationId)
        assertNull(requests.last().queryParameter("firstName"))
        assertNull(requests.last().queryParameter("lastName"))

        // 3. Email query containing '@' skips firstName/lastName
        val emailSearch = apiClient.getReservations(
            filter = ReservationSearchFilter(guestName = "ana@example.com"),
            propertyId = "500",
            includeGuestsDetails = true
        )
        assertTrue(emailSearch.isSuccess)
        assertEquals("R-2", emailSearch.getOrThrow().single().reservationId)
        assertNull(requests.last().queryParameter("firstName"))
        assertNull(requests.last().queryParameter("lastName"))

        // 4. HTTP 400 on firstName/lastName retries without them and preserves includeGuestsDetails=true
        rejectNameParams = true
        val after400 = apiClient.getReservations(
            filter = ReservationSearchFilter(guestName = "Ava Chen"),
            propertyId = "500",
            includeGuestsDetails = true
        )
        assertTrue(after400.isSuccess)
        assertEquals("R-1", after400.getOrThrow().single().reservationId)
        assertNull(requests.last().queryParameter("firstName"))
        assertNull(requests.last().queryParameter("lastName"))
        assertEquals("true", requests.last().queryParameter("includeGuestsDetails"))

        // 5. Empty list on firstName/lastName retries without them and preserves partial/compound-name matches
        rejectNameParams = false
        returnEmptyOnNameParams = true
        val afterEmpty = apiClient.getReservations(
            filter = ReservationSearchFilter(guestName = "Maria Silva"),
            propertyId = "500",
            includeGuestsDetails = true
        )
        assertTrue(afterEmpty.isSuccess)
        assertEquals("R-2", afterEmpty.getOrThrow().single().reservationId)
        assertNull(requests.last().queryParameter("firstName"))
        assertNull(requests.last().queryParameter("lastName"))
    }

    @Test
    fun `getRatePlans omits detailedRates when top-level rates exist and retries once when baseRate is null`() = runBlocking {
        val requests = mutableListOf<okhttp3.HttpUrl>()
        var omitTopLevelRate = false

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requests += req.url
                val detailed = req.url.queryParameter("detailedRates") == "true"
                val body = when {
                    !omitTopLevelRate -> """{"success":true,"data":[{"ratePlanID":"RP-TOP","ratePlanNamePublic":"Best Available","roomTypeID":"RT-1","roomTypeName":"King","roomRate":189.0,"currency":"USD"}]}"""
                    detailed -> """{"success":true,"data":[{"ratePlanID":"RP-NEST","ratePlanNamePublic":"Promo Rate","roomTypeID":"RT-2","roomTypeName":"Queen","currency":"USD","rates":[{"date":"2026-11-22","rate":149.0,"minLos":2,"maxLos":7,"stopSell":true}]}]}"""
                    else -> """{"success":true,"data":[{"ratePlanID":"RP-NEST","ratePlanNamePublic":"Promo Rate","roomTypeID":"RT-2","roomTypeName":"Queen","currency":"USD"}]}"""
                }
                jsonResponse(req, 200, body)
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        // Top-level rate present -> omits detailedRates and makes only 1 call
        val topLevelResult = apiClient.getRatePlans(
            propertyId = "500",
            startDate = "2026-11-22",
            endDate = "2026-11-23"
        )
        assertTrue(topLevelResult.isSuccess)
        assertEquals(1, requests.size)
        assertNull(requests.single().queryParameter("detailedRates"))
        assertEquals(189.0, topLevelResult.getOrThrow().single().baseRate ?: 0.0, 0.01)

        // Top-level rate absent -> retries once with detailedRates=true and populates baseRate/minLos/maxLos/stopSell
        requests.clear()
        omitTopLevelRate = true
        val fallbackResult = apiClient.getRatePlans(
            propertyId = "500",
            startDate = "2026-11-22",
            endDate = "2026-11-23"
        )
        assertTrue(fallbackResult.isSuccess)
        assertEquals(2, requests.size)
        assertNull(requests[0].queryParameter("detailedRates"))
        assertEquals("true", requests[1].queryParameter("detailedRates"))
        val plan = fallbackResult.getOrThrow().single()
        assertEquals(149.0, plan.baseRate ?: 0.0, 0.01)
        assertEquals(2, plan.minLos)
        assertEquals(7, plan.maxLos)
        assertFalse("Expected stopSell=true to mark plan inactive", plan.isActive)

        // Explicit detailedRates = true sends detailedRates=true on first request
        requests.clear()
        val explicitResult = apiClient.getRatePlans(
            propertyId = "500",
            startDate = "2026-11-22",
            endDate = "2026-11-23",
            detailedRates = true
        )
        assertTrue(explicitResult.isSuccess)
        assertEquals(1, requests.size)
        assertEquals("true", requests.single().queryParameter("detailedRates"))
    }

    @Test
    fun `CloudbedsRepository searchReservations opts into includeGuestsDetails=true`() = runBlocking {
        val reservationRequests = mutableListOf<okhttp3.HttpUrl>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                if (req.url.toString().contains("getReservations")) {
                    reservationRequests += req.url
                }
                jsonResponse(
                    req,
                    200,
                    """{"success":true,"data":[{"reservationID":"R-55","guestName":"Ava Chen","guestEmail":"ava@example.com","guestPhone":"555-0155","status":"confirmed"}]}"""
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )
        val repository = CloudbedsRepository(apiClient = apiClient)
        repository.setOverridePropertyId("177810")

        val result = repository.searchReservations(ReservationSearchFilter(guestName = "Ava Chen"))
        assertTrue(result.isSuccess)
        assertEquals("true", reservationRequests.last().queryParameter("includeGuestsDetails"))
        val guest = result.getOrThrow().single()
        assertEquals("ava@example.com", guest.guestEmail)
        assertEquals("555-0155", guest.guestPhone)
    }

    @Test
    fun `payload reduction measurement for dashboard refresh, guest search, and rate plan fetch`() = runBlocking {
        data class RecordedCall(
            val endpoint: String,
            val query: String,
            val httpCode: Int,
            val responseBytes: Int
        )

        val calls = CopyOnWriteArrayList<RecordedCall>()
        val largeGuestBlob = """"guestList":{"G1":{"guestEmail":"guest@example.com","guestPhone":"+1-555-0199","guestAddress":"123 Ocean View Blvd, Suite 400","guestNotes":"${"VIP preferences ".repeat(15)}"}}"""
        val detailedRatesBlob = """"rates":[${(1..14).joinToString(",") { day -> """{"date":"2026-11-${day.toString().padStart(2, '0')}","rate":210.0,"minLos":1,"maxLos":14,"stopSell":false}""" }}]"""

        fun buildReservationsBody(count: Int, includeDetails: Boolean, guestName: String = "Guest Name"): String {
            val items = (1..count).joinToString(",") { idx ->
                val details = if (includeDetails) ",$largeGuestBlob" else ""
                """{"reservationID":"R-$idx","guestName":"$guestName","status":"checked_in","startDate":"2026-11-17","endDate":"2026-11-19"$details}"""
            }
            return """{"success":true,"data":[$items]}"""
        }

        fun buildRatePlansBody(detailed: Boolean): String {
            val items = (1..5).joinToString(",") { idx ->
                val rates = if (detailed) ",$detailedRatesBlob" else ""
                """{"ratePlanID":"RP-$idx","ratePlanNamePublic":"Plan $idx","roomTypeID":"RT-$idx","roomTypeName":"Room $idx","roomRate":210.0,"currency":"USD"$rates}"""
            }
            return """{"success":true,"data":[$items]}"""
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url
                val endpoint = url.pathSegments.lastOrNull().orEmpty()
                val propId = url.queryParameter("propertyID")
                val includeGuests = url.queryParameter("includeGuestsDetails") == "true"
                val detailedRates = url.queryParameter("detailedRates") == "true"
                val hasServerNameFilter = !url.queryParameter("firstName").isNullOrBlank() &&
                    !url.queryParameter("lastName").isNullOrBlank()

                val (code, body) = when (endpoint) {
                    "getDashboard" -> 403 to """{"success":false,"message":"Insufficient scope"}"""
                    "getRooms" -> 200 to """{"success":true,"data":[{"propertyID":"$propId","rooms":[{"roomID":"1"},{"roomID":"2"}]}]}"""
                    "getReservations" -> when {
                        propId == "400-prop" && includeGuests ->
                            400 to """{"success":false,"message":"Invalid parameter includeGuestsDetails"}"""
                        hasServerNameFilter ->
                            200 to buildReservationsBody(count = 1, includeDetails = includeGuests, guestName = "Ava Chen")
                        else ->
                            200 to buildReservationsBody(count = 15, includeDetails = includeGuests, guestName = "Ava Chen")
                    }
                    "getRatePlans" -> 200 to buildRatePlansBody(detailed = detailedRates)
                    else -> 200 to """{"success":true,"data":[]}"""
                }
                calls += RecordedCall(endpoint, url.query.orEmpty(), code, body.toByteArray().size)
                jsonResponse(req, code, body)
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        // 1. Dashboard refresh: zero includeGuestsDetails=true calls
        calls.clear()
        val dashResult = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "100")
        assertTrue(dashResult.isSuccess)
        val dashResCalls = calls.filter { it.endpoint == "getReservations" }
        assertEquals(3, dashResCalls.size)
        assertTrue(dashResCalls.none { it.query.contains("includeGuestsDetails=true") })
        val dashAfterBytes = dashResCalls.sumOf { it.responseBytes }
        val dashBeforeBaselineBytes = 3 * buildReservationsBody(15, includeDetails = true).toByteArray().size
        assertTrue("Expected dashboard payload reduction ($dashAfterBytes < $dashBeforeBaselineBytes)", dashAfterBytes < dashBeforeBaselineBytes)

        // 2. Guest search with 2-word name + HTTP 400 capability caching across repeated searches
        calls.clear()
        val searchResult = apiClient.getReservations(
            filter = ReservationSearchFilter(guestName = "Ava Chen"),
            propertyId = "100",
            includeGuestsDetails = true
        )
        assertTrue(searchResult.isSuccess)
        assertEquals(1, calls.size)
        assertTrue(calls.single().query.contains("firstName=Ava") && calls.single().query.contains("lastName=Chen"))
        val searchAfterBytes = calls.single().responseBytes
        val searchBeforeBaselineBytes = buildReservationsBody(15, includeDetails = true).toByteArray().size
        assertTrue("Expected guest search payload reduction ($searchAfterBytes < $searchBeforeBaselineBytes)", searchAfterBytes < searchBeforeBaselineBytes)

        // Repeated calls on HTTP 400 property: fails on first call, 0 HTTP 400 failures on second call
        calls.clear()
        assertTrue(apiClient.getReservations(ReservationSearchFilter(status = "confirmed"), propertyId = "400-prop", includeGuestsDetails = true).isSuccess)
        val firstCall400s = calls.count { it.httpCode == 400 }
        assertTrue("Expected HTTP 400 failure(s) on initial call", firstCall400s > 0)
        calls.clear()
        assertTrue(apiClient.getReservations(ReservationSearchFilter(status = "confirmed"), propertyId = "400-prop", includeGuestsDetails = true).isSuccess)
        assertEquals(0, calls.count { it.httpCode == 400 })
        assertEquals(1, calls.size)

        // 3. Rate plan fetch: omits detailedRates=true when top-level rates are present
        calls.clear()
        val ratesResult = apiClient.getRatePlans(propertyId = "100", startDate = "2026-11-17", endDate = "2026-11-18")
        assertTrue(ratesResult.isSuccess)
        assertEquals(1, calls.size)
        assertFalse(calls.single().query.contains("detailedRates=true"))
        val ratesAfterBytes = calls.single().responseBytes
        val ratesBeforeBaselineBytes = buildRatePlansBody(detailed = true).toByteArray().size
        assertTrue("Expected rate plan payload reduction ($ratesAfterBytes < $ratesBeforeBaselineBytes)", ratesAfterBytes < ratesBeforeBaselineBytes)

        println(
            "PAYLOAD_METRICS dashboard=${dashAfterBytes}B(baseline=${dashBeforeBaselineBytes}B) " +
                "guestSearch=${searchAfterBytes}B(baseline=${searchBeforeBaselineBytes}B) " +
                "ratePlans=${ratesAfterBytes}B(baseline=${ratesBeforeBaselineBytes}B)"
        )
    }

    @Test
    fun `HTTP 429 retry respects clamped Retry-After delays and succeeds on retry`() = runBlocking {
        // 1. Retry-After: 0 clamps up to 300ms minimum
        val zeroHits = AtomicInteger(0)
        val zeroClient = CloudbedsApiClient(
            httpClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    if (zeroHits.incrementAndGet() == 1) {
                        rateLimitResponse(req, retryAfter = "0")
                    } else {
                        jsonResponse(req, 200, """{"success":true,"data":[{"propertyID":"1","propertyName":"Alpha"}]}""")
                    }
                })
                .build(),
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )
        val zeroStart = System.nanoTime()
        val zeroResult = zeroClient.getHotels()
        val zeroElapsedMs = (System.nanoTime() - zeroStart) / 1_000_000L
        assertTrue("Expected retry success for Retry-After=0, got ${zeroResult.exceptionOrNull()}", zeroResult.isSuccess)
        assertEquals(2, zeroHits.get())
        assertTrue("Expected clamped delay >= 250ms for Retry-After=0, was ${zeroElapsedMs}ms", zeroElapsedMs >= 250L)

        // 2. Non-numeric Retry-After defaults to 1000ms
        val invalidHeaderHits = AtomicInteger(0)
        val invalidHeaderClient = CloudbedsApiClient(
            httpClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    if (invalidHeaderHits.incrementAndGet() == 1) {
                        rateLimitResponse(req, retryAfter = "not-a-number")
                    } else {
                        jsonResponse(req, 200, """{"success":true,"data":[{"propertyID":"2","propertyName":"Beta"}]}""")
                    }
                })
                .build(),
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )
        val invalidStart = System.nanoTime()
        val invalidResult = invalidHeaderClient.getHotels()
        val invalidElapsedMs = (System.nanoTime() - invalidStart) / 1_000_000L
        assertTrue("Expected retry success for non-numeric Retry-After, got ${invalidResult.exceptionOrNull()}", invalidResult.isSuccess)
        assertEquals(2, invalidHeaderHits.get())
        assertTrue("Expected default ~1000ms delay for non-numeric Retry-After, was ${invalidElapsedMs}ms", invalidElapsedMs >= 900L)

        // 3. Large Retry-After clamps down to 1500ms maximum
        val largeHits = AtomicInteger(0)
        val largeClient = CloudbedsApiClient(
            httpClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    if (largeHits.incrementAndGet() == 1) {
                        rateLimitResponse(req, retryAfter = "30")
                    } else {
                        jsonResponse(req, 200, """{"success":true,"data":[{"propertyID":"3","propertyName":"Gamma"}]}""")
                    }
                })
                .build(),
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )
        val largeStart = System.nanoTime()
        val largeResult = largeClient.getHotels()
        val largeElapsedMs = (System.nanoTime() - largeStart) / 1_000_000L
        assertTrue("Expected retry success for Retry-After=30, got ${largeResult.exceptionOrNull()}", largeResult.isSuccess)
        assertEquals(2, largeHits.get())
        assertTrue(
            "Expected clamped delay between 1400ms and 5000ms for Retry-After=30, was ${largeElapsedMs}ms",
            largeElapsedMs in 1400L..5000L
        )
    }

    @Test
    fun `cancelling during HTTP 429 retry delay propagates CancellationException without sending retry or fallback requests`() = runBlocking {
        val requestCount = AtomicInteger(0)
        val firstRequestReturned = CompletableDeferred<Unit>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requestCount.incrementAndGet()
                firstRequestReturned.complete(Unit)
                rateLimitResponse(req, retryAfter = "10")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        var returnedResult: Result<*>? = null
        var caughtCancellation = false
        val job = launch {
            try {
                returnedResult = apiClient.getHotels()
            } catch (e: CancellationException) {
                caughtCancellation = true
                throw e
            }
        }

        firstRequestReturned.await()
        // Allow executeRawWithRateLimitRetry to enter suspending delay(1500L)
        delay(50)
        val cancelStart = System.nanoTime()
        job.cancelAndJoin()
        val cancelElapsedMs = (System.nanoTime() - cancelStart) / 1_000_000L

        assertTrue("Expected CancellationException to propagate", caughtCancellation)
        assertNull("Expected no Result to be returned on cancellation", returnedResult)
        assertEquals("Expected no retry or fallback base URL requests after cancellation", 1, requestCount.get())
        assertTrue(
            "Expected prompt cancellation instead of blocking 1500ms sleep, took ${cancelElapsedMs}ms",
            cancelElapsedMs < 1000L
        )
    }

    @Test
    fun `getTransactions parses charges, taxes, fees, and payments chronologically and filters deleted and unrelated rows`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                assertTrue("Expected reservationID query param in $url", url.contains("reservationID=RES-55"))
                assertTrue("Expected propertyID query param in $url", url.contains("propertyID=177810"))
                jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "data": [
                        {
                          "transactionID": "T-3",
                          "reservationID": "RES-55",
                          "transactionDateTime": "2026-11-18 10:00:00",
                          "description": "Visa Payment",
                          "category": "Payment",
                          "transactionCategory": "credit",
                          "amount": -150.00,
                          "currency": "USD"
                        },
                        {
                          "transactionID": "T-1",
                          "reservationID": "RES-55",
                          "transactionDateTime": "2026-11-17 15:00:00",
                          "description": "Room Charge - King Deluxe",
                          "category": "Room Revenue",
                          "transactionCategory": "debit",
                          "amount": 200.00,
                          "currency": "USD"
                        },
                        {
                          "transactionID": "T-2",
                          "reservationID": "RES-55",
                          "transactionDateTime": "2026-11-17 15:05:00",
                          "description": "City Occupancy Tax",
                          "category": "Taxes",
                          "transactionType": "tax",
                          "amount": "24.50",
                          "currency": "USD"
                        },
                        {
                          "transactionID": "T-DEL",
                          "reservationID": "RES-55",
                          "transactionDateTime": "2026-11-17 15:10:00",
                          "description": "Voided Fee",
                          "category": "Fee",
                          "amount": 15.00,
                          "isDeleted": true
                        },
                        {
                          "transactionID": "OTHER-RESERVATION",
                          "reservationID": "RES-999",
                          "description": "Private charge for another reservation",
                          "amount": 90.00,
                          "currency": "USD"
                        }
                      ]
                    }
                    """.trimIndent()
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getTransactions(reservationId = "RES-55", propertyId = "177810")
        assertTrue("Expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        val items = result.getOrThrow()
        assertEquals(3, items.size)
        assertTrue(items.all { it.reservationId == "RES-55" })
        assertTrue(items.none { it.transactionId == "OTHER-RESERVATION" })

        // Chronological order: T-1 (15:00), T-2 (15:05), T-3 (next day 10:00)
        assertEquals("T-1", items[0].transactionId)
        assertEquals(com.example.data.model.FolioTransactionType.CHARGE, items[0].transactionType)
        assertTrue(items[0].isDebit)
        assertEquals(200.0, items[0].amount, 0.01)

        assertEquals("T-2", items[1].transactionId)
        assertEquals(com.example.data.model.FolioTransactionType.TAX, items[1].transactionType)
        assertTrue(items[1].isDebit)
        assertEquals(24.5, items[1].amount, 0.01)

        assertEquals("T-3", items[2].transactionId)
        assertEquals(com.example.data.model.FolioTransactionType.PAYMENT, items[2].transactionType)
        assertTrue(!items[2].isDebit)
        assertEquals(150.0, items[2].amount, 0.01)
    }

    @Test
    fun `getTransactions handles missing or null fields and wrapped transactions object safely`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                jsonResponse(
                    chain.request(),
                    200,
                    """
                    {
                      "success": true,
                      "data": {
                        "transactions": [
                          {
                            "transactionID": null,
                            "description": null,
                            "category": null,
                            "amount": null,
                            "currency": null
                          },
                          {
                            "id": "T-FEE",
                            "date": "2026-11-17",
                            "itemDescription": "Resort Fee",
                            "categoryName": "Fees",
                            "total": 35.0
                          }
                        ]
                      }
                    }
                    """.trimIndent()
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getTransactions(reservationId = "RES-99", propertyId = "177810")
        assertTrue("Expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        val items = result.getOrThrow()
        assertEquals(2, items.size)

        // Dated item sorted before undated item
        assertEquals("T-FEE", items[0].transactionId)
        assertEquals("Resort Fee", items[0].description)
        assertEquals(com.example.data.model.FolioTransactionType.FEE, items[0].transactionType)
        assertEquals(35.0, items[0].amount, 0.01)

        // Partial/null item falls back to safe defaults
        assertEquals("TXN-1", items[1].transactionId)
        assertEquals("RES-99", items[1].reservationId)
        assertEquals("Folio item", items[1].description)
        assertEquals("USD", items[1].currency)
        assertEquals(0.0, items[1].amount, 0.01)
    }

    @Test
    fun `getTransactions treats empty folio message as empty list`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                jsonResponse(
                    chain.request(),
                    200,
                    """{"success":false,"message":"No transactions found for reservation."}"""
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getTransactions(reservationId = "RES-EMPTY", propertyId = "177810")
        assertTrue("Expected empty success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertTrue(result.getOrThrow().isEmpty())
    }

    @Test
    fun `getReservationsPage forwards multi-word guest query as firstName and lastName with pageNumber and parses total and count`() = runBlocking {
        var capturedFirstName: String? = null
        var capturedLastName: String? = null
        var capturedPageNumber: String? = null
        var capturedPageSize: String? = null

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedFirstName = req.url.queryParameter("firstName")
                capturedLastName = req.url.queryParameter("lastName")
                capturedPageNumber = req.url.queryParameter("pageNumber")
                capturedPageSize = req.url.queryParameter("pageSize")
                jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "count": 2,
                      "total": 5,
                      "data": [
                        {"reservationID": "R-501", "guestFirstName": "Maria", "guestLastName": "Lopez", "guestEmail": "maria@example.com", "status": "confirmed", "startDate": "2026-12-01", "endDate": "2026-12-03"},
                        {"reservationID": "R-502", "guestFirstName": "Maria", "guestLastName": "Lopez", "guestEmail": "maria@example.com", "status": "checked_in", "startDate": "2026-12-10", "endDate": "2026-12-12"}
                      ]
                    }
                    """.trimIndent()
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getReservationsPage(
            filter = ReservationSearchFilter(guestName = "Maria Lopez"),
            propertyId = "500",
            pageNumber = 2,
            pageSize = 2
        )

        assertTrue("Expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals("Maria", capturedFirstName)
        assertEquals("Lopez", capturedLastName)
        assertEquals("2", capturedPageNumber)
        assertEquals("2", capturedPageSize)

        val page = result.getOrThrow()
        assertEquals(2, page.reservations.size)
        assertEquals(2, page.pageNumber)
        assertEquals(2, page.pageSize)
        assertEquals(2, page.pageCount)
        assertEquals(5, page.totalCount)
        assertTrue("Expected hasMorePages=true since 2*2 < 5", page.hasMorePages)
        assertFalse("Expected isLocalFilterFallback=false when server accepted guest params", page.isLocalFilterFallback)
    }

    @Test
    fun `getReservationsPage forwards single-token guest query as guestName and falls back cleanly when host rejects it`() = runBlocking {
        val seenUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                seenUrls += url
                if (req.url.queryParameter("guestName") != null) {
                    return@Interceptor jsonResponse(
                        req,
                        400,
                        """{"success":false,"message":"Invalid parameter guestName"}"""
                    )
                }
                jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "count": 2,
                      "total": 120,
                      "data": [
                        {"reservationID": "R-1", "guestFirstName": "Alex", "guestLastName": "Smith", "guestEmail": "alex@example.com", "status": "confirmed"},
                        {"reservationID": "R-2", "guestFirstName": "Jordan", "guestLastName": "Lee", "guestEmail": "jordan@example.com", "status": "confirmed"}
                      ]
                    }
                    """.trimIndent()
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getReservationsPage(
            filter = ReservationSearchFilter(guestName = "Lopez"),
            propertyId = "500",
            pageNumber = 1,
            pageSize = 50
        )

        assertTrue("Expected fallback success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertTrue("Expected initial request to forward guestName=Lopez", seenUrls.first().contains("guestName=Lopez"))
        assertTrue("Expected retry request without guestName", seenUrls.last().contains("pageNumber=1") && !seenUrls.last().contains("guestName="))

        val page = result.getOrThrow()
        assertTrue("Expected zero matches on page 1 local scan", page.reservations.isEmpty())
        assertTrue("Expected isLocalFilterFallback=true", page.isLocalFilterFallback)
        assertEquals(2, page.pageCount)
        assertEquals(120, page.totalCount)
        assertTrue("Expected hasMorePages=true since 1*50 < 120", page.hasMorePages)
    }

    @Test
    fun `getReservationsPage does not retry guest query fallback on 401 unauthorized`() = runBlocking {
        var calls = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                calls++
                jsonResponse(chain.request(), 401, """{"success":false,"message":"Unauthorized"}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getReservationsPage(
            filter = ReservationSearchFilter(guestName = "Maria Lopez"),
            propertyId = "500",
            pageNumber = 1,
            pageSize = 50
        )

        assertTrue(result.isFailure)
        // Only initial request + 1 forced Firebase token refresh retry (2 calls), no guest-param fallback retry
        assertEquals(2, calls)
    }

    @Test
    fun `getReservations omits includeGuestsDetails by default`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        var capturedIncludeGuestsDetails: String? = "unset"
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requestedUrls += req.url.toString()
                capturedIncludeGuestsDetails = req.url.queryParameter("includeGuestsDetails")
                jsonResponse(
                    req,
                    200,
                    """{"success":true,"data":[{"reservationID":"R-501","guestFirstName":"Maya","guestLastName":"Lin","guestEmail":"maya@example.com","status":"confirmed","startDate":"2026-11-20","endDate":"2026-11-22","roomTypeName":"King Suite","total":420.0,"paid":100.0}]}"""
                )
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.test/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getReservations(
            filter = ReservationSearchFilter(guestName = "Maya", status = "confirmed"),
            propertyId = "500"
        )
        assertTrue("Expected getReservations success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertNull("Expected includeGuestsDetails to be omitted by default", capturedIncludeGuestsDetails)
        assertEquals(1, requestedUrls.size)
        assertFalse(requestedUrls.single().contains("includeGuestsDetails"))
        val reservation = result.getOrThrow().single()
        assertEquals("R-501", reservation.reservationId)
        assertEquals("Maya Lin", reservation.guestName)
        assertEquals("King Suite", reservation.roomTypeName)
        assertEquals(320.0, reservation.balanceDue, 0.01)
    }

    @Test
    fun `getReservations sends includeGuestsDetails=true when explicitly requested`() = runBlocking {
        var capturedIncludeGuestsDetails: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedIncludeGuestsDetails = req.url.queryParameter("includeGuestsDetails")
                jsonResponse(req, 200, """{"success":true,"data":[]}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.test/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getReservations(
            filter = ReservationSearchFilter(status = "confirmed"),
            propertyId = "500",
            includeGuestsDetails = true
        )
        assertTrue("Expected getReservations success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals("true", capturedIncludeGuestsDetails)
    }

    @Test
    fun `getDailyDashboardSummary preserves getDashboard counts while populating in-house guests and omitting includeGuestsDetails`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"roomsOccupied":14,"totalRooms":20,"roomsAvailable":6,"percentageOccupied":70.0,"arrivals":3,"departures":2,"inHouse":14}}"""
                    )
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[]}"""
                    )
                    url.contains("getReservations") && url.contains("checkInFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-301","guestFirstName":"Liam","guestLastName":"Park","status":"confirmed","startDate":"2026-11-21","endDate":"2026-11-23"}]}"""
                    )
                    url.contains("getReservations") && url.contains("status=checked_in") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-302","guestFirstName":"Nora","guestLastName":"Vance","status":"checked_in","startDate":"2026-11-20","endDate":"2026-11-23"}]}"""
                    )
                    url.contains("getReservations") && url.contains("checkOutFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[]}"""
                    )
                    else -> jsonResponse(req, 404, """{"success":false,"message":"Unhandled $url"}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.test/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-21", propertyId = "500")
        assertTrue("Expected dashboard success, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(14, summary.occupiedRooms)
        assertEquals(14, summary.inHouseCount)
        assertEquals(20, summary.totalRooms)
        assertEquals(6, summary.availableRooms)
        assertEquals(70.0f, summary.occupancyPercent, 0.01f)
        assertEquals(3, summary.arrivalsCount)
        assertEquals(2, summary.departuresCount)
        assertEquals(1, summary.upcomingCheckIns.size)
        assertEquals(listOf("R-302"), summary.inHouseGuests.map { it.reservationId })
        assertTrue(
            "Expected status=checked_in query to populate in-house queue, urls=$requestedUrls",
            requestedUrls.any { it.contains("status=checked_in") }
        )
        assertFalse(
            "Expected getReservations calls to omit includeGuestsDetails, urls=$requestedUrls",
            requestedUrls.any { it.contains("includeGuestsDetails") }
        )
    }

    @Test
    fun `getDailyDashboardSummary runs checked_in fallback when getDashboard omits inHouse`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"roomsOccupied":10,"totalRooms":20,"roomsAvailable":10,"percentageOccupied":50.0,"arrivals":1,"departures":1}}"""
                    )
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[]}"""
                    )
                    url.contains("checkInFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[]}"""
                    )
                    url.contains("status=checked_in") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-401","guestFirstName":"Eva","guestLastName":"Ng","status":"checked_in","startDate":"2026-11-20","endDate":"2026-11-22"},{"reservationID":"R-402","guestFirstName":"Leo","guestLastName":"Wu","status":"checked_in","startDate":"2026-11-19","endDate":"2026-11-22"}]}"""
                    )
                    else -> jsonResponse(req, 404, """{"success":false,"message":"Unhandled $url"}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.test/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-21", propertyId = "500")
        assertTrue("Expected dashboard success, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(10, summary.occupiedRooms)
        assertEquals(2, summary.inHouseCount)
        assertTrue(
            "Expected status=checked_in fallback when dashboard omits inHouse, urls=$requestedUrls",
            requestedUrls.any { it.contains("status=checked_in") }
        )
    }

    @Test
    fun `getDailyDashboardSummary throws combined error without checked_in request when dashboard fails and arrivals fails terminally`() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                when {
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        404,
                        """{"success":false,"message":"Dashboard endpoint unavailable"}"""
                    )
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[]}"""
                    )
                    url.contains("checkInFrom=") -> jsonResponse(
                        req,
                        401,
                        """{"success":false,"message":"Token expired on reservations"}"""
                    )
                    else -> jsonResponse(req, 500, """{"success":false,"message":"Unexpected call $url"}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://proxy.beddesk.test/api/v1.3",
            authProvider = FakeProxyAuthProvider()
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-21", propertyId = "500")
        assertTrue("Expected failure when both getDashboard and arrivals fail", result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected dashboard failure detail, got: $msg", msg.contains("getDashboard"))
        assertTrue("Expected arrivals failure detail, got: $msg", msg.contains("arrivals:"))
        assertFalse(
            "Expected no status=checked_in call after terminal arrivals failure, urls=$requestedUrls",
            requestedUrls.any { it.contains("status=checked_in") }
        )
    }

    private fun directExecutorService() = object : AbstractExecutorService() {
        private var shutdown = false
        override fun shutdown() { shutdown = true }
        override fun shutdownNow(): MutableList<Runnable> { shutdown = true; return mutableListOf() }
        override fun isShutdown(): Boolean = shutdown
        override fun isTerminated(): Boolean = shutdown
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) { command.run() }
    }

    private fun rateLimitResponse(request: Request, retryAfter: String?): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(429)
            .message("Too Many Requests")
            .apply {
                if (retryAfter != null) header("Retry-After", retryAfter)
            }
            .body("""{"success":false,"message":"Rate limit exceeded"}""".toResponseBody("application/json".toMediaType()))
            .build()
    private fun jsonResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}
