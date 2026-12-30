package com.example.data.remote

import com.example.BuildConfig
import com.example.data.BookingRoomMatcher
import com.example.data.PmsDateUtils
import com.example.data.model.BookingDraft
import com.example.data.model.BookingSource
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.FolioTransaction
import com.example.data.model.FolioTransactionType
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CloudbedsApiClient(
    private val httpClient: OkHttpClient = sharedHttpClient,
    private val baseUrl: String = "https://api.cloudbeds.com/api/v1.3",
    private val apiKeyProvider: () -> String = { resolveDefaultCloudbedsApiKey() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    internal fun httpClientForTesting(): OkHttpClient = httpClient

    companion object {
        internal val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }

        private fun readBuildConfigStringField(fieldName: String): String =
            BuildConfig::class.java.fields
                .firstOrNull { field ->
                    field.name.equals(fieldName, ignoreCase = true) &&
                        field.type == String::class.java
                }
                ?.let { runCatching { it.get(null) as? String }.getOrNull() }
                ?.let(::sanitizeApiKey)
                .orEmpty()

        internal fun resolveDefaultCloudbedsApiKey(): String {
            val sanitizedPrimary = sanitizeApiKey(BuildConfig.CLOUDBEDS_API_KEY)
            if (sanitizedPrimary.isNotEmpty() && sanitizedPrimary != "MY_CLOUDBEDS_API_KEY") {
                return sanitizedPrimary
            }
            val alt = readBuildConfigStringField("CLOUDBEDS_API_KEY")
            return if (alt.isNotEmpty() && alt != "MY_CLOUDBEDS_API_KEY") alt else ""
        }

        internal fun sanitizeApiKey(raw: String): String {
            var cleaned = raw.trim()
            if ((cleaned.startsWith("\"") && cleaned.endsWith("\"")) ||
                (cleaned.startsWith("'") && cleaned.endsWith("'"))
            ) {
                cleaned = cleaned.substring(1, cleaned.length - 1).trim()
            }
            if (cleaned.startsWith("Bearer ", ignoreCase = true)) {
                cleaned = cleaned.substring(7).trim()
            }
            return cleaned
        }

        internal fun resolveOptionalPropertyId(): String? =
            readBuildConfigStringField("CLOUDBEDS_PROPERTY_ID")
                .takeIf { it.isNotBlank() && !it.startsWith("MY_") }

        internal fun sameRootCause(a: String, b: String): Boolean {
            val normA = a.substringAfter(":", a).trim()
            val normB = b.substringAfter(":", b).trim()
            return normA.isNotBlank() && normA.equals(normB, ignoreCase = true)
        }

        internal fun combineDistinctErrorMessages(
            vararg entries: Pair<String?, String?>,
            fallback: String
        ): String {
            val seen = mutableListOf<String>()
            val parts = mutableListOf<String>()
            for ((label, rawMessage) in entries) {
                val msg = rawMessage.orEmpty()
                if (msg.isBlank() || seen.any { sameRootCause(it, msg) || it.contains(msg) }) continue
                seen += msg
                parts += if (label.isNullOrBlank()) msg else "$label: $msg"
            }
            return parts.joinToString(" | ").ifBlank { fallback }
        }
    }

    @Volatile
    private var preferredBearerAuth: Boolean? = null

    private val propertiesWithoutGuestDetails: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun normalizePropertyCacheKey(propertyId: String?): String =
        propertyId?.trim()?.takeIf { it.isNotBlank() } ?: "__default__"


    fun isApiKeyConfigured(): Boolean {
        val key = sanitizeApiKey(apiKeyProvider())
        return key.isNotEmpty() && key != "MY_CLOUDBEDS_API_KEY"
    }

    internal fun currentConfiguredApiKey(): String {
        val key = sanitizeApiKey(apiKeyProvider())
        return if (key.isNotEmpty() && key != "MY_CLOUDBEDS_API_KEY") key else ""
    }

    fun maskedApiKey(): String {
        val key = sanitizeApiKey(apiKeyProvider())
        if (!isApiKeyConfigured()) return "Not connected"
        return if (key.length > 10) {
            "${key.take(5)}…${key.takeLast(4)}"
        } else {
            "Configured"
        }
    }

    fun resetAuthPreferences() {
        preferredBearerAuth = null
        propertiesWithoutGuestDetails.clear()
    }

    suspend fun verifyCredentials(
        candidateApiKey: String,
        propertyId: String? = null
    ): Result<PropertySummary> {
        val sanitizedKey = sanitizeApiKey(candidateApiKey)
        if (sanitizedKey.isBlank() || sanitizedKey == "MY_CLOUDBEDS_API_KEY") {
            return Result.failure(IllegalArgumentException("Please enter a valid Cloudbeds API key."))
        }
        val probeClient = CloudbedsApiClient(
            httpClient = httpClient,
            baseUrl = baseUrl,
            apiKeyProvider = { sanitizedKey }
        )
        return probeClient.getHotelDetails(propertyId?.trim()?.takeIf { it.isNotBlank() })
    }

    suspend fun getDailyDashboardSummary(
        todayDate: String,
        propertyId: String? = null
    ): Result<DailyDashboardSummary> = withContext(ioDispatcher) {
        runCatchingCancellable {
            requireConfiguredApiKey()

            // 0. Ensure propertyID is resolved (optional configured property ID -> API lookup)
            val explicitPropertyId = propertyId?.takeIf { it.isNotBlank() } ?: resolveOptionalPropertyId()
            val propAttempt = if (explicitPropertyId.isNullOrBlank()) {
                getHotelDetails(null)
            } else {
                null
            }
            val effectivePropertyId = explicitPropertyId
                ?: propAttempt?.getOrNull()?.propertyId?.takeIf { it.isNotBlank() }

            // If property lookup hit a terminal account/auth failure (e.g., user has no property access), surface it immediately
            val propErr = propAttempt?.exceptionOrNull()
            if (propErr != null && propErr.isTerminalOrAuthFailure(includeForbidden = false)) {
                throw propErr
            }

            // 1-3. Fetch dashboard metrics, room count, and today's arrivals concurrently once propertyID is known
            val (dashboardResult, roomsCount, todayArrivalsResult) = coroutineScope {
                val dashboardDeferred = async { fetchDashboardJson(effectivePropertyId, todayDate) }
                val roomsDeferred = async { fetchRoomsCount(effectivePropertyId) }
                val arrivalsDeferred = async {
                    getReservations(
                        filter = ReservationSearchFilter(
                            checkInFrom = todayDate,
                            checkInTo = todayDate
                        ),
                        propertyId = effectivePropertyId
                    )
                }
                Triple(
                    dashboardDeferred.await(),
                    roomsDeferred.await(),
                    arrivalsDeferred.await()
                )
            }

            val dashboardJson = dashboardResult.getOrNull()

            // Abort immediately on terminal auth/rate-limit/property-access failures on getDashboard
            val dashErr = dashboardResult.exceptionOrNull()
            if (dashErr != null && dashErr.isTerminalOrAuthFailure(includeForbidden = false)) {
                throw dashErr
            }

            val arrivalsErr = todayArrivalsResult.exceptionOrNull()
            val arrivalsHardFailure = arrivalsErr.isTerminalOrAuthFailure(includeForbidden = false)

            val dashOccupied = dashboardJson.optIntCompat(
                "roomsOccupied",
                "occupiedRooms",
                "occupied",
                "inHouseCount",
                "inHouse"
            )
            val dashInHouse = dashboardJson.optIntCompat(
                "inHouse",
                "inHouseCount",
                "inHouseGuests",
                "stayoversToday"
            )
            val dashDepartures = dashboardJson.optIntCompat(
                "departures",
                "departuresToday",
                "departureCount",
                "departuresConfirmed"
            )

            // 4. Only query checked_in reservations when getDashboard failed or omitted occupancy/in-house counts
            val needsInHouseFallback = dashOccupied == null || dashInHouse == null
            val needsDeparturesFallback = dashDepartures == null

            val (inHouseResult, departuresReservations) = if (dashboardResult.isFailure && todayArrivalsResult.isFailure) {
                val inHouseRes = if (arrivalsHardFailure) {
                    Result.failure(arrivalsErr!!)
                } else {
                    getReservations(
                        filter = ReservationSearchFilter(status = "checked_in"),
                        propertyId = effectivePropertyId
                    )
                }
                // Surface root failure if getDashboard failed AND fallback reservation endpoints also failed
                if (inHouseRes.isFailure) {
                    error(
                        combineDistinctErrorMessages(
                            null to dashboardResult.exceptionOrNull()?.message,
                            "arrivals" to todayArrivalsResult.exceptionOrNull()?.message,
                            "property" to propAttempt?.exceptionOrNull()?.message,
                            fallback = "Unable to fetch Cloudbeds dashboard metrics."
                        )
                    )
                }
                val departuresRes = if (needsDeparturesFallback && !arrivalsHardFailure) {
                    getReservations(
                        filter = ReservationSearchFilter(
                            checkOutFrom = todayDate,
                            checkOutTo = todayDate
                        ),
                        propertyId = effectivePropertyId
                    ).getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                inHouseRes to departuresRes
            } else {
                coroutineScope {
                    val inHouseDeferred = if (needsInHouseFallback && !arrivalsHardFailure) {
                        async<Result<List<ReservationSummary>>> {
                            getReservations(
                                filter = ReservationSearchFilter(status = "checked_in"),
                                propertyId = effectivePropertyId
                            )
                        }
                    } else {
                        null
                    }
                    val departuresDeferred = if (needsDeparturesFallback && !arrivalsHardFailure) {
                        async<List<ReservationSummary>> {
                            getReservations(
                                filter = ReservationSearchFilter(
                                    checkOutFrom = todayDate,
                                    checkOutTo = todayDate
                                ),
                                propertyId = effectivePropertyId
                            ).getOrDefault(emptyList())
                        }
                    } else {
                        null
                    }
                    val inHouseRes = when {
                        inHouseDeferred != null -> inHouseDeferred.await()
                        needsInHouseFallback && arrivalsHardFailure -> Result.failure(arrivalsErr!!)
                        else -> Result.success(emptyList())
                    }
                    val departuresRes = departuresDeferred?.await() ?: emptyList()
                    inHouseRes to departuresRes
                }
            }

            val todayArrivals = todayArrivalsResult.getOrDefault(emptyList())
            val inHouseReservations = inHouseResult.getOrDefault(emptyList())

            val occupiedFromDash = dashOccupied ?: inHouseReservations.size

            val totalRooms = dashboardJson.optIntCompat("totalRooms", "roomsTotal")
                ?.takeIf { it > 0 }
                ?: roomsCount.takeIf { it > 0 }
                ?: occupiedFromDash

            val availableRooms = dashboardJson.optIntCompat(
                "roomsAvailable",
                "availableRooms",
                "available"
            ) ?: (totalRooms - occupiedFromDash).coerceAtLeast(0)

            val dashOccupancy = dashboardJson.optPercentCompat(
                "percentageOccupied",
                "occupancyRate",
                "occupancyPercentage",
                "occupancy"
            )
            val computedOccupancy = dashOccupancy ?: if (totalRooms > 0) {
                (occupiedFromDash.toFloat() / totalRooms.toFloat()) * 100f
            } else {
                0f
            }

            val upcomingCheckIns = todayArrivals
                .filter {
                    it.status == ReservationStatus.CONFIRMED ||
                        it.status == ReservationStatus.PENDING ||
                        it.status == ReservationStatus.CHECKED_IN
                }
                .sortedWith(
                    compareBy<ReservationSummary> {
                        when (it.status) {
                            ReservationStatus.CONFIRMED, ReservationStatus.PENDING -> 0
                            ReservationStatus.CHECKED_IN -> 1
                            else -> 2
                        }
                    }.thenBy { it.guestName }
                )

            val arrivalsCount = dashboardJson.optIntCompat(
                "arrivalsConfirmed",
                "arrivalsToday",
                "arrivalCount",
                "arrivals"
            ) ?: todayArrivals.count {
                it.status == ReservationStatus.CONFIRMED ||
                    it.status == ReservationStatus.PENDING ||
                    it.status == ReservationStatus.CHECKED_IN
            }

            val departuresCount = dashDepartures ?: departuresReservations.count {
                it.status != ReservationStatus.CANCELED && it.status != ReservationStatus.NO_SHOW
            }

            val inHouseCount = dashInHouse ?: inHouseReservations.size

            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = computedOccupancy.coerceIn(0f, 100f),
                occupiedRooms = occupiedFromDash,
                totalRooms = totalRooms,
                availableRooms = availableRooms,
                inHouseCount = inHouseCount,
                arrivalsCount = arrivalsCount,
                departuresCount = departuresCount,
                upcomingCheckIns = upcomingCheckIns
            )
        }
    }

    private suspend fun fetchRoomsCount(propertyId: String?): Int =
        runCatchingCancellable {
            val roomsJson = getJson(
                endpoint = "getRooms",
                params = buildMap {
                    if (!propertyId.isNullOrBlank()) put("propertyID", propertyId)
                }
            )
            val arr = roomsJson.optJSONArray("data")
            var count = 0
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val entry = arr.optJSONObject(i) ?: continue
                    val nested = entry.optJSONArray("rooms")
                    count += nested?.length() ?: 1
                }
            }
            count
        }.getOrDefault(0)

    private suspend fun fetchDashboardJson(propertyId: String?, todayDate: String): Result<JSONObject> {
        val withDateParams = buildMap {
            if (!propertyId.isNullOrBlank()) put("propertyID", propertyId)
            if (todayDate.isNotBlank()) put("date", todayDate)
        }
        val withoutDateParams = buildMap {
            if (!propertyId.isNullOrBlank()) put("propertyID", propertyId)
        }
        val attempt = runCatchingCancellable {
            val json = getJson("getDashboard", withDateParams)
            extractDashboardObject(json)
                ?: error("Cloudbeds getDashboard returned an empty payload.")
        }
        if (attempt.isSuccess) {
            return attempt
        }
        val err = attempt.exceptionOrNull()

        // Do not retry without date on explicit auth (401/403), rate-limit (429), or account/property access rejections
        if (err != null && err.isTerminalOrAuthFailure(includeForbidden = true)) {
            return Result.failure(err)
        }

        // If parameter validation (HTTP 400) or empty payload occurred with date param, retry once without date
        val shouldRetryWithoutDate = withDateParams != withoutDateParams &&
            (err !is CloudbedsHttpException || err.httpCode == 400)
        if (shouldRetryWithoutDate) {
            val noDateAttempt = runCatchingCancellable {
                val json = getJson("getDashboard", withoutDateParams)
                extractDashboardObject(json)
                    ?: error("Cloudbeds getDashboard returned an empty payload.")
            }
            if (noDateAttempt.isSuccess) {
                return noDateAttempt
            }
        }
        return Result.failure(err ?: IllegalStateException("Cloudbeds getDashboard failed."))
    }

    private fun extractDashboardObject(json: JSONObject): JSONObject? {
        val obj = json.optJSONObject("data") ?: json.optJSONArray("data")?.optJSONObject(0)
        if (obj != null) return obj
        val hasTopLevelMetric = listOf(
            "roomsOccupied",
            "occupiedRooms",
            "totalRooms",
            "percentageOccupied",
            "occupancyRate",
            "arrivalsConfirmed",
            "arrivalsToday"
        ).any { json.has(it) }
        return if (hasTopLevelMetric) json else null
    }

    suspend fun getHotels(): Result<List<PropertySummary>> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val json = getJson(endpoint = "getHotels", params = emptyMap())
            val dataArray = json.optJSONArray("data")
            buildList {
                if (dataArray != null) {
                    for (i in 0 until dataArray.length()) {
                        dataArray.optJSONObject(i)?.let { add(parsePropertyJson(it)) }
                    }
                } else {
                    json.optJSONObject("data")?.let { add(parsePropertyJson(it)) }
                }
            }
        }
    }

    suspend fun getHotelDetails(propertyId: String? = null): Result<PropertySummary> =
        withContext(ioDispatcher) {
            runCatchingCancellable {
                // When propertyId is unknown, resolve via getHotels() first (1 call vs 400 loop on multi-property accounts)
                val resolvedFromList = if (propertyId.isNullOrBlank()) {
                    val hotelsResult = getHotels()
                    val firstHotel = hotelsResult.getOrNull()?.firstOrNull()
                    if (firstHotel != null) {
                        if (firstHotel.timezone.isNotBlank() && firstHotel.propertyName.isNotBlank()) {
                            return@runCatchingCancellable firstHotel
                        }
                        firstHotel
                    } else {
                        // Only skip getHotelDetails if getHotels failed with auth/rate-limit/property-access rejection
                        val err = hotelsResult.exceptionOrNull()
                        if (err != null && err.isTerminalOrAuthFailure(includeForbidden = true)) {
                            throw err
                        }
                        null
                    }
                } else {
                    null
                }

                val targetId = propertyId?.takeIf { it.isNotBlank() }
                    ?: resolvedFromList?.propertyId?.takeIf { it.isNotBlank() }

                val detailsAttempt = runCatchingCancellable {
                    val json = getJson(
                        endpoint = "getHotelDetails",
                        params = buildMap {
                            if (!targetId.isNullOrBlank()) put("propertyID", targetId)
                        }
                    )
                    val data = json.optJSONObject("data")
                        ?: json.optJSONArray("data")?.optJSONObject(0)
                        ?: error("Cloudbeds returned no property details.")
                    parsePropertyJson(data, fallbackPropertyId = targetId.orEmpty())
                }
                detailsAttempt.getOrNull()
                    ?: resolvedFromList
                    ?: throw (detailsAttempt.exceptionOrNull() ?: error("Cloudbeds returned no property details."))
            }
        }

    suspend fun getReservations(
        filter: ReservationSearchFilter,
        propertyId: String? = null,
        pageNumber: Int = 1,
        pageSize: Int = ReservationSearchPage.DEFAULT_PAGE_SIZE,
        includeGuestsDetails: Boolean = false
    ): Result<List<ReservationSummary>> = getReservationsPage(
        filter = filter,
        propertyId = propertyId,
        pageNumber = pageNumber,
        pageSize = pageSize,
        includeGuestsDetails = includeGuestsDetails
    ).map { it.reservations }

    suspend fun getReservationsPage(
        filter: ReservationSearchFilter,
        propertyId: String? = null,
        pageNumber: Int = 1,
        pageSize: Int = ReservationSearchPage.DEFAULT_PAGE_SIZE,
        includeGuestsDetails: Boolean = false
    ): Result<ReservationSearchPage> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val safePageNumber = pageNumber.coerceAtLeast(1)
            val safePageSize = pageSize.coerceIn(1, 100)

            // If exact reservationID is specified, try getReservation first for complete folio data
            if (safePageNumber == 1 &&
                filter.reservationId.isNotBlank() &&
                filter.guestName.isBlank() &&
                filter.checkInFrom.isBlank() &&
                filter.checkInTo.isBlank() &&
                filter.checkOutFrom.isBlank() &&
                filter.checkOutTo.isBlank() &&
                filter.status.isBlank()
            ) {
                val single = getReservation(filter.reservationId.trim(), propertyId).getOrNull()
                if (single != null) {
                    return@runCatchingCancellable ReservationSearchPage(
                        reservations = listOf(single),
                        pageNumber = 1,
                        pageSize = safePageSize,
                        pageCount = 1,
                        totalCount = 1,
                        isLocalFilterFallback = false
                    )
                }
            }

            val baseParams = buildMap {
                if (!propertyId.isNullOrBlank()) put("propertyID", propertyId.trim())
                if (filter.checkInFrom.isNotBlank()) put("checkInFrom", filter.checkInFrom.trim())
                if (filter.checkInTo.isNotBlank()) put("checkInTo", filter.checkInTo.trim())
                if (filter.checkOutFrom.isNotBlank()) put("checkOutFrom", filter.checkOutFrom.trim())
                if (filter.checkOutTo.isNotBlank()) put("checkOutTo", filter.checkOutTo.trim())
                if (filter.status.isNotBlank()) put("status", filter.status.trim())
                if (filter.reservationId.isNotBlank()) put("reservationID", filter.reservationId.trim())
                put("pageNumber", safePageNumber.toString())
                put("pageSize", safePageSize.toString())
            }

            val guestParams = buildGuestQueryParams(filter.guestName)
            var usedGuestParamFallback = false
            val propertyCacheKey = normalizePropertyCacheKey(propertyId)

            val json = fetchReservationsJsonWithFallback(
                baseParams = baseParams,
                guestParams = guestParams,
                includeGuestsDetails = includeGuestsDetails,
                propertyCacheKey = propertyCacheKey,
                onGuestParamFallback = { usedGuestParamFallback = true }
            )
            val dataArray = json.optJSONArray("data") ?: JSONArray()
            val all = buildList {
                for (i in 0 until dataArray.length()) {
                    val obj = dataArray.optJSONObject(i) ?: continue
                    add(parseReservationJson(obj))
                }
            }

            val rawPageCount = json.optIntCompat("count") ?: all.size
            val serverTotal = json.optIntCompat("total")

            // Apply precise client-side filtering for guestName & reservationId substring
            val queryName = filter.guestName.trim().replace(Regex("\\s+"), " ").lowercase()
            val queryTokens = queryName.split(Regex("\\s+")).filter { it.isNotBlank() }
            val queryId = filter.reservationId.trim().lowercase()
            val filtered = all.filter { res ->
                val matchesName = if (queryName.isBlank()) {
                    true
                } else {
                    val searchable = "${res.guestName} ${res.guestFirstName} ${res.guestLastName} ${res.guestEmail}".lowercase()
                    res.guestName.lowercase().contains(queryName) ||
                        res.guestFirstName.lowercase().contains(queryName) ||
                        res.guestLastName.lowercase().contains(queryName) ||
                        res.guestEmail.lowercase().contains(queryName) ||
                        (queryTokens.size > 1 && queryTokens.all { token -> searchable.contains(token) })
                }
                val matchesId = queryId.isBlank() ||
                    res.reservationId.lowercase().contains(queryId)
                matchesName && matchesId
            }

            // Detect hosts that silently ignore guest query parameters by returning non-matching rows
            val serverIgnoredGuestFilter = queryName.isNotBlank() &&
                !usedGuestParamFallback &&
                all.isNotEmpty() &&
                filtered.size < all.size
            val isLocalFallback = queryName.isNotBlank() && (usedGuestParamFallback || serverIgnoredGuestFilter)

            val effectiveTotal = when {
                serverTotal != null && !isLocalFallback -> maxOf(serverTotal, filtered.size)
                else -> serverTotal
            }

            ReservationSearchPage(
                reservations = filtered,
                pageNumber = safePageNumber,
                pageSize = safePageSize,
                pageCount = rawPageCount,
                totalCount = effectiveTotal,
                isLocalFilterFallback = isLocalFallback
            )
        }
    }

    private suspend fun fetchReservationsJson(
        params: Map<String, String>,
        includeGuestsDetails: Boolean,
        propertyCacheKey: String
    ): JSONObject {
        val shouldIncludeGuestDetails = includeGuestsDetails &&
            !propertiesWithoutGuestDetails.contains(propertyCacheKey)
        if (!shouldIncludeGuestDetails) {
            return getJson("getReservations", params, allowEmptyResultError = true)
        }
        return runCatchingCancellable {
            getJson(
                "getReservations",
                params + ("includeGuestsDetails" to "true"),
                allowEmptyResultError = true
            )
        }.getOrElse { err ->
            if (err.isTerminalOrAuthFailure(includeForbidden = true)) throw err
            val fallbackJson = getJson("getReservations", params, allowEmptyResultError = true)
            if (err is CloudbedsHttpException && err.httpCode == 400) {
                propertiesWithoutGuestDetails.add(propertyCacheKey)
            }
            fallbackJson
        }
    }

    private fun buildGuestQueryParams(rawGuestQuery: String): Map<String, String> {
        val trimmed = rawGuestQuery.trim()
        if (trimmed.isBlank()) return emptyMap()
        if (!trimmed.contains("@")) {
            val parts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.size >= 2) {
                return mapOf(
                    "firstName" to parts.first(),
                    "lastName" to parts.drop(1).joinToString(" ")
                )
            }
        }
        return mapOf("guestName" to trimmed)
    }

    private suspend fun fetchReservationsJsonWithFallback(
        baseParams: Map<String, String>,
        guestParams: Map<String, String>,
        includeGuestsDetails: Boolean,
        propertyCacheKey: String,
        onGuestParamFallback: () -> Unit
    ): JSONObject {
        if (guestParams.isEmpty()) {
            return fetchReservationsJson(
                params = baseParams,
                includeGuestsDetails = includeGuestsDetails,
                propertyCacheKey = propertyCacheKey
            )
        }

        val shouldIncludeGuestDetails = includeGuestsDetails &&
            !propertiesWithoutGuestDetails.contains(propertyCacheKey)
        val primaryParams = if (shouldIncludeGuestDetails) {
            baseParams + guestParams + ("includeGuestsDetails" to "true")
        } else {
            baseParams + guestParams
        }

        var retriedWithoutGuestParams = false
        val filteredJson = runCatchingCancellable {
            getJson("getReservations", primaryParams, allowEmptyResultError = true)
        }.getOrElse { err ->
            if (err.isTerminalOrAuthFailure(includeForbidden = true)) throw err

            val errMessage = err.message.orEmpty()
            val mentionsIncludeGuests = shouldIncludeGuestDetails &&
                errMessage.contains("includeGuestsDetails", ignoreCase = true)

            if (mentionsIncludeGuests) {
                runCatchingCancellable {
                    getJson("getReservations", baseParams + guestParams, allowEmptyResultError = true)
                }.fold(
                    onSuccess = { json ->
                        if (err is CloudbedsHttpException && err.httpCode == 400) {
                            propertiesWithoutGuestDetails.add(propertyCacheKey)
                        }
                        json
                    },
                    onFailure = { secondErr ->
                        if (secondErr.isTerminalOrAuthFailure(includeForbidden = true)) throw secondErr
                        retriedWithoutGuestParams = true
                        onGuestParamFallback()
                        val fallbackJson = getJson("getReservations", baseParams, allowEmptyResultError = true)
                        if (err is CloudbedsHttpException && err.httpCode == 400) {
                            propertiesWithoutGuestDetails.add(propertyCacheKey)
                        }
                        fallbackJson
                    }
                )
            } else {
                retriedWithoutGuestParams = true
                onGuestParamFallback()
                fetchReservationsJson(
                    params = baseParams,
                    includeGuestsDetails = includeGuestsDetails,
                    propertyCacheKey = propertyCacheKey
                )
            }
        }

        val filteredArray = filteredJson.optJSONArray("data")
        val hasFirstLastParams = guestParams.containsKey("firstName") || guestParams.containsKey("lastName")
        if (!retriedWithoutGuestParams &&
            hasFirstLastParams &&
            (filteredArray == null || filteredArray.length() == 0)
        ) {
            onGuestParamFallback()
            return fetchReservationsJson(
                params = baseParams,
                includeGuestsDetails = includeGuestsDetails,
                propertyCacheKey = propertyCacheKey
            )
        }

        return filteredJson
    }

    suspend fun getReservation(
        reservationId: String,
        propertyId: String? = null
    ): Result<ReservationSummary> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val json = getJson(
                endpoint = "getReservation",
                params = buildMap {
                    put("reservationID", reservationId.trim())
                    if (!propertyId.isNullOrBlank()) put("propertyID", propertyId)
                }
            )
            val data = json.optJSONObject("data")
                ?: error("Reservation $reservationId was not found.")
            parseReservationJson(data)
        }
    }

    suspend fun getSources(propertyId: String? = null): Result<List<BookingSource>> =
        withContext(ioDispatcher) {
            runCatchingCancellable {
                val json = getJson(
                    endpoint = "getSources",
                    params = buildMap {
                        if (!propertyId.isNullOrBlank()) put("propertyID", propertyId)
                    }
                )
                val data = json.optJSONArray("data") ?: JSONArray()
                buildList {
                    for (i in 0 until data.length()) {
                        val obj = data.optJSONObject(i) ?: continue
                        val id = obj.optString("sourceID")
                        val name = obj.optString("name", obj.optString("sourceName", id))
                        if (id.isNotBlank()) add(BookingSource(id, name))
                    }
                }
            }
        }

    suspend fun getRoomTypes(
        propertyId: String? = null,
        startDate: String? = null,
        endDate: String? = null
    ): Result<List<RoomTypeInfo>> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val cleanStart = startDate?.trim()?.takeIf { it.isNotBlank() }
            val cleanEnd = endDate?.trim()?.takeIf { it.isNotBlank() }
            val useAvailability = cleanStart != null && cleanEnd != null
            val params = buildMap {
                if (!propertyId.isNullOrBlank()) put("propertyID", propertyId)
                if (useAvailability) {
                    put("startDate", cleanStart!!)
                    put("endDate", cleanEnd!!)
                }
            }
            val json = if (useAvailability) {
                runCatchingCancellable { getJson("getAvailableRoomTypes", params) }.getOrElse {
                    getJson(
                        "getRoomTypes",
                        buildMap { if (!propertyId.isNullOrBlank()) put("propertyID", propertyId) }
                    )
                }
            } else {
                getJson("getRoomTypes", params)
            }
            val stayNights = if (useAvailability) {
                PmsDateUtils.calculateNights(cleanStart!!, cleanEnd!!).coerceAtLeast(1)
            } else {
                1
            }
            val list = mutableListOf<RoomTypeInfo>()
            val dataArray = json.optJSONArray("data")
            if (dataArray != null) {
                for (i in 0 until dataArray.length()) {
                    val item = dataArray.optJSONObject(i) ?: continue
                    // getAvailableRoomTypes may nest propertyRooms inside data[0]
                    val propertyRooms = item.optJSONArray("propertyRooms")
                    if (propertyRooms != null) {
                        for (j in 0 until propertyRooms.length()) {
                            propertyRooms.optJSONObject(j)?.let { list += parseRoomTypeJson(it, stayNights) }
                        }
                    } else {
                        list += parseRoomTypeJson(item, stayNights)
                    }
                }
            }
            list.distinctBy { it.roomTypeId }
        }
    }

    suspend fun getRatePlans(
        propertyId: String? = null,
        startDate: String? = null,
        endDate: String? = null,
        detailedRates: Boolean = false
    ): Result<List<RatePlan>> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val (effectiveStart, effectiveEnd) = PmsDateUtils.normalizeIsoDateRange(
                startDate = startDate,
                endDate = endDate
            )
            val baseParams = buildMap {
                if (!propertyId.isNullOrBlank()) put("propertyID", propertyId)
                put("startDate", effectiveStart)
                put("endDate", effectiveEnd)
                if (detailedRates) put("detailedRates", "true")
            }
            val json = getJson("getRatePlans", baseParams)
            val parsed = parseRatePlansResponse(json)
            if (!detailedRates && parsed.any { it.baseRate == null }) {
                val detailedJson = getJson("getRatePlans", baseParams + ("detailedRates" to "true"))
                parseRatePlansResponse(detailedJson)
            } else {
                parsed
            }
        }
    }

    private fun parseRatePlansResponse(json: JSONObject): List<RatePlan> {
        val dataArray = json.optJSONArray("data")
        val results = mutableListOf<RatePlan>()
        if (dataArray != null) {
            for (i in 0 until dataArray.length()) {
                val obj = dataArray.optJSONObject(i) ?: continue
                results += parseRatePlanJson(obj)
            }
        } else {
            val dataObj = json.optJSONObject("data")
            if (dataObj != null) {
                val keys = dataObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = dataObj.optJSONObject(key)
                    if (item != null) results += parseRatePlanJson(item, fallbackId = key)
                }
            }
        }
        return results.distinctBy { "${it.rateId}_${it.roomTypeId}" }
    }

    suspend fun postReservation(
        draft: BookingDraft,
        propertyId: String? = null
    ): Result<ReservationSummary> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val resolvedSourceId = draft.sourceId.ifBlank {
                getSources(propertyId).getOrNull()?.firstOrNull()?.sourceId ?: "s-2-1"
            }
            val formBuilder = FormBody.Builder().apply {
                if (!propertyId.isNullOrBlank()) add("propertyID", propertyId)
                add("sourceID", resolvedSourceId)
                add("startDate", draft.checkInDate.trim())
                add("endDate", draft.checkOutDate.trim())
                add("guestFirstName", draft.guestFirstName.trim())
                add("guestLastName", draft.guestLastName.trim())
                if (draft.guestEmail.isNotBlank()) add("guestEmail", draft.guestEmail.trim())
                if (draft.guestPhone.isNotBlank()) add("guestPhone", draft.guestPhone.trim())
                add("adults", draft.adults.coerceAtLeast(1).toString())
                add("children", draft.children.coerceAtLeast(0).toString())
                add("rooms[0][roomTypeID]", draft.roomTypeId.trim())
                add("rooms[0][quantity]", "1")
                add("rooms[0][startDate]", draft.checkInDate.trim())
                add("rooms[0][endDate]", draft.checkOutDate.trim())
                add("rooms[0][adults]", draft.adults.coerceAtLeast(1).toString())
                add("rooms[0][children]", draft.children.coerceAtLeast(0).toString())
                if (draft.ratePlanId.isNotBlank()) {
                    add("rooms[0][roomRateID]", draft.ratePlanId.trim())
                }
                if (draft.notes.isNotBlank()) {
                    add("notes", draft.notes.trim())
                }
            }

            val json = executeFormRequest("POST", "postReservation", formBuilder.build())
            val newId = json.optString("reservationID")
                .ifBlank { json.optJSONObject("data")?.optString("reservationID").orEmpty() }
            if (newId.isNotBlank()) {
                getReservation(newId, propertyId).getOrElse {
                    ReservationSummary(
                        reservationId = newId,
                        guestName = "${draft.guestFirstName} ${draft.guestLastName}".trim(),
                        guestFirstName = draft.guestFirstName,
                        guestLastName = draft.guestLastName,
                        guestEmail = draft.guestEmail,
                        guestPhone = draft.guestPhone,
                        status = ReservationStatus.CONFIRMED,
                        checkInDate = draft.checkInDate,
                        checkOutDate = draft.checkOutDate,
                        roomTypeName = draft.roomTypeName,
                        ratePlanName = draft.ratePlanName,
                        adults = draft.adults,
                        children = draft.children
                    )
                }
            } else {
                error("Reservation created, but Cloudbeds did not return a reservationID.")
            }
        }
    }

    suspend fun putReservation(
        reservationId: String,
        propertyId: String? = null,
        status: String? = null,
        guestFirstName: String? = null,
        guestLastName: String? = null,
        guestEmail: String? = null,
        guestPhone: String? = null,
        startDate: String? = null,
        endDate: String? = null,
        notes: String? = null
    ): Result<ReservationSummary> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val formBuilder = FormBody.Builder().apply {
                add("reservationID", reservationId.trim())
                if (!propertyId.isNullOrBlank()) add("propertyID", propertyId)
                if (!status.isNullOrBlank()) add("status", status.trim())
                if (!guestFirstName.isNullOrBlank()) add("guestFirstName", guestFirstName.trim())
                if (!guestLastName.isNullOrBlank()) add("guestLastName", guestLastName.trim())
                if (!guestEmail.isNullOrBlank()) add("guestEmail", guestEmail.trim())
                if (!guestPhone.isNullOrBlank()) add("guestPhone", guestPhone.trim())
                if (!startDate.isNullOrBlank()) add("startDate", startDate.trim())
                if (!endDate.isNullOrBlank()) add("endDate", endDate.trim())
                if (!notes.isNullOrBlank()) add("notes", notes.trim())
            }
            executeFormRequest("PUT", "putReservation", formBuilder.build())
            getReservation(reservationId, propertyId).getOrElse {
                ReservationSummary(
                    reservationId = reservationId,
                    guestName = listOfNotNull(guestFirstName, guestLastName).joinToString(" ")
                        .ifBlank { "Reservation #$reservationId" },
                    status = ReservationStatus.fromApi(status),
                    checkInDate = startDate.orEmpty(),
                    checkOutDate = endDate.orEmpty()
                )
            }
        }
    }

    suspend fun getTransactions(
        reservationId: String,
        propertyId: String? = null
    ): Result<List<FolioTransaction>> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val cleanedReservationId = reservationId.trim()
            require(cleanedReservationId.isNotEmpty()) { "Reservation ID is required to load a folio." }
            val params = buildMap {
                put("reservationID", cleanedReservationId)
                if (!propertyId.isNullOrBlank()) put("propertyID", propertyId)
            }
            val json = getJson("getTransactions", params, allowEmptyResultError = true)
            parseTransactionsJson(json, cleanedReservationId)
        }
    }

    suspend fun postPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String? = null,
        isDeposit: Boolean = false,
        propertyId: String? = null
    ): Result<PaymentReceipt> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val formBuilder = FormBody.Builder().apply {
                add("reservationID", reservationId.trim())
                if (!propertyId.isNullOrBlank()) add("propertyID", propertyId)
                add("type", paymentType.trim().lowercase())
                add("amount", String.format(java.util.Locale.US, "%.2f", amount))
                if (!description.isNullOrBlank()) add("description", description.trim())
                add("isDeposit", isDeposit.toString())
            }
            val json = executeFormRequest("POST", "postPayment", formBuilder.build())
            val data = json.optJSONObject("data")
            val txnId = json.optString("paymentID")
                .ifBlank { data?.optString("paymentID").orEmpty() }
                .ifBlank { data?.optString("transactionID").orEmpty() }
                .ifBlank { "TXN-${System.currentTimeMillis().toString().takeLast(6)}" }
            PaymentReceipt(
                transactionId = txnId,
                reservationId = reservationId.trim(),
                amount = amount,
                currency = data?.optString("currency", "USD") ?: "USD",
                paymentType = paymentType.trim(),
                isDeposit = isDeposit,
                note = description.orEmpty()
            )
        }
    }

    suspend fun postRateUpdate(
        rateId: String,
        startDate: String,
        endDate: String,
        rateAmount: Double? = null,
        propertyId: String? = null
    ): Result<String> = withContext(ioDispatcher) {
        runCatchingCancellable {
            val formBuilder = FormBody.Builder().apply {
                add("rateID", rateId.trim())
                if (!propertyId.isNullOrBlank()) add("propertyID", propertyId)
                add("startDate", startDate.trim())
                add("endDate", endDate.trim())
                if (rateAmount != null) {
                    add("rate", String.format(java.util.Locale.US, "%.2f", rateAmount))
                }
            }
            val json = executeFormRequest("POST", "postRate", formBuilder.build())
            json.optString("message", "Rate plan $rateId updated for $startDate to $endDate.")
        }
    }

    private class CloudbedsHttpException(
        val httpCode: Int,
        message: String,
        val isTerminal: Boolean = false,
        val isAuthOrAccessRejection: Boolean = false
    ) : IllegalStateException(message)

    private fun Throwable?.isTerminalOrAuthFailure(includeForbidden: Boolean = true): Boolean =
        this is CloudbedsHttpException &&
            (isTerminal || httpCode == 401 || httpCode == 429 || (includeForbidden && httpCode == 403))

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
        runCatching(block).onFailure { if (it is CancellationException) throw it }

    private suspend fun getJson(
        endpoint: String,
        params: Map<String, String>,
        allowEmptyResultError: Boolean = false
    ): JSONObject {
        val apiKey = requireConfiguredApiKey()
        val urlBuilder = "$baseUrl/$endpoint".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val url = urlBuilder.build()
        val requestBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", "BedDesk-Android/1.0")
        params["propertyID"]?.takeIf { it.isNotBlank() }?.let {
            requestBuilder.header("X-PROPERTY-ID", it)
        }
        return executeWithAuthFallback(requestBuilder.build(), endpoint, apiKey, allowEmptyResultError)
    }

    private suspend fun executeFormRequest(
        method: String,
        endpoint: String,
        body: RequestBody
    ): JSONObject {
        val apiKey = requireConfiguredApiKey()
        val builder = Request.Builder()
            .url("$baseUrl/$endpoint")
            .header("Accept", "application/json")
            .header("User-Agent", "BedDesk-Android/1.0")
        if (method == "PUT") builder.put(body) else builder.post(body)
        return executeWithAuthFallback(builder.build(), endpoint, apiKey, allowEmptyResultError = false)
    }

    private suspend fun executeWithAuthFallback(
        baseRequest: Request,
        endpoint: String,
        apiKey: String,
        allowEmptyResultError: Boolean
    ): JSONObject {
        val useBearerFirst = preferredBearerAuth ?: apiKey.startsWith("cbat_", ignoreCase = true)
        val firstRequest = applyAuthHeader(baseRequest, apiKey, useBearer = useBearerFirst)
        val firstAttempt = executeRawWithRateLimitRetry(firstRequest)
        val firstParsed = runCatchingCancellable { firstAttempt.requireJson(endpoint, allowEmptyResultError) }
        if (firstParsed.isSuccess) {
            preferredBearerAuth = useBearerFirst
            return firstParsed.getOrThrow()
        }

        val firstErr = firstParsed.exceptionOrNull()
        val shouldTryFallbackAuth = firstAttempt.httpCode == 401 ||
            (firstAttempt.httpCode == 403 && preferredBearerAuth == null) ||
            (firstAttempt.isSuccessful && preferredBearerAuth == null && firstErr is CloudbedsHttpException && firstErr.isAuthOrAccessRejection)

        if (shouldTryFallbackAuth) {
            val fallbackBearer = !useBearerFirst
            val retryRequest = applyAuthHeader(baseRequest, apiKey, useBearer = fallbackBearer)
            val retryAttempt = executeRawWithRateLimitRetry(retryRequest)
            val retryParsed = runCatchingCancellable { retryAttempt.requireJson(endpoint, allowEmptyResultError) }
            if (retryParsed.isSuccess) {
                preferredBearerAuth = fallbackBearer
                return retryParsed.getOrThrow()
            }
            // Preserve the more informative primary error (e.g., 403 scope or HTTP 200 Cloudbeds message) if fallback only returned 401
            if ((firstAttempt.httpCode == 403 || firstAttempt.isSuccessful) &&
                (retryAttempt.httpCode == 401 || retryAttempt.httpCode == 403)
            ) {
                throw firstErr!!
            }
            throw retryParsed.exceptionOrNull()!!
        }
        throw firstErr!!
    }

    private fun applyAuthHeader(request: Request, apiKey: String, useBearer: Boolean): Request {
        val builder = request.newBuilder()
            .removeHeader("X-API-KEY")
            .removeHeader("x-api-key")
            .removeHeader("Authorization")
        return if (useBearer) {
            builder.header("Authorization", "Bearer $apiKey").build()
        } else {
            builder.header("x-api-key", apiKey).build()
        }
    }

    private data class RawApiResult(
        val httpCode: Int,
        val isSuccessful: Boolean,
        val contentType: String,
        val rawBody: String
    ) {
        fun requireJson(endpoint: String, allowEmptyResultError: Boolean): JSONObject {
            val trimmed = rawBody.trim()
            if (!isSuccessful) {
                val parsedMsg = if (trimmed.startsWith("{")) {
                    runCatching {
                        val obj = JSONObject(trimmed)
                        listOf("message", "error_description", "error", "detail")
                            .firstNotNullOfOrNull { key ->
                                obj.optNonNullString(key).takeIf { it.isNotBlank() }
                            }
                    }.getOrNull()
                } else {
                    null
                }
                val detail = parsedMsg?.takeIf { it.isNotBlank() }
                    ?: trimmed.take(200).ifBlank { "Empty HTTP error body" }
                if (allowEmptyResultError && httpCode == 404 && isEmptySearchMessage(detail)) {
                    return JSONObject().put("success", true).put("data", JSONArray())
                }
                throw CloudbedsHttpException(
                    httpCode = httpCode,
                    message = "Cloudbeds $endpoint failed (HTTP $httpCode): $detail",
                    isTerminal = httpCode == 401 || httpCode == 429,
                    isAuthOrAccessRejection = httpCode == 401 || httpCode == 403
                )
            }

            if (trimmed.isEmpty()) return JSONObject()
            if (!trimmed.startsWith("{")) {
                throw CloudbedsHttpException(
                    httpCode = httpCode,
                    message = "Cloudbeds $endpoint returned non-JSON (HTTP $httpCode, $contentType): ${trimmed.take(140)}"
                )
            }
            val json = JSONObject(trimmed)
            if (json.has("success") && !json.optBoolean("success", true)) {
                val msg = json.optNonNullString("message", "Unknown Cloudbeds API error")
                    .ifBlank { "Unknown Cloudbeds API error" }
                if (allowEmptyResultError && isEmptySearchMessage(msg)) {
                    return JSONObject().put("success", true).put("data", JSONArray())
                }
                val isAccessRejection = isPropertyOrAccountAccessMessage(msg)
                val guidance = if (isAccessRejection) {
                    "\n\nFix in Cloudbeds: open Account → Apps & Marketplace → API Credentials, confirm the key belongs to an active Admin user with access to your property (and required scopes), or generate a new API key and update it in Property Connection."
                } else {
                    ""
                }
                throw CloudbedsHttpException(
                    httpCode = httpCode,
                    message = "Cloudbeds $endpoint rejected: $msg$guidance",
                    isTerminal = isAccessRejection,
                    isAuthOrAccessRejection = isAccessRejection || isTokenRejectionMessage(msg)
                )
            }
            return json
        }

        private fun isEmptySearchMessage(msg: String): Boolean {
            val lower = msg.lowercase()
            return lower.contains("no reservation") ||
                lower.contains("no transaction") ||
                lower.contains("no records") ||
                (lower.contains("not found") && (lower.contains("reservation") || lower.contains("transaction")))
        }

        private fun isPropertyOrAccountAccessMessage(msg: String): Boolean {
            val lower = msg.lowercase()
            return lower.contains("does not have access") ||
                lower.contains("not active anymore") ||
                lower.contains("invalid status") ||
                lower.contains("none of the included property")
        }

        private fun isTokenRejectionMessage(msg: String): Boolean {
            val lower = msg.lowercase()
            return lower.contains("access_token") ||
                lower.contains("api key") ||
                lower.contains("unauthorized") ||
                lower.contains("invalid token")
        }
    }

    private suspend fun executeRawWithRateLimitRetry(request: Request): RawApiResult {
        val first = executeRaw(request)
        if (first.httpCode != 429) return first.result
        val waitMs = first.retryAfterMs.coerceIn(300L, 1500L)
        delay(waitMs)
        return executeRaw(request).result
    }

    private data class RawResponseWithRetry(
        val result: RawApiResult,
        val retryAfterMs: Long
    ) {
        val httpCode: Int get() = result.httpCode
    }

    private suspend fun executeRaw(request: Request): RawResponseWithRetry {
        val call = httpClient.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (!continuation.isActive) {
                        response.close()
                        return
                    }
                    try {
                        val parsed = response.use { res ->
                            val rawBody = res.body?.string().orEmpty()
                            val retryAfterSeconds = res.header("Retry-After")?.trim()?.toLongOrNull()
                            val retryAfterMs = (retryAfterSeconds ?: 1L) * 1000L
                            RawResponseWithRetry(
                                result = RawApiResult(
                                    httpCode = res.code,
                                    isSuccessful = res.isSuccessful,
                                    contentType = res.header("Content-Type").orEmpty(),
                                    rawBody = rawBody
                                ),
                                retryAfterMs = retryAfterMs
                            )
                        }
                        if (continuation.isActive) {
                            continuation.resume(parsed)
                        }
                    } catch (t: Throwable) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(t)
                        }
                    }
                }
            })
        }
    }

    private fun requireConfiguredApiKey(): String {
        val key = sanitizeApiKey(apiKeyProvider())
        if (key.isBlank() || key == "MY_CLOUDBEDS_API_KEY") {
            error("No Cloudbeds property connected. Open Property Connection to enter your Cloudbeds API key.")
        }
        return key
    }

    private fun parsePropertyJson(data: JSONObject, fallbackPropertyId: String = ""): PropertySummary {
        val currencyObj = data.optJSONObject("propertyCurrency")
        val currencyCode = currencyObj?.optNonNullString("currencyCode", "")
            ?.takeIf { it.isNotBlank() }
            ?: data.optNonNullString("propertyCurrency", "").takeIf { it.isNotBlank() && !it.startsWith("{") }
            ?: "USD"
        val currencySymbol = currencyObj?.optNonNullString("currencySymbol", "$")?.ifBlank { "$" } ?: "$"
        return PropertySummary(
            propertyId = data.optNonNullString("propertyID", fallbackPropertyId).ifBlank { fallbackPropertyId },
            propertyName = data.optNonNullString("propertyName", "Cloudbeds Property")
                .ifBlank { "Cloudbeds Property" },
            currencyCode = currencyCode,
            currencySymbol = currencySymbol,
            timezone = data.optNonNullString("propertyTimezone", "")
        )
    }

    private fun JSONObject?.optIntCompat(vararg keys: String): Int? {
        if (this == null) return null
        for (key in keys) {
            if (!has(key) || isNull(key)) continue
            val raw = optString(key, "").trim()
            if (raw.isNotEmpty()) {
                raw.toDoubleOrNull()?.let { return it.toInt() }
            }
            val num = optInt(key, Int.MIN_VALUE)
            if (num != Int.MIN_VALUE) return num
        }
        return null
    }

    private fun JSONObject?.optPercentCompat(vararg keys: String): Float? {
        if (this == null) return null
        for (key in keys) {
            if (!has(key) || isNull(key)) continue
            val raw = optString(key, "").replace("%", "").trim()
            raw.toFloatOrNull()?.takeIf { !it.isNaN() }?.let { return it }
            val num = optDouble(key, Double.NaN)
            if (!num.isNaN()) return num.toFloat()
        }
        return null
    }

    private fun parseTransactionsJson(
        json: JSONObject,
        fallbackReservationId: String
    ): List<FolioTransaction> {
        val rawArray = json.optJSONArray("data")
            ?: json.optJSONObject("data")?.let { dataObj ->
                dataObj.optJSONArray("transactions")
                    ?: dataObj.optJSONArray("records")
                    ?: dataObj.optJSONArray("items")
            }
            ?: json.optJSONArray("transactions")
            ?: return emptyList()

        val parsed = mutableListOf<IndexedValue<FolioTransaction>>()
        for (i in 0 until rawArray.length()) {
            val obj = rawArray.optJSONObject(i) ?: continue
            val item = parseTransactionItemJson(obj, fallbackReservationId, i)
            // Never display rows explicitly associated with another reservation.
            if (!item.isDeleted && item.reservationId.trim() == fallbackReservationId) {
                parsed += IndexedValue(i, item)
            }
        }

        return parsed
            .sortedWith(
                compareBy<IndexedValue<FolioTransaction>>(
                    { it.value.dateTime.isBlank() },
                    { it.value.dateTime },
                    { it.index }
                )
            )
            .map { it.value }
    }

    private fun parseTransactionItemJson(
        obj: JSONObject,
        fallbackReservationId: String,
        index: Int
    ): FolioTransaction {
        val txnId = obj.optNonNullString("transactionID")
            .ifBlank { obj.optNonNullString("id") }
            .ifBlank { obj.optNonNullString("paymentID") }
            .ifBlank { "TXN-${index + 1}" }
        val resId = obj.optNonNullString("reservationID", fallbackReservationId)
            .ifBlank { fallbackReservationId }
        val dateTime = obj.optNonNullString("transactionDateTime")
            .ifBlank { obj.optNonNullString("transactionDateTimeUTC") }
            .ifBlank { obj.optNonNullString("dateTime") }
            .ifBlank { obj.optNonNullString("date") }
            .ifBlank { obj.optNonNullString("createdAt") }
        val description = obj.optNonNullString("description")
            .ifBlank { obj.optNonNullString("itemDescription") }
            .ifBlank { obj.optNonNullString("notes") }
            .ifBlank { obj.optNonNullString("transactionCode") }
            .ifBlank { "Folio item" }
        val category = obj.optNonNullString("category")
            .ifBlank { obj.optNonNullString("categoryName") }
            .ifBlank { obj.optNonNullString("transactionCategory") }
            .ifBlank { obj.optNonNullString("transactionCode") }
        val rawAmount = obj.optDoubleOrNull("amount")
            ?: obj.optDoubleOrNull("total")
            ?: obj.optDoubleOrNull("value")
            ?: 0.0
        val currency = obj.optNonNullString("currency", "USD").ifBlank { "USD" }
        val isDeleted = obj.optBoolean("isDeleted", false) ||
            obj.optNonNullString("isDeleted").equals("true", ignoreCase = true) ||
            obj.optNonNullString("isDeleted") == "1"

        val typeSignal = listOf(
            obj.optNonNullString("transactionType"),
            obj.optNonNullString("transactionCategory"),
            category,
            description
        ).joinToString(" ").lowercase()

        val (txnType, isDebit) = when {
            typeSignal.contains("refund") -> FolioTransactionType.REFUND to false
            typeSignal.contains("payment") || typeSignal.contains("credit") ->
                FolioTransactionType.PAYMENT to false
            typeSignal.contains("tax") -> FolioTransactionType.TAX to (rawAmount >= 0.0)
            typeSignal.contains("fee") -> FolioTransactionType.FEE to (rawAmount >= 0.0)
            typeSignal.contains("adjust") || typeSignal.contains("discount") ->
                FolioTransactionType.ADJUSTMENT to (rawAmount >= 0.0)
            typeSignal.contains("debit") || typeSignal.contains("charge") || typeSignal.contains("room") ->
                FolioTransactionType.CHARGE to (rawAmount >= 0.0)
            rawAmount < 0.0 -> FolioTransactionType.PAYMENT to false
            else -> FolioTransactionType.CHARGE to true
        }

        return FolioTransaction(
            transactionId = txnId,
            reservationId = resId,
            dateTime = dateTime,
            description = description,
            category = category,
            amount = kotlin.math.abs(rawAmount),
            currency = currency,
            transactionType = txnType,
            isDebit = isDebit,
            isDeleted = isDeleted
        )
    }

    private fun parseReservationJson(obj: JSONObject): ReservationSummary {
        val firstName = obj.optString("guestFirstName", "")
        val lastName = obj.optString("guestLastName", "")
        val fullName = obj.optString("guestName", "")
            .ifBlank { "$firstName $lastName".trim() }
            .ifBlank { "Unnamed Guest" }

        // Extract room info from assigned / unassigned / rooms arrays
        val roomsArr = obj.optJSONArray("rooms")
            ?: obj.optJSONArray("assigned")
            ?: obj.optJSONArray("unassigned")
        val firstRoom = roomsArr?.optJSONObject(0)
        val roomTypeName = firstRoom?.optString("roomTypeName", "")
            ?.ifBlank { obj.optString("roomTypeName", "") }
            ?: obj.optString("roomTypeName", "")
        val roomName = firstRoom?.optString("roomName", "")
            ?.ifBlank { obj.optString("roomName", "") }
            ?: obj.optString("roomName", "")
        val ratePlanName = firstRoom?.optString("ratePlanName", "")
            ?.ifBlank { obj.optString("ratePlanName", "") }
            ?: obj.optString("ratePlanName", "")

        val balanceObj = obj.optJSONObject("balanceDetailed")
        val total = obj.optDouble("total", Double.NaN).takeIf { !it.isNaN() }
            ?: obj.optDouble("grandTotal", Double.NaN).takeIf { !it.isNaN() }
            ?: balanceObj?.optDouble("grandTotal", 0.0) ?: 0.0
        val paid = obj.optDouble("paid", Double.NaN).takeIf { !it.isNaN() }
            ?: balanceObj?.optDouble("paid", 0.0) ?: 0.0
        val balance = obj.optDouble("balance", Double.NaN).takeIf { !it.isNaN() }
            ?: (total - paid).coerceAtLeast(0.0)

        return ReservationSummary(
            reservationId = obj.optString("reservationID", ""),
            guestName = fullName,
            guestFirstName = firstName,
            guestLastName = lastName,
            guestEmail = obj.optString("guestEmail", ""),
            guestPhone = obj.optString("guestPhone", obj.optString("guestCellPhone", "")),
            status = ReservationStatus.fromApi(obj.optString("status")),
            checkInDate = obj.optString("startDate", ""),
            checkOutDate = obj.optString("endDate", ""),
            roomTypeName = roomTypeName,
            roomName = roomName,
            ratePlanName = ratePlanName,
            adults = obj.optInt("adults", firstRoom?.optInt("adults", 1) ?: 1),
            children = obj.optInt("children", firstRoom?.optInt("children", 0) ?: 0),
            totalAmount = total,
            paidAmount = paid,
            balanceDue = balance,
            currency = obj.optString("currency", "USD"),
            notes = obj.optString("notes", "")
        )
    }

    private fun parseRoomTypeJson(obj: JSONObject, stayNights: Int = 1): RoomTypeInfo {
        val roomName = obj.optNonNullString("roomTypeName")
            .ifBlank { obj.optNonNullString("roomTypeNameShort", "Room Type") }
        val rawDesc = obj.optNonNullString("roomTypeDescription")
            .ifBlank { obj.optNonNullString("description") }
            .replace(Regex("<[^>]*>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val featuresText = buildString {
            val featuresArr = obj.optJSONArray("roomTypeFeatures")
            if (featuresArr != null) {
                for (i in 0 until featuresArr.length()) {
                    val entry = featuresArr.optString(i, "").trim()
                    if (entry.isNotBlank()) {
                        if (isNotEmpty()) append(", ")
                        append(entry)
                    }
                }
            } else {
                val featuresObj = obj.optJSONObject("roomTypeFeatures")
                if (featuresObj != null) {
                    val keys = featuresObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = featuresObj.optNonNullString(k)
                        if (v.isNotBlank()) {
                            if (isNotEmpty()) append(", ")
                            append(v)
                        }
                    }
                }
            }
        }
        val combinedDesc = listOf(rawDesc, featuresText).filter { it.isNotBlank() }.joinToString(" • ")

        // Extract per-night rate from roomRateDetailed when present; otherwise fall back to roomRate/rate
        val detailedRates = obj.optJSONArray("roomRateDetailed") ?: obj.optJSONArray("rates")
        val detailedNightlyAvg = detailedRates?.let { arr ->
            val dailyValues = (0 until arr.length()).mapNotNull { idx ->
                val dayObj = arr.optJSONObject(idx) ?: return@mapNotNull null
                dayObj.optDoubleOrNull("rate")
                    ?: dayObj.optDoubleOrNull("roomRate")
            }
            if (dailyValues.isNotEmpty()) dailyValues.average() else null
        }
        val rawTopRate = obj.optDoubleOrNull("roomRate")
            ?: obj.optDoubleOrNull("defaultRate")
            ?: obj.optDoubleOrNull("rate")
        // Cloudbeds getAvailableRoomTypes returns roomRate as total stay price when roomRateDetailed is also included,
        // or when totalRate matches roomRate over multiple nights.
        val topNightlyRate = when {
            detailedNightlyAvg != null -> detailedNightlyAvg
            rawTopRate != null && stayNights > 1 && obj.has("roomRateID") && obj.optDoubleOrNull("roomRate") != null &&
                obj.optNonNullString("isTotalRate").equals("true", ignoreCase = true) -> rawTopRate / stayNights
            else -> rawTopRate
        }

        val explicitBedCount = obj.optInt("bedCount", -1).takeIf { it > 0 }
            ?: obj.optInt("beds", -1).takeIf { it > 0 }
        val inferredBeds = explicitBedCount ?: BookingRoomMatcher.inferBedCount(roomName, combinedDesc)

        return RoomTypeInfo(
            roomTypeId = obj.optNonNullString("roomTypeID"),
            roomTypeName = roomName,
            maxGuests = obj.optInt("maxGuests", 2),
            roomsAvailable = obj.optInt("roomsAvailable", obj.optInt("roomTypeUnits", 0)),
            defaultRate = topNightlyRate,
            currency = obj.optNonNullString("currency", "USD").ifBlank { "USD" },
            description = combinedDesc,
            bedCount = inferredBeds
        )
    }

    private fun parseRatePlanJson(obj: JSONObject, fallbackId: String = ""): RatePlan {
        val rateId = obj.optNonNullString("rateID")
            .ifBlank { obj.optNonNullString("ratePlanID") }
            .ifBlank { fallbackId }
        val publicName = obj.optNonNullString("ratePlanNamePublic")
        val name = obj.optNonNullString("ratePlanNamePrivate")
            .ifBlank { publicName }
            .ifBlank { obj.optNonNullString("ratePlanName") }
            .ifBlank { obj.optNonNullString("name") }
            .ifBlank { "Rate Plan $rateId" }

        val detailedArray = obj.optJSONArray("rates")
            ?: obj.optJSONArray("roomRateDetailed")
            ?: obj.optJSONArray("roomRates")
        val firstDetailed = detailedArray?.optJSONObject(0)

        val baseRate = obj.optDoubleOrNull("roomRate")
            ?: obj.optDoubleOrNull("rate")
            ?: obj.optDoubleOrNull("baseRate")
            ?: obj.optDoubleOrNull("totalRate")
            ?: firstDetailed?.optDoubleOrNull("rate")
            ?: firstDetailed?.optDoubleOrNull("roomRate")
            ?: firstDetailed?.optDoubleOrNull("totalRate")

        val isDerived = obj.optBoolean("isDerived", false)
        val derivedVal = obj.optNonNullString("derivedValue")
        val derivedType = obj.optNonNullString("derivedType")
        val derivedRule = if (isDerived && derivedVal.isNotBlank()) {
            "$derivedVal ${derivedType.ifBlank { "" }}".trim()
        } else {
            ""
        }

        val minLos = obj.optInt("minLos", -1).takeIf { it > 0 }
            ?: firstDetailed?.optInt("minLos", -1)?.takeIf { it > 0 }
        val maxLos = obj.optInt("maxLos", -1).takeIf { it > 0 }
            ?: firstDetailed?.optInt("maxLos", -1)?.takeIf { it > 0 }
        val stopSell = firstDetailed?.optBoolean("stopSell", false)
            ?: obj.optBoolean("stopSell", false)
        val isActive = obj.optBoolean("isActive", true) && !stopSell

        return RatePlan(
            rateId = rateId,
            name = name,
            publicName = publicName,
            description = obj.optNonNullString("ratePlanDescription")
                .ifBlank { obj.optNonNullString("description") },
            roomTypeId = obj.optNonNullString("roomTypeID"),
            roomTypeName = obj.optNonNullString("roomTypeName"),
            baseRate = baseRate,
            currency = obj.optNonNullString("currency", "USD").ifBlank { "USD" },
            isDerived = isDerived,
            derivedRule = derivedRule,
            cancellationPolicy = obj.optNonNullString("cancellationPolicy"),
            mealPlan = obj.optNonNullString("mealPlan"),
            minLos = minLos,
            maxLos = maxLos,
            isActive = isActive
        )
    }
}

private fun JSONObject.optDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val d = optDouble(key, Double.NaN)
    if (!d.isNaN()) return d
    return optString(key, "").trim().toDoubleOrNull()
}

private fun JSONObject.optNonNullString(key: String, fallback: String = ""): String {
    if (!has(key) || isNull(key)) return fallback
    val value = optString(key, fallback)
    return if (value.equals("null", ignoreCase = true)) fallback else value
}

