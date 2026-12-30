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
    fun `BookingRoomMatcher matches rate plans by id, name, and generic fallback while ignoring inactive plans`() {
        val rooms = listOf(
            com.example.data.model.RoomTypeInfo("RT-1", "Ocean King", maxGuests = 2, roomsAvailable = 2, defaultRate = null),
            com.example.data.model.RoomTypeInfo("RT-2", "Garden Queen", maxGuests = 2, roomsAvailable = 2, defaultRate = null),
            com.example.data.model.RoomTypeInfo("RT-3", "City Studio", maxGuests = 2, roomsAvailable = 2, defaultRate = null)
        )
        val plans = listOf(
            com.example.data.model.RatePlan(
                rateId = "RP-INACTIVE",
                name = "Inactive Cheap",
                roomTypeId = "RT-1",
                baseRate = 50.0,
                isDerived = false,
                isActive = false
            ),
            com.example.data.model.RatePlan(
                rateId = "RP-ID-MATCH",
                name = "Ocean Direct",
                roomTypeId = "rt-1",
                baseRate = 210.0,
                isDerived = false,
                isActive = true
            ),
            com.example.data.model.RatePlan(
                rateId = "RP-NAME-MATCH",
                name = "Garden Promo",
                roomTypeId = "OTHER-ID",
                roomTypeName = "garden queen",
                baseRate = 175.0,
                isDerived = false,
                isActive = true
            ),
            com.example.data.model.RatePlan(
                rateId = "RP-GENERIC",
                name = "Property Generic",
                roomTypeId = "",
                roomTypeName = "",
                baseRate = 150.0,
                isDerived = false,
                isActive = true
            )
        )

        val oceanQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = plans,
            adults = 2,
            explicitRoomTypeQuery = "RT-1"
        )!!
        assertEquals("RP-ID-MATCH", oceanQuote.ratePlan?.rateId)
        assertEquals(210.0, oceanQuote.nightlyRate ?: 0.0, 0.01)

        val gardenQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = plans,
            adults = 2,
            explicitRoomTypeQuery = "RT-2"
        )!!
        assertEquals("RP-NAME-MATCH", gardenQuote.ratePlan?.rateId)
        assertEquals(175.0, gardenQuote.nightlyRate ?: 0.0, 0.01)

        val studioQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = plans,
            adults = 2,
            explicitRoomTypeQuery = "RT-3"
        )!!
        assertEquals("RP-GENERIC", studioQuote.ratePlan?.rateId)
        assertEquals(150.0, studioQuote.nightlyRate ?: 0.0, 0.01)
    }

    @Test
    fun `BookingRoomMatcher deduplicates plans matching both roomTypeId and roomTypeName`() {
        val room = com.example.data.model.RoomTypeInfo(
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            maxGuests = 2,
            roomsAvailable = 3,
            defaultRate = null
        )
        val dualMatchPlan = com.example.data.model.RatePlan(
            rateId = "RP-DUAL",
            name = "Best Available Rate",
            publicName = "BAR",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 220.0,
            isDerived = false,
            isActive = true
        )
        val memberPlan = com.example.data.model.RatePlan(
            rateId = "RP-MEMBER",
            name = "Member Special",
            publicName = "Member",
            roomTypeId = "RT-KING",
            roomTypeName = "Deluxe King",
            baseRate = 195.0,
            isDerived = true,
            isActive = true
        )

        val defaultQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = listOf(room),
            ratePlans = listOf(dualMatchPlan, memberPlan),
            adults = 2
        )!!
        assertEquals("RP-DUAL", defaultQuote.ratePlan?.rateId)

        val explicitQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = listOf(room),
            ratePlans = listOf(dualMatchPlan, memberPlan),
            adults = 2,
            explicitRatePlanQuery = "Member"
        )!!
        assertEquals("RP-MEMBER", explicitQuote.ratePlan?.rateId)
        assertEquals(195.0, explicitQuote.nightlyRate ?: 0.0, 0.01)

        val unmatchedExplicitQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = listOf(room),
            ratePlans = listOf(dualMatchPlan, memberPlan),
            adults = 2,
            explicitRatePlanQuery = "NonExistentPlan"
        )!!
        assertEquals("RP-DUAL", unmatchedExplicitQuote.ratePlan?.rateId)
    }

    @Test
    fun `BookingRoomMatcher preserves tie-breaking order across rate plans and candidate rooms`() {
        val rooms = listOf(
            com.example.data.model.RoomTypeInfo("RT-FIRST", "Deluxe King North", maxGuests = 2, description = "1 King Bed", roomsAvailable = 2, defaultRate = 200.0),
            com.example.data.model.RoomTypeInfo("RT-SECOND", "Deluxe King South", maxGuests = 2, description = "1 King Bed", roomsAvailable = 2, defaultRate = 200.0)
        )
        val tiedPlans = listOf(
            com.example.data.model.RatePlan(rateId = "RP-A", name = "Plan A", roomTypeId = "RT-FIRST", baseRate = 180.0, isDerived = false, isActive = true),
            com.example.data.model.RatePlan(rateId = "RP-B", name = "Plan B", roomTypeId = "RT-FIRST", baseRate = 180.0, isDerived = false, isActive = true)
        )

        val defaultQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = tiedPlans,
            adults = 2
        )!!
        assertEquals("RT-FIRST", defaultQuote.roomType.roomTypeId)
        assertEquals("RP-A", defaultQuote.ratePlan?.rateId)

        val preferredKingQuote = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = rooms,
            ratePlans = tiedPlans,
            adults = 2,
            bedPreference = "1 king bed"
        )!!
        assertEquals("RT-FIRST", preferredKingQuote.roomType.roomTypeId)

        val substitutionRooms = listOf(
            com.example.data.model.RoomTypeInfo("RT-SUB-1", "Double Queen East", maxGuests = 4, description = "2 Queen Beds", roomsAvailable = 2, defaultRate = 260.0),
            com.example.data.model.RoomTypeInfo("RT-SUB-2", "Double Queen West", maxGuests = 4, description = "2 Queen Beds", roomsAvailable = 2, defaultRate = 260.0)
        )
        val higherSub = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = substitutionRooms,
            ratePlans = emptyList(),
            adults = 2,
            bedPreference = "1 bed",
            substitutionPolicy = com.example.data.model.RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED
        )!!
        assertEquals("RT-SUB-1", higherSub.roomType.roomTypeId)

        val lowestSub = com.example.data.BookingRoomMatcher.matchAndQuote(
            roomTypes = substitutionRooms,
            ratePlans = emptyList(),
            adults = 2,
            bedPreference = "1 bed",
            substitutionPolicy = com.example.data.model.RoomSubstitutionPolicy.QUOTE_LOWEST_AVAILABLE
        )!!
        assertEquals("RT-SUB-1", lowestSub.roomType.roomTypeId)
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
