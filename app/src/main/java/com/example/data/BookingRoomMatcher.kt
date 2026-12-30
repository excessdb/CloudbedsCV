package com.example.data

import com.example.data.model.RatePlan
import com.example.data.model.RoomSubstitutionPolicy
import com.example.data.model.RoomTypeInfo
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

data class RoomQuoteMatch(
    val roomType: RoomTypeInfo,
    val ratePlan: RatePlan?,
    val inferredBedCount: Int?,
    val nightlyRate: Double?,
    val totalAmount: Double?,
    val nights: Int,
    val currency: String,
    val isSubstitution: Boolean,
    val substitutionNote: String,
    val autoSelected: Boolean = true
)

object PmsDateUtils {
    private const val ISO_PATTERN = "yyyy-MM-dd"
    private val ISO_DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    private val utcTimeZone: TimeZone = TimeZone.getTimeZone("UTC")

    private val utcIsoFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat(ISO_PATTERN, Locale.US).apply {
                isLenient = false
                timeZone = utcTimeZone
            }
    }

    private val localIsoFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat(ISO_PATTERN, Locale.US)
    }

    private val weekdayFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("EEEE", Locale.US)
    }

    fun todayIso(timezoneId: String? = null, now: Date = Date()): String {
        val fmt = isoFormatter(timezoneId)
        return fmt.format(now)
    }

    fun todayWithWeekday(timezoneId: String? = null, now: Date = Date()): String {
        val dateStr = todayIso(timezoneId, now)
        val dayFmt = requireNotNull(weekdayFormatter.get()).apply {
            timeZone = resolveTimeZone(timezoneId) ?: TimeZone.getDefault()
        }
        return "$dateStr (${dayFmt.format(now)})"
    }

    fun parseIsoDateToUtcMillis(isoDate: String): Long? {
        val cleaned = isoDate.trim()
        if (!ISO_DATE_REGEX.matches(cleaned)) return null
        return runCatching { requireNotNull(utcIsoFormatter.get()).parse(cleaned)?.time }.getOrNull()
    }

    fun formatUtcMillisToIsoDate(utcMillis: Long): String =
        requireNotNull(utcIsoFormatter.get()).format(Date(utcMillis))

    fun isValidIsoDate(isoDate: String): Boolean =
        parseIsoDateToUtcMillis(isoDate) != null

    fun isValidStayRange(checkInDate: String, checkOutDate: String): Boolean {
        val startMillis = parseIsoDateToUtcMillis(checkInDate) ?: return false
        val endMillis = parseIsoDateToUtcMillis(checkOutDate) ?: return false
        return endMillis > startMillis
    }

    fun isValidSearchRange(checkInFrom: String, checkInTo: String): Boolean {
        val fromClean = checkInFrom.trim()
        val toClean = checkInTo.trim()
        if (fromClean.isEmpty() && toClean.isEmpty()) return true
        val fromMillis = if (fromClean.isNotEmpty()) {
            parseIsoDateToUtcMillis(fromClean) ?: return false
        } else {
            null
        }
        val toMillis = if (toClean.isNotEmpty()) {
            parseIsoDateToUtcMillis(toClean) ?: return false
        } else {
            null
        }
        return if (fromMillis != null && toMillis != null) {
            toMillis >= fromMillis
        } else {
            true
        }
    }

    fun validateStayDateRange(
        checkInDate: String,
        checkOutDate: String,
        allowBothBlank: Boolean = true
    ): String? {
        val checkInClean = checkInDate.trim()
        val checkOutClean = checkOutDate.trim()
        if (checkInClean.isEmpty() && checkOutClean.isEmpty()) {
            return if (allowBothBlank) null else "Select both check-in and check-out dates."
        }
        val startMillis = if (checkInClean.isNotEmpty()) {
            parseIsoDateToUtcMillis(checkInClean)
                ?: return "Check-in date must be a valid YYYY-MM-DD date."
        } else {
            null
        }
        val endMillis = if (checkOutClean.isNotEmpty()) {
            parseIsoDateToUtcMillis(checkOutClean)
                ?: return "Check-out date must be a valid YYYY-MM-DD date."
        } else {
            null
        }
        if (startMillis == null || endMillis == null) {
            return "Select both check-in and check-out dates."
        }
        if (endMillis <= startMillis) {
            return "Check-out date must be after check-in date."
        }
        return null
    }

    fun validateSearchDateRange(checkInFrom: String, checkInTo: String): String? {
        val fromClean = checkInFrom.trim()
        val toClean = checkInTo.trim()
        val fromMillis = if (fromClean.isNotEmpty()) {
            parseIsoDateToUtcMillis(fromClean)
                ?: return "Check-in From must be a valid YYYY-MM-DD date."
        } else {
            null
        }
        val toMillis = if (toClean.isNotEmpty()) {
            parseIsoDateToUtcMillis(toClean)
                ?: return "Check-in To must be a valid YYYY-MM-DD date."
        } else {
            null
        }
        if (fromMillis != null && toMillis != null && toMillis < fromMillis) {
            return "Check-in To must be on or after Check-in From."
        }
        return null
    }

    fun addDaysIso(isoDate: String, days: Int): String {
        val parsedMillis = parseIsoDateToUtcMillis(isoDate)
        val cal = Calendar.getInstance(utcTimeZone).apply {
            time = if (parsedMillis != null) Date(parsedMillis) else Date()
            add(Calendar.DAY_OF_MONTH, days)
        }
        return requireNotNull(utcIsoFormatter.get()).format(cal.time)
    }

    fun normalizeIsoDateRange(
        startDate: String?,
        endDate: String?,
        defaultStartDate: String = todayIso()
    ): Pair<String, String> {
        val effectiveStart = startDate?.trim()?.takeIf { it.isNotBlank() }
            ?: defaultStartDate.trim().ifBlank { todayIso() }
        val candidateEnd = endDate?.trim()?.takeIf { it.isNotBlank() }
        val effectiveEnd = if (candidateEnd != null && candidateEnd > effectiveStart) {
            candidateEnd
        } else {
            addDaysIso(effectiveStart, 1)
        }
        return effectiveStart to effectiveEnd
    }

    fun calculateNights(startDate: String, endDate: String): Int {
        val startMillis = parseIsoDateToUtcMillis(startDate) ?: return 0
        val endMillis = parseIsoDateToUtcMillis(endDate) ?: return 0
        val diffMillis = endMillis - startMillis
        return (diffMillis / MILLIS_PER_DAY).toInt().coerceAtLeast(0)
    }

    fun isoToUtcMillis(isoDate: String): Long? =
        parseIsoDateToUtcMillis(isoDate)

    fun utcMillisToIso(millis: Long): String =
        formatUtcMillisToIsoDate(millis)

    fun formatDisplayDate(isoDate: String): String {
        val millis = isoToUtcMillis(isoDate) ?: return isoDate.trim()
        val displayFmt = SimpleDateFormat("MMM d", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return displayFmt.format(Date(millis))
    }

    fun formatDateRangeLabel(
        startIso: String,
        endIso: String,
        showNights: Boolean = true
    ): String {
        val cleanStart = startIso.trim()
        val cleanEnd = endIso.trim()
        return when {
            cleanStart.isBlank() && cleanEnd.isBlank() -> ""
            cleanStart.isNotBlank() && cleanEnd.isBlank() -> "From ${formatDisplayDate(cleanStart)}"
            cleanStart.isBlank() && cleanEnd.isNotBlank() -> "Until ${formatDisplayDate(cleanEnd)}"
            cleanStart == cleanEnd -> formatDisplayDate(cleanStart)
            else -> {
                val startLabel = formatDisplayDate(cleanStart)
                val endLabel = formatDisplayDate(cleanEnd)
                val nights = calculateNights(cleanStart, cleanEnd)
                if (showNights && nights > 0) {
                    val nightWord = if (nights == 1) "night" else "nights"
                    "$startLabel – $endLabel, $nights $nightWord"
                } else {
                    "$startLabel – $endLabel"
                }
            }
        }
    }

    fun weekendRangeIso(todayIso: String): Pair<String, String> {
        val millis = isoToUtcMillis(todayIso) ?: return todayIso to addDaysIso(todayIso, 2)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = millis
        }
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.FRIDAY -> todayIso to addDaysIso(todayIso, 2)
            Calendar.SATURDAY -> todayIso to addDaysIso(todayIso, 1)
            Calendar.SUNDAY -> todayIso to addDaysIso(todayIso, 1)
            else -> {
                val daysUntilFriday = (Calendar.FRIDAY - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                val friday = addDaysIso(todayIso, daysUntilFriday)
                friday to addDaysIso(friday, 2)
            }
        }
    }

    fun formatCurrency(amount: Double, currencyCode: String): String =
        CurrencyFormatter.format(amount, currencyCode)

    private fun isoFormatter(timezoneId: String?): SimpleDateFormat =
        requireNotNull(localIsoFormatter.get()).apply {
            timeZone = resolveTimeZone(timezoneId) ?: TimeZone.getDefault()
        }

    private fun resolveTimeZone(timezoneId: String?): TimeZone? {
        val cleaned = timezoneId?.trim().orEmpty()
        if (cleaned.isBlank()) return null
        return TimeZone.getTimeZone(cleaned)
    }
}

