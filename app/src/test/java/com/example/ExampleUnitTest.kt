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
    fun `PmsDateUtils parses formats and validates UTC ISO dates strictly`() {
        val millis = com.example.data.PmsDateUtils.parseIsoDateToUtcMillis("2026-11-20")
        assertTrue(millis != null)
        assertEquals("2026-11-20", com.example.data.PmsDateUtils.formatUtcMillisToIsoDate(millis!!))

        // Valid leap day and standard dates
        assertTrue(com.example.data.PmsDateUtils.isValidIsoDate("2024-02-29"))
        assertTrue(com.example.data.PmsDateUtils.isValidIsoDate("2026-01-01"))

        // Strict rejection of invalid calendar dates and malformed strings
        assertFalse(com.example.data.PmsDateUtils.isValidIsoDate("2026-02-30"))
        assertFalse(com.example.data.PmsDateUtils.isValidIsoDate("2025-02-29"))
        assertFalse(com.example.data.PmsDateUtils.isValidIsoDate("2026-13-01"))
        assertFalse(com.example.data.PmsDateUtils.isValidIsoDate("2026-1-5"))
        assertFalse(com.example.data.PmsDateUtils.isValidIsoDate("2026-11-20extra"))
        assertFalse(com.example.data.PmsDateUtils.isValidIsoDate("not-a-date"))
        assertFalse(com.example.data.PmsDateUtils.isValidIsoDate(""))

        // Stay ranges require check-out strictly after check-in
        assertTrue(com.example.data.PmsDateUtils.isValidStayRange("2026-11-20", "2026-11-23"))
        assertFalse(com.example.data.PmsDateUtils.isValidStayRange("2026-11-20", "2026-11-20"))
        assertFalse(com.example.data.PmsDateUtils.isValidStayRange("2026-11-23", "2026-11-20"))
        assertFalse(com.example.data.PmsDateUtils.isValidStayRange("2026-02-30", "2026-03-02"))
        assertEquals(
            "Check-out date must be after check-in date.",
            com.example.data.PmsDateUtils.validateStayDateRange("2026-11-23", "2026-11-20")
        )
        assertEquals(
            null,
            com.example.data.PmsDateUtils.validateStayDateRange("2026-11-20", "2026-11-23")
        )

        // Search ranges allow blank/single-sided bounds and checkInTo >= checkInFrom
        assertTrue(com.example.data.PmsDateUtils.isValidSearchRange("", ""))
        assertTrue(com.example.data.PmsDateUtils.isValidSearchRange("2026-11-20", ""))
        assertTrue(com.example.data.PmsDateUtils.isValidSearchRange("", "2026-11-23"))
        assertTrue(com.example.data.PmsDateUtils.isValidSearchRange("2026-11-20", "2026-11-20"))
        assertTrue(com.example.data.PmsDateUtils.isValidSearchRange("2026-11-20", "2026-11-23"))
        assertFalse(com.example.data.PmsDateUtils.isValidSearchRange("2026-11-23", "2026-11-20"))
        assertFalse(com.example.data.PmsDateUtils.isValidSearchRange("2026-02-30", ""))
        assertEquals(
            "Check-in To must be on or after Check-in From.",
            com.example.data.PmsDateUtils.validateSearchDateRange("2026-11-23", "2026-11-20")
        )
        assertEquals(
            null,
            com.example.data.PmsDateUtils.validateSearchDateRange("2026-11-20", "2026-11-20")
        )
    }

    @Test
    fun `booking draft rejects invalid date formats and reversed stay ranges`() {
        val baseDraft = BookingDraft(
            guestFirstName = "Elena",
            guestLastName = "Vance",
            guestEmail = "elena@example.com",
            roomTypeId = "101",
            roomTypeName = "Deluxe King"
        )

        val invalidDateDraft = baseDraft.copy(
            checkInDate = "2026-02-30",
            checkOutDate = "2026-03-02"
        )
        assertFalse(invalidDateDraft.isDatesComplete)
        assertFalse(invalidDateDraft.isReadyToCreate)
        assertTrue(invalidDateDraft.missingFields().contains("Valid check-in date (YYYY-MM-DD)"))

        val reversedDraft = baseDraft.copy(
            checkInDate = "2026-11-25",
            checkOutDate = "2026-11-23"
        )
        assertFalse(reversedDraft.isDatesComplete)
        assertFalse(reversedDraft.isReadyToCreate)
        assertTrue(reversedDraft.missingFields().contains("Check-out date must be after check-in date"))

        val sameDayDraft = baseDraft.copy(
            checkInDate = "2026-11-23",
            checkOutDate = "2026-11-23"
        )
        assertFalse(sameDayDraft.isDatesComplete)
        assertFalse(sameDayDraft.isReadyToCreate)
        assertTrue(sameDayDraft.missingFields().contains("Check-out date must be after check-in date"))
    }
}
