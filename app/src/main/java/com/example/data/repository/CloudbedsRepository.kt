package com.example.data.repository

import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.PaymentReceipt
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.remote.CloudbedsApiClient
import com.example.data.remote.CloudbedsMcpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

open class CloudbedsRepository(
    private val apiClient: CloudbedsApiClient = CloudbedsApiClient(),
    private val mcpClient: CloudbedsMcpClient = CloudbedsMcpClient()
) {
    companion object {
        const val DEFAULT_PROPERTY_ID = "177810"
    }

    @Volatile
    private var cachedProperty: PropertySummary? = null

    @Volatile
    private var manualPropertyId: String? =
        CloudbedsApiClient.resolveOptionalPropertyId() ?: DEFAULT_PROPERTY_ID

    private val overrideGeneration = AtomicLong(0L)
    private val propertyMutex = Mutex()
    private val inFlightPropertyFetches = mutableMapOf<String, CompletableDeferred<Result<PropertySummary>>>()

    open fun isApiKeyConfigured(): Boolean = apiClient.isApiKeyConfigured()

    open fun maskedApiKey(): String = apiClient.maskedApiKey()

    open fun getCachedProperty(): PropertySummary? = cachedProperty

    open fun getOverridePropertyId(): String = manualPropertyId.orEmpty()

    open fun setOverridePropertyId(propertyId: String) {
        val cleaned = propertyId.trim().takeIf { it.isNotBlank() }
        overrideGeneration.incrementAndGet()
        manualPropertyId = cleaned
        if (cleaned != cachedProperty?.propertyId) {
            cachedProperty = null
        }
    }

    private data class PropertyFetchTicket(
        val deferred: CompletableDeferred<Result<PropertySummary>>,
        val isLeader: Boolean,
        val key: String,
        val targetId: String?,
        val fallbackCachedId: String?,
        val startGeneration: Long
    )

    private suspend fun resolvePropertyDetails(forceRefresh: Boolean = false): Result<PropertySummary> {
        val initialTargetId = manualPropertyId?.takeIf { it.isNotBlank() }
        if (!forceRefresh) {
            cachedProperty?.takeIf {
                it.propertyId.isNotBlank() && (initialTargetId == null || it.propertyId == initialTargetId)
            }?.let { return Result.success(it) }
        }

        val ticket: PropertyFetchTicket = propertyMutex.withLock {
            val targetId = manualPropertyId?.takeIf { it.isNotBlank() }
            if (!forceRefresh) {
                cachedProperty?.takeIf {
                    it.propertyId.isNotBlank() && (targetId == null || it.propertyId == targetId)
                }?.let { return Result.success(it) }
            }
            val key = targetId.orEmpty()
            val existing = inFlightPropertyFetches[key]
            if (existing != null) {
                PropertyFetchTicket(
                    deferred = existing,
                    isLeader = false,
                    key = key,
                    targetId = targetId,
                    fallbackCachedId = cachedProperty?.propertyId,
                    startGeneration = overrideGeneration.get()
                )
            } else {
                val created = CompletableDeferred<Result<PropertySummary>>()
                inFlightPropertyFetches[key] = created
                PropertyFetchTicket(
                    deferred = created,
                    isLeader = true,
                    key = key,
                    targetId = targetId,
                    fallbackCachedId = cachedProperty?.propertyId,
                    startGeneration = overrideGeneration.get()
                )
            }
        }

        if (!ticket.isLeader) {
            return ticket.deferred.await()
        }

        var fetchResult: Result<PropertySummary>? = null
        var failure: Throwable? = null
        try {
            val result = apiClient.getHotelDetails(ticket.targetId ?: ticket.fallbackCachedId)
            fetchResult = result
            return result
        } catch (t: Throwable) {
            failure = t
            throw t
        } finally {
            withContext(NonCancellable) {
                propertyMutex.withLock {
                    if (inFlightPropertyFetches[ticket.key] === ticket.deferred) {
                        inFlightPropertyFetches.remove(ticket.key)
                    }
                    val fetched = fetchResult?.getOrNull()
                    if (fetched != null &&
                        overrideGeneration.get() == ticket.startGeneration &&
                        manualPropertyId?.takeIf { it.isNotBlank() } == ticket.targetId
                    ) {
                        cachedProperty = fetched
                    }
                }
                val completedResult = fetchResult
                if (completedResult != null) {
                    ticket.deferred.complete(completedResult)
                } else {
                    ticket.deferred.completeExceptionally(
                        failure ?: CancellationException("Property details fetch cancelled")
                    )
                }
            }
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
        val propResult = resolvePropertyDetails(forceRefresh = false)
        val propId = explicitId ?: propResult.getOrNull()?.propertyId?.takeIf { it.isNotBlank() }
        val dashResult = apiClient.getDailyDashboardSummary(todayDate, propId)
        if (dashResult.isFailure && propResult.isFailure && explicitId == null) {
            val dashMsg = dashResult.exceptionOrNull()?.message.orEmpty()
            val propMsg = propResult.exceptionOrNull()?.message.orEmpty()
            val dashRoot = dashMsg.substringAfter(":", dashMsg).trim()
            val propRoot = propMsg.substringAfter(":", propMsg).trim()
            val combined = if (dashMsg.isNotBlank() && (propRoot.equals(dashRoot, ignoreCase = true) || dashMsg.contains(propMsg))) {
                dashMsg
            } else {
                listOfNotNull(
                    dashMsg.takeIf { it.isNotBlank() },
                    propMsg.takeIf { it.isNotBlank() }?.let { "property: $it" }
                ).joinToString(" | ")
            }
            return Result.failure(IllegalStateException(combined.ifBlank { "Unable to sync Cloudbeds dashboard." }))
        }
        return dashResult
    }

    open suspend fun refreshConnectionStatus(): CloudbedsConnectionStatus {
        val keyConfigured = apiClient.isApiKeyConfigured()
        val property = if (keyConfigured) {
            resolvePropertyDetails(forceRefresh = cachedProperty == null).getOrNull()
        } else {
            null
        }

        val mcpToolsResult = mcpClient.initializeAndListTools()
        return CloudbedsConnectionStatus(
            apiKeyConfigured = keyConfigured,
            maskedApiKey = apiClient.maskedApiKey(),
            property = property ?: cachedProperty,
            overridePropertyId = manualPropertyId.orEmpty(),
            mcpReachable = mcpToolsResult.isSuccess,
            mcpStatusMessage = mcpToolsResult.fold(
                onSuccess = { tools -> "Connected (${tools.size} MCP tools discovered)" },
                onFailure = { err -> err.localizedMessage ?: "MCP endpoint unreachable" }
            ),
            mcpTools = mcpToolsResult.getOrDefault(emptyList())
        )
    }

    open suspend fun getPropertyDetails(): Result<PropertySummary> {
        return resolvePropertyDetails(forceRefresh = true)
    }

    open suspend fun searchReservations(filter: ReservationSearchFilter): Result<List<ReservationSummary>> {
        return apiClient.getReservations(filter, resolvePropertyId())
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

    open suspend fun invokeMcpTool(toolName: String, arguments: JSONObject): Result<String> {
        return mcpClient.callTool(toolName, arguments)
    }
}
