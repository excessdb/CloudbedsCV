package com.example

import com.example.data.remote.CloudbedsApiClient
import com.example.data.remote.CloudbedsMcpClient
import com.example.data.remote.ProxyAuthProvider
import com.example.data.remote.ProxyAuthTokens
import com.example.data.repository.CloudbedsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class CloudbedsRepositoryTest {

    @Test
    fun `concurrent refreshConnectionStatus and getDailyDashboard for same property invoke getHotelDetails once`() = runBlocking {
        val hotelDetailsCalls = AtomicInteger(0)
        val firstRequestStarted = CountDownLatch(1)
        val releaseHotelDetails = CountDownLatch(1)

        val apiClient = createApiClient { req ->
            val url = req.url.toString()
            when {
                url.contains("getHotelDetails") -> {
                    hotelDetailsCalls.incrementAndGet()
                    firstRequestStarted.countDown()
                    releaseHotelDetails.await(5, TimeUnit.SECONDS)
                    jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"177810","propertyName":"Harbor Inn","propertyCurrency":"USD","propertyTimezone":"America/Los_Angeles"}}"""
                    )
                }
                url.contains("getDashboard") -> jsonResponse(
                    req,
                    200,
                    """{"success":true,"data":{"occupiedRooms":10,"totalRooms":20,"availableRooms":10,"percentageOccupied":50.0,"arrivalsToday":2,"departuresToday":1,"inHouseCount":10}}"""
                )
                else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
            }
        }
        val repository = CloudbedsRepository(
            apiClient = apiClient,
            mcpClient = createMcpClient()
        )
        repository.setOverridePropertyId("177810")

        val dashboardDeferred = async(Dispatchers.Default) {
            repository.getDailyDashboard("2026-11-17")
        }
        assertTrue("Expected getHotelDetails to start", firstRequestStarted.await(5, TimeUnit.SECONDS))

        val statusDeferred = async(Dispatchers.Default) {
            repository.refreshConnectionStatus()
        }

        // Give the second caller time to enter resolvePropertyDetails and join the in-flight Deferred.
        Thread.sleep(100)
        assertEquals(1, hotelDetailsCalls.get())

        releaseHotelDetails.countDown()

        val dashboardResult = withTimeout(5_000) { dashboardDeferred.await() }
        val status = withTimeout(5_000) { statusDeferred.await() }

        assertTrue("Expected dashboard success, got ${dashboardResult.exceptionOrNull()}", dashboardResult.isSuccess)
        assertEquals(1, hotelDetailsCalls.get())
        assertEquals("177810", status.property?.propertyId)
        assertEquals("Harbor Inn", status.property?.propertyName)
        assertEquals(status.property, repository.getCachedProperty())
    }

    @Test
    fun `property switch while old lookup is suspended starts new lookup immediately and ignores stale cache write`() = runBlocking {
        val propAStarted = CountDownLatch(1)
        val releasePropA = CountDownLatch(1)
        val propBCalls = AtomicInteger(0)

        val apiClient = createApiClient { req ->
            val url = req.url.toString()
            val propId = req.url.queryParameter("propertyID")
            when {
                url.contains("getHotelDetails") && propId == "1001" -> {
                    propAStarted.countDown()
                    releasePropA.await(5, TimeUnit.SECONDS)
                    jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"1001","propertyName":"Old Hotel","propertyCurrency":"USD"}}"""
                    )
                }
                url.contains("getHotelDetails") && propId == "2002" -> {
                    propBCalls.incrementAndGet()
                    jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"2002","propertyName":"New Hotel","propertyCurrency":"EUR"}}"""
                    )
                }
                else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
            }
        }
        val repository = CloudbedsRepository(
            apiClient = apiClient,
            mcpClient = createMcpClient()
        )
        repository.setOverridePropertyId("1001")

        val oldLookup = async(Dispatchers.Default) {
            repository.refreshConnectionStatus()
        }
        assertTrue("Expected property 1001 lookup to start", propAStarted.await(5, TimeUnit.SECONDS))

        // Switch property while 1001 is still suspended on network I/O.
        repository.setOverridePropertyId("2002")
        val newStatus = withTimeout(5_000) {
            repository.refreshConnectionStatus()
        }

        assertEquals(1, propBCalls.get())
        assertEquals("2002", newStatus.property?.propertyId)
        assertEquals("New Hotel", newStatus.property?.propertyName)
        assertEquals("2002", repository.getCachedProperty()?.propertyId)

        // Release stale 1001 lookup and verify it does not overwrite cachedProperty.
        releasePropA.countDown()
        val oldStatus = withTimeout(5_000) { oldLookup.await() }
        assertEquals("1001", oldStatus.property?.propertyId)
        assertEquals("2002", repository.getCachedProperty()?.propertyId)
        assertEquals("New Hotel", repository.getCachedProperty()?.propertyName)
    }

    @Test
    fun `error removes in-flight entry so subsequent lookup retries cleanly`() = runBlocking {
        val attempts = AtomicInteger(0)

        val apiClient = createApiClient { req ->
            val url = req.url.toString()
            if (url.contains("getHotelDetails")) {
                val attempt = attempts.incrementAndGet()
                if (attempt <= 2) {
                    // Fail both Bearer and x-api-key auth modes on the first getHotelDetails call.
                    jsonResponse(req, 401, """{"success":false,"message":"Temporary auth failure"}""")
                } else {
                    jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"3003","propertyName":"Recovered Inn","propertyCurrency":"USD"}}"""
                    )
                }
            } else {
                jsonResponse(req, 200, """{"success":true,"data":[]}""")
            }
        }
        val repository = CloudbedsRepository(
            apiClient = apiClient,
            mcpClient = createMcpClient()
        )
        repository.setOverridePropertyId("3003")

        val firstResult = repository.getPropertyDetails()
        assertTrue("Expected first lookup to fail", firstResult.isFailure)
        assertEquals(null, repository.getCachedProperty())

        val secondResult = repository.getPropertyDetails()
        assertTrue("Expected retry to succeed, got ${secondResult.exceptionOrNull()}", secondResult.isSuccess)
        assertEquals("3003", secondResult.getOrThrow().propertyId)
        assertEquals("Recovered Inn", secondResult.getOrThrow().propertyName)
        assertEquals("3003", repository.getCachedProperty()?.propertyId)
    }

    @Test
    fun `cancelling sole caller removes in-flight entry and allows next caller to retry`() = runBlocking {
        val callCount = AtomicInteger(0)
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)

        val apiClient = createApiClient { req ->
            val url = req.url.toString()
            if (url.contains("getHotelDetails")) {
                val callNum = callCount.incrementAndGet()
                if (callNum == 1) {
                    firstStarted.countDown()
                    releaseFirst.await(5, TimeUnit.SECONDS)
                }
                jsonResponse(
                    req,
                    200,
                    """{"success":true,"data":{"propertyID":"4004","propertyName":"Retry Lodge","propertyCurrency":"USD"}}"""
                )
            } else {
                jsonResponse(req, 200, """{"success":true,"data":[]}""")
            }
        }
        val repository = CloudbedsRepository(
            apiClient = apiClient,
            mcpClient = createMcpClient()
        )
        repository.setOverridePropertyId("4004")

        val cancelledJob = async(Dispatchers.Default) {
            repository.refreshConnectionStatus()
        }
        assertTrue("Expected first call to start", firstStarted.await(5, TimeUnit.SECONDS))

        cancelledJob.cancelAndJoin()

        // Next caller should start a fresh lookup immediately without waiting on the cancelled first call.
        val retryStatus = withTimeout(5_000) {
            repository.refreshConnectionStatus()
        }
        assertEquals(2, callCount.get())
        assertNotNull(retryStatus.property)
        assertEquals("4004", retryStatus.property?.propertyId)
        assertEquals("Retry Lodge", retryStatus.property?.propertyName)

        releaseFirst.countDown()
    }

    @Test
    fun `cancelling one of two concurrent callers does not cancel shared in-flight lookup`() = runBlocking {
        val callCount = AtomicInteger(0)
        val requestStarted = CountDownLatch(1)
        val releaseRequest = CountDownLatch(1)

        val apiClient = createApiClient { req ->
            val url = req.url.toString()
            when {
                url.contains("getHotelDetails") -> {
                    callCount.incrementAndGet()
                    requestStarted.countDown()
                    releaseRequest.await(5, TimeUnit.SECONDS)
                    jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"5005","propertyName":"Shared Suites","propertyCurrency":"USD"}}"""
                    )
                }
                url.contains("getDashboard") -> jsonResponse(
                    req,
                    200,
                    """{"success":true,"data":{"occupiedRooms":5,"totalRooms":10,"availableRooms":5,"percentageOccupied":50.0,"arrivalsToday":1,"departuresToday":1,"inHouseCount":5}}"""
                )
                else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
            }
        }
        val repository = CloudbedsRepository(
            apiClient = apiClient,
            mcpClient = createMcpClient()
        )
        repository.setOverridePropertyId("5005")

        val firstCaller = async(Dispatchers.Default) {
            repository.refreshConnectionStatus()
        }
        assertTrue("Expected request to start", requestStarted.await(5, TimeUnit.SECONDS))

        val secondCaller = async(Dispatchers.Default) {
            repository.getDailyDashboard("2026-11-17")
        }
        Thread.sleep(100)
        assertEquals(1, callCount.get())

        // Cancel only the first caller; the shared request should keep running for the second caller.
        firstCaller.cancelAndJoin()

        releaseRequest.countDown()

        val dashboardResult = withTimeout(5_000) { secondCaller.await() }
        assertTrue("Expected second caller to succeed, got ${dashboardResult.exceptionOrNull()}", dashboardResult.isSuccess)
        assertEquals(1, callCount.get())
        assertEquals("5005", repository.getCachedProperty()?.propertyId)
        assertEquals("Shared Suites", repository.getCachedProperty()?.propertyName)
    }

    @Test
    fun `forceRefresh starts fresh lookup without blocking callers for a different property`() = runBlocking {
        val propACalls = AtomicInteger(0)
        val forceRefreshStarted = CountDownLatch(1)
        val releaseForceRefresh = CountDownLatch(1)

        val apiClient = createApiClient { req ->
            val url = req.url.toString()
            val propId = req.url.queryParameter("propertyID")
            when {
                url.contains("getHotelDetails") && propId == "6001" -> {
                    val count = propACalls.incrementAndGet()
                    if (count == 2) {
                        forceRefreshStarted.countDown()
                        releaseForceRefresh.await(5, TimeUnit.SECONDS)
                    }
                    jsonResponse(
                        req,
                        200,
                        """{"success":true,"data":{"propertyID":"6001","propertyName":"Alpha v$count","propertyCurrency":"USD"}}"""
                    )
                }
                url.contains("getHotelDetails") && propId == "6002" -> jsonResponse(
                    req,
                    200,
                    """{"success":true,"data":{"propertyID":"6002","propertyName":"Beta Hotel","propertyCurrency":"USD"}}"""
                )
                else -> jsonResponse(req, 200, """{"success":true,"data":[]}""")
            }
        }
        val repository = CloudbedsRepository(
            apiClient = apiClient,
            mcpClient = createMcpClient()
        )
        repository.setOverridePropertyId("6001")

        // Warm cache for 6001.
        val initial = repository.refreshConnectionStatus()
        assertEquals("Alpha v1", initial.property?.propertyName)

        // Start a forceRefresh (getPropertyDetails) for 6001 that suspends.
        val forceRefreshJob = async(Dispatchers.Default) {
            repository.getPropertyDetails()
        }
        assertTrue("Expected forceRefresh to start", forceRefreshStarted.await(5, TimeUnit.SECONDS))

        // Switch to 6002 and verify it completes immediately without waiting on 6001's forceRefresh.
        repository.setOverridePropertyId("6002")
        val betaStatus = withTimeout(5_000) {
            repository.refreshConnectionStatus()
        }
        assertEquals("6002", betaStatus.property?.propertyId)
        assertEquals("Beta Hotel", betaStatus.property?.propertyName)

        releaseForceRefresh.countDown()
        val refreshedAlpha = withTimeout(5_000) { forceRefreshJob.await() }
        assertTrue(refreshedAlpha.isSuccess)
        assertEquals("Alpha v2", refreshedAlpha.getOrThrow().propertyName)
        // Stale forceRefresh for 6001 must not overwrite 6002 in cache.
        assertEquals("6002", repository.getCachedProperty()?.propertyId)
    }

    private fun createAuthProvider(): ProxyAuthProvider = object : ProxyAuthProvider {
        override fun isSignedIn(): Boolean = true

        override fun currentUserEmail(): String = "staff@harborinn.example"

        override suspend fun getAuthTokens(forceRefresh: Boolean): ProxyAuthTokens =
            ProxyAuthTokens(
                idToken = if (forceRefresh) "firebase_id_token_refreshed" else "firebase_id_token_initial",
                appCheckToken = if (forceRefresh) "app_check_token_refreshed" else "app_check_token_initial"
            )
    }

    private fun createApiClient(handler: (Request) -> Response): CloudbedsApiClient {
        val httpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
        return CloudbedsApiClient(
            httpClient = httpClient,
            baseUrl = "https://proxy.beddesk.example/api/v1.3",
            authProvider = createAuthProvider()
        )
    }

    private fun createMcpClient(): CloudbedsMcpClient {
        val httpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                jsonResponse(
                    chain.request(),
                    200,
                    """{"jsonrpc":"2.0","id":1,"result":{"tools":[]}}"""
                )
            })
            .build()
        return CloudbedsMcpClient(
            httpClient = httpClient,
            mcpEndpoint = "https://proxy.beddesk.example/mcp",
            authProvider = createAuthProvider()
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
