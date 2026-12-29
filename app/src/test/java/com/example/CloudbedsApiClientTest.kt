package com.example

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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis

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
    fun `warm getDailyDashboardSummary runs primary calls concurrently in one round-trip with zero checked_in calls`() = runBlocking {
        val totalCalls = AtomicInteger(0)
        val inFlight = AtomicInteger(0)
        val peakInFlight = AtomicInteger(0)
        val seenUrls = CopyOnWriteArrayList<String>()
        var simulateLatency = false

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                if (simulateLatency) {
                    totalCalls.incrementAndGet()
                    seenUrls += url
                    val current = inFlight.incrementAndGet()
                    peakInFlight.accumulateAndGet(current, ::maxOf)
                    try {
                        Thread.sleep(150L)
                    } finally {
                        inFlight.decrementAndGet()
                    }
                }
                when {
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"roomsOccupied":14,"totalRooms":20,"roomsAvailable":6,"percentageOccupied":70.0,"arrivals":2,"departures":3,"inHouse":14}}"""
                    )
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"99","rooms":[{"roomID":"1"},{"roomID":"2"}]}]}"""
                    )
                    url.contains("checkInFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"reservationID":"R-301","guestFirstName":"Maya","guestLastName":"Lin","status":"confirmed","startDate":"2026-11-24","endDate":"2026-11-26"}]}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_warm_benchmark_token" }
        )

        // Warm up auth and preferred host before measuring the warm dashboard sync
        val warmup = apiClient.getDailyDashboardSummary(todayDate = "2026-11-24", propertyId = "99")
        assertTrue("Expected warmup success, got ${warmup.exceptionOrNull()}", warmup.isSuccess)

        simulateLatency = true
        val elapsedMs = measureTimeMillis {
            val result = apiClient.getDailyDashboardSummary(todayDate = "2026-11-24", propertyId = "99")
            assertTrue("Expected warm dashboard success, got ${result.exceptionOrNull()}", result.isSuccess)
            val summary = result.getOrThrow()
            assertEquals(14, summary.occupiedRooms)
            assertEquals(20, summary.totalRooms)
            assertEquals(6, summary.availableRooms)
            assertEquals(70.0f, summary.occupancyPercent, 0.01f)
            assertEquals(2, summary.arrivalsCount)
            assertEquals(3, summary.departuresCount)
            assertEquals(14, summary.inHouseCount)
            assertEquals(1, summary.upcomingCheckIns.size)
            assertEquals("R-301", summary.upcomingCheckIns.first().reservationId)
        }

        println("BENCHMARK_WARM_DASHBOARD elapsedMs=$elapsedMs totalCalls=${totalCalls.get()} peakInFlight=${peakInFlight.get()} checkedInCalls=${seenUrls.count { it.contains("status=checked_in") }}")

        assertTrue(
            "Expected warm parallel dashboard load under 250ms, but took ${elapsedMs}ms (calls=${totalCalls.get()}, peakInFlight=${peakInFlight.get()})",
            elapsedMs < 250L
        )
        assertEquals("Expected 3 HTTP calls (getDashboard, getRooms, arrivals)", 3, totalCalls.get())
        assertTrue(
            "Expected zero status=checked_in calls on happy path, got: $seenUrls",
            seenUrls.none { it.contains("status=checked_in") }
        )
        assertTrue(
            "Expected concurrent in-flight requests (peakInFlight > 1), got ${peakInFlight.get()}",
            peakInFlight.get() > 1
        )
    }

    @Test
    fun `getDailyDashboardSummary runs checked_in and departures fallbacks concurrently when getDashboard returns 403 or omits fields`() = runBlocking {
        val fallbackInFlight = AtomicInteger(0)
        val fallbackPeakInFlight = AtomicInteger(0)
        val seenUrls = CopyOnWriteArrayList<String>()
        var dashboardMode = "403"

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                seenUrls += url
                val isFallbackCall = url.contains("status=checked_in") || url.contains("checkOutFrom=")
                if (isFallbackCall) {
                    val current = fallbackInFlight.incrementAndGet()
                    fallbackPeakInFlight.accumulateAndGet(current, ::maxOf)
                    try {
                        Thread.sleep(150L)
                    } finally {
                        fallbackInFlight.decrementAndGet()
                    }
                }
                when {
                    url.contains("getDashboard") -> if (dashboardMode == "403") {
                        jsonResponse(req, 403, """{"success":false,"message":"Insufficient scope for getDashboard"}""")
                    } else {
                        // Omits occupancy, in-house, and departure fields
                        jsonResponse(req, 200, """{"success":true,"data":{"totalRooms":5,"arrivals":2}}""")
                    }
                    url.contains("getRooms") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"88","rooms":[{"roomID":"1"},{"roomID":"2"},{"roomID":"3"},{"roomID":"4"},{"roomID":"5"}]}]}"""
                    )
                    url.contains("checkInFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[
                            {"reservationID":"R-12","guestFirstName":"Zara","guestLastName":"Wu","status":"checked_in","startDate":"2026-11-24","endDate":"2026-11-26"},
                            {"reservationID":"R-11","guestFirstName":"Liam","guestLastName":"Ng","status":"confirmed","startDate":"2026-11-24","endDate":"2026-11-25"}
                        ]}"""
                    )
                    url.contains("status=checked_in") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[
                            {"reservationID":"R-01","guestFirstName":"Noah","guestLastName":"Kim","status":"checked_in","startDate":"2026-11-22","endDate":"2026-11-25"},
                            {"reservationID":"R-02","guestFirstName":"Zoe","guestLastName":"Ray","status":"checked_in","startDate":"2026-11-23","endDate":"2026-11-26"},
                            {"reservationID":"R-03","guestFirstName":"Eli","guestLastName":"Fox","status":"checked_in","startDate":"2026-11-23","endDate":"2026-11-24"}
                        ]}"""
                    )
                    url.contains("checkOutFrom=") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[
                            {"reservationID":"R-03","guestFirstName":"Eli","guestLastName":"Fox","status":"checked_in","startDate":"2026-11-23","endDate":"2026-11-24"},
                            {"reservationID":"R-04","guestFirstName":"Ana","guestLastName":"Sol","status":"canceled","startDate":"2026-11-22","endDate":"2026-11-24"}
                        ]}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_fallback_test_token" }
        )

        // Case 1: /getDashboard returns HTTP 403
        val forbiddenResult = apiClient.getDailyDashboardSummary(todayDate = "2026-11-24", propertyId = "88")
        assertTrue("Expected 403 fallback success, got ${forbiddenResult.exceptionOrNull()}", forbiddenResult.isSuccess)
        val summary403 = forbiddenResult.getOrThrow()
        assertEquals(3, summary403.occupiedRooms)
        assertEquals(5, summary403.totalRooms)
        assertEquals(2, summary403.availableRooms)
        assertEquals(60.0f, summary403.occupancyPercent, 0.01f)
        assertEquals(2, summary403.arrivalsCount)
        assertEquals(1, summary403.departuresCount)
        assertEquals(3, summary403.inHouseCount)
        assertEquals(listOf("R-11", "R-12"), summary403.upcomingCheckIns.map { it.reservationId })
        assertTrue("Expected checked_in fallback call", seenUrls.any { it.contains("status=checked_in") })
        assertTrue("Expected departures fallback call", seenUrls.any { it.contains("checkOutFrom=") })
        assertTrue(
            "Expected checked_in and departures fallbacks to overlap in flight (peak > 1), got ${fallbackPeakInFlight.get()}",
            fallbackPeakInFlight.get() > 1
        )

        // Case 2: /getDashboard succeeds (200) but omits occupancy, in-house, and departure fields
        seenUrls.clear()
        fallbackPeakInFlight.set(0)
        dashboardMode = "partial"

        val partialResult = apiClient.getDailyDashboardSummary(todayDate = "2026-11-24", propertyId = "88")
        assertTrue("Expected partial dashboard fallback success, got ${partialResult.exceptionOrNull()}", partialResult.isSuccess)
        val summaryPartial = partialResult.getOrThrow()
        assertEquals(3, summaryPartial.occupiedRooms)
        assertEquals(5, summaryPartial.totalRooms)
        assertEquals(2, summaryPartial.availableRooms)
        assertEquals(60.0f, summaryPartial.occupancyPercent, 0.01f)
        assertEquals(2, summaryPartial.arrivalsCount)
        assertEquals(1, summaryPartial.departuresCount)
        assertEquals(3, summaryPartial.inHouseCount)
        assertTrue(
            "Expected concurrent fallbacks on partial dashboard payload (peak > 1), got ${fallbackPeakInFlight.get()}",
            fallbackPeakInFlight.get() > 1
        )
    }

    @Test
    fun `CloudbedsRepository getDailyDashboard skips getHotelDetails when manualPropertyId is set and resolves when blank`() = runBlocking {
        val seenUrls = CopyOnWriteArrayList<String>()
        var failAll = false

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                seenUrls += url
                if (failAll) {
                    return@Interceptor when {
                        url.contains("getHotels") -> jsonResponse(req, 500, """{"success":false,"message":"Property directory unavailable"}""")
                        url.contains("getHotelDetails") -> jsonResponse(req, 500, """{"success":false,"message":"Property details unavailable"}""")
                        else -> jsonResponse(req, 500, """{"success":false,"message":"Dashboard backend down"}""")
                    }
                }
                when {
                    url.contains("getHotels") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":[{"propertyID":"54321","propertyName":"Ocean View","propertyCurrency":"USD","propertyTimezone":"America/Los_Angeles"}]}"""
                    )
                    url.contains("getHotelDetails") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"54321","propertyName":"Ocean View","propertyCurrency":"USD","propertyTimezone":"America/Los_Angeles"}}"""
                    )
                    url.contains("getDashboard") -> jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"roomsOccupied":8,"totalRooms":10,"roomsAvailable":2,"percentageOccupied":80.0,"arrivals":1,"departures":1,"inHouse":8}}"""
                    )
                    else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
                }
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_repo_test_token" }
        )
        val repository = CloudbedsRepository(apiClient = apiClient)

        // 1. With manualPropertyId set, getDailyDashboard must skip resolvePropertyDetails (no getHotels / getHotelDetails)
        repository.setOverridePropertyId("177810")
        val explicitResult = repository.getDailyDashboard("2026-11-24")
        assertTrue("Expected success with manualPropertyId, got ${explicitResult.exceptionOrNull()}", explicitResult.isSuccess)
        assertFalse(
            "Expected no getHotelDetails call when manualPropertyId is set, got: $seenUrls",
            seenUrls.any { it.contains("getHotelDetails") || it.contains("getHotels") }
        )
        assertTrue(
            "Expected getDashboard called with manualPropertyId=177810, got: $seenUrls",
            seenUrls.any { it.contains("getDashboard") && it.contains("propertyID=177810") }
        )

        // 2. With manualPropertyId blank, getDailyDashboard must resolve property details first
        seenUrls.clear()
        repository.setOverridePropertyId("")
        val resolvedResult = repository.getDailyDashboard("2026-11-24")
        assertTrue("Expected success when resolving propertyId, got ${resolvedResult.exceptionOrNull()}", resolvedResult.isSuccess)
        assertTrue(
            "Expected property resolution call when manualPropertyId is blank, got: $seenUrls",
            seenUrls.any { it.contains("getHotels") || it.contains("getHotelDetails") }
        )
        assertTrue(
            "Expected getDashboard called with resolved propertyID=54321, got: $seenUrls",
            seenUrls.any { it.contains("getDashboard") && it.contains("propertyID=54321") }
        )

        // 3. When manualPropertyId is blank and both property lookup and dashboard sync fail, preserve combined error message
        val failingRepo = CloudbedsRepository(apiClient = apiClient)
        failingRepo.setOverridePropertyId("")
        failAll = true
        val failedResult = failingRepo.getDailyDashboard("2026-11-24")
        assertTrue("Expected failure when both property lookup and dashboard sync fail", failedResult.isFailure)
        val combinedMsg = failedResult.exceptionOrNull()?.message.orEmpty()
        assertTrue(
            "Expected combined dashboard + property error message, got: $combinedMsg",
            combinedMsg.contains("Dashboard backend down") && combinedMsg.contains("property:")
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

    private fun htmlResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(body.toResponseBody("text/html".toMediaType()))
            .build()
}
