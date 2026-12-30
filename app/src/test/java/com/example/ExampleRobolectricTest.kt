package com.example

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.McpToolInfo
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.repository.CloudbedsRepository
import com.example.ui.screens.PmsChatScreen
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import com.example.viewmodel.StreamingReplyState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app_name string resource matches BedDesk`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("BedDesk", context.getString(R.string.app_name))
    }

    @Test
    fun `dashboard renders live occupancy and upcoming check-ins and supports check-in action`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("operations_summary_dashboard").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("occupancy_ring_gauge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("75%").assertIsDisplayed()
        composeTestRule.onNodeWithText("15/20").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-101").performScrollTo().assertIsDisplayed()

        // Tap Check In directly from the dashboard row
        composeTestRule.onNodeWithTag("dashboard_checkin_btn_RES-101").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(ReservationStatus.CHECKED_IN, fakeRepo.reservations.first { it.reservationId == "RES-101" }.status)
        composeTestRule.onNodeWithText("Checked in reservation #RES-101 (Maria Lopez).").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `search reservations filter sheet returns matching reservation card`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_search_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_guest_name_input").performTextInput("Lopez")
        composeTestRule.onNodeWithTag("execute_search_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservations_list_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("reservation_card_RES-101").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `search reservations action sheet dismisses cleanly on back press`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_search_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_guest_name_input").assertIsDisplayed()

        val sheetDialog = ShadowDialog.getLatestDialog() as ComponentDialog
        composeTestRule.runOnUiThread {
            sheetDialog.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_guest_name_input").assertDoesNotExist()
        assertNull(viewModel.uiState.value.activeSheet)
    }

    @Test
    fun `rate plans list renders details and selects active rate plan`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_rate_plans_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rate_plans_list_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("rate_plan_card_RP-BAR").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("select_rate_plan_button_RP-BAR").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Rate Plan: Best Available Rate").assertIsDisplayed()
    }

    @Test
    fun `guided new reservation workflow gathers info and creates reservation`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("quick_new_booking_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("guided_booking_card").performScrollTo().assertIsDisplayed()

        // Complete guest/dates in draft and select room type + rate plan via chips
        viewModel.updateBookingDraft(
            BookingDraft(
                guestFirstName = "Devon",
                guestLastName = "Brooks",
                guestEmail = "devon@example.com",
                checkInDate = "2026-11-22",
                checkOutDate = "2026-11-25"
            )
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("room_type_chip_RT-KING").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("booking_rate_chip_RP-BAR").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("confirm_create_booking_button").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("confirm_create_booking_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-999").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `chat natural language prompt triggers ai planner and cloudbeds search`() {
        val fakeRepo = FakeCloudbedsRepository()
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.SEARCH_RESERVATIONS,
                assistantMessage = "Searching for Maria Lopez.",
                guestNameQuery = "Lopez"
            )
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Find reservation for Lopez")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-101").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `conversational booking quotes higher-priced 2-bed room when 1-bed is unavailable and books via chat reply`() {
        val fakeRepo = FakeCloudbedsRepository(
            customRoomTypes = listOf(
                RoomTypeInfo(
                    roomTypeId = "RT-KING",
                    roomTypeName = "Deluxe King",
                    description = "1 King Bed",
                    maxGuests = 2,
                    roomsAvailable = 0,
                    defaultRate = 189.0
                ),
                RoomTypeInfo(
                    roomTypeId = "RT-TWIN",
                    roomTypeName = "Standard Twin",
                    description = "2 Twin Beds",
                    maxGuests = 2,
                    roomsAvailable = 4,
                    defaultRate = 199.0
                ),
                RoomTypeInfo(
                    roomTypeId = "RT-DQ",
                    roomTypeName = "Double Queen Suite",
                    description = "2 Queen Beds",
                    maxGuests = 4,
                    roomsAvailable = 2,
                    defaultRate = 259.0
                )
            )
        )
        val fakeAi = FakeAiOrchestrator(
            planQueue = ArrayDeque(
                listOf(
                    BedDeskActionPlan(
                        intent = PmsIntent.CREATE_RESERVATION_GUIDE,
                        assistantMessage = "Checking availability for 2 guests in 1 bed.",
                        draftAdults = 2,
                        draftNights = 2,
                        draftBedPreference = "1 bed",
                        draftCheckInDate = "2026-11-23",
                        draftCheckOutDate = "2026-11-25"
                    ),
                    BedDeskActionPlan(
                        intent = PmsIntent.SUBMIT_NEW_RESERVATION,
                        assistantMessage = "Booking Double Queen Suite for Alex Rivera.",
                        draftFirstName = "Alex",
                        draftLastName = "Rivera",
                        draftEmail = "alex@example.com",
                        readyToCreateBooking = true
                    )
                )
            )
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field")
            .performTextInput("book a room for 2 people in one bed for tomorrow for 2 nights")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // Verifies substitution alert and higher-priced 2-bed quote ($259 x 2 = $518.00)
        composeTestRule.onNodeWithTag("booking_substitution_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("booking_quote_summary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("$518.00").performScrollTo().assertIsDisplayed()

        // Complete booking purely in natural language without opening any form
        composeTestRule.onNodeWithTag("chat_input_field")
            .performTextInput("Alex Rivera, alex@example.com — sounds good, book it")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-999").performScrollTo().assertIsDisplayed()
        val created = fakeRepo.reservations.first { it.reservationId == "RES-999" }
        assertEquals("Double Queen Suite", created.roomTypeName)
        assertEquals("2026-11-23", created.checkInDate)
        assertEquals("2026-11-25", created.checkOutDate)
    }

    @Test
    fun `admin settings sheet adds custom keyword rule that triggers instantly in chat`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("topbar_admin_settings_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_keyword_trigger_input").performScrollTo().performTextInput("late checkout")
        composeTestRule.onNodeWithTag("admin_keyword_reply_input").performScrollTo().performTextInput("Late checkout until 1 PM is $40.")
        composeTestRule.onNodeWithTag("admin_add_keyword_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("admin_settings_done_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Can I get a late checkout?")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Late checkout until 1 PM is $40.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `processing indicator auto-scrolls chat list to last item`() {
        val fakeRepo = FakeCloudbedsRepository()
        val planGate = CompletableDeferred<Unit>()
        val fakeAi = FakeAiOrchestrator(
            planGate = planGate,
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "All set."
            )
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Initial welcome view with one message stays at the top
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertIsDisplayed()

        // Send a multi-line prompt while the AI planner is suspended so processing_indicator mounts below the fold
        val prompt = (1..12).joinToString("\n") { "Check room status item $it for today's shift." }
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput(prompt)
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // processing_indicator should be scrolled into view automatically without performScrollTo()
        composeTestRule.onNodeWithTag("processing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertDoesNotExist()

        planGate.complete(Unit)
        composeTestRule.waitForIdle()
    }

    @Test
    fun `streaming reply updates auto-scroll to bottom and respect manual scroll away`() {
        val fakeRepo = FakeCloudbedsRepository()
        val streamChunks = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Starting live summary..."
            ),
            customStreamFlow = streamChunks.take(3)
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Give me a detailed shift briefing")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // Emit growing multi-line streaming delta chunks without changing messages.size
        val delta1 = (1..10).joinToString("\n") { "Briefing line $it: Room 10$it ready for arrival." }
        streamChunks.tryEmit(delta1)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()

        val delta2 = "\n" + (11..20).joinToString("\n") { "Briefing line $it: VIP amenity scheduled." }
        streamChunks.tryEmit(delta2)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()

        // The list should stay scrolled to the bottom item (processing_indicator) automatically
        composeTestRule.onNodeWithTag("processing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertDoesNotExist()

        // Scroll away to the top of the list and emit another streaming delta chunk
        composeTestRule.onNodeWithTag("chat_message_list").performScrollToIndex(0)
        composeTestRule.waitForIdle()

        val delta3 = "\nFinal shift note: Night audit begins at 11 PM."
        streamChunks.tryEmit(delta3)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()

        // Auto-scroll should skip while scrolled away, keeping the top hero banner visible
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertIsDisplayed()
    }

    @Test
    fun `general reply coalesces rapid delta chunks without per-chunk uiState list copies and commits final text`() {
        val fakeRepo = FakeCloudbedsRepository()
        val deltas = listOf("Occupancy ", "is ", "75% ", "with ", "5 rooms available.")
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Checking occupancy…"
            ),
            streamDeltas = deltas
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        val messageListUpdates = mutableListOf<List<String>>()
        val collectorJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            var lastMessagesRef: Any? = null
            viewModel.uiState.collect { state ->
                if (state.messages !== lastMessagesRef) {
                    lastMessagesRef = state.messages
                    messageListUpdates.add(state.messages.map { "${it.text}|${it.isStreaming}" })
                }
            }
        }
        messageListUpdates.clear()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("What is our occupancy today?")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()
        collectorJob.cancel()

        val finalMessage = viewModel.uiState.value.messages.last()
        assertEquals("Occupancy is 75% with 5 rooms available.", finalMessage.text)
        assertFalse(finalMessage.isStreaming)
        assertEquals(StreamingReplyState(), viewModel.streamingReplyState.value)

        // Expected message list mutations: user message, assistant placeholder (isStreaming=true), final commit (isStreaming=false)
        assertEquals(3, messageListUpdates.size)
        composeTestRule.onNodeWithText("Occupancy is 75% with 5 rooms available.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `general reply throttles live updates in streamingReplyState and renders live text before final commit`() {
        val fakeRepo = FakeCloudbedsRepository()
        val deltaChannel = Channel<String>(Channel.UNLIMITED)
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Drafting reply…"
            ),
            streamFlowProvider = { deltaChannel.consumeAsFlow() }
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Summarize arrivals")
        composeTestRule.onNodeWithTag("send_message_button").performClick()

        // Wait until placeholder message is inserted and streaming starts
        composeTestRule.waitUntil(timeoutMillis = 3_000) {
            viewModel.streamingReplyState.value.messageId != null
        }
        val activeMsgId = viewModel.streamingReplyState.value.messageId
        assertNotNull(activeMsgId)

        // Emit rapid delta chunks; they should coalesce and stay buffered until the 50ms flush window elapses
        deltaChannel.trySend("Two arrivals ")
        deltaChannel.trySend("scheduled today.")
        ShadowLooper.idleMainLooper()
        assertEquals("Drafting reply…", viewModel.streamingReplyState.value.text)

        // Advance Robolectric main looper by 50ms to trigger the throttled flush
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()

        assertEquals("Two arrivals scheduled today.", viewModel.streamingReplyState.value.text)
        assertEquals(activeMsgId, viewModel.streamingReplyState.value.messageId)
        assertTrue(viewModel.uiState.value.messages.last().isStreaming)
        // uiState message text still holds placeholder until final commit
        assertEquals("Drafting reply…", viewModel.uiState.value.messages.last().text)
        // PmsChatScreen binds live streaming text from streamingReplyState
        composeTestRule.onNodeWithText("Two arrivals scheduled today.")
            .performScrollTo()
            .assertIsDisplayed()

        // Send a trailing delta and close immediately (< 50ms) to verify trailing flush on completion
        deltaChannel.trySend(" All rooms ready.")
        deltaChannel.close()
        ShadowLooper.idleMainLooper()
        composeTestRule.waitForIdle()

        val committed = viewModel.uiState.value.messages.last()
        assertEquals("Two arrivals scheduled today. All rooms ready.", committed.text)
        assertFalse(committed.isStreaming)
        assertNull(viewModel.streamingReplyState.value.messageId)
        composeTestRule.onNodeWithText("Two arrivals scheduled today. All rooms ready.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `general reply stream error after partial chunks commits accumulated text and clears streaming state`() {
        val fakeRepo = FakeCloudbedsRepository()
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Initial fallback."
            ),
            streamFlowProvider = {
                flow {
                    emit("Partial ")
                    emit("response")
                    throw RuntimeException("Stream interrupted")
                }
            }
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Check house status")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        val finalMessage = viewModel.uiState.value.messages.last()
        assertEquals("Partial response", finalMessage.text)
        assertFalse(finalMessage.isStreaming)
        assertEquals(StreamingReplyState(), viewModel.streamingReplyState.value)
    }

    @Test
    fun `general reply stream error before any chunks preserves assistantMessage and clears streaming state`() {
        val fakeRepo = FakeCloudbedsRepository()
        val fakeAi = FakeAiOrchestrator(
            nextPlan = BedDeskActionPlan(
                intent = PmsIntent.GENERAL_REPLY,
                assistantMessage = "Fallback assistant reply."
            ),
            streamFlowProvider = {
                flow {
                    throw RuntimeException("Timeout before first token")
                }
            }
        )
        val viewModel = PmsChatViewModel(fakeRepo, fakeAi)

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Check house status")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        val finalMessage = viewModel.uiState.value.messages.last()
        assertEquals("Fallback assistant reply.", finalMessage.text)
        assertFalse(finalMessage.isStreaming)
        assertEquals(StreamingReplyState(), viewModel.streamingReplyState.value)
    }

    @Test
    fun `reservations card shows loaded and total counts, loads page 2 in place, and warns on partial fallback scan`() {
        val page1 = ReservationSearchPage(
            reservations = listOf(
                ReservationSummary(
                    reservationId = "RES-201",
                    guestName = "Clara Oswald",
                    status = ReservationStatus.CONFIRMED,
                    checkInDate = "2026-12-01",
                    checkOutDate = "2026-12-03"
                )
            ),
            pageNumber = 1,
            pageSize = 1,
            pageCount = 1,
            totalCount = 2,
            isLocalFilterFallback = false
        )
        val page2 = ReservationSearchPage(
            reservations = listOf(
                ReservationSummary(
                    reservationId = "RES-202",
                    guestName = "River Song",
                    status = ReservationStatus.CONFIRMED,
                    checkInDate = "2026-12-02",
                    checkOutDate = "2026-12-04"
                )
            ),
            pageNumber = 2,
            pageSize = 1,
            pageCount = 1,
            totalCount = 2,
            isLocalFilterFallback = false
        )
        val fallbackEmptyPage = ReservationSearchPage(
            reservations = emptyList(),
            pageNumber = 1,
            pageSize = 50,
            pageCount = 50,
            totalCount = 150,
            isLocalFilterFallback = true
        )

        val fakeRepo = FakeCloudbedsRepository(
            customSearchPageHandler = { filter, pageNumber, _ ->
                if (filter.guestName == "MissingGuest") {
                    Result.success(fallbackEmptyPage)
                } else {
                    Result.success(if (pageNumber == 1) page1 else page2)
                }
            }
        )
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())

        composeTestRule.setContent {
            BedDeskTheme {
                PmsChatScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // 1. Broad paginated search
        viewModel.searchReservations(ReservationSearchFilter(status = "confirmed"))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("RESERVATION RESULTS (1 OF 2)").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("reservation_card_RES-201").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("load_more_reservations_button").performScrollTo().assertIsEnabled()

        // Tap Load More to append page 2 in place
        composeTestRule.onNodeWithTag("load_more_reservations_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-202").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("RESERVATION RESULTS (2)").performScrollTo().assertIsDisplayed()

        // 2. Fallback zero-match partial scan shows warning + Load More
        viewModel.searchReservations(ReservationSearchFilter(guestName = "MissingGuest"))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservations_partial_scan_warning").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("load_more_reservations_button").performScrollTo().assertIsEnabled()
    }
}

private class FakeAiOrchestrator(
    private val nextPlan: BedDeskActionPlan = BedDeskActionPlan(
        intent = PmsIntent.GENERAL_REPLY,
        assistantMessage = "Ready to assist."
    ),
    private val planQueue: ArrayDeque<BedDeskActionPlan> = ArrayDeque(),
    private val planGate: CompletableDeferred<Unit>? = null,
    private val streamDeltas: List<String>? = null,
    private val customStreamFlow: Flow<String>? = null,
    private val streamFlowProvider: ((String) -> Flow<String>)? = null
) : BedDeskAiOrchestrator() {
    override suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings
    ): Result<BedDeskActionPlan> {
        planGate?.await()
        return Result.success(
            if (planQueue.isNotEmpty()) planQueue.removeFirst() else nextPlan
        )
    }

    override fun streamConciseReply(prompt: String): Flow<String> =
        streamFlowProvider?.invoke(prompt)
            ?: customStreamFlow
            ?: (streamDeltas ?: listOf(nextPlan.assistantMessage)).asFlow()
}

private class FakeCloudbedsRepository(
    customRoomTypes: List<RoomTypeInfo>? = null,
    private val customSearchPageHandler: (suspend (ReservationSearchFilter, Int, Int) -> Result<ReservationSearchPage>)? = null
) : CloudbedsRepository() {
    val reservations = mutableListOf(
        ReservationSummary(
            reservationId = "RES-101",
            guestName = "Maria Lopez",
            guestFirstName = "Maria",
            guestLastName = "Lopez",
            guestEmail = "maria@example.com",
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-19",
            roomTypeName = "Deluxe King",
            ratePlanName = "Best Available Rate",
            totalAmount = 540.0,
            balanceDue = 140.0,
            currency = "USD"
        ),
        ReservationSummary(
            reservationId = "RES-102",
            guestName = "Liam Carter",
            guestFirstName = "Liam",
            guestLastName = "Carter",
            guestEmail = "liam@example.com",
            status = ReservationStatus.CHECKED_IN,
            checkInDate = "2026-11-15",
            checkOutDate = "2026-11-18",
            roomTypeName = "Ocean Suite",
            totalAmount = 920.0,
            balanceDue = 0.0,
            currency = "USD"
        )
    )

    private val ratePlans = listOf(
        RatePlan(
            rateId = "RP-BAR",
            name = "Best Available Rate",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 189.0,
            currency = "USD",
            cancellationPolicy = "24h Free Cancel",
            mealPlan = "Breakfast Included"
        )
    )

    private val roomTypes = customRoomTypes ?: listOf(
        RoomTypeInfo(
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            maxGuests = 2,
            roomsAvailable = 5,
            defaultRate = 189.0
        )
    )

    override fun isApiKeyConfigured(): Boolean = true
    override fun maskedApiKey(): String = "cbat_…hdFH"

    override suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus =
        CloudbedsConnectionStatus(
            apiKeyConfigured = true,
            maskedApiKey = "cbat_…hdFH",
            property = PropertySummary("PROP-1", "Grand Harbor Hotel", "USD", "$", "America/Los_Angeles"),
            mcpReachable = true,
            mcpStatusMessage = "Connected (2 MCP tools discovered)",
            mcpTools = listOf(McpToolInfo("search_docs", "Search Cloudbeds docs"))
        )

    override suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> =
        Result.success(
            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = 75f,
                occupiedRooms = 15,
                totalRooms = 20,
                availableRooms = 5,
                inHouseCount = 15,
                arrivalsCount = reservations.count { it.status == ReservationStatus.CONFIRMED },
                departuresCount = 3,
                upcomingCheckIns = reservations.filter { it.status == ReservationStatus.CONFIRMED }
            )
        )

    override suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        val filtered = reservations.filter { res ->
            (filter.guestName.isBlank() || res.guestName.contains(filter.guestName, ignoreCase = true)) &&
                (filter.reservationId.isBlank() || res.reservationId.contains(filter.reservationId, ignoreCase = true))
        }
        return Result.success(filtered)
    }

    override suspend fun searchReservationsPage(
        filter: ReservationSearchFilter,
        pageNumber: Int,
        pageSize: Int
    ): Result<ReservationSearchPage> {
        customSearchPageHandler?.let { handler ->
            return handler(filter, pageNumber, pageSize)
        }
        return searchReservations(filter).map { list ->
            ReservationSearchPage(
                reservations = list,
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = list.size,
                totalCount = list.size,
                isLocalFilterFallback = false
            )
        }
    }

    override suspend fun getReservationDetails(reservationId: String): Result<ReservationSummary> {
        val found = reservations.firstOrNull { it.reservationId == reservationId }
            ?: return Result.failure(IllegalArgumentException("Not found"))
        return Result.success(found)
    }

    override suspend fun updateReservation(
        reservationId: String,
        status: String?,
        guestFirstName: String?,
        guestLastName: String?,
        guestEmail: String?,
        guestPhone: String?,
        startDate: String?,
        endDate: String?,
        notes: String?
    ): Result<ReservationSummary> {
        val index = reservations.indexOfFirst { it.reservationId == reservationId }
        if (index < 0) return Result.failure(IllegalArgumentException("Not found"))
        val existing = reservations[index]
        val updated = existing.copy(
            status = status?.let { ReservationStatus.fromApi(it) } ?: existing.status,
            guestEmail = guestEmail ?: existing.guestEmail
        )
        reservations[index] = updated
        return Result.success(updated)
    }

    override suspend fun getRatePlans(startDate: String?, endDate: String?): Result<List<RatePlan>> =
        Result.success(ratePlans)

    override suspend fun getRoomTypes(startDate: String?, endDate: String?): Result<List<RoomTypeInfo>> =
        Result.success(roomTypes)

    override suspend fun createReservation(draft: BookingDraft): Result<ReservationSummary> {
        val created = ReservationSummary(
            reservationId = "RES-999",
            guestName = "${draft.guestFirstName} ${draft.guestLastName}".trim(),
            guestFirstName = draft.guestFirstName,
            guestLastName = draft.guestLastName,
            guestEmail = draft.guestEmail,
            status = ReservationStatus.CONFIRMED,
            checkInDate = draft.checkInDate,
            checkOutDate = draft.checkOutDate,
            roomTypeName = draft.roomTypeName,
            ratePlanName = draft.ratePlanName
        )
        reservations.add(created)
        return Result.success(created)
    }

    override suspend fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ): Result<PaymentReceipt> = Result.success(
        PaymentReceipt(
            transactionId = "TXN-123",
            reservationId = reservationId,
            amount = amount,
            currency = "USD",
            paymentType = paymentType,
            isDeposit = isDeposit,
            note = description.orEmpty(),
            statusMessage = "Posted"
        )
    )
}
