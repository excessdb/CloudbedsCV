package com.example

import com.example.data.remote.CloudbedsApiClient
import com.example.data.remote.ProxyAuthException
import com.example.data.remote.ProxyAuthProvider
import com.example.data.remote.ProxyAuthTokens
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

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
        var refreshCalls: Int = 0
            private set

        override fun isSignedIn(): Boolean = signedIn

        override fun currentUserEmail(): String? = email

        override suspend fun getAuthTokens(forceRefresh: Boolean): ProxyAuthTokens {
            if (!signedIn) {
                throw ProxyAuthException(
                    message = "Staff sign-in required.",
                    reason = ProxyAuthException.Reason.NOT_SIGNED_IN
                )
            }
            if (forceRefresh) refreshCalls++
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
    fun `getDailyDashboardSummary targets proxy with Firebase auth headers, never emits X-API-KEY, and falls back to v1_2`() = runBlocking {
        val requestedUrls = mutableListOf<String>()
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
                    url.contains("/api/v1.3/getDashboard") -> jsonResponse(
                        req,
                        404,
                        """{"success":false,"message":"Endpoint not found on v1.3"}"""
                    )
                    url.contains("/api/v1.2/getDashboard") && url.contains("propertyID=31200") -> jsonResponse(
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
        assertTrue(requestedUrls.any { it.contains("https://proxy.beddesk.example/api/v1.2/getDashboard") && it.contains("propertyID=31200") })
    }

    @Test
    fun `HTTP 401 from proxy triggers automatic Firebase token refresh and retries once`() = runBlocking {
        val authProvider = FakeProxyAuthProvider()
        val seenAuthHeaders = mutableListOf<String>()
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
        assertTrue("Expected at least one forced refresh call", authProvider.refreshCalls >= 1)
        assertEquals("Bearer firebase_id_token_initial", seenAuthHeaders.first())
        assertEquals("Bearer firebase_id_token_refreshed", seenAuthHeaders[1])
    }

    @Test
    fun `persistent HTTP 401 stops early after one forced token refresh`() = runBlocking {
        var callCount = 0
        val authProvider = FakeProxyAuthProvider()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertNull(req.header("X-API-KEY"))
                assertNull(req.header("x-api-key"))
                callCount++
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
        assertEquals(1, authProvider.refreshCalls)
        assertEquals(2, callCount)
    }

    @Test
    fun `HTTP 403 property authorization failure surfaces clear terminal error without retrying`() = runBlocking {
        var callCount = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                callCount++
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
        assertEquals(1, callCount)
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
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertProxyHeadersAndNoApiKey(req, "firebase_id_token_initial", "app_check_token_initial")
                val url = req.url.toString()
                when {
                    url.contains("getDashboard") -> {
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

    private fun jsonResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}