object BookingRoomMatcher {

    private val threePlusBedRegex = Regex(
        """\b(3|three|4|four)\s*(beds?|queens?|twins?|doubles?|singles?|bunks?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val explicitOneBedRegex = Regex(
        """\b(1\s*x?\s*(bed|king|queen|full|double|twin)|one\s+(bed|king|queen|full|double|twin)|single\s+(bed|twin))\b""",
        RegexOption.IGNORE_CASE
    )

    private val twoBedRegex = Regex(
        """\b(2\s*x?\s*(beds?|queens?|doubles?|fulls?|twins?|singles?|kings?)|two\s+(beds?|queens?|doubles?|fulls?|twins?|singles?|kings?)|double\s+queen|double\s+double|double\s+full|queen\s*[/&+]\s*queen|full\s*[/&+]\s*full|king\s*[/&+]\s*king|twins?|bunk\s*beds?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val oneBedRegex = Regex(
        """\b(double\s+bed|full\s+bed|king|queen|studio|honeymoon)\b""",
        RegexOption.IGNORE_CASE
    )

    private val defaultRatePlanComparator =
        compareBy<RatePlan> { it.isDerived }
            .thenBy { it.baseRate ?: Double.MAX_VALUE }

    private val lowestRateCandidateComparator =
        compareBy<CandidateRoom> { it.nightlyRate ?: Double.MAX_VALUE }
            .thenBy { it.room.maxGuests }

    private val higherPricedCandidateComparator =
        compareByDescending<CandidateRoom> { it.nightlyRate ?: Double.NEGATIVE_INFINITY }
            .thenByDescending { it.inferredBedCount ?: 0 }
            .thenByDescending { it.room.maxGuests }

    fun inferBedCount(roomTypeName: String, description: String = ""): Int? =
        extractBedCount(roomTypeName, description, distinguishFourBeds = true)

    fun parseRequestedBedCount(bedPreference: String, roomQuery: String = ""): Int? =
        extractBedCount(bedPreference, roomQuery, distinguishFourBeds = false)

    private fun extractBedCount(
        primary: String,
        secondary: String,
        distinguishFourBeds: Boolean
    ): Int? {
        val text = "$primary $secondary".trim()
        if (text.isBlank()) return null

        val threeMatch = threePlusBedRegex.find(text)
        if (threeMatch != null) {
            return if (distinguishFourBeds) {
                when (threeMatch.groupValues[1].lowercase(Locale.US)) {
                    "4", "four" -> 4
                    else -> 3
                }
            } else {
                3
            }
        }
        if (explicitOneBedRegex.containsMatchIn(text)) return 1
        if (twoBedRegex.containsMatchIn(text)) return 2
        if (oneBedRegex.containsMatchIn(text)) return 1
        return null
    }

    fun matchAndQuote(
        roomTypes: List<RoomTypeInfo>,
        ratePlans: List<RatePlan>,
        adults: Int,
        children: Int = 0,
        checkInDate: String = "",
        checkOutDate: String = "",
        bedPreference: String = "",
        explicitRoomTypeQuery: String = "",
        explicitRatePlanQuery: String = "",
        fallbackCurrency: String = "USD",
        substitutionPolicy: RoomSubstitutionPolicy = RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED
    ): RoomQuoteMatch? {
        if (roomTypes.isEmpty()) return null

        val totalGuests = (adults + children).coerceAtLeast(1)
        val nights = PmsDateUtils.calculateNights(checkInDate, checkOutDate).coerceAtLeast(1)

        val activePlans = ratePlans.filter { it.isActive }
        val plansByRoomTypeId = activePlans
            .filter { it.roomTypeId.isNotBlank() }
            .groupBy { it.roomTypeId.lowercase(Locale.US) }
        val plansByRoomTypeName = activePlans
            .filter { it.roomTypeName.isNotBlank() }
            .groupBy { it.roomTypeName.lowercase(Locale.US) }
        val genericPlans = activePlans.filter { it.roomTypeId.isBlank() }

        val candidates = roomTypes.map { room ->
            val idMatches = if (room.roomTypeId.isNotBlank()) {
                plansByRoomTypeId[room.roomTypeId.lowercase(Locale.US)].orEmpty()
            } else {
                emptyList()
            }
            val nameMatches = if (room.roomTypeName.isNotBlank()) {
                plansByRoomTypeName[room.roomTypeName.lowercase(Locale.US)].orEmpty()
            } else {
                emptyList()
            }
            val matchingPlans = when {
                idMatches.isEmpty() && nameMatches.isEmpty() -> genericPlans
                idMatches.isEmpty() -> nameMatches
                nameMatches.isEmpty() -> idMatches
                else -> LinkedHashSet<RatePlan>(idMatches.size + nameMatches.size).apply {
                    addAll(idMatches)
                    addAll(nameMatches)
                }.toList()
            }

            val selectedPlan = if (explicitRatePlanQuery.isNotBlank()) {
                matchingPlans.firstOrNull {
                    it.name.contains(explicitRatePlanQuery, ignoreCase = true) ||
                        it.publicName.contains(explicitRatePlanQuery, ignoreCase = true) ||
                        it.rateId.equals(explicitRatePlanQuery, ignoreCase = true)
                } ?: matchingPlans.firstOrNull()
            } else {
                matchingPlans.minWithOrNull(defaultRatePlanComparator)
            }

            val nightly = when {
                explicitRatePlanQuery.isNotBlank() && selectedPlan?.baseRate != null -> selectedPlan.baseRate
                room.defaultRate != null && room.defaultRate > 0.0 -> room.defaultRate
                selectedPlan?.baseRate != null && selectedPlan.baseRate > 0.0 -> selectedPlan.baseRate
                else -> room.defaultRate ?: selectedPlan?.baseRate
            }

            val currency = room.currency.ifBlank {
                selectedPlan?.currency?.ifBlank { fallbackCurrency } ?: fallbackCurrency
            }
            val inferredBeds = room.bedCount ?: inferBedCount(room.roomTypeName, room.description)

            CandidateRoom(
                room = room,
                ratePlan = selectedPlan,
                inferredBedCount = inferredBeds,
                nightlyRate = nightly,
                totalAmount = nightly?.let { (it * nights * 100.0).roundToInt() / 100.0 },
                currency = currency
            )
        }

        // Prefer rooms with positive availability when availability data is present
        val hasPositiveAvailability = candidates.any { it.room.roomsAvailable > 0 }
        val availablePool = if (hasPositiveAvailability) {
            candidates.filter { it.room.roomsAvailable > 0 }
        } else {
            candidates
        }

        val capacityPool = availablePool
            .filter { it.room.maxGuests <= 0 || it.room.maxGuests >= totalGuests }
            .ifEmpty { availablePool }

        // 1. Explicit room type name or ID match
        if (explicitRoomTypeQuery.isNotBlank()) {
            val explicitMatch = capacityPool.firstOrNull {
                it.room.roomTypeId.equals(explicitRoomTypeQuery, ignoreCase = true) ||
                    it.room.roomTypeName.contains(explicitRoomTypeQuery, ignoreCase = true)
            }
            if (explicitMatch != null) {
                return explicitMatch.toQuoteMatch(nights = nights, isSubstitution = false, substitutionNote = "")
            }
        }

        // 2. Bed preference matching (e.g., "1 bed" / "one bed" / "king" vs only 2-bed rooms available)
        val requestedBeds = parseRequestedBedCount(bedPreference, explicitRoomTypeQuery)
        if (requestedBeds != null) {
            val exactBedPool = capacityPool.filter { it.inferredBedCount == requestedBeds }
            if (exactBedPool.isNotEmpty()) {
                val chosen = selectPreferredFromPool(exactBedPool, bedPreference)
                return chosen.toQuoteMatch(nights = nights, isSubstitution = false, substitutionNote = "")
            }

            // Requested bed configuration is not available!
            val fallbackPool = if (requestedBeds == 1) {
                capacityPool.filter { (it.inferredBedCount ?: 0) >= 2 }.ifEmpty { capacityPool }
            } else {
                capacityPool
            }

            val chosen = when (substitutionPolicy) {
                RoomSubstitutionPolicy.QUOTE_LOWEST_AVAILABLE ->
                    fallbackPool.minWithOrNull(lowestRateCandidateComparator) ?: fallbackPool.first()
                RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED,
                RoomSubstitutionPolicy.NOTIFY_ONLY ->
                    fallbackPool.minWithOrNull(higherPricedCandidateComparator) ?: fallbackPool.first()
            }

            val dateSpan = if (checkInDate.isNotBlank() && checkOutDate.isNotBlank()) {
                " for $checkInDate → $checkOutDate"
            } else {
                ""
            }
            val requestedLabel = if (requestedBeds == 1) "1-bed" else "$requestedBeds-bed"
            val chosenBedsLabel = when (chosen.inferredBedCount) {
                1 -> "1-bed"
                2 -> "2-bed"
                null -> "available"
                else -> "${chosen.inferredBedCount}-bed"
            }
            val quoteText = buildQuoteSnippet(chosen.nightlyRate, chosen.totalAmount, nights, chosen.currency)
            val note = buildString {
                append("No $requestedLabel rooms are available$dateSpan")
                if (requestedBeds == 1 && chosen.inferredBedCount == 2) {
                    append(" — only 2-bed rooms are available")
                } else {
                    append(" — only $chosenBedsLabel options are available")
                }
                when (substitutionPolicy) {
                    RoomSubstitutionPolicy.NOTIFY_ONLY -> {
                        append(". Choose an available room below (e.g. ${chosen.room.roomTypeName}")
                        if (quoteText.isNotBlank()) append(", $quoteText")
                        append(").")
                    }
                    RoomSubstitutionPolicy.QUOTE_LOWEST_AVAILABLE -> {
                        append(". Quoting ${chosen.room.roomTypeName}")
                        if (quoteText.isNotBlank()) append(" ($quoteText)")
                        append(".")
                    }
                    RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED -> {
                        append(". Quoting the higher-priced ${chosen.room.roomTypeName}")
                        if (quoteText.isNotBlank()) append(" ($quoteText)")
                        append(".")
                    }
                }
            }

            return chosen.toQuoteMatch(
                nights = nights,
                isSubstitution = true,
                substitutionNote = note,
                autoSelected = substitutionPolicy != RoomSubstitutionPolicy.NOTIFY_ONLY
            )
        }

        // 3. No specific bed preference — pick best available room for the guest count
        val defaultChosen = capacityPool.minWithOrNull(lowestRateCandidateComparator) ?: capacityPool.first()
        return defaultChosen.toQuoteMatch(nights = nights, isSubstitution = false, substitutionNote = "")
    }

    private fun selectPreferredFromPool(
        pool: List<CandidateRoom>,
        bedPreference: String
    ): CandidateRoom {
        val pref = bedPreference.lowercase(Locale.US)
        val keywordMatches = when {
            pref.contains("king") -> pool.filter { it.room.roomTypeName.contains("king", ignoreCase = true) || it.room.description.contains("king", ignoreCase = true) }
            pref.contains("queen") -> pool.filter { it.room.roomTypeName.contains("queen", ignoreCase = true) || it.room.description.contains("queen", ignoreCase = true) }
            pref.contains("twin") -> pool.filter { it.room.roomTypeName.contains("twin", ignoreCase = true) || it.room.description.contains("twin", ignoreCase = true) }
            else -> emptyList()
        }
        val targetPool = keywordMatches.ifEmpty { pool }
        return targetPool.minWithOrNull(lowestRateCandidateComparator) ?: targetPool.first()
    }

    private fun buildQuoteSnippet(
        nightlyRate: Double?,
        totalAmount: Double?,
        nights: Int,
        currency: String
    ): String {
        if (nightlyRate == null) return ""
        val nightStr = CurrencyFormatter.format(nightlyRate, currency)
        val totalStr = totalAmount?.let { CurrencyFormatter.format(it, currency) }
        val nightWord = if (nights == 1) "night" else "nights"
        return if (totalStr != null) {
            "$nightStr/night, $totalStr est. total for $nights $nightWord"
        } else {
            "$nightStr/night"
        }
    }

    private data class CandidateRoom(
        val room: RoomTypeInfo,
        val ratePlan: RatePlan?,
        val inferredBedCount: Int?,
        val nightlyRate: Double?,
        val totalAmount: Double?,
        val currency: String
    ) {
        fun toQuoteMatch(
            nights: Int,
            isSubstitution: Boolean,
            substitutionNote: String,
            autoSelected: Boolean = true
        ): RoomQuoteMatch = RoomQuoteMatch(
            roomType = room,
            ratePlan = ratePlan,
            inferredBedCount = inferredBedCount,
            nightlyRate = nightlyRate,
            totalAmount = totalAmount,
            nights = nights,
            currency = currency,
            isSubstitution = isSubstitution,
            substitutionNote = substitutionNote,
            autoSelected = autoSelected
        )
    }
}
