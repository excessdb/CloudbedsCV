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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
    httpClient: OkHttpClient = sharedHttpClient,
    private val baseUrl: String = resolveDefaultProxyPmsBaseUrl(),
    private val authProvider: ProxyAuthProvider = FirebaseProxyAuthProvider(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    // Never forward Firebase Auth or App Check headers to a redirect target.
    private val httpClient = if (httpClient.followRedirects) {
        httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
    } else {
        httpClient
    }

    internal fun httpClientForTesting(): OkHttpClient = httpClient

    // A timed-out payment or booking may already have reached the PMS.
    private val mutationClient by lazy {
        this.httpClient.newBuilder().retryOnConnectionFailure(false).build()
    }

    companion object {
        private val HTML_TAG_REGEX = Regex("<[^>]*>")
        private val WHITESPACE_REGEX = Regex("\\s+")

        const val HEADER_APP_CHECK = "X-Firebase-AppCheck"

        internal val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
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
                ?.trim()
                ?.trim('"', '\'')
                ?.trimEnd('/')
                .orEmpty()

        internal fun isSecureProxyUrl(value: String): Boolean {
            val url = value.toHttpUrlOrNull() ?: return false
            val host = url.host.trimEnd('.')
            return url.isHttps && host.isNotBlank() &&
                url.username.isEmpty() && url.password.isEmpty() &&
                url.query == null && url.fragment == null &&
                host != "your-pms-proxy.example.com" &&
                host != "cloudbeds.com" && !host.endsWith(".cloudbeds.com")
        }

        internal fun resolveProxyBaseUrl(): String {
            val raw = readBuildConfigStringField("PMS_PROXY_BASE_URL")
            return raw.takeIf { isSecureProxyUrl(it) }.orEmpty()
        }

        internal fun resolveDefaultProxyPmsBaseUrl(): String {
            val origin = resolveProxyBaseUrl()
            return if (origin.isNotEmpty()) "$origin/api/v1.3" else ""
        }

        internal fun resolveProxyMcpUrl(proxyOrigin: String = resolveProxyBaseUrl()): String {
            val cleaned = proxyOrigin.trim().trimEnd('/')
            return if (isSecureProxyUrl(cleaned)) {
                "$cleaned/mcp"
            } else {
                ""
            }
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

    private val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    private val propertiesWithoutGuestDetails: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun normalizePropertyCacheKey(propertyId: String?): String =
        propertyId?.trim()?.takeIf { it.isNotBlank() } ?: "__default__"

    fun isProxyConfigured(): Boolean = isSecureProxyUrl(normalizedBaseUrl)

    fun isStaffSignedIn(): Boolean = authProvider.isSignedIn()

    fun currentStaffEmail(): String? = authProvider.currentUserEmail()

    suspend fun signInStaff(email: String, password: String): Result<String> =
        authProvider.signInWithEmailAndPassword(email, password)

    fun signOutStaff() {
        authProvider.signOut()
        resetAuthPreferences()
    }

    fun proxyEndpointLabel(): String =
        if (isProxyConfigured()) normalizedBaseUrl else "Not configured (set PMS_PROXY_BASE_URL)"

    /**
     * Returns true when the backend proxy URL is configured and a staff user is signed in.
     * Cloudbeds API keys are never stored on the device.
     */
    fun isApiKeyConfigured(): Boolean = isProxyConfigured() && authProvider.isSignedIn()

    /**
     * Returns a non-sensitive authentication status summary for display in the connection sheet.
     */
    fun maskedApiKey(): String = when {
        !isProxyConfigured() -> "Proxy URL not configured"
        !authProvider.isSignedIn() -> "Staff sign-in required"
        else -> authProvider.currentUserEmail()?.let { "Proxy Auth ($it)" } ?: "Proxy Auth Active"
    }

    fun resetAuthPreferences() {
        propertiesWithoutGuestDetails.clear()
    }

    suspend fun getDailyDashboardSummary(
        todayDate: String,
        propertyId: String? = null
    ): Result<DailyDashboardSummary> = withContext(ioDispatcher) {
        runCatchingCancellable {
            requireConfiguredProxy()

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

            // 4. Always fetch the in-house and departure queues for the dashboard tabs, unless the
            // arrivals lookup already hit a terminal account or rate-limit failure
            val checkedInFilter = ReservationSearchFilter(status = "checked_in")
            val departuresFilter = ReservationSearchFilter(
                checkOutFrom = todayDate,
                checkOutTo = todayDate
            )

            val (inHouseResult, departuresResult) = if (dashboardResult.isFailure && todayArrivalsResult.isFailure) {
                val inHouseRes = if (arrivalsHardFailure) {
                    Result.failure(arrivalsErr!!)
                } else {
                    getReservations(filter = checkedInFilter, propertyId = effectivePropertyId)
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
                inHouseRes to getReservations(filter = departuresFilter, propertyId = effectivePropertyId)
            } else if (arrivalsHardFailure) {
                Result.failure<List<ReservationSummary>>(arrivalsErr!!) to
                    Result.failure<List<ReservationSummary>>(arrivalsErr)
            } else {
                coroutineScope {
                    val inHouseDeferred = async {
                        getReservations(filter = checkedInFilter, propertyId = effectivePropertyId)
                    }
                    val departuresDeferred = async {
                        getReservations(filter = departuresFilter, propertyId = effectivePropertyId)
                    }
                    inHouseDeferred.await() to departuresDeferred.await()
                }
            }

            val todayArrivals = todayArrivalsResult.getOrDefault(emptyList())
            val inHouseReservations = inHouseResult.getOrDefault(emptyList())
            val todayDepartures = departuresResult.getOrDefault(emptyList())

            val inHouseGuests = inHouseReservations
                .filter {
                    it.status != ReservationStatus.CANCELED &&
                        it.status != ReservationStatus.NO_SHOW &&
                        it.status != ReservationStatus.CHECKED_OUT
                }
                .sortedBy { it.guestName }

            val departures = todayDepartures
                .filter {
                    it.status != ReservationStatus.CANCELED &&
                        it.status != ReservationStatus.NO_SHOW
                }
                .sortedWith(
                    compareBy<ReservationSummary> {
                        when (it.status) {
                            ReservationStatus.CHECKED_IN -> 0
                            ReservationStatus.CONFIRMED, ReservationStatus.PENDING -> 1
                            ReservationStatus.CHECKED_OUT -> 2
                            else -> 3
                        }
                    }.thenBy { it.guestName }
                )

            val occupiedFromDash = dashOccupied ?: inHouseGuests.size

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
            ) ?: upcomingCheckIns.size

            val departuresCount = dashDepartures ?: departures.size

            val inHouseCount = dashInHouse ?: inHouseGuests.size

            DailyDashboardSummary(
                dateLabel = todayDate,
                occupancyPercent = computedOccupancy.coerceIn(0f, 100f),
                occupiedRooms = occupiedFromDash,
                totalRooms = totalRooms,
                availableRooms = availableRooms,
                inHouseCount = inHouseCount,
                arrivalsCount = arrivalsCount,
                departuresCount = departuresCount,
                upcomingCheckIns = upcomingCheckIns,
                departures = departures,
                inHouseGuests = inHouseGuests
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
        minLos: Int? = null,
        maxLos: Int? = null,
        stopSell: Boolean? = null,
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
                if (minLos != null) add("minLos", minLos.toString())
                if (maxLos != null) add("maxLos", maxLos.toString())
                if (stopSell != null) add("stopSell", if (stopSell) "1" else "0")
            }
            val json = executeFormRequest("POST", "postRate", formBuilder.build())
            json.optString("message", "Rate plan $rateId updated for $startDate to $endDate.")
        }
    }

    private class CloudbedsHttpException(
        val httpCode: Int,
        message: String,
        val isTerminal: Boolean = false
    ) : IllegalStateException(message)

    private fun Throwable?.isTerminalOrAuthFailure(includeForbidden: Boolean = true): Boolean =
        this is ProxyAuthException ||
            (this is CloudbedsHttpException &&
                (isTerminal || httpCode == 401 || httpCode == 429 || (includeForbidden && httpCode == 403)))

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
        runCatching(block).onFailure { if (it is CancellationException) throw it }

    private suspend fun getJson(
        endpoint: String,
        params: Map<String, String>,
        allowEmptyResultError: Boolean = false
    ): JSONObject {
        val activeBase = requireConfiguredProxy()
        val urlBuilder = "$activeBase/$endpoint".toHttpUrl().newBuilder()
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
        return executeWithProxyAuth(requestBuilder.build(), endpoint, allowEmptyResultError)
    }

    private suspend fun executeFormRequest(
        method: String,
        endpoint: String,
        body: RequestBody
    ): JSONObject {
        val activeBase = requireConfiguredProxy()
        val builder = Request.Builder()
            .url("$activeBase/$endpoint")
            .header("Accept", "application/json")
            .header("User-Agent", "BedDesk-Android/1.0")
        val singleUseBody = object : RequestBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun writeTo(sink: okio.BufferedSink) = body.writeTo(sink)
            override fun isOneShot() = true
        }
        if (method == "PUT") builder.put(singleUseBody) else builder.post(singleUseBody)
        return executeWithProxyAuth(builder.build(), endpoint, allowEmptyResultError = false)
    }

    private suspend fun executeWithProxyAuth(
        baseRequest: Request,
        endpoint: String,
        allowEmptyResultError: Boolean
    ): JSONObject {
        val initialTokens = authProvider.getAuthTokens(forceRefresh = false)
        val firstRequest = applyProxyAuthHeaders(baseRequest, initialTokens)
        if (firstRequest.method != "GET") {
            // Requiring a new confirmation is safer than replaying a mutation.
            return executeRaw(firstRequest).result.requireJson(endpoint, allowEmptyResultError)
        }
        val firstAttempt = executeRawWithRateLimitRetry(firstRequest)
        if (firstAttempt.httpCode == 401) {
            val refreshedTokens = authProvider.getAuthTokens(forceRefresh = true)
            val retryRequest = applyProxyAuthHeaders(baseRequest, refreshedTokens)
            val retryAttempt = executeRawWithRateLimitRetry(retryRequest)
            return retryAttempt.requireJson(endpoint, allowEmptyResultError)
        }
        return firstAttempt.requireJson(endpoint, allowEmptyResultError)
    }

    private fun applyProxyAuthHeaders(request: Request, tokens: ProxyAuthTokens): Request {
        return request.newBuilder()
            .removeHeader("X-API-KEY")
            .removeHeader("x-api-key")
            .removeHeader("Authorization")
            .removeHeader(HEADER_APP_CHECK)
            .header("Authorization", "Bearer ${tokens.idToken}")
            .header(HEADER_APP_CHECK, tokens.appCheckToken)
            .build()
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
                val errorObj = if (trimmed.startsWith("{")) {
                    runCatching { JSONObject(trimmed) }.getOrNull()
                } else {
                    null
                }
                val parsedMsg = errorObj?.let { obj ->
                    listOf("message", "error_description", "error", "detail")
                        .firstNotNullOfOrNull { key ->
                            obj.optNonNullString(key).takeIf { it.isNotBlank() }
                        }
                }
                val errorCode = errorObj?.optNonNullString("error").orEmpty()
                val detail = parsedMsg?.takeIf { it.isNotBlank() }
                    ?: trimmed.take(200).ifBlank { "Empty HTTP error body" }
                if (allowEmptyResultError && httpCode == 404 && isEmptySearchMessage(detail)) {
                    return JSONObject().put("success", true).put("data", JSONArray())
                }
                if (httpCode == 403) {
                    val isProxyRbacDenial = errorCode.equals("property_access_denied", ignoreCase = true) ||
                        errorCode.equals("staff_role_required", ignoreCase = true) ||
                        detail.contains("not authorized to access property", ignoreCase = true)
                    throw CloudbedsHttpException(
                        httpCode = httpCode,
                        message = "Property access denied (HTTP 403): $detail. Verify that your signed-in staff account is authorized for this property.",
                        isTerminal = isProxyRbacDenial
                    )
                }
                throw CloudbedsHttpException(
                    httpCode = httpCode,
                    message = "Cloudbeds $endpoint failed (HTTP $httpCode): $detail",
                    isTerminal = httpCode == 401 || httpCode == 429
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
                    "\n\nFix: verify that your signed-in staff account has property access and that the backend proxy's server-side Cloudbeds credential is authorized for this property."
                } else {
                    ""
                }
                throw CloudbedsHttpException(
                    httpCode = httpCode,
                    message = "Cloudbeds $endpoint rejected: $msg$guidance",
                    isTerminal = isAccessRejection || isTokenRejectionMessage(msg)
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
        val client = if (request.method == "GET") httpClient else mutationClient
        val call = client.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            ProxyAuthException(
                                message = "PMS backend proxy is unreachable (${e.localizedMessage ?: "network error"}). Verify PMS_PROXY_BASE_URL and network connectivity.",
                                reason = ProxyAuthException.Reason.PROXY_UNREACHABLE,
                                cause = e
                            )
                        )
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

    private fun requireConfiguredProxy(): String {
        if (!isProxyConfigured()) {
            throw ProxyAuthException(
                message = "PMS_PROXY_BASE_URL is not configured. Set PMS_PROXY_BASE_URL in .env to your authenticated HTTPS backend proxy URL and rebuild.",
                reason = ProxyAuthException.Reason.PROXY_NOT_CONFIGURED
            )
        }
        return normalizedBaseUrl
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
            .replace(HTML_TAG_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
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

