package com.example

import com.example.data.model.BookingDraft
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `booking draft tracks completion steps and missing fields`() {
        val emptyDraft = BookingDraft()
        assertFalse(emptyDraft.isReadyToCreate)
        assertEquals(0, emptyDraft.completedStepsCount)
        assertTrue(emptyDraft.missingFields().contains("Guest first name"))
        assertTrue(emptyDraft.missingFields().contains("Room type"))

        val readyDraft = BookingDraft(
            guestFirstName = "Elena",
            guestLastName = "Vance",
            guestEmail = "elena@example.com",
            checkInDate = "2026-11-20",
            checkOutDate = "2026-11-23",
            roomTypeId = "101",
            roomTypeName = "Deluxe King",
            ratePlanId = "rp_bar",
            ratePlanName = "Best Available Rate"
        )
        assertTrue(readyDraft.isGuestComplete)
        assertTrue(readyDraft.isDatesComplete)
        assertTrue(readyDraft.isRoomTypeSelected)
        assertTrue(readyDraft.isRatePlanSelected)
        assertEquals(4, readyDraft.completedStepsCount)
        assertTrue(readyDraft.isReadyToCreate)
        assertTrue(readyDraft.missingFields().isEmpty())
    }

    @Test
    fun `reservation status parses cloudbeds api values`() {
        assertEquals(ReservationStatus.CHECKED_IN, ReservationStatus.fromApi("checked_in"))
        assertEquals(ReservationStatus.CHECKED_IN, ReservationStatus.fromApi("in_house"))
        assertEquals(ReservationStatus.CHECKED_OUT, ReservationStatus.fromApi("checked_out"))
        assertEquals(ReservationStatus.CONFIRMED, ReservationStatus.fromApi("CONFIRMED"))
        assertEquals(ReservationStatus.CANCELED, ReservationStatus.fromApi("cancelled"))
        assertEquals(ReservationStatus.UNKNOWN, ReservationStatus.fromApi(null))
    }

    @Test
    fun `reservation search filter describes active criteria`() {
        val empty = ReservationSearchFilter()
        assertFalse(empty.hasAnyFilter())
        assertEquals("Recent reservations", empty.describe())

        val filter = ReservationSearchFilter(
            guestName = "Miller",
            checkInFrom = "2026-11-15",
            checkInTo = "2026-11-20"
        )
        assertTrue(filter.hasAnyFilter())
        val desc = filter.describe()
        assertTrue(desc.contains("Guest: \"Miller\""))
        assertTrue(desc.contains("Dates: 2026-11-15 to 2026-11-20"))
    }

    @Test
    fun `PmsDateUtils calculates nights and advances ISO dates cleanly`() {
        assertEquals("2026-11-23", com.example.data.PmsDateUtils.addDaysIso("2026-11-22", 1))
        assertEquals("2026-11-25", com.example.data.PmsDateUtils.addDaysIso("2026-11-23", 2))
        assertEquals(2, com.example.data.PmsDateUtils.calculateNights("2026-11-23", "2026-11-25"))
        assertEquals("$518.00", com.example.data.PmsDateUtils.formatCurrency(518.0, "USD"))
    }

    @Test
    fun `PmsDateUtils normalizeIsoDateRange trims whitespace and advances invalid or equal end dates`() {
        assertEquals(
            "2026-11-22" to "2026-11-25",
            com.example.data.PmsDateUtils.normalizeIsoDateRange(
                startDate = " 2026-11-22 ",
                endDate = " 2026-11-25 ",
                defaultStartDate = "2026-11-20"
            )
        )
        assertEquals(
            "2026-11-22" to "2026-11-23",
            com.example.data.PmsDateUtils.normalizeIsoDateRange(
                startDate = null,
                endDate = "   ",
                defaultStartDate = "2026-11-22"
            )
        )
        assertEquals(
            "2026-11-22" to "2026-11-23",
            com.example.data.PmsDateUtils.normalizeIsoDateRange(
                startDate = "2026-11-22",
                endDate = "2026-11-22",
                defaultStartDate = "2026-11-20"
            )
        )
        assertEquals(
            "2026-11-22" to "2026-11-23",
            com.example.data.PmsDateUtils.normalizeIsoDateRange(
                startDate = "2026-11-22",
                endDate = "2026-11-20",
                defaultStartDate = "2026-11-20"
            )
        )
    }

    @Test
    fun `BookingRoomMatcher parseRequestedBedCount preserves three-plus cap while inferBedCount distinguishes four beds`() {
        assertEquals(3, com.example.data.BookingRoomMatcher.parseRequestedBedCount("4 beds"))
        assertEquals(3, com.example.data.BookingRoomMatcher.parseRequestedBedCount("four beds"))
        assertEquals(4, com.example.data.BookingRoomMatcher.inferBedCount("Family Suite", "4 beds"))
        assertEquals(4, com.example.data.BookingRoomMatcher.inferBedCount("Family Suite", "four twins"))
        assertEquals(3, com.example.data.BookingRoomMatcher.parseRequestedBedCount("3 beds"))
        assertEquals(3, com.example.data.BookingRoomMatcher.inferBedCount("Triple Room", "3 beds"))
        assertEquals(1, com.example.data.BookingRoomMatcher.parseRequestedBedCount("1 bed"))
        assertEquals(1, com.example.data.BookingRoomMatcher.parseRequestedBedCount("", "Deluxe King"))
        assertEquals(2, com.example.data.BookingRoomMatcher.parseRequestedBedCount("2 queen beds"))
        assertNull(com.example.data.BookingRoomMatcher.parseRequestedBedCount("   "))
        assertNull(com.example.data.BookingRoomMatcher.parseRequestedBedCount("ocean view"))
    }

    @Test
    fun `BookingRoomMatcher infers bed counts and respects substitution policies`() {
        assertEquals(1, com.example.data.BookingRoomMatcher.inferBedCount("Deluxe King"))
        assertEquals(2, com.example.data.BookingRoomMatcher.inferBedCount("Double Queen Suite"))
        assertEquals(2, com.example.data.BookingRoomMatcher.inferBedCount("Standard Room", "2 Twin Beds"))

        val rooms = listOf(
            com.example.data.model.RoomTypeInfo("RT-KING", "Deluxe King", 2, roomsAvailable = 0, defaultRate = 180.0),
            com.example.data.model.RoomTypeInfo("RT-TWIN", "Standard Twin", 2, roomsAvailable = 3, defaultRate = 195.0),
            com.example.data.model.RoomTypeInfo("RT-DQ", "Double Queen Suite", 4, roomsAvailable = 2, defaultRate = 260.0)
        )

        val higherQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = emptyList(),
            adults = 2,
            checkInDate = "2026-11-23",
            checkOutDate = "2026-11-25",
            bedPreference = "1 bed",
            substitutionPolicy = com.example.data.model.RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED
        )!!
        assertEquals("RT-DQ", higherQuote.roomType.roomTypeId)
        assertEquals(520.0, higherQuote.totalAmount ?: 0.0, 0.01)
        assertTrue(higherQuote.isSubstitution && higherQuote.autoSelected)

        val lowestQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = emptyList(),
            adults = 2,
            checkInDate = "2026-11-23",
            checkOutDate = "2026-11-25",
            bedPreference = "1 bed",
            substitutionPolicy = com.example.data.model.RoomSubstitutionPolicy.QUOTE_LOWEST_AVAILABLE
        )!!
        assertEquals("RT-TWIN", lowestQuote.roomType.roomTypeId)
        assertEquals(390.0, lowestQuote.totalAmount ?: 0.0, 0.01)

        val notifyOnly = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = emptyList(),
            adults = 2,
            checkInDate = "2026-11-23",
            checkOutDate = "2026-11-25",
            bedPreference = "1 bed",
            substitutionPolicy = com.example.data.model.RoomSubstitutionPolicy.NOTIFY_ONLY
        )!!
        assertTrue(notifyOnly.isSubstitution)
        assertFalse(notifyOnly.autoSelected)
    }

    @Test
    fun `CloudbedsRepository defaults Property ID to 177810`() {
        val repo = com.example.data.repository.CloudbedsRepository()
        assertEquals("177810", repo.getOverridePropertyId())
    }

    @Test
    fun `PmsDateUtils converts ISO dates to UTC millis and formats human readable ranges`() {
        val millis = com.example.data.PmsDateUtils.isoToUtcMillis("2026-03-14")
        assertTrue(millis != null)
        assertEquals("2026-03-14", com.example.data.PmsDateUtils.utcMillisToIso(millis!!))
        assertEquals("Mar 14", com.example.data.PmsDateUtils.formatDisplayDate("2026-03-14"))
        assertEquals(
            "Mar 14 – Mar 16, 2 nights",
            com.example.data.PmsDateUtils.formatDateRangeLabel("2026-03-14", "2026-03-16")
        )
        assertEquals(
            "Mar 14 – Mar 15, 1 night",
            com.example.data.PmsDateUtils.formatDateRangeLabel("2026-03-14", "2026-03-15")
        )
        assertEquals(
            "Mar 14",
            com.example.data.PmsDateUtils.formatDateRangeLabel("2026-03-14", "2026-03-14")
        )
        // 2026-03-11 is Wednesday -> Friday 2026-03-13 to Sunday 2026-03-15
        assertEquals(
            "2026-03-13" to "2026-03-15",
            com.example.data.PmsDateUtils.weekendRangeIso("2026-03-11")
        )
    }

    @Test
    fun `booking draft tracks 3 required steps and accepts phone-only or email-only guest`() {
        val phoneOnly = BookingDraft(
            guestFirstName = "Maya",
            guestLastName = "Lin",
            guestPhone = "+1-555-0199",
            checkInDate = "2026-05-14",
            checkOutDate = "2026-05-16",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King"
        )
        assertTrue(phoneOnly.isGuestComplete)
        assertEquals(3, phoneOnly.requiredStepsCompletedCount)
        assertTrue(phoneOnly.isReadyToCreate)

        val partial = BookingDraft(
            guestFirstName = "Maya",
            guestLastName = "Lin",
            guestEmail = "maya@example.com"
        )
        assertTrue(partial.isGuestComplete)
        assertEquals(1, partial.requiredStepsCompletedCount)
        assertFalse(partial.isReadyToCreate)
    }
}
