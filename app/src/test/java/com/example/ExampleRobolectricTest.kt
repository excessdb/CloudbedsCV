package com.example

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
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
import com.example.ui.components.BookingFieldRow
import com.example.ui.components.OperationsSummaryDashboard
import com.example.ui.components.ReservationCard
import com.example.ui.screens.PmsChatScreen
import com.example.ui.theme.BedDeskTheme
import com.example.viewmodel.PmsChatViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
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

        // Emit growing multi-line streaming chunks without changing messages.size
        val chunk1 = (1..10).joinToString("\n") { "Briefing line $it: Room 10$it ready for arrival." }
        streamChunks.tryEmit(chunk1)
        composeTestRule.waitForIdle()

        val chunk2 = chunk1 + "\n" + (11..20).joinToString("\n") { "Briefing line $it: VIP amenity scheduled." }
        streamChunks.tryEmit(chunk2)
        composeTestRule.waitForIdle()

        // The list should stay scrolled to the bottom item (processing_indicator) automatically
        composeTestRule.onNodeWithTag("processing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertDoesNotExist()

        // Scroll away to the top of the list and emit another streaming chunk
        composeTestRule.onNodeWithTag("chat_message_list").performScrollToIndex(0)
        composeTestRule.waitForIdle()

        val chunk3 = chunk2 + "\nFinal shift note: Night audit begins at 11 PM."
        streamChunks.tryEmit(chunk3)
        composeTestRule.waitForIdle()

        // Auto-scroll should skip while scrolled away, keeping the top hero banner visible
        composeTestRule.onNodeWithText("Cloudbeds Operations Desk").assertIsDisplayed()
    }

    @Test
    fun `pms chat screen at 200 percent font scale keeps top bar status and input placeholder without overflow`() {
        val fakeRepo = FakeCloudbedsRepository()
        val viewModel = PmsChatViewModel(fakeRepo, FakeAiOrchestrator())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedPlaceholder = context.getString(R.string.hint_chat_input)

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                BedDeskTheme {
                    PmsChatScreen(viewModel = viewModel)
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("Grand Harbor Hotel • MCP Live", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertNoTextOverflow()

        composeTestRule
            .onNodeWithText(expectedPlaceholder, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertNoTextOverflow()
    }

    @Test
    fun `operations summary dashboard at 200 percent font scale scales gauge and wraps text without overflow`() {
        val longGuestName = "Alexandria Montgomery-Fitzgerald"
        val longRoomDetails = "Presidential Oceanfront Corner Suite"
        val summary = DailyDashboardSummary(
            dateLabel = "2026-11-16",
            occupancyPercent = 75f,
            occupiedRooms = 15,
            totalRooms = 20,
            availableRooms = 5,
            inHouseCount = 15,
            arrivalsCount = 2,
            departuresCount = 3,
            upcomingCheckIns = listOf(
                ReservationSummary(
                    reservationId = "RES-LONG",
                    guestName = longGuestName,
                    guestFirstName = "Alexandria",
                    guestLastName = "Montgomery-Fitzgerald",
                    status = ReservationStatus.CONFIRMED,
                    checkInDate = "2026-11-16",
                    checkOutDate = "2026-11-20",
                    roomTypeName = longRoomDetails
                )
            )
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                BedDeskTheme {
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        OperationsSummaryDashboard(
                            summary = summary,
                            apiKeyConfigured = true,
                            isLoading = false,
                            errorMessage = null,
                            expanded = true,
                            onToggleExpand = {},
                            onRefresh = {},
                            onCheckIn = {},
                            onInspectReservation = {},
                            onOpenConnectionSheet = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val gaugeBounds = composeTestRule
            .onNodeWithTag("occupancy_ring_gauge")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Expected OccupancyRingGauge width (${gaugeBounds.width}) to scale above 92.dp at 200% font scale",
            gaugeBounds.width > 92.dp
        )
        assertTrue(
            "Expected OccupancyRingGauge width (${gaugeBounds.width}) to stay within 360.dp viewport",
            gaugeBounds.width <= 360.dp
        )

        val percentBounds = composeTestRule
            .onNodeWithText("75%")
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
            .getUnclippedBoundsInRoot()
        val ratioBounds = composeTestRule
            .onNodeWithText("15/20")
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
            .getUnclippedBoundsInRoot()
        val strokeInset = 9.dp
        assertTrue(
            "Expected 75% top (${percentBounds.top}) to clear gauge top stroke (${gaugeBounds.top + strokeInset})",
            percentBounds.top >= gaugeBounds.top + strokeInset
        )
        assertTrue(
            "Expected 15/20 bottom (${ratioBounds.bottom}) to clear gauge bottom stroke (${gaugeBounds.bottom - strokeInset})",
            ratioBounds.bottom <= gaugeBounds.bottom - strokeInset
        )
        assertTrue(
            "Expected 75% horizontal bounds (${percentBounds.left}..${percentBounds.right}) to clear gauge ring",
            percentBounds.left >= gaugeBounds.left + strokeInset &&
                percentBounds.right <= gaugeBounds.right - strokeInset
        )
        composeTestRule
            .onNodeWithText("2026-11-16 • 75% Occupied • 2 Arrivals", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
        composeTestRule.onNodeWithText("In-House").performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule.onNodeWithText("Arrivals").performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule.onNodeWithText("Departures").performScrollTo().assertIsDisplayed().assertNoTextOverflow()

        composeTestRule.onNodeWithTag("dashboard_checkin_row_RES-LONG").performScrollTo().assertIsDisplayed()
        composeTestRule
            .onNodeWithText(longGuestName, useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
        composeTestRule
            .onNodeWithText("#RES-LONG", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
        composeTestRule
            .onNodeWithText("$longRoomDetails • 2026-11-16 → 2026-11-20", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
    }

    @Test
    fun `reservation card at 200 percent font scale wraps guest name and contact details without overflow`() {
        val longGuestName = "Alexandria Montgomery-Fitzgerald"
        val longEmail = "alexandria.montgomery@grandharborhospitality.example.com"
        val phone = "+1 (415) 555-0199"
        val reservation = ReservationSummary(
            reservationId = "RES-202",
            guestName = longGuestName,
            guestFirstName = "Alexandria",
            guestLastName = "Montgomery-Fitzgerald",
            guestEmail = longEmail,
            guestPhone = phone,
            status = ReservationStatus.CONFIRMED,
            checkInDate = "2026-11-16",
            checkOutDate = "2026-11-20",
            roomTypeName = "Deluxe King",
            ratePlanName = "Best Available Rate",
            totalAmount = 756.0,
            balanceDue = 256.0,
            currency = "USD"
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                BedDeskTheme {
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        ReservationCard(
                            reservation = reservation,
                            onCheckIn = {},
                            onCheckOut = {},
                            onEdit = {},
                            onPay = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reservation_card_RES-202").assertIsDisplayed()
        composeTestRule.onNodeWithText("#RES-202").performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule.onNodeWithText(longGuestName).performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule.onNodeWithText("Confirmed").performScrollTo().assertIsDisplayed().assertNoTextOverflow()
        composeTestRule
            .onNodeWithText("$longEmail • $phone")
            .performScrollTo()
            .assertIsDisplayed()
            .assertNoTextOverflow()
    }

    @Test
    fun `booking field row at 200 percent font scale stacks label above value without overflow`() {
        val longValue = "Flexible Best Available Corporate Rate Plan With Breakfast Included And Late Checkout"

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                BedDeskTheme {
                    Column(modifier = Modifier.width(360.dp)) {
                        BookingFieldRow(
                            label = "Rate Plan",
                            value = longValue,
                            complete = true
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val labelNode = composeTestRule.onNodeWithText("Rate Plan:")
        val valueNode = composeTestRule.onNodeWithText(longValue)

        labelNode.assertIsDisplayed().assertNoTextOverflow()
        valueNode.assertIsDisplayed().assertNoTextOverflow()

        val labelBounds = labelNode.getUnclippedBoundsInRoot()
        val valueBounds = valueNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected value top (${valueBounds.top}) to stack below label bottom (${labelBounds.bottom}) at 200% font scale",
            valueBounds.top >= labelBounds.bottom
        )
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

    private fun SemanticsNodeInteraction.assertNoTextOverflow(): SemanticsNodeInteraction {
        val node = fetchSemanticsNode("Expected text node for overflow check")
        val layoutResults = mutableListOf<TextLayoutResult>()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)
        assertNotNull("Expected GetTextLayoutResult semantics action on text node", action)
        action!!.action?.invoke(layoutResults)
        assertTrue("Expected at least one TextLayoutResult", layoutResults.isNotEmpty())
        layoutResults.forEach { result ->
            assertFalse(
                "Text '${result.layoutInput.text}' overflowed vertically (lineCount=${result.lineCount}, maxLines=${result.layoutInput.maxLines})",
                result.didOverflowHeight
            )
            for (lineIndex in 0 until result.lineCount) {
                assertFalse(
                    "Text '${result.layoutInput.text}' was ellipsized on line $lineIndex",
                    result.isLineEllipsized(lineIndex)
                )
            }
            val visibleEnd = result.getLineEnd(result.lineCount - 1, visibleEnd = true)
            val expectedLength = result.layoutInput.text.trimEnd().length
            assertTrue(
                "Text '${result.layoutInput.text}' was truncated at index $visibleEnd of $expectedLength",
                visibleEnd >= expectedLength
            )
        }
        return this
    }
}

private class FakeAiOrchestrator(
    private val nextPlan: BedDeskActionPlan = BedDeskActionPlan(
        intent = PmsIntent.GENERAL_REPLY,
        assistantMessage = "Ready to assist."
    ),
    private val planQueue: ArrayDeque<BedDeskActionPlan> = ArrayDeque(),
    private val planGate: CompletableDeferred<Unit>? = null,
    private val customStreamFlow: Flow<String>? = null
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
        customStreamFlow ?: flowOf(nextPlan.assistantMessage)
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
