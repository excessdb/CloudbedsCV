package com.example

import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.BookingRoomMatcher
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.KeywordCommandRule
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomSubstitutionPolicy
import com.example.data.model.RoomTypeInfo
import com.example.data.remote.CloudbedsApiClient
import com.example.data.repository.CloudbedsRepository
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import kotlin.system.measureNanoTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerformanceBenchmarkTest {

    @Test
    fun `benchmark BookingRoomMatcher matchAndQuote with 200 rooms and 500 rate plans`() {
        val rooms = (1..200).map { idx ->
            RoomTypeInfo(
                roomTypeId = "RT-$idx",
                roomTypeName = when (idx % 3) {
                    0 -> "Deluxe King $idx"
                    1 -> "Double Queen Suite $idx"
                    else -> "Standard Twin $idx"
                },
                description = if (idx % 3 == 0) "1 King Bed" else "2 Queen Beds",
                maxGuests = if (idx % 3 == 0) 2 else 4,
                roomsAvailable = if (idx % 5 == 0) 0 else 3,
                defaultRate = 120.0 + (idx % 50) * 5.0
            )
        }
        val ratePlans = (1..500).map { idx ->
            val targetRoom = (idx % 200) + 1
            RatePlan(
                rateId = "RP-$idx",
                name = "Rate Plan $idx",
                publicName = "Public Rate $idx",
                roomTypeId = if (idx % 10 == 0) "" else "RT-$targetRoom",
                roomTypeName = if (idx % 10 == 0) "" else "Room $targetRoom",
                baseRate = 110.0 + (idx % 40) * 4.0,
                isDerived = idx % 2 == 0,
                isActive = idx % 7 != 0
            )
        }

        // Warmup
        repeat(5) {
            BookingRoomMatcher.matchAndQuote(
                roomTypes = rooms,
                ratePlans = ratePlans,
                adults = 2,
                checkInDate = "2026-11-23",
                checkOutDate = "2026-11-25",
                bedPreference = "2 beds",
                substitutionPolicy = RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED
            )
        }

        val iterations = 20
        var lastMatch: com.example.data.RoomQuoteMatch? = null
        val totalNanos = measureNanoTime {
            repeat(iterations) {
                lastMatch = BookingRoomMatcher.matchAndQuote(
                    roomTypes = rooms,
                    ratePlans = ratePlans,
                    adults = 2,
                    checkInDate = "2026-11-23",
                    checkOutDate = "2026-11-25",
                    bedPreference = "2 beds",
                    substitutionPolicy = RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED
                )
            }
        }
        assertNotNull(lastMatch)
        val totalMs = totalNanos / 1_000_000.0
        val avgMs = totalMs / iterations
        println("BENCHMARK_MATCHER: iterations=$iterations totalMs=${"%.2f".format(totalMs)} avgMs=${"%.2f".format(avgMs)}")
    }

    @Test
    fun `benchmark CloudbedsApiClient getRoomTypes with 500 HTML room payloads`() = runBlocking {
        val roomsJson = buildString {
            append("""{"success":true,"data":[""")
            for (i in 1..500) {
                if (i > 1) append(',')
                append(
                    """{"roomTypeID":"RT-$i","roomTypeName":"Suite $i","roomTypeDescription":"<div class=\"desc\"><p>Spacious   <b>King</b>   suite  with   <i>ocean</i>   view.</p><br/><span>Includes Wi-Fi   &amp;   breakfast.</span></div>","maxGuests":4,"roomsAvailable":3,"roomRate":219.50}"""
                )
            }
            append("]}")
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(roomsJson.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val apiClient = CloudbedsApiClient(
            httpClient = client,
            baseUrl = "https://api.cloudbeds.com/api/v1.3",
            apiKeyProvider = { "cbat_benchmark_token" }
        )

        // Warmup
        repeat(3) {
            val res = apiClient.getRoomTypes(propertyId = "177810")
            assertTrue(res.isSuccess)
        }

        val iterations = 15
        var parsedCount = 0
        val totalNanos = measureNanoTime {
            repeat(iterations) {
                val res = apiClient.getRoomTypes(propertyId = "177810")
                assertTrue(res.isSuccess)
                parsedCount = res.getOrThrow().size
            }
        }
        assertEquals(500, parsedCount)
        val totalMs = totalNanos / 1_000_000.0
        val avgMs = totalMs / iterations
        println("BENCHMARK_PARSER: iterations=$iterations totalMs=${"%.2f".format(totalMs)} avgMs=${"%.2f".format(avgMs)}")
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `benchmark PmsChatViewModel streaming 500 chunks over 500 existing messages`() {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val fakeRepo = BenchmarkCloudbedsRepository()
            val fakeAi = BenchmarkAiOrchestrator(chunkCount = 500)
            val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

            // Seed 500 existing messages using a fast keyword rule (250 user + 250 assistant = 500)
            viewModel.addKeywordRule("seed_ping", "seed_pong")
            repeat(250) {
                viewModel.sendUserMessage("seed_ping")
            }
            assertTrue("Expected at least 500 existing messages", viewModel.uiState.value.messages.size >= 500)

            // Warmup 1 streaming reply
            viewModel.sendUserMessage("warmup stream")

            val iterations = 5
            val totalNanos = measureNanoTime {
                repeat(iterations) {
                    viewModel.sendUserMessage("stream benchmark $it")
                }
            }
            val lastMessage = viewModel.uiState.value.messages.last()
            assertTrue(lastMessage.text.contains("chunk-500"))
            assertTrue(!lastMessage.isStreaming)
            val totalMs = totalNanos / 1_000_000.0
            val avgMs = totalMs / iterations
            println("BENCHMARK_STREAMING: iterations=$iterations totalMs=${"%.2f".format(totalMs)} avgMs=${"%.2f".format(avgMs)}")
        } finally {
            Dispatchers.resetMain()
        }
    }
}

private class BenchmarkAiOrchestrator(
    private val chunkCount: Int
) : BedDeskAiOrchestrator() {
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
            intent = PmsIntent.GENERAL_REPLY,
            assistantMessage = "Starting reply..."
        )
    )

    override fun streamConciseReply(prompt: String): Flow<String> = flow {
        val sb = StringBuilder()
        for (i in 1..chunkCount) {
            if (i > 1) sb.append(' ')
            sb.append("chunk-").append(i)
            emit(sb.toString())
        }
    }
}

private class BenchmarkCloudbedsRepository : CloudbedsRepository() {
    override fun isApiKeyConfigured(): Boolean = true
    override fun maskedApiKey(): String = "cbat_bench"
    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = true,
            maskedApiKey = "cbat_bench",
            property = PropertySummary("PROP-1", "Bench Hotel", "USD", "$", "America/Los_Angeles")
        )

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> =
        Result.success(
            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = 50f,
                occupiedRooms = 10,
                totalRooms = 20,
                availableRooms = 10,
                inHouseCount = 10,
                arrivalsCount = 0,
                departuresCount = 0,
                upcomingCheckIns = emptyList()
            )
        )
}
