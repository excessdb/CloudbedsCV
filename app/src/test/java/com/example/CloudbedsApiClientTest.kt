package com.example

import com.example.data.model.ReservationSearchFilter
import com.example.data.remote.CloudbedsApiClient
import com.example.data.repository.CloudbedsRepository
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CloudbedsApiClientTest {

    @Test
    fun `getDailyDashboardSummary resolves propertyID via getHotels, falls back to v1_2 getDashboard, and tolerates empty reservations`() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_test_key_123456" }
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
        assertTrue(requestedUrls.any { it.contains("/api/v1.2/getDashboard") && it.contains("propertyID=31200") })
    }

    @Test
    fun `getDailyDashboardSummary retries with Bearer token on 401 and computes occupancy when getDashboard is unavailable`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val auth = req.header("Authorization")
                if (auth != "Bearer cbat_oauth_token") {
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_oauth_token" }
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "bad_key" }
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "99")
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected getDashboard HTTP 401 detail, got: $msg", msg.contains("getDashboard") && msg.contains("401"))
    }

    @Test
    fun `getDailyDashboardSummary falls back to hotels_cloudbeds_com and retries getReservations without includeGuestsDetails`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.startsWith("https://api.cloudbeds.com") -> jsonResponse(
                        req,
                        404,
                        """{"success":false,"message":"Not found on api host"}"""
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
                    url.contains("getReservations") && url.contains("includeGuestsDetails=true") -> jsonResponse(
                        req,
                        400,
                        """{"success":false,"message":"Invalid parameter includeGuestsDetails"}"""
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
            apiKeyProvider = { "cbat_valid_test_token" }
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-18", propertyId = null)
        assertTrue("Expected success via hotels.cloudbeds.com fallback, got ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(2, summary.totalRooms)
        assertEquals(1, summary.arrivalsCount)
        assertEquals("R-200", summary.upcomingCheckIns.first().reservationId)
    }

    @Test
    fun `getDailyDashboardSummary stops early on 401 without hammering all fallback hosts`() = runBlocking {
        var callCount = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                callCount++
                jsonResponse(chain.request(), 401, """{"success":false,"message":"Invalid API token"}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_bad_token_value" }
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-19", propertyId = "99")
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected HTTP 401 message, got $msg", msg.contains("401") && msg.contains("Invalid API token"))
        // Should try Bearer then x-api-key once on getDashboard and immediately abort further endpoints
        assertEquals(2, callCount)
    }

    @Test
    fun `getDailyDashboardSummary handles HTTP 429 Retry-After and non-JSON HTML responses cleanly`() = runBlocking {
        var dashboardHits = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.startsWith("https://api.cloudbeds.com") && url.contains("getDashboard") -> {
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
                    url.startsWith("https://hotels.cloudbeds.com") -> htmlResponse(req, 200, "<html><body>Login</body></html>")
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            apiKeyProvider = { "\"Bearer cbat_wrapped_token\"" }
        )

        assertEquals("cbat_wrapped_token", CloudbedsApiClient.sanitizeApiKey("\"Bearer cbat_wrapped_token\""))
        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-19", propertyId = "55")
        assertTrue("Expected 429 retry recovery success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(50.0f, result.getOrThrow().occupancyPercent, 0.01f)
    }

    @Test
    fun `HTTP 200 access_token property rejection retries x-api-key once and stops cleanly with guidance`() = runBlocking {
        var callCount = 0
        val seenHeaders = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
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
            apiKeyProvider = { "cbat_no_property_access" }
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-20", propertyId = null)
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected property access message, got: $msg", msg.contains("does not have access to provided (or any) properties"))
        assertTrue("Expected actionable guidance, got: $msg", msg.contains("API Credentials"))
        // Should try Bearer then x-api-key once on getHotels and immediately abort
        assertEquals(listOf("Bearer", "x-api-key"), seenHeaders)
        assertEquals(2, callCount)
    }

    @Test
    fun `HTTP 200 access_token rejection on Bearer succeeds when x-api-key works`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                if (req.header("x-api-key") != "cbat_key_header_only") {
                    return@Interceptor jsonResponse(
                        req,
                        200,
                        """{"success":false,"message":"User associated with access_token does not have access to provided (or any) properties"}"""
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
            apiKeyProvider = { "cbat_key_header_only" }
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-20", propertyId = null)
        assertTrue("Expected x-api-key fallback success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(60.0f, result.getOrThrow().occupancyPercent, 0.01f)
    }

    @Test
    fun `getRatePlans defaults startDate and endDate to today through tomorrow and parses nested detailed rates`() = runBlocking {
        var capturedStart: String? = null
        var capturedEnd: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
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
            apiKeyProvider = { "cbat_valid_rates_token" }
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
                capturedStart = req.url.queryParameter("startDate")
                capturedEnd = req.url.queryParameter("endDate")
                jsonResponse(req, 200, """{"success":true,"data":[]}""")
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            apiKeyProvider = { "cbat_valid_rates_token" }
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
        val dashboardUrls = mutableListOf<String>()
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_limited_scope_token" }
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "99")
        assertTrue("Expected fallback dashboard success on 403, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(1, result.getOrThrow().occupiedRooms)
        assertEquals(2, result.getOrThrow().totalRooms)
        // Only the primary host should be attempted for getDashboard (Bearer + x-api-key fallback, no alternate hosts)
        assertTrue(
            "Expected getDashboard to stop host fallback on 403, got urls: $dashboardUrls",
            dashboardUrls.isNotEmpty() && dashboardUrls.all { it.startsWith("https://api.cloudbeds.com/api/v1.3/") }
        )
    }

    @Test
    fun `getDailyDashboardSummary aborts immediately on persistent HTTP 429 without running fallback queries`() = runBlocking {
        val requestedEndpoints = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requestedEndpoints += req.url.encodedPath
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_rate_limited_token" }
        )

        val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-17", propertyId = "99")
        assertTrue("Expected failure on persistent 429", result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected HTTP 429 message, got: $msg", msg.contains("429") && msg.contains("Rate limit exceeded"))
        // Should only hit getDashboard (initial + 1 rate-limit retry) and never cascade to getRooms or getReservations
        assertTrue(
            "Expected no fallback endpoints after 429, got: $requestedEndpoints",
            requestedEndpoints.isNotEmpty() && requestedEndpoints.all { it.endsWith("/getDashboard") }
        )
        assertEquals(2, requestedEndpoints.size)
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_valid_test_token" }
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_valid_test_token" }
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_valid_rates_token" }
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_valid_test_token" }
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

        val calls = mutableListOf<RecordedCall>()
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_measure_token" }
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_test_key_123456" }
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_test_key_123456" }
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
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_test_key_123456" }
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
            apiKeyProvider = { "cbat_valid_search_token" }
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
        val seenUrls = mutableListOf<String>()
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
            apiKeyProvider = { "cbat_valid_fallback_token" }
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
            apiKeyProvider = { "cbat_bad_token" }
        )

        val result = apiClient.getReservationsPage(
            filter = ReservationSearchFilter(guestName = "Maria Lopez"),
            propertyId = "500",
            pageNumber = 1,
            pageSize = 50
        )

        assertTrue(result.isFailure)
        // Only Bearer + x-api-key auth fallback (2 calls), no guest-param fallback retry
        assertEquals(2, calls)
    }

    private fun jsonResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun htmlResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(body.toResponseBody("text/html".toMediaType()))
            .build()
}
