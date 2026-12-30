package com.example.data.model

import androidx.compose.runtime.Immutable
import com.example.data.PmsDateUtils

data class PropertySummary(
    val propertyId: String,
    val propertyName: String,
    val currencyCode: String = "USD",
    val currencySymbol: String = "$",
    val timezone: String = ""
)

enum class ReservationStatus(val apiValue: String, val displayLabel: String) {
    CONFIRMED("confirmed", "Confirmed"),
    CHECKED_IN("checked_in", "Checked In"),
    CHECKED_OUT("checked_out", "Checked Out"),
    CANCELED("canceled", "Canceled"),
    NO_SHOW("no_show", "No Show"),
    PENDING("confirmation_pending", "Pending"),
    UNKNOWN("unknown", "Unknown");

    companion object {
        fun fromApi(raw: String?): ReservationStatus {
            val normalized = raw?.trim()?.lowercase() ?: return UNKNOWN
            return when (normalized) {
                "confirmed" -> CONFIRMED
                "checked_in", "in_house" -> CHECKED_IN
                "checked_out" -> CHECKED_OUT
                "canceled", "cancelled" -> CANCELED
                "no_show" -> NO_SHOW
                "confirmation_pending", "pending" -> PENDING
                else -> UNKNOWN
            }
        }
    }
}

data class ReservationSummary(
    val reservationId: String,
    val guestName: String,
    val guestFirstName: String = "",
    val guestLastName: String = "",
    val guestEmail: String = "",
    val guestPhone: String = "",
    val status: ReservationStatus = ReservationStatus.CONFIRMED,
    val checkInDate: String = "",
    val checkOutDate: String = "",
    val roomTypeName: String = "",
    val roomName: String = "",
    val ratePlanName: String = "",
    val adults: Int = 1,
    val children: Int = 0,
    val totalAmount: Double = 0.0,
    val paidAmount: Double = 0.0,
    val balanceDue: Double = 0.0,
    val currency: String = "USD",
    val notes: String = ""
)

data class RatePlan(
    val rateId: String,
    val name: String,
    val publicName: String = "",
    val description: String = "",
    val roomTypeId: String = "",
    val roomTypeName: String = "",
    val baseRate: Double? = null,
    val currency: String = "USD",
    val isDerived: Boolean = false,
    val derivedRule: String = "",
    val cancellationPolicy: String = "",
    val mealPlan: String = "",
    val minLos: Int? = null,
    val maxLos: Int? = null,
    val isActive: Boolean = true
)

data class RoomTypeInfo(
    val roomTypeId: String,
    val roomTypeName: String,
    val maxGuests: Int = 2,
    val roomsAvailable: Int = 0,
    val defaultRate: Double? = null,
    val currency: String = "USD",
    val description: String = "",
    val bedCount: Int? = null
)

data class BookingSource(
    val sourceId: String,
    val name: String
)

data class PaymentReceipt(
    val transactionId: String,
    val reservationId: String,
    val amount: Double,
    val currency: String,
    val paymentType: String,
    val isDeposit: Boolean,
    val note: String,
    val guestName: String? = null,
    val propertyName: String? = null,
    val remainingBalance: Double? = null,
    val isBalanceRefreshFailed: Boolean = false
)

enum class FolioTransactionType(val displayLabel: String) {
    CHARGE("Charge"),
    PAYMENT("Payment"),
    TAX("Tax"),
    FEE("Fee"),
    ADJUSTMENT("Adjustment"),
    REFUND("Refund"),
    OTHER("Item")
}

data class FolioTransaction(
    val transactionId: String,
    val reservationId: String,
    val dateTime: String = "",
    val description: String = "Folio item",
    val category: String = "",
    val amount: Double = 0.0,
    val currency: String = "USD",
    val transactionType: FolioTransactionType = FolioTransactionType.CHARGE,
    val isDebit: Boolean = true,
    val isDeleted: Boolean = false
)

data class ReservationSearchFilter(
    val guestName: String = "",
    val reservationId: String = "",
    val checkInFrom: String = "",
    val checkInTo: String = "",
    val status: String = "",
    val checkOutFrom: String = "",
    val checkOutTo: String = ""
) {
    fun hasAnyFilter(): Boolean =
        guestName.isNotBlank() ||
            reservationId.isNotBlank() ||
            checkInFrom.isNotBlank() ||
            checkInTo.isNotBlank() ||
            status.isNotBlank() ||
            checkOutFrom.isNotBlank() ||
            checkOutTo.isNotBlank()

    fun describe(): String {
        val parts = mutableListOf<String>()
        if (reservationId.isNotBlank()) parts += "ID: $reservationId"
        if (guestName.isNotBlank()) parts += "Guest: \"$guestName\""
        if (checkInFrom.isNotBlank() || checkInTo.isNotBlank()) {
            val from = checkInFrom.ifBlank { "…" }
            val to = checkInTo.ifBlank { "…" }
            parts += "Dates: $from to $to"
        }
        if (checkOutFrom.isNotBlank() || checkOutTo.isNotBlank()) {
            val from = checkOutFrom.ifBlank { "…" }
            val to = checkOutTo.ifBlank { "…" }
            parts += "Check-out: $from to $to"
        }
        if (status.isNotBlank()) parts += "Status: ${ReservationStatus.fromApi(status).displayLabel}"
        return if (parts.isEmpty()) "Recent reservations" else parts.joinToString(" • ")
    }
}

