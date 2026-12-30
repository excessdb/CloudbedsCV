package com.example.data.repository

import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.CloudbedsConnectionStore
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.FolioTransaction
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.remote.CloudbedsApiClient
import com.example.data.remote.CloudbedsMcpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

open class CloudbedsRepository(
    private val apiClient: CloudbedsApiClient = CloudbedsApiClient(),
    private val mcpClient: CloudbedsMcpClient = CloudbedsMcpClient(),
    private val connectionStore: CloudbedsConnectionStore? = null
) {
    private val initialConnection = connectionStore?.load()?.takeIf { apiClient.isApiKeyConfigured() }

    private class InFlightLookup(
        val key: String,
        val deferred: Deferred<Result<PropertySummary>>,
        var activeWaiters: Int = 0
    )

    @Volatile
    private var cachedProperty: PropertySummary? = initialConnection?.verifiedProperty

    @Volatile
    private var manualPropertyId: String? =
        initialConnection?.propertyId?.takeIf { it.isNotBlank() }
            ?: CloudbedsApiClient.resolveOptionalPropertyId()

    private val propertyEpoch = AtomicLong(0L)
    private val propertyMutex = Mutex()
    private val lookupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightLookups = mutableMapOf<String, InFlightLookup>()

    open fun isApiKeyConfigured(): Boolean = apiClient.isApiKeyConfigured()

    open fun isProxyConfigured(): Boolean = apiClient.isProxyConfigured()

    open fun isStaffSignedIn(): Boolean = apiClient.isStaffSignedIn()

    open fun currentStaffEmail(): String? = apiClient.currentStaffEmail()

    open fun proxyEndpointLabel(): String = apiClient.proxyEndpointLabel()

    open fun maskedApiKey(): String = apiClient.maskedApiKey()

    open suspend fun signInStaff(email: String, password: String): Result<String> =
        apiClient.signInStaff(email, password)

    open fun signOutStaff() {
        apiClient.signOutStaff()
        disconnect()
    }

    open fun getCachedProperty(): PropertySummary? = cachedProperty

    open fun getOverridePropertyId(): String = manualPropertyId.orEmpty()

    @Synchronized
    open fun setOverridePropertyId(propertyId: String) {
        val cleaned = propertyId.trim().takeIf { it.isNotBlank() }
        val previous = manualPropertyId
        manualPropertyId = cleaned
        if (cleaned != previous) {
            propertyEpoch.incrementAndGet()
        }
        if (cleaned != cachedProperty?.propertyId) {
            cachedProperty = null
        }
        connectionStore?.savePropertySelection(cleaned.orEmpty(), cachedProperty)
    }

    /** Verify through the authenticated proxy before replacing the active selection. */
    open suspend fun testAndConnect(propertyId: String?): Result<PropertySummary> {
        if (!apiClient.isApiKeyConfigured()) {
            return Result.failure(IllegalStateException("Sign in with an authorized staff account."))
        }
        val epoch = propertyEpoch.get()
        val requested = propertyId?.trim()?.takeIf { it.isNotBlank() }
        return apiClient.getHotelDetails(requested).mapCatching { verified ->
            val id = verified.propertyId.trim()
            require(id.isNotBlank() && (requested == null || requested == id)) {
                "The proxy did not verify the requested property."
            }
            synchronized(this) {
                check(propertyEpoch.get() == epoch && apiClient.isApiKeyConfigured()) {
                    "The staff session or property changed. Please try again."
                }
                propertyEpoch.incrementAndGet()
                manualPropertyId = id
                cachedProperty = verified
                connectionStore?.savePropertySelection(id, verified)
                apiClient.resetAuthPreferences()
                mcpClient.clearSession()
            }
            verified
        }
    }

    @Synchronized
    open fun disconnect() {
        mcpClient.clearSession()
        connectionStore?.clear()
        manualPropertyId = null
        cachedProperty = null
        propertyEpoch.incrementAndGet()
        apiClient.resetAuthPreferences()
    }

    private suspend fun resolvePropertyDetails(forceRefresh: Boolean = false): Result<PropertySummary> {
        val fastTargetId = manualPropertyId?.takeIf { it.isNotBlank() }
        if (!forceRefresh) {
            cachedProperty?.takeIf {
                it.propertyId.isNotBlank() && (fastTargetId == null || it.propertyId == fastTargetId)
            }?.let { return Result.success(it) }
        }

        val lookup = propertyMutex.withLock {
            val targetId = manualPropertyId?.takeIf { it.isNotBlank() }
            val startEpoch = propertyEpoch.get()
            if (!forceRefresh) {
                cachedProperty?.takeIf {
                    it.propertyId.isNotBlank() && (targetId == null || it.propertyId == targetId)
                }?.let { return Result.success(it) }
            }
            val lookupKey = "$startEpoch:${targetId.orEmpty()}"
            val existing = inFlightLookups[lookupKey]?.takeIf { it.deferred.isActive }

            if (existing != null) {
                existing.activeWaiters++
                existing
            } else {
                val requestPropertyId = targetId ?: cachedProperty?.propertyId
                lateinit var created: InFlightLookup
                val deferred = lookupScope.async(start = CoroutineStart.LAZY) {
                    var result: Result<PropertySummary>? = null
                    try {
                        val fetched = apiClient.getHotelDetails(requestPropertyId)
                        result = fetched
                        fetched
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Result.failure<PropertySummary>(t).also { result = it }
                    } finally {
                        withContext(NonCancellable) {
                            propertyMutex.withLock {
                                if (inFlightLookups[lookupKey] === created) {
                                    inFlightLookups.remove(lookupKey)
                                }
                                result?.getOrNull()?.let { summary ->
                                    synchronized(this@CloudbedsRepository) {
                                        val currentTargetId = manualPropertyId?.takeIf { it.isNotBlank() }
                                        if (currentTargetId == targetId && propertyEpoch.get() == startEpoch) {
                                            cachedProperty = summary
                                            val activeId = currentTargetId ?: summary.propertyId.takeIf { it.isNotBlank() }
                                            if (activeId != null) {
                                                connectionStore?.savePropertySelection(activeId, summary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                created = InFlightLookup(
                    key = lookupKey,
                    deferred = deferred,
                    activeWaiters = 1
                )
                inFlightLookups[lookupKey] = created
                deferred.start()
                created
            }
        }

        return try {
            lookup.deferred.await()
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                propertyMutex.withLock {
                    lookup.activeWaiters--
                    if (lookup.activeWaiters <= 0) {
                        if (inFlightLookups[lookup.key] === lookup) {
                            inFlightLookups.remove(lookup.key)
                        }
                        lookup.deferred.cancel()
                    }
                }
            }
            throw e
        }
    }

    private suspend fun resolvePropertyId(): String? {
        manualPropertyId?.takeIf { it.isNotBlank() }?.let { return it }
        val existing = cachedProperty?.propertyId?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        if (!apiClient.isApiKeyConfigured()) return null
        return resolvePropertyDetails(forceRefresh = false).getOrNull()?.propertyId?.takeIf { it.isNotBlank() }
    }

    open suspend fun getDailyDashboard(todayDate: String): Result<DailyDashboardSummary> {
        if (!apiClient.isApiKeyConfigured()) {
            return apiClient.getDailyDashboardSummary(todayDate, null)
        }
        val explicitId = manualPropertyId?.takeIf { it.isNotBlank() }
        if (explicitId != null) {
            val hasMatchingCache = cachedProperty?.let {
                it.propertyId.isNotBlank() && it.propertyId == explicitId
            } == true
            if (hasMatchingCache) {
                return apiClient.getDailyDashboardSummary(todayDate, explicitId)
            }
            return coroutineScope {
                val propDeferred = async { resolvePropertyDetails(forceRefresh = false) }
                val dashDeferred = async { apiClient.getDailyDashboardSummary(todayDate, explicitId) }
                val dashResult = dashDeferred.await()
                propDeferred.await()
                dashResult
            }
        }

        val propResult = resolvePropertyDetails(forceRefresh = false)
        val propId = propResult.getOrNull()?.propertyId?.takeIf { it.isNotBlank() }
        val dashResult = apiClient.getDailyDashboardSummary(todayDate, propId)
        if (dashResult.isFailure && propResult.isFailure) {
            val combined = CloudbedsApiClient.combineDistinctErrorMessages(
                null to dashResult.exceptionOrNull()?.message,
                "property" to propResult.exceptionOrNull()?.message,
                fallback = "Unable to sync Cloudbeds dashboard."
            )
            return Result.failure(IllegalStateException(combined))
        }
        return dashResult
    }

    open suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus {
        val keyConfigured = apiClient.isApiKeyConfigured()
        val property = if (keyConfigured) {
            resolvePropertyDetails(forceRefresh = false).getOrNull()
        } else {
            null
        }

        val mcpToolsResult = if (keyConfigured) mcpClient.initializeAndListTools()
            else Result.failure(IllegalStateException("Staff sign-in required."))
        return CloudbedsConnectionStatus(
            apiKeyConfigured = keyConfigured,
            maskedApiKey = apiClient.maskedApiKey(),
            property = if (keyConfigured) property ?: cachedProperty else null,
            overridePropertyId = manualPropertyId.orEmpty(),
            mcpReachable = mcpToolsResult.isSuccess,
            mcpStatusMessage = mcpToolsResult.fold(
                onSuccess = { tools -> "Connected (${tools.size} MCP tools discovered)" },
                onFailure = { err -> err.localizedMessage ?: "MCP proxy unreachable" }
            ),
            mcpTools = mcpToolsResult.getOrDefault(emptyList()),
            proxyBaseUrl = apiClient.proxyEndpointLabel(),
            mcpEndpointUrl = mcpClient.endpointUrl().ifBlank { "Proxy MCP endpoint not configured" },
            proxyConfigured = apiClient.isProxyConfigured(),
            staffSignedIn = apiClient.isStaffSignedIn(),
            staffEmail = apiClient.currentStaffEmail()
        )
    }

    open suspend fun getPropertyDetails(): Result<PropertySummary> {
        return resolvePropertyDetails(forceRefresh = true)
    }

    open suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        return searchReservationsPage(filter, pageNumber = 1).map { it.reservations }
    }

    open suspend fun searchReservationsPage(
        filter: ReservationSearchFilter,
        pageNumber: Int = 1,
        pageSize: Int = com.example.data.model.ReservationSearchPage.DEFAULT_PAGE_SIZE
    ): Result<com.example.data.model.ReservationSearchPage> {
        return apiClient.getReservationsPage(
            filter = filter,
            propertyId = resolvePropertyId(),
            includeGuestsDetails = true,
            pageNumber = pageNumber,
            pageSize = pageSize
        )
    }

    open suspend fun getReservationDetails(reservationId: String): Result<ReservationSummary> {
        return apiClient.getReservation(reservationId, resolvePropertyId())
    }

    open suspend fun createReservation(draft: BookingDraft): Result<ReservationSummary> {
        return apiClient.postReservation(draft, resolvePropertyId())
    }

    open suspend fun updateReservation(
        reservationId: String,
        status: String? = null,
        guestFirstName: String? = null,
        guestLastName: String? = null,
        guestEmail: String? = null,
        guestPhone: String? = null,
        startDate: String? = null,
        endDate: String? = null,
        notes: String? = null
    ): Result<ReservationSummary> {
        return apiClient.putReservation(
            reservationId = reservationId,
            propertyId = resolvePropertyId(),
            status = status,
            guestFirstName = guestFirstName,
            guestLastName = guestLastName,
            guestEmail = guestEmail,
            guestPhone = guestPhone,
            startDate = startDate,
            endDate = endDate,
            notes = notes
        )
    }

    open suspend fun checkInReservation(reservationId: String): Result<ReservationSummary> {
        return updateReservation(reservationId = reservationId, status = "checked_in")
    }

    open suspend fun checkOutReservation(reservationId: String): Result<ReservationSummary> {
        return updateReservation(reservationId = reservationId, status = "checked_out")
    }

    open suspend fun getRatePlans(
        startDate: String? = null,
        endDate: String? = null
    ): Result<List<RatePlan>> {
        return apiClient.getRatePlans(resolvePropertyId(), startDate, endDate)
    }

    open suspend fun updateRatePlan(
        rateId: String,
        startDate: String,
        endDate: String,
        rateAmount: Double? = null,
        minLos: Int? = null,
        maxLos: Int? = null,
        stopSell: Boolean? = null
    ): Result<String> {
        return apiClient.postRateUpdate(
            rateId = rateId,
            startDate = startDate,
            endDate = endDate,
            rateAmount = rateAmount,
            minLos = minLos,
            maxLos = maxLos,
            stopSell = stopSell,
            propertyId = resolvePropertyId()
        )
    }

    open suspend fun getRoomTypes(
        startDate: String? = null,
        endDate: String? = null
    ): Result<List<RoomTypeInfo>> {
        return apiClient.getRoomTypes(resolvePropertyId(), startDate, endDate)
    }

    open suspend fun getTransactions(reservationId: String): Result<List<FolioTransaction>> {
        return apiClient.getTransactions(reservationId, resolvePropertyId())
    }

    open suspend fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String? = null,
        isDeposit: Boolean = false
    ): Result<PaymentReceipt> {
        return apiClient.postPayment(
            reservationId = reservationId,
            amount = amount,
            paymentType = paymentType,
            description = description,
            isDeposit = isDeposit,
            propertyId = resolvePropertyId()
        )
    }

    open suspend fun invokeMcpTool(
        toolName: String,
        arguments: JSONObject,
        confirmedByManager: Boolean = false
    ): Result<String> {
        return mcpClient.callTool(
            toolName = toolName,
            arguments = arguments,
            confirmedByManager = confirmedByManager
        )
    }
}