data class ReservationSearchPage(
    val reservations: List<ReservationSummary>,
    val pageNumber: Int = 1,
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    val pageCount: Int = reservations.size,
    val totalCount: Int? = null,
    val isLocalFilterFallback: Boolean = false
) {
    val hasMorePages: Boolean
        get() = when {
            pageCount <= 0 || pageSize <= 0 -> false
            totalCount != null -> (pageNumber * pageSize) < totalCount
            else -> pageCount >= pageSize
        }

    companion object {
        const val DEFAULT_PAGE_SIZE = 50
    }
}

data class BookingDraft(
    val guestFirstName: String = "",
    val guestLastName: String = "",
    val guestEmail: String = "",
    val guestPhone: String = "",
    val checkInDate: String = "",
    val checkOutDate: String = "",
    val adults: Int = 2,
    val children: Int = 0,
    val roomTypeId: String = "",
    val roomTypeName: String = "",
    val ratePlanId: String = "",
    val ratePlanName: String = "",
    val sourceId: String = "",
    val notes: String = "",
    val bedPreference: String = "",
    val quotedNightlyRate: Double? = null,
    val quotedTotalAmount: Double? = null,
    val quotedCurrency: String = "USD",
    val quotedNights: Int = 0,
    val substitutionNote: String = ""
) {
    val isGuestComplete: Boolean
        get() = guestFirstName.isNotBlank() && guestLastName.isNotBlank() &&
            (guestEmail.isNotBlank() || guestPhone.isNotBlank())

    val isDatesComplete: Boolean
        get() = PmsDateUtils.isValidStayRange(checkInDate, checkOutDate)

    val isRoomTypeSelected: Boolean
        get() = roomTypeId.isNotBlank()

    val isRatePlanSelected: Boolean
        get() = ratePlanId.isNotBlank()

    val completedStepsCount: Int
        get() = listOf(
            isGuestComplete,
            isDatesComplete,
            isRoomTypeSelected,
            isRatePlanSelected
        ).count { it }

    val requiredStepsCompletedCount: Int
        get() = listOf(
            isGuestComplete,
            isDatesComplete,
            isRoomTypeSelected
        ).count { it }

    val isReadyToCreate: Boolean
        get() = isGuestComplete && isDatesComplete && isRoomTypeSelected

    fun missingFields(): List<String> {
        val missing = mutableListOf<String>()
        if (guestFirstName.isBlank()) missing += "Guest first name"
        if (guestLastName.isBlank()) missing += "Guest last name"
        if (guestEmail.isBlank() && guestPhone.isBlank()) missing += "Guest email or phone"
        val checkInValid = PmsDateUtils.isValidIsoDate(checkInDate)
        val checkOutValid = PmsDateUtils.isValidIsoDate(checkOutDate)
        if (checkInDate.isBlank()) {
            missing += "Check-in date (YYYY-MM-DD)"
        } else if (!checkInValid) {
            missing += "Valid check-in date (YYYY-MM-DD)"
        }
        if (checkOutDate.isBlank()) {
            missing += "Check-out date (YYYY-MM-DD)"
        } else if (!checkOutValid) {
            missing += "Valid check-out date (YYYY-MM-DD)"
        }
        if (checkInValid && checkOutValid && !PmsDateUtils.isValidStayRange(checkInDate, checkOutDate)) {
            missing += "Check-out date must be after check-in date"
        }
        if (roomTypeId.isBlank()) missing += "Room type"
        return missing
    }
}

data class McpToolInfo(
    val name: String,
    val description: String
)

@Immutable
data class CloudbedsConnectionStatus(
    val apiKeyConfigured: Boolean,
    val maskedApiKey: String,
    val property: PropertySummary? = null,
    val overridePropertyId: String = "",
    val mcpReachable: Boolean = false,
    val mcpStatusMessage: String = "Not checked",
    val mcpTools: List<McpToolInfo> = emptyList(),
    val proxyBaseUrl: String = "",
    val mcpEndpointUrl: String = "",
    val proxyConfigured: Boolean = apiKeyConfigured,
    val staffSignedIn: Boolean = apiKeyConfigured,
    val staffEmail: String? = null,
    val isSigningIn: Boolean = false,
    val authErrorMessage: String? = null
)

@Immutable
data class DailyDashboardSummary(
    val dateLabel: String,
    val occupancyPercent: Float,
    val occupiedRooms: Int,
    val totalRooms: Int,
    val availableRooms: Int,
    val inHouseCount: Int,
    val arrivalsCount: Int,
    val departuresCount: Int,
    val upcomingCheckIns: List<ReservationSummary>,
    val departures: List<ReservationSummary> = emptyList(),
    val inHouseGuests: List<ReservationSummary> = emptyList()
)
