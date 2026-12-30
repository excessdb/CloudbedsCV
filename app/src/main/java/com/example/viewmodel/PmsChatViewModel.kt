package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.BookingRoomMatcher
import com.example.data.CurrencyFormatter
import com.example.data.PaymentReceiptFormatter
import com.example.data.PmsDateUtils
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.AdminSettingsStore
import com.example.data.model.BookingDraft
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.KeywordCommandRule
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomSubstitutionPolicy
import com.example.data.model.RoomTypeInfo
import com.example.data.remote.CloudbedsMcpClient
import com.example.data.repository.CloudbedsRepository
import com.example.ui.presenter.HospitalityCopyPresenter
import com.example.ui.presenter.PresentedError
import com.example.ui.state.ActiveSheet
import com.example.ui.state.ChatAttachment
import com.example.ui.state.ChatMessage
import com.example.ui.state.ErrorRecoveryAction
import com.example.ui.state.FolioSheetState
import com.example.ui.state.MessageSender
import com.example.ui.state.PendingActionStatus
import com.example.ui.state.PendingPmsAction
import com.example.ui.state.PendingReservationAction
import com.example.ui.state.PmsChatUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "PmsChatViewModel"
private const val STREAM_FLUSH_INTERVAL_MS = 50L

data class StreamingReplyState(
    val messageId: String? = null,
    val text: String = ""
)

private val timeLabelFormatter = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("HH:mm", Locale.US)
}

class PmsChatViewModel(
    private val repository: CloudbedsRepository = CloudbedsRepository(),
    private val aiOrchestrator: BedDeskAiOrchestrator = BedDeskAiOrchestrator(),
    private val adminSettingsStore: AdminSettingsStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val hasLocalAdminSettingsEdit = AtomicBoolean(false)
    private val isDashboardRefreshInFlight = AtomicBoolean(false)

    // Bumped when the property connection changes, so late replies for the old one are dropped
    private val connectionGeneration = AtomicInteger(0)

    private val _uiState = MutableStateFlow(
        PmsChatUiState(
            connectionStatus = com.example.data.model.CloudbedsConnectionStatus(
                apiKeyConfigured = repository.isApiKeyConfigured(),
                maskedApiKey = repository.maskedApiKey(),
                property = repository.getCachedProperty(),
                overridePropertyId = repository.getOverridePropertyId(),
                proxyBaseUrl = repository.proxyEndpointLabel(),
                proxyConfigured = repository.isProxyConfigured(),
                staffSignedIn = repository.isStaffSignedIn(),
                staffEmail = repository.currentStaffEmail()
            ),
            adminSettings = AdminAutomationSettings()
        )
    )
    val uiState: StateFlow<PmsChatUiState> = _uiState.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _streamingReplyState = MutableStateFlow(StreamingReplyState())
    val streamingReplyState: StateFlow<StreamingReplyState> = _streamingReplyState.asStateFlow()

    init {
        loadSavedAdminSettings()
        appendAssistantMessage(
            text = "Welcome to BedDesk. Ask me to search reservations, start a guided booking, review rate plans, check guests in or out, or record a payment.",
            toolBadge = HospitalityCopyPresenter.badgeForAiReply()
        )
        refreshConnectionStatus()
        if (repository.isApiKeyConfigured()) {
            refreshDashboard(postToChat = false)
        }
    }

    private fun loadSavedAdminSettings() {
        val store = adminSettingsStore ?: return
        viewModelScope.launch {
            val loaded = withContext(ioDispatcher) {
                store.load()
            }
            if (!hasLocalAdminSettingsEdit.get()) {
                _uiState.update { it.copy(adminSettings = loaded) }
            }
        }
    }

    fun updateInputText(text: String) {
        _inputText.value = text
    }

    fun openSheet(sheet: ActiveSheet) {
        if (sheet is ActiveSheet.ViewFolio) {
            openFolioSheet(sheet.reservation)
            return
        }
        _uiState.update {
            it.copy(
                activeSheet = sheet,
                isSheetSubmitting = false,
                sheetError = null,
                connectionError = if (sheet == ActiveSheet.ConnectionStatus) null else it.connectionError,
                connectionErrorDetails = if (sheet == ActiveSheet.ConnectionStatus) null else it.connectionErrorDetails
            )
        }
    }

    fun closeSheet() {
        _uiState.update {
            it.copy(
                activeSheet = null,
                isSheetSubmitting = false,
                sheetError = null,
                connectionError = null,
                connectionErrorDetails = null,
                folioState = null
            )
        }
    }

    /** Closes [sheet] only if it is still the one on screen. */
    private fun closeSheetIfStill(sheet: ActiveSheet?) {
        if (sheet != null && _uiState.value.activeSheet == sheet) closeSheet()
    }

    /** Shows the failure inside [sheet] if it is still on screen; false means report it in chat. */
    private fun showSheetError(sheet: ActiveSheet?, operation: String, err: Throwable): Boolean {
        if (sheet == null || _uiState.value.activeSheet != sheet) return false
        val presented = HospitalityCopyPresenter.presentApiError(operation, err)
        _uiState.update { it.copy(sheetError = presented) }
        return true
    }

    fun openFolioSheet(reservation: ReservationSummary) {
        val latestReservation = findCachedReservation(reservation.reservationId) ?: reservation
        _uiState.update {
            it.copy(
                activeSheet = ActiveSheet.ViewFolio(latestReservation),
                isSheetSubmitting = false,
                sheetError = null,
                folioState = FolioSheetState(
                    reservation = latestReservation,
                    transactions = emptyList(),
                    isLoading = true,
                    errorMessage = null
                )
            )
        }
        loadFolioTransactions(latestReservation)
    }

    fun retryLoadFolio() {
        val target = _uiState.value.folioState?.reservation
            ?: (_uiState.value.activeSheet as? ActiveSheet.ViewFolio)?.reservation
            ?: return
        val latestReservation = findCachedReservation(target.reservationId) ?: target
        _uiState.update {
            it.copy(
                folioState = FolioSheetState(
                    reservation = latestReservation,
                    transactions = emptyList(),
                    isLoading = true,
                    errorMessage = null
                )
            )
        }
        loadFolioTransactions(latestReservation)
    }

    private fun loadFolioTransactions(reservation: ReservationSummary) {
        viewModelScope.launch {
            val result = try {
                repository.getTransactions(reservation.reservationId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            _uiState.update { state ->
                val currentFolio = state.folioState
                if (currentFolio == null || currentFolio.reservation.reservationId != reservation.reservationId) {
                    state
                } else {
                    result.fold(
                        onSuccess = { txns ->
                            state.copy(
                                folioState = currentFolio.copy(
                                    transactions = txns,
                                    isLoading = false,
                                    errorMessage = null
                                )
                            )
                        },
                        onFailure = { err ->
                            state.copy(
                                folioState = currentFolio.copy(
                                    isLoading = false,
                                    errorMessage = PaymentReceiptFormatter.sanitizeFolioErrorMessage(err)
                                )
                            )
                        }
                    )
                }
            }
        }
    }

    fun clearSelectedRatePlan() {
        _uiState.update { state ->
            state.copy(
                selectedRatePlan = null,
                activeBookingDraft = state.activeBookingDraft?.copy(
                    ratePlanId = "",
                    ratePlanName = ""
                )
            )
        }
    }

    fun clearBookingDraft() {
        _uiState.update { it.copy(activeBookingDraft = null) }
    }

    fun toggleDashboardExpanded() {
        _uiState.update { it.copy(isDashboardExpanded = !it.isDashboardExpanded) }
    }

    fun clearConnectionError() {
        _uiState.update { it.copy(connectionError = null, connectionErrorDetails = null) }
    }

    fun updatePropertyIdOverride(propertyId: String) {
        if (_uiState.value.isTestingConnection || rejectConnectionChangeWhileBusy()) return
        val trimmedPropertyId = propertyId.trim()
        viewModelScope.launch {
            _uiState.update {
                it.copy(isTestingConnection = true, connectionError = null, connectionErrorDetails = null)
            }
            try {
                repository.testAndConnect(
                    propertyId = trimmedPropertyId.takeIf { it.isNotBlank() }
                ).fold(
                    onSuccess = { verifiedProperty ->
                        discardPreviousPropertyState()
                        _uiState.update {
                            it.copy(
                                isTestingConnection = false,
                                connectionStatus = it.connectionStatus.copy(
                                    apiKeyConfigured = repository.isApiKeyConfigured(),
                                    maskedApiKey = repository.maskedApiKey(),
                                    property = verifiedProperty,
                                    overridePropertyId = repository.getOverridePropertyId()
                                )
                            )
                        }
                        refreshConnectionStatus()
                        refreshDashboard(postToChat = false)
                    },
                    onFailure = { err -> showConnectionFailure(err) }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showConnectionFailure(e)
            }
        }
    }

    /** A write that is still running must finish against the property it was started for. */
    private fun rejectConnectionChangeWhileBusy(): Boolean {
        val state = _uiState.value
        if (!state.isProcessing && !state.isSheetSubmitting && !state.isTestingConnection &&
            !state.connectionStatus.isSigningIn && state.pendingReservationIds.isEmpty()) return false
        _uiState.update {
            it.copy(
                connectionError = "Wait for the current request to finish, then try again.",
                connectionErrorDetails = null
            )
        }
        return true
    }

    /** Nothing loaded or staged for the previous connection may be shown or submitted under the new one. */
    private fun discardPreviousPropertyState() {
        connectionGeneration.incrementAndGet()
        _inputText.value = ""
        _streamingReplyState.value = StreamingReplyState()
        _uiState.update { state ->
            state.copy(
                messages = emptyList(),
                activeSheet = state.activeSheet?.takeIf { it == ActiveSheet.ConnectionStatus },
                sheetError = null,
                connectionError = null,
                connectionErrorDetails = null,
                pendingReservationIds = emptySet(),
                pendingStatusChange = null,
                pendingAction = null,
                pendingConfirmation = null,
                activeBookingDraft = null,
                selectedRatePlan = null,
                cachedRoomTypes = emptyList(),
                roomTypesError = null,
                cachedRatePlans = emptyList(),
                recentReservations = emptyList(),
                folioState = null,
                dashboardSummary = null,
                dashboardError = null
            )
        }
    }

    private fun showConnectionFailure(err: Throwable) {
        val presented = HospitalityCopyPresenter.presentConnectionError(err)
        _uiState.update {
            it.copy(
                isTestingConnection = false,
                connectionError = presented.guidance,
                connectionErrorDetails = presented.technicalDetails
            )
        }
    }

    fun updateAdminSettings(updated: AdminAutomationSettings) {
        hasLocalAdminSettingsEdit.set(true)
        val sanitized = updated.copy(
            propertyKnowledgeSource = updated.propertyKnowledgeSource
                .take(AdminAutomationSettings.MAX_POLICY_NOTES_LENGTH)
        )
        _uiState.update { it.copy(adminSettings = sanitized) }
        adminSettingsStore?.let { store ->
            viewModelScope.launch(ioDispatcher) {
                store.save(sanitized)
            }
        }
    }

    fun resetAdminSettings() {
        updateAdminSettings(AdminAutomationSettings())
    }

    fun signInStaff(email: String, password: String) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || password.isEmpty()) {
            _uiState.update {
                it.copy(
                    connectionStatus = it.connectionStatus.copy(
                        authErrorMessage = "Enter both your staff email and password to sign in."
                    )
                )
            }
            return
        }
        if (_uiState.value.connectionStatus.staffSignedIn || rejectConnectionChangeWhileBusy()) return
        _uiState.update {
            it.copy(
                connectionStatus = it.connectionStatus.copy(
                    isSigningIn = true,
                    authErrorMessage = null
                )
            )
        }
        viewModelScope.launch {
            val result = try {
                repository.signInStaff(trimmedEmail, password)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.fold(
                onSuccess = { signedInEmail ->
                    discardPreviousPropertyState()
                    _uiState.update {
                        it.copy(
                            connectionStatus = it.connectionStatus.copy(
                                apiKeyConfigured = repository.isApiKeyConfigured(),
                                maskedApiKey = repository.maskedApiKey(),
                                proxyBaseUrl = repository.proxyEndpointLabel(),
                                proxyConfigured = repository.isProxyConfigured(),
                                staffSignedIn = true,
                                staffEmail = signedInEmail,
                                isSigningIn = false,
                                authErrorMessage = null
                            )
                        )
                    }
                    refreshConnectionStatus()
                    if (repository.isApiKeyConfigured()) {
                        refreshDashboard(postToChat = false)
                    }
                },
                onFailure = { err ->
                    val rawMessage = err.localizedMessage?.takeIf { it.isNotBlank() && !it.contains(password) }
                        ?: "Staff sign-in failed. Verify your email, password, and Firebase Auth configuration."
                    _uiState.update {
                        it.copy(
                            connectionStatus = it.connectionStatus.copy(
                                isSigningIn = false,
                                authErrorMessage = rawMessage
                            )
                        )
                    }
                }
            )
        }
    }

    fun signOutStaff() {
        if (rejectConnectionChangeWhileBusy()) return
        repository.signOutStaff()
        discardPreviousPropertyState()
        _uiState.update {
            it.copy(
                connectionStatus = it.connectionStatus.copy(
                    apiKeyConfigured = repository.isApiKeyConfigured(),
                    maskedApiKey = repository.maskedApiKey(),
                    property = null,
                    overridePropertyId = "",
                    mcpStatusMessage = "Not connected",
                    mcpReachable = false,
                    mcpTools = emptyList(),
                    proxyConfigured = repository.isProxyConfigured(),
                    staffSignedIn = false,
                    staffEmail = null,
                    isSigningIn = false,
                    authErrorMessage = null
                ),
                dashboardSummary = null,
                dashboardError = null
            )
        }
        refreshConnectionStatus()
    }

    fun refreshConnectionStatus() {
        if (_uiState.value.isConnectionRefreshing) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isConnectionRefreshing = true,
                    connectionRefreshError = null
                )
            }
            try {
                val generation = connectionGeneration.get()
                val status = repository.refreshConnectionStatus()
                if (generation != connectionGeneration.get()) {
                    _uiState.update { it.copy(isConnectionRefreshing = false) }
                    refreshConnectionStatus()
                    return@launch
                }
                _uiState.update { current ->
                    current.copy(
                        isConnectionRefreshing = false,
                        connectionRefreshError = null,
                        connectionStatus = status.copy(
                            isSigningIn = current.connectionStatus.isSigningIn,
                            authErrorMessage = if (status.staffSignedIn) null else current.connectionStatus.authErrorMessage
                        )
                    )
                }
                if (status.apiKeyConfigured && _uiState.value.dashboardSummary == null && !_uiState.value.isDashboardLoading) {
                    refreshDashboard(postToChat = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Connection refresh failed", e)
                _uiState.update {
                    it.copy(
                        isConnectionRefreshing = false,
                        connectionRefreshError = "Could not check the property connection. " +
                            "Check your internet connection and try again."
                    )
                }
            }
        }
    }

    fun refreshDashboard(postToChat: Boolean = false) {
        if (!isDashboardRefreshInFlight.compareAndSet(false, true)) return
        val generation = connectionGeneration.get()
        _uiState.update { it.copy(isDashboardLoading = true, dashboardError = null) }
        val today = currentPropertyDate()
        viewModelScope.launch {
            try {
                fetchDailyDashboard(
                    today = today,
                    manageLoadingFlag = true,
                    fallbackToCachedProperty = true,
                    expandDashboard = false,
                    postToChat = postToChat,
                    summaryTextBuilder = { summary ->
                        "Daily occupancy is ${String.format(Locale.US, "%.0f%%", summary.occupancyPercent)} (${summary.occupiedRooms}/${summary.totalRooms} rooms) with ${summary.arrivalsCount} arrivals today."
                    }
                )
            } finally {
                isDashboardRefreshInFlight.set(false)
                if (_uiState.value.isDashboardLoading) {
                    _uiState.update { it.copy(isDashboardLoading = false) }
                }
                // The refresh asked for by the new connection was skipped while this one ran
                if (generation != connectionGeneration.get() && repository.isApiKeyConfigured()) {
                    refreshDashboard(postToChat = false)
                }
            }
        }
    }

    private suspend fun fetchDailyDashboard(
        today: String,
        manageLoadingFlag: Boolean,
        fallbackToCachedProperty: Boolean,
        expandDashboard: Boolean,
        postToChat: Boolean,
        summaryTextBuilder: (DailyDashboardSummary) -> String
    ) {
        if (manageLoadingFlag) {
            _uiState.update { it.copy(isDashboardLoading = true, dashboardError = null) }
        }
        try {
            val generation = connectionGeneration.get()
            val result = repository.getDailyDashboard(today)
            if (generation != connectionGeneration.get()) {
                if (manageLoadingFlag) {
                    _uiState.update { it.copy(isDashboardLoading = false) }
                }
                return
            }
            val summary = result.getOrNull()
            val err = result.exceptionOrNull()
            if (summary != null) {
                cacheReservations(
                    summary.upcomingCheckIns + summary.departures + summary.inHouseGuests
                )
            }
            val resolvedProp = if (fallbackToCachedProperty) repository.getCachedProperty() else null
            _uiState.update { state ->
                state.copy(
                    dashboardSummary = summary ?: state.dashboardSummary,
                    isDashboardLoading = if (manageLoadingFlag) false else state.isDashboardLoading,
                    dashboardError = if (err != null) err.localizedMessage ?: "Failed to load daily summary." else null,
                    isDashboardExpanded = if (expandDashboard) true else state.isDashboardExpanded,
                    connectionStatus = if (resolvedProp != null && state.connectionStatus.property == null) {
                        state.connectionStatus.copy(property = resolvedProp)
                    } else {
                        state.connectionStatus
                    }
                )
            }
            if (postToChat) {
                if (summary != null) {
                    appendAssistantMessage(
                        text = summaryTextBuilder(summary),
                        toolBadge = HospitalityCopyPresenter.badgeForOperation("getDashboard"),
                        attachment = ChatAttachment.DashboardSummaryCard(summary)
                    )
                } else if (err != null) {
                    appendApiError(
                        operation = "getDashboard",
                        err = err,
                        retryAction = ErrorRecoveryAction.RetryDashboard
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        }
    }

    fun sendUserMessage(overrideText: String? = null) {
        val text = (overrideText ?: _inputText.value).trim()
        if (text.isBlank() || _uiState.value.isProcessing || _uiState.value.isSheetSubmitting) return

        if (overrideText == null) {
            _inputText.value = ""
        }
        _uiState.update { state ->
            val canceledMessages = if (state.pendingAction != null) {
                markPendingCardStatus(state.messages, state.pendingAction.actionId, PendingActionStatus.CANCELED)
            } else {
                state.messages
            }
            state.copy(
                messages = canceledMessages,
                pendingAction = null,
                isProcessing = true
            )
        }

        appendUserMessage(text)

        viewModelScope.launch {
            try {
                val current = _uiState.value
                val adminSettings = current.adminSettings

                // 1. Handle explicit built-in manager slash commands regardless of automationsEnabled
                val matchedCommand = findBuiltInSlashCommand(text)
                if (matchedCommand != null) {
                    executeBuiltInSlashCommand(matchedCommand)
                    return@launch
                }

                val historyPairs = current.messages.takeLast(8).map {
                    (if (it.sender == MessageSender.USER) "user" else "assistant") to it.text
                }
                val planResult = aiOrchestrator.planManagerAction(
                    userMessage = text,
                    recentHistory = historyPairs,
                    property = current.connectionStatus.property,
                    selectedRatePlan = current.selectedRatePlan,
                    activeDraft = current.activeBookingDraft,
                    recentReservations = current.recentReservations,
                    adminSettings = adminSettings
                )

                planResult.fold(
                    onSuccess = { plan ->
                        executePlannedAction(plan, text)
                    },
                    onFailure = { error ->
                        val presented = HospitalityCopyPresenter.presentAiError(error)
                        appendAssistantMessage(
                            text = presented.chatSummary,
                            toolBadge = presented.badge,
                            attachment = ChatAttachment.ErrorNotice(
                                title = presented.title,
                                message = presented.guidance,
                                technicalDetails = presented.technicalDetails,
                                retryAction = ErrorRecoveryAction.RetryUserMessage(text)
                            )
                        )
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected chat error", e)
                val presented = HospitalityCopyPresenter.presentUnexpectedError(e)
                appendAssistantMessage(
                    text = presented.chatSummary,
                    toolBadge = presented.badge,
                    attachment = ChatAttachment.ErrorNotice(
                        title = presented.title,
                        message = presented.guidance,
                        technicalDetails = presented.technicalDetails,
                        retryAction = ErrorRecoveryAction.RetryUserMessage(text)
                    )
                )
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private fun findBuiltInSlashCommand(userText: String): KeywordCommandRule? {
        val normalized = userText.trim().lowercase(Locale.US)
        if (!normalized.startsWith("/")) return null
        return AdminAutomationSettings.defaultKeywordRules().firstOrNull { rule ->
            val trigger = rule.trigger.trim().lowercase(Locale.US)
            normalized == trigger || normalized.startsWith("$trigger ")
        }
    }

    private suspend fun executeBuiltInSlashCommand(rule: KeywordCommandRule) {
        when (rule.replyOrAction) {
            AdminAutomationSettings.ACTION_DASHBOARD -> {
                executePlannedAction(
                    BedDeskActionPlan(
                        intent = PmsIntent.VIEW_DASHBOARD,
                        assistantMessage = "Loading today's dashboard."
                    ),
                    rule.trigger
                )
            }
            AdminAutomationSettings.ACTION_RATES -> {
                val today = currentPropertyDate()
                performLoadRatePlans(
                    startDate = today,
                    endDate = nextPropertyDate(today)
                )
            }
            AdminAutomationSettings.ACTION_ARRIVALS -> {
                val today = currentPropertyDate()
                performReservationSearch(
                    filter = ReservationSearchFilter(
                        checkInFrom = today,
                        checkInTo = today,
                        status = "confirmed"
                    )
                )
            }
            AdminAutomationSettings.ACTION_BOOK -> {
                val today = currentPropertyDate()
                loadGuidedBookingCatalog(
                    draft = _uiState.value.activeBookingDraft ?: BookingDraft(),
                    ratePlansStartDate = today,
                    ratePlansEndDate = nextPropertyDate(today),
                    updateActiveDraft = true,
                    promptText = "Tell me what you'd like to book in plain language — for example: \"Book a room for 2 people in one bed for tomorrow for 2 nights\" — and I'll match availability and quote the rate.",
                    toolBadge = "Command · /book"
                )
            }
            else -> {
                appendAssistantMessage(
                    text = rule.replyOrAction,
                    toolBadge = "Automation · ${rule.trigger}"
                )
            }
        }
    }

    private suspend fun executePlannedAction(plan: BedDeskActionPlan, originalUserText: String) {
        when (plan.intent) {
            PmsIntent.SEARCH_RESERVATIONS -> {
                val filter = ReservationSearchFilter(
                    guestName = plan.guestNameQuery,
                    reservationId = plan.reservationId,
                    checkInFrom = plan.checkInFrom,
                    checkInTo = plan.checkInTo,
                    status = plan.statusFilter
                )
                performReservationSearch(filter)
            }

            PmsIntent.GET_RESERVATION_DETAILS -> {
                val resId = plan.reservationId
                if (resId.isBlank()) {
                    appendAssistantMessage(
                        text = plan.assistantMessage.ifBlank {
                            "Please provide the Cloudbeds reservation ID or guest name you'd like to inspect."
                        }
                    )
                } else {
                    repository.getReservationDetails(resId).fold(
                        onSuccess = { reservation ->
                            cacheReservations(listOf(reservation))
                            appendAssistantMessage(
                                text = "Loaded reservation #${reservation.reservationId} for ${reservation.guestName}.",
                                toolBadge = HospitalityCopyPresenter.badgeForOperation("getReservation"),
                                attachment = ChatAttachment.ReservationDetail(reservation)
                            )
                        },
                        onFailure = { err ->
                            appendApiError(
                                operation = "getReservation",
                                err = err,
                                retryAction = ErrorRecoveryAction.RetryGetReservation(resId)
                            )
                        }
                    )
                }
            }

            PmsIntent.CHECK_IN -> {
                if (plan.reservationId.isBlank()) {
                    appendAssistantMessage(
                        text = "Which reservation ID should I check in? You can search by guest name first or provide the reservation ID."
                    )
                } else {
                    val action = PendingPmsAction.CheckIn(
                        actionId = UUID.randomUUID().toString(),
                        reservationId = plan.reservationId
                    )
                    stagePendingAction(
                        action = action,
                        introText = "Please confirm checking in reservation #${plan.reservationId}."
                    )
                }
            }

            PmsIntent.CHECK_OUT -> {
                if (plan.reservationId.isBlank()) {
                    appendAssistantMessage(
                        text = "Which reservation ID should I check out? You can search by guest name first or provide the reservation ID."
                    )
                } else {
                    val action = PendingPmsAction.CheckOut(
                        actionId = UUID.randomUUID().toString(),
                        reservationId = plan.reservationId
                    )
                    stagePendingAction(
                        action = action,
                        introText = "Please confirm checking out reservation #${plan.reservationId}."
                    )
                }
            }

            PmsIntent.EDIT_RESERVATION -> {
                if (plan.reservationId.isBlank()) {
                    appendAssistantMessage(
                        text = "Please provide the reservation ID to edit, or tap Edit on any reservation card."
                    )
                } else {
                    val hasChanges = listOf(
                        plan.editStatus, plan.editGuestFirstName, plan.editGuestLastName,
                        plan.editGuestEmail, plan.editGuestPhone, plan.editStartDate,
                        plan.editEndDate, plan.editNotes
                    ).any { it.isNotBlank() }

                    if (!hasChanges) {
                        repository.getReservationDetails(plan.reservationId).fold(
                            onSuccess = { reservation ->
                                cacheReservations(listOf(reservation))
                                openSheet(ActiveSheet.EditReservation(reservation))
                                appendAssistantMessage(
                                    text = "Opened the editor for reservation #${reservation.reservationId}.",
                                    toolBadge = HospitalityCopyPresenter.badgeForOperation("getReservation"),
                                    attachment = ChatAttachment.ReservationDetail(reservation)
                                )
                            },
                            onFailure = { err ->
                                appendApiError(
                                    operation = "getReservation",
                                    err = err,
                                    retryAction = ErrorRecoveryAction.RetryGetReservation(
                                        reservationId = plan.reservationId,
                                        openEditorOnSuccess = true
                                    )
                                )
                            }
                        )
                    } else {
                        val action = editReservationAction(
                            reservationId = plan.reservationId,
                            status = plan.editStatus.takeIf { it.isNotBlank() },
                            guestFirstName = plan.editGuestFirstName.takeIf { it.isNotBlank() },
                            guestLastName = plan.editGuestLastName.takeIf { it.isNotBlank() },
                            guestEmail = plan.editGuestEmail.takeIf { it.isNotBlank() },
                            guestPhone = plan.editGuestPhone.takeIf { it.isNotBlank() },
                            startDate = plan.editStartDate.takeIf { it.isNotBlank() },
                            endDate = plan.editEndDate.takeIf { it.isNotBlank() },
                            notes = plan.editNotes.takeIf { it.isNotBlank() }
                        )
                        stagePendingAction(
                            action = action,
                            introText = "Please review and confirm the changes to reservation #${plan.reservationId}."
                        )
                    }
                }
            }

            PmsIntent.CREATE_RESERVATION_GUIDE, PmsIntent.SUBMIT_NEW_RESERVATION -> {
                handleGuidedBookingPlan(plan)
            }

            PmsIntent.LIST_RATE_PLANS -> {
                performLoadRatePlans(
                    startDate = plan.rateStartDate.takeIf { it.isNotBlank() },
                    endDate = plan.rateEndDate.takeIf { it.isNotBlank() }
                )
            }

            PmsIntent.UPDATE_RATE_PLAN -> {
                val targetRateId = plan.rateId.ifBlank { _uiState.value.selectedRatePlan?.rateId.orEmpty() }
                if (targetRateId.isBlank() || plan.rateStartDate.isBlank() || plan.rateEndDate.isBlank()) {
                    appendAssistantMessage(
                        text = plan.assistantMessage.ifBlank {
                            "To update a rate plan, please select a rate plan (or give its rate ID) along with start and end dates (YYYY-MM-DD)."
                        }
                    )
                } else {
                    val action = ratePlanUpdateAction(
                        rateId = targetRateId,
                        startDate = plan.rateStartDate,
                        endDate = plan.rateEndDate,
                        rateAmount = plan.rateAmount,
                        minLos = plan.minLos,
                        maxLos = plan.maxLos,
                        stopSell = plan.stopSell
                    )
                    stagePendingAction(
                        action = action,
                        introText = "Please review and confirm this rate plan update before it is sent to Cloudbeds."
                    )
                }
            }

            PmsIntent.PROCESS_PAYMENT -> {
                if (plan.reservationId.isBlank() || plan.paymentAmount == null || plan.paymentAmount <= 0.0) {
                    val res = _uiState.value.recentReservations.firstOrNull {
                        it.reservationId == plan.reservationId
                    }
                    if (plan.reservationId.isNotBlank() && res != null) {
                        openSheet(ActiveSheet.ProcessPayment(res))
                    }
                    appendAssistantMessage(
                        text = plan.assistantMessage.ifBlank {
                            "Please specify the reservation ID, payment amount, and payment method (e.g., Visa, MasterCard, Cash) to process a payment."
                        }
                    )
                } else {
                    val action = paymentAction(
                        reservationId = plan.reservationId,
                        amount = plan.paymentAmount,
                        paymentType = plan.paymentType.ifBlank { "credit" },
                        description = plan.paymentDescription.takeIf { it.isNotBlank() },
                        isDeposit = plan.paymentIsDeposit
                    )
                    stagePendingAction(
                        action = action,
                        introText = "Please review and confirm this payment before posting it to Cloudbeds."
                    )
                }
            }

            PmsIntent.GET_PROPERTY_INFO -> {
                repository.getPropertyDetails().fold(
                    onSuccess = { prop ->
                        _uiState.update {
                            it.copy(connectionStatus = it.connectionStatus.copy(property = prop))
                        }
                        appendAssistantMessage(
                            text = "${prop.propertyName} (Property ID: ${prop.propertyId}) • Currency: ${prop.currencyCode} (${prop.currencySymbol}) • Timezone: ${prop.timezone.ifBlank { "Default" }}",
                            toolBadge = HospitalityCopyPresenter.badgeForOperation("getHotelDetails")
                        )
                    },
                    onFailure = { err ->
                        appendApiError(
                            operation = "getHotelDetails",
                            err = err,
                            retryAction = ErrorRecoveryAction.RetryPropertyInfo
                        )
                    }
                )
            }

            PmsIntent.VIEW_DASHBOARD -> {
                fetchDailyDashboard(
                    today = currentPropertyDate(),
                    manageLoadingFlag = false,
                    fallbackToCachedProperty = false,
                    expandDashboard = true,
                    postToChat = true,
                    summaryTextBuilder = { summary ->
                        "Daily occupancy is ${String.format(Locale.US, "%.0f%%", summary.occupancyPercent)} (${summary.occupiedRooms}/${summary.totalRooms} rooms) with ${summary.upcomingCheckIns.size} check-in(s) scheduled today."
                    }
                )
            }

            PmsIntent.MCP_TOOL_CALL -> {
                val toolName = plan.mcpToolName.trim()
                if (toolName.contains("dashboard", ignoreCase = true) ||
                    originalUserText.trim().equals("getdashboard", ignoreCase = true)
                ) {
                    executePlannedAction(plan.copy(intent = PmsIntent.VIEW_DASHBOARD), originalUserText)
                } else if (toolName.isBlank()) {
                    refreshConnectionStatus()
                    openSheet(ActiveSheet.ConnectionStatus)
                    appendAssistantMessage(
                        text = "Opened Property Connection so you can check live sync status.",
                        toolBadge = HospitalityCopyPresenter.badgeForOperation("mcp")
                    )
                } else if (CloudbedsMcpClient.isReadOnlyToolAllowed(toolName)) {
                    repository.invokeMcpTool(toolName, JSONObject(), confirmedByManager = false).fold(
                        onSuccess = { resultText ->
                            appendAssistantMessage(
                                text = "Completed your property tool request.",
                                toolBadge = HospitalityCopyPresenter.badgeForOperation("MCP $toolName"),
                                attachment = ChatAttachment.McpOutputCard(toolName, resultText)
                            )
                        },
                        onFailure = { err ->
                            appendApiError(
                                operation = "MCP $toolName",
                                err = err,
                                retryAction = ErrorRecoveryAction.RetryMcpTool(toolName = toolName, argsJson = "{}")
                            )
                        }
                    )
                } else {
                    stagePendingAction(
                        action = mcpToolAction(toolName),
                        introText = "The property tool `$toolName` may change data, so please confirm before I run it."
                    )
                }
            }

            PmsIntent.GENERAL_REPLY -> {
                val msgId = UUID.randomUUID().toString()
                val timestamp = nowLabel()
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages + ChatMessage(
                            id = msgId,
                            sender = MessageSender.ASSISTANT,
                            text = plan.assistantMessage,
                            timestampLabel = timestamp,
                            toolBadge = HospitalityCopyPresenter.badgeForAiReply(),
                            isStreaming = true
                        )
                    )
                }
                streamReplyToMessage(
                    msgId = msgId,
                    originalUserText = originalUserText,
                    fallbackText = plan.assistantMessage
                )
            }
        }
    }

    private suspend fun streamReplyToMessage(
        msgId: String,
        originalUserText: String,
        fallbackText: String
    ) {
        _streamingReplyState.value = StreamingReplyState(
            messageId = msgId,
            text = fallbackText
        )
        val buffer = StringBuilder()
        val bufferLock = Any()

        fun clearStreamingState() {
            _streamingReplyState.update { current ->
                if (current.messageId == msgId) StreamingReplyState() else current
            }
        }

        fun commitFinalText(errorNotice: ChatAttachment.ErrorNotice? = null) {
            val bufferedText = synchronized(bufferLock) {
                if (buffer.isNotEmpty()) buffer.toString() else ""
            }
            _uiState.update { state ->
                state.copy(
                    messages = state.messages.map {
                        if (it.id == msgId) {
                            val resolvedText = bufferedText.ifBlank {
                                if (errorNotice != null) {
                                    it.text.ifBlank { fallbackText.ifBlank { "Response interrupted." } }
                                } else {
                                    fallbackText
                                }
                            }
                            it.copy(
                                text = resolvedText,
                                isStreaming = false,
                                attachment = errorNotice
                            )
                        } else {
                            it
                        }
                    }
                )
            }
            clearStreamingState()
        }

        try {
            val adminSettings = _uiState.value.adminSettings
            val narrationPrompt = buildString {
                appendLine("Manager asked: $originalUserText")
                appendLine("Tone: ${adminSettings.assistantTone.label} (${adminSettings.assistantTone.guidance})")
                if (adminSettings.propertyKnowledgeSource.isNotBlank()) {
                    appendLine("Property knowledge/policies: ${adminSettings.propertyKnowledgeSource.take(AdminAutomationSettings.MAX_POLICY_NOTES_LENGTH)}")
                }
                append("Provide a concise, helpful response tailored to Cloudbeds PMS operations.")
            }
            coroutineScope {
                var flushJob: Job? = null
                try {
                    aiOrchestrator.streamConciseReply(narrationPrompt).collect { delta ->
                        if (delta.isEmpty()) return@collect
                        synchronized(bufferLock) {
                            buffer.append(delta)
                            if (flushJob == null) {
                                flushJob = launch {
                                    delay(STREAM_FLUSH_INTERVAL_MS)
                                    val snapshot = synchronized(bufferLock) {
                                        flushJob = null
                                        buffer.toString()
                                    }
                                    _streamingReplyState.value = StreamingReplyState(
                                        messageId = msgId,
                                        text = snapshot
                                    )
                                }
                            }
                        }
                    }
                } finally {
                    synchronized(bufferLock) {
                        flushJob?.cancel()
                        flushJob = null
                    }
                }
            }
            commitFinalText(errorNotice = null)
        } catch (e: CancellationException) {
            clearStreamingState()
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI reply stream failed", e)
            val errMsg = e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "The AI response stream was interrupted."
            commitFinalText(
                errorNotice = ChatAttachment.ErrorNotice(
                    title = "Reply interrupted",
                    message = "The assistant's reply was cut off. Tap Retry to ask again.",
                    technicalDetails = "Reference: $errMsg",
                    retryAction = ErrorRecoveryAction.RetryStreamReply(
                        messageId = msgId,
                        originalUserText = originalUserText,
                        fallbackText = fallbackText
                    ),
                    retryLabel = "Retry"
                )
            )
        }
    }

    private suspend fun handleGuidedBookingPlan(plan: BedDeskActionPlan) {
        val currentState = _uiState.value
        val existingDraft = currentState.activeBookingDraft ?: BookingDraft(
            ratePlanId = currentState.selectedRatePlan?.rateId.orEmpty(),
            ratePlanName = currentState.selectedRatePlan?.name.orEmpty()
        )

        val resolvedCheckIn = plan.draftCheckInDate.trim().ifBlank { existingDraft.checkInDate }
        val rawCheckOut = plan.draftCheckOutDate.trim().ifBlank { existingDraft.checkOutDate }
        val resolvedCheckOut = when {
            resolvedCheckIn.isNotBlank() && plan.draftNights != null && plan.draftNights > 0 &&
                (rawCheckOut.isBlank() || rawCheckOut <= resolvedCheckIn || plan.draftCheckInDate.isNotBlank()) ->
                PmsDateUtils.addDaysIso(resolvedCheckIn, plan.draftNights)
            resolvedCheckIn.isNotBlank() && rawCheckOut.isNotBlank() && rawCheckOut > resolvedCheckIn ->
                rawCheckOut
            resolvedCheckIn.isNotBlank() && rawCheckOut.isNotBlank() && rawCheckOut <= resolvedCheckIn ->
                PmsDateUtils.addDaysIso(resolvedCheckIn, 1)
            else -> rawCheckOut
        }

        val resolvedAdults = plan.draftAdults ?: existingDraft.adults
        val resolvedBedPref = plan.draftBedPreference.trim().ifBlank { existingDraft.bedPreference }

        val datesChanged = resolvedCheckIn.isNotBlank() && resolvedCheckOut.isNotBlank() &&
            (resolvedCheckIn != existingDraft.checkInDate || resolvedCheckOut != existingDraft.checkOutDate)

        // Fetch live availability & rate plans for the requested stay window
        val (effectiveRateStart, effectiveRateEnd) = PmsDateUtils.normalizeIsoDateRange(
            startDate = resolvedCheckIn,
            endDate = resolvedCheckOut,
            defaultStartDate = currentPropertyDate()
        )

        val refreshRoomTypes = datesChanged || currentState.cachedRoomTypes.isEmpty()
        val refreshRatePlans = datesChanged || currentState.cachedRatePlans.isEmpty()
        val catalog = fetchBookingCatalog(
            roomStartDate = resolvedCheckIn.takeIf { it.isNotBlank() },
            roomEndDate = resolvedCheckOut.takeIf { it.isNotBlank() },
            rateStartDate = effectiveRateStart,
            rateEndDate = effectiveRateEnd,
            refreshRoomTypes = refreshRoomTypes,
            refreshRatePlans = refreshRatePlans
        )
        val roomTypes = catalog.roomTypes
        val ratePlans = catalog.ratePlans

        val shouldMatchRoom = existingDraft.roomTypeId.isBlank() ||
            datesChanged ||
            plan.draftBedPreference.isNotBlank() ||
            plan.draftRoomTypeName.isNotBlank() ||
            plan.draftRatePlanName.isNotBlank() ||
            (plan.draftAdults != null && plan.draftAdults != existingDraft.adults)

        val propertyCurrency = currentState.connectionStatus.property?.currencyCode?.ifBlank { "USD" } ?: "USD"
        val adminSettings = currentState.adminSettings
        val effectiveSubstitutionPolicy = if (adminSettings.automationsEnabled) {
            adminSettings.roomSubstitutionPolicy
        } else {
            RoomSubstitutionPolicy.NOTIFY_ONLY
        }
        val quoteMatch = if (shouldMatchRoom && roomTypes.isNotEmpty() &&
            (resolvedCheckIn.isNotBlank() || resolvedBedPref.isNotBlank() || plan.draftRoomTypeName.isNotBlank())
        ) {
            BookingRoomMatcher.matchAndQuote(
                roomTypes = roomTypes,
                ratePlans = ratePlans,
                adults = resolvedAdults,
                children = existingDraft.children,
                checkInDate = resolvedCheckIn,
                checkOutDate = resolvedCheckOut,
                bedPreference = resolvedBedPref,
                explicitRoomTypeQuery = plan.draftRoomTypeName,
                explicitRatePlanQuery = plan.draftRatePlanName.ifBlank { existingDraft.ratePlanName },
                fallbackCurrency = propertyCurrency,
                substitutionPolicy = effectiveSubstitutionPolicy
            )
        } else {
            null
        }

        val stayNights = if (resolvedCheckIn.isNotBlank() && resolvedCheckOut.isNotBlank()) {
            PmsDateUtils.calculateNights(resolvedCheckIn, resolvedCheckOut).coerceAtLeast(1)
        } else {
            plan.draftNights?.coerceAtLeast(1) ?: existingDraft.quotedNights
        }

        val applyAutoMatch = quoteMatch != null && quoteMatch.autoSelected
        val updatedDraft = existingDraft.copy(
            guestFirstName = plan.draftFirstName.ifBlank { existingDraft.guestFirstName },
            guestLastName = plan.draftLastName.ifBlank { existingDraft.guestLastName },
            guestEmail = plan.draftEmail.ifBlank { existingDraft.guestEmail },
            guestPhone = plan.draftPhone.ifBlank { existingDraft.guestPhone },
            checkInDate = resolvedCheckIn,
            checkOutDate = resolvedCheckOut,
            adults = resolvedAdults,
            children = existingDraft.children,
            bedPreference = resolvedBedPref,
            roomTypeId = if (applyAutoMatch) quoteMatch!!.roomType.roomTypeId else existingDraft.roomTypeId,
            roomTypeName = if (applyAutoMatch) {
                quoteMatch!!.roomType.roomTypeName
            } else {
                plan.draftRoomTypeName.ifBlank { existingDraft.roomTypeName }
            },
            ratePlanId = if (applyAutoMatch) quoteMatch?.ratePlan?.rateId ?: existingDraft.ratePlanId else existingDraft.ratePlanId,
            ratePlanName = if (applyAutoMatch) {
                quoteMatch?.ratePlan?.name ?: plan.draftRatePlanName.ifBlank { existingDraft.ratePlanName }
            } else {
                plan.draftRatePlanName.ifBlank { existingDraft.ratePlanName }
            },
            notes = plan.draftNotes.ifBlank { existingDraft.notes },
            quotedNightlyRate = if (applyAutoMatch) quoteMatch?.nightlyRate ?: existingDraft.quotedNightlyRate else existingDraft.quotedNightlyRate,
            quotedTotalAmount = if (applyAutoMatch) quoteMatch?.totalAmount ?: existingDraft.quotedTotalAmount else existingDraft.quotedTotalAmount,
            quotedCurrency = quoteMatch?.currency ?: existingDraft.quotedCurrency.ifBlank { propertyCurrency },
            quotedNights = if (stayNights > 0) stayNights else existingDraft.quotedNights,
            substitutionNote = if (quoteMatch != null) quoteMatch.substitutionNote else existingDraft.substitutionNote
        )

        _uiState.update { it.copy(activeBookingDraft = updatedDraft) }

        if (plan.intent == PmsIntent.SUBMIT_NEW_RESERVATION && updatedDraft.isReadyToCreate) {
            val action = newReservationAction(updatedDraft)
            stagePendingAction(
                action = action,
                introText = "Please review and tap Confirm to create this reservation in Cloudbeds."
            )
        } else {
            val conversationalReply = buildConversationalBookingReply(
                draft = updatedDraft,
                fallbackAiMessage = plan.assistantMessage
            )
            appendAssistantMessage(
                text = conversationalReply,
                toolBadge = if (updatedDraft.substitutionNote.isNotBlank()) {
                    "Booking Quote · Room Upgrade"
                } else {
                    "Booking Quote"
                },
                attachment = ChatAttachment.GuidedBookingCard(
                    draft = updatedDraft,
                    availableRoomTypes = roomTypes,
                    availableRatePlans = ratePlans
                )
            )
            emitBookingCatalogWarningIfNeeded(
                catalog = catalog,
                startDate = effectiveRateStart,
                endDate = effectiveRateEnd
            )
        }
    }

    private fun buildConversationalBookingReply(
        draft: BookingDraft,
        fallbackAiMessage: String
    ): String {
        val nights = draft.quotedNights.takeIf { it > 0 }
            ?: PmsDateUtils.calculateNights(draft.checkInDate, draft.checkOutDate)
        val nightsLabel = if (nights == 1) "1 night" else "$nights nights"
        val quoteClause = buildString {
            val nightly = draft.quotedNightlyRate
            val total = draft.quotedTotalAmount
            if (nightly != null) {
                append(" at ${CurrencyFormatter.format(nightly, draft.quotedCurrency)}/night")
                if (total != null && nights > 0) {
                    append(" (${CurrencyFormatter.format(total, draft.quotedCurrency)} est. total)")
                }
            }
        }
        val guestName = listOf(draft.guestFirstName, draft.guestLastName)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        return when {
            draft.substitutionNote.isNotBlank() && !draft.isGuestComplete -> {
                val needGuest = when {
                    guestName.isBlank() -> "the guest's name and email or phone"
                    else -> "an email or phone number for $guestName"
                }
                "${draft.substitutionNote} Reply with $needGuest and I'll book it for you."
            }
            draft.substitutionNote.isNotBlank() && draft.isReadyToCreate -> {
                "${draft.substitutionNote} Ready to book for $guestName — tap Confirm & Book to finalize in Cloudbeds."
            }
            draft.isDatesComplete && draft.isRoomTypeSelected && !draft.isGuestComplete -> {
                val guestCount = "${draft.adults} ${if (draft.adults == 1) "guest" else "guests"}"
                val needGuest = when {
                    guestName.isBlank() -> "the guest's name and email or phone"
                    else -> "an email or phone number for $guestName"
                }
                "I have ${draft.roomTypeName} lined up for $guestCount from ${draft.checkInDate} → ${draft.checkOutDate} ($nightsLabel)$quoteClause. Reply with $needGuest and I'll prepare the reservation for your confirmation."
            }
            draft.isReadyToCreate -> {
                "Ready to book ${draft.roomTypeName} for $guestName (${draft.checkInDate} → ${draft.checkOutDate}$quoteClause). Tap Confirm & Book to finalize in Cloudbeds."
            }
            else -> {
                val missing = draft.missingFields()
                fallbackAiMessage.ifBlank {
                    "Tell me the remaining details in chat (${missing.joinToString(", ")}) and I'll match availability and quote the rate."
                }
            }
        }
    }

    fun confirmPendingAction(actionId: String) {
        val current = _uiState.value
        val pending = current.pendingAction ?: return
        if (pending.actionId != actionId || current.isProcessing) return

        // Clear pending state synchronously before launching so the action cannot replay.
        _uiState.update { state ->
            state.copy(
                pendingAction = null,
                isProcessing = true,
                messages = markPendingCardStatus(state.messages, actionId, PendingActionStatus.CONFIRMED)
            )
        }

        viewModelScope.launch {
            try {
                when (pending) {
                    is PendingPmsAction.CheckIn -> performCheckIn(pending.reservationId)
                    is PendingPmsAction.CheckOut -> performCheckOut(pending.reservationId)
                    is PendingPmsAction.EditReservation -> performEditReservation(
                        reservationId = pending.reservationId,
                        status = pending.status,
                        guestFirstName = pending.guestFirstName,
                        guestLastName = pending.guestLastName,
                        guestEmail = pending.guestEmail,
                        guestPhone = pending.guestPhone,
                        startDate = pending.startDate,
                        endDate = pending.endDate,
                        notes = pending.notes
                    )
                    is PendingPmsAction.UpdateRatePlan -> performUpdateRatePlan(
                        rateId = pending.rateId,
                        startDate = pending.startDate,
                        endDate = pending.endDate,
                        rateAmount = pending.rateAmount,
                        minLos = pending.minLos,
                        maxLos = pending.maxLos,
                        stopSell = pending.stopSell
                    )
                    is PendingPmsAction.ProcessPayment -> performProcessPayment(
                        reservationId = pending.reservationId,
                        amount = pending.amount,
                        paymentType = pending.paymentType,
                        description = pending.description,
                        isDeposit = pending.isDeposit
                    )
                    is PendingPmsAction.SubmitNewReservation -> submitBookingDraftInternal(pending.draft)
                    is PendingPmsAction.McpToolCall -> {
                        repository.invokeMcpTool(
                            toolName = pending.toolName,
                            arguments = JSONObject(),
                            confirmedByManager = true
                        ).fold(
                            onSuccess = { resultText ->
                                appendAssistantMessage(
                                    text = "Completed your property tool request.",
                                    toolBadge = HospitalityCopyPresenter.badgeForOperation("MCP ${pending.toolName}"),
                                    attachment = ChatAttachment.McpOutputCard(pending.toolName, resultText)
                                )
                            },
                            onFailure = { err ->
                                appendApiError(
                                    operation = "MCP ${pending.toolName}",
                                    err = err,
                                    retryAction = ErrorRecoveryAction.RetryMcpTool(pending.toolName, "{}")
                                )
                            }
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    fun cancelPendingAction(actionId: String? = null) {
        val pending = _uiState.value.pendingAction ?: return
        if (actionId != null && pending.actionId != actionId) return

        _uiState.update { state ->
            state.copy(
                pendingAction = null,
                messages = markPendingCardStatus(state.messages, pending.actionId, PendingActionStatus.CANCELED)
            )
        }
        appendAssistantMessage(
            text = "Canceled pending action: ${pending.title}.",
            toolBadge = "Action Canceled"
        )
    }

    private fun stagePendingAction(
        action: PendingPmsAction,
        introText: String
    ) {
        _uiState.update { state ->
            val updatedMessages = if (state.pendingAction != null) {
                markPendingCardStatus(state.messages, state.pendingAction.actionId, PendingActionStatus.CANCELED)
            } else {
                state.messages
            }
            state.copy(
                pendingAction = action,
                messages = updatedMessages + ChatMessage(
                    id = UUID.randomUUID().toString(),
                    sender = MessageSender.ASSISTANT,
                    text = introText,
                    timestampLabel = nowLabel(),
                    toolBadge = "Confirmation Required",
                    attachment = ChatAttachment.PendingActionConfirmationCard(
                        action = action,
                        status = PendingActionStatus.PENDING
                    )
                )
            )
        }
    }

    /** A direct submission replaces the matching assistant card, so it cannot run a second time. */
    private fun cancelSupersededPendingAction(matches: (PendingPmsAction) -> Boolean) {
        val pending = _uiState.value.pendingAction ?: return
        if (matches(pending)) cancelPendingAction(pending.actionId)
    }

    private fun editReservationAction(
        reservationId: String,
        status: String?,
        guestFirstName: String?,
        guestLastName: String?,
        guestEmail: String?,
        guestPhone: String?,
        startDate: String?,
        endDate: String?,
        notes: String?
    ): PendingPmsAction.EditReservation {
        val cancels = ReservationStatus.fromApi(status) == ReservationStatus.CANCELED
        val details = buildList {
            add("Action" to "Edit Reservation (putReservation)")
            add("Reservation ID" to "#$reservationId")
            status?.let { add("Status" to it) }
            val fullName = listOfNotNull(guestFirstName, guestLastName).joinToString(" ")
            if (fullName.isNotBlank()) add("Guest Name" to fullName)
            guestEmail?.let { add("Email" to it) }
            guestPhone?.let { add("Phone" to it) }
            if (startDate != null || endDate != null) {
                add("Dates" to "${startDate ?: "unchanged"} → ${endDate ?: "unchanged"}")
            }
            notes?.let { add("Notes" to it.take(160)) }
        }
        return PendingPmsAction.EditReservation(
            actionId = UUID.randomUUID().toString(),
            reservationId = reservationId,
            status = status,
            guestFirstName = guestFirstName,
            guestLastName = guestLastName,
            guestEmail = guestEmail,
            guestPhone = guestPhone,
            startDate = startDate,
            endDate = endDate,
            notes = notes,
            title = if (cancels) "Confirm Reservation Cancellation" else "Confirm Reservation Edit",
            summary = if (cancels) {
                "Cancel reservation #$reservationId in Cloudbeds."
            } else {
                "Update reservation #$reservationId in Cloudbeds."
            },
            details = details
        )
    }

    private fun ratePlanUpdateAction(
        rateId: String,
        startDate: String,
        endDate: String,
        rateAmount: Double?,
        minLos: Int? = null,
        maxLos: Int? = null,
        stopSell: Boolean? = null
    ): PendingPmsAction.UpdateRatePlan {
        val currency = _uiState.value.connectionStatus.property?.currencyCode?.ifBlank { "USD" } ?: "USD"
        val details = buildList {
            add("Action" to "Update Rate Plan (postRate)")
            add("Rate Plan ID" to "#$rateId")
            add("Dates" to "$startDate → $endDate")
            rateAmount?.let { add("Rate Amount" to PmsDateUtils.formatCurrency(it, currency)) }
            minLos?.let { add("Min LOS" to "$it nights") }
            maxLos?.let { add("Max LOS" to "$it nights") }
            stopSell?.let { add("Stop Sell" to if (it) "On: stop new bookings" else "Off: reopen bookings") }
        }
        return PendingPmsAction.UpdateRatePlan(
            actionId = UUID.randomUUID().toString(),
            rateId = rateId,
            startDate = startDate,
            endDate = endDate,
            rateAmount = rateAmount,
            minLos = minLos,
            maxLos = maxLos,
            stopSell = stopSell,
            title = "Confirm Rate Plan Update",
            summary = "Update rate plan #$rateId for $startDate → $endDate.",
            details = details
        )
    }

    private fun paymentAction(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ): PendingPmsAction.ProcessPayment {
        val currency = _uiState.value.connectionStatus.property?.currencyCode?.ifBlank { "USD" } ?: "USD"
        val formattedAmount = PmsDateUtils.formatCurrency(amount, currency)
        val details = buildList {
            add("Action" to "Process Payment (postPayment)")
            add("Reservation ID" to "#$reservationId")
            add("Amount" to formattedAmount)
            add("Method" to paymentType.uppercase(Locale.US))
            add("Type" to if (isDeposit) "Deposit" else "Payment")
            description?.let { add("Note" to it.take(160)) }
        }
        return PendingPmsAction.ProcessPayment(
            actionId = UUID.randomUUID().toString(),
            reservationId = reservationId,
            amount = amount,
            paymentType = paymentType,
            description = description,
            isDeposit = isDeposit,
            title = "Confirm Payment",
            summary = "Post $formattedAmount ($paymentType) to reservation #$reservationId.",
            details = details
        )
    }

    private fun newReservationAction(draft: BookingDraft): PendingPmsAction.SubmitNewReservation {
        val guestName = listOf(draft.guestFirstName, draft.guestLastName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val guestContact = listOf(draft.guestEmail, draft.guestPhone)
            .filter { it.isNotBlank() }
            .joinToString(" • ")
        val details = buildList {
            add("Action" to "Create Reservation (postReservation)")
            add("Guest" to guestName)
            if (guestContact.isNotBlank()) add("Contact" to guestContact)
            add("Stay" to "${draft.checkInDate} → ${draft.checkOutDate}")
            add("Room" to "${draft.roomTypeName} (ID: ${draft.roomTypeId})")
            if (draft.substitutionNote.isNotBlank()) add("Substitution" to draft.substitutionNote)
            if (draft.ratePlanName.isNotBlank()) add("Rate Plan" to draft.ratePlanName)
            draft.quotedTotalAmount?.let { total ->
                add("Estimated Total" to PmsDateUtils.formatCurrency(total, draft.quotedCurrency))
            }
        }
        return PendingPmsAction.SubmitNewReservation(
            actionId = UUID.randomUUID().toString(),
            draft = draft,
            title = "Confirm New Reservation",
            summary = "Create reservation for $guestName (${draft.checkInDate} → ${draft.checkOutDate}).",
            details = details
        )
    }

    private fun mcpToolAction(toolName: String) = PendingPmsAction.McpToolCall(
        actionId = UUID.randomUUID().toString(),
        toolName = toolName,
        title = "Confirm property tool",
        summary = "Run the property tool `$toolName`. It may change data in your property system.",
        details = listOf(
            "Action" to "Run property tool",
            "Tool Name" to toolName
        )
    )

    private fun markPendingCardStatus(
        messages: List<ChatMessage>,
        actionId: String,
        newStatus: PendingActionStatus
    ): List<ChatMessage> = messages.map { msg ->
        val att = msg.attachment
        if (att is ChatAttachment.PendingActionConfirmationCard && att.action.actionId == actionId) {
            msg.copy(attachment = att.copy(status = newStatus))
        } else {
            msg
        }
    }

    // Direct UI actions
    private fun launchProcessingAction(
        fromSheet: Boolean = false,
        pendingReservationId: String? = null,
        beforeLaunch: (() -> Unit)? = null,
        block: suspend () -> Unit
    ) {
        if (_uiState.value.isProcessing || _uiState.value.isSheetSubmitting) return
        beforeLaunch?.invoke()
        _uiState.update { state ->
            state.copy(
                isProcessing = true,
                isSheetSubmitting = fromSheet,
                sheetError = if (fromSheet) null else state.sheetError,
                pendingReservationIds = if (pendingReservationId != null) {
                    state.pendingReservationIds + pendingReservationId
                } else {
                    state.pendingReservationIds
                }
            )
        }
        viewModelScope.launch {
            try {
                block()
            } finally {
                _uiState.update { state ->
                    state.copy(
                        isProcessing = false,
                        isSheetSubmitting = false,
                        pendingReservationIds = if (pendingReservationId != null) {
                            state.pendingReservationIds - pendingReservationId
                        } else {
                            state.pendingReservationIds
                        }
                    )
                }
            }
        }
    }

    fun searchReservations(filter: ReservationSearchFilter) {
        val sheet = _uiState.value.activeSheet as? ActiveSheet.SearchReservations
        launchProcessingAction(
            fromSheet = sheet != null,
            beforeLaunch = {
                if (sheet == null) {
                    appendUserMessage("Search reservations (${filter.describe()})")
                }
            }
        ) {
            performReservationSearch(
                filter = filter,
                sheet = sheet
            )
        }
    }

    private suspend fun performReservationSearch(
        filter: ReservationSearchFilter,
        sheet: ActiveSheet? = null
    ) {
        repository.searchReservationsPage(
            filter = filter,
            pageNumber = 1,
            pageSize = ReservationSearchPage.DEFAULT_PAGE_SIZE
        ).fold(
            onSuccess = { page ->
                if (sheet != null) {
                    closeSheetIfStill(sheet)
                    appendUserMessage("Search reservations (${filter.describe()})")
                }
                val uniqueReservations = deduplicateReservations(page.reservations)
                cacheReservations(uniqueReservations)
                val summary = formatSearchSummary(
                    reservations = uniqueReservations,
                    filter = filter,
                    page = page
                )
                appendAssistantMessage(
                    text = summary,
                    toolBadge = HospitalityCopyPresenter.badgeForOperation("getReservations"),
                    attachment = ChatAttachment.ReservationsList(
                        reservations = uniqueReservations,
                        filter = filter,
                        pageNumber = page.pageNumber,
                        pageSize = page.pageSize,
                        scannedCount = page.pageCount,
                        totalCount = page.totalCount,
                        hasMorePages = page.hasMorePages,
                        isLoadingMore = false,
                        isLocalFilterFallback = page.isLocalFilterFallback
                    )
                )
            },
            onFailure = { err ->
                if (!showSheetError(sheet, "getReservations", err)) {
                    appendApiError(
                        operation = "getReservations",
                        err = err,
                        retryAction = ErrorRecoveryAction.RetryReservationSearch(filter)
                    )
                }
            }
        )
    }

    fun loadMoreReservations(messageId: String) {
        var targetAttachment: ChatAttachment.ReservationsList? = null
        _uiState.update { state ->
            val msg = state.messages.firstOrNull { it.id == messageId }
            val listAttachment = msg?.attachment as? ChatAttachment.ReservationsList
            if (listAttachment == null || listAttachment.isLoadingMore || !listAttachment.hasMorePages) {
                state
            } else {
                targetAttachment = listAttachment
                state.copy(
                    messages = state.messages.map { item ->
                        if (item.id == messageId) {
                            item.copy(
                                attachment = listAttachment.copy(
                                    isLoadingMore = true,
                                    loadMoreError = null
                                )
                            )
                        } else {
                            item
                        }
                    }
                )
            }
        }
        val current = targetAttachment ?: return
        val nextPage = current.pageNumber + 1

        viewModelScope.launch {
            repository.searchReservationsPage(
                filter = current.filter,
                pageNumber = nextPage,
                pageSize = current.pageSize
            ).fold(
                onSuccess = { page ->
                    _uiState.update { state ->
                        val latest = state.messages.firstOrNull { it.id == messageId }
                            ?.attachment as? ChatAttachment.ReservationsList ?: return@update state
                        // A later page may repeat a reservation whose balance was refreshed
                        // while the page was loading. Keep the current card and cache for duplicates.
                        val merged = mergeUniqueReservations(latest.reservations, page.reservations)
                        val newlyLoaded = merged.drop(latest.reservations.size)
                        val refreshedCache = (newlyLoaded + state.recentReservations)
                            .distinctBy { it.reservationId }
                            .take(25)
                        state.copy(
                            recentReservations = refreshedCache,
                            messages = state.messages.map { item ->
                                if (item.id != messageId) {
                                    item
                                } else {
                                    val effectiveTotal = page.totalCount ?: latest.totalCount
                                    val isFallback = latest.isLocalFilterFallback || page.isLocalFilterFallback
                                    val newScanned = latest.scannedCount + page.pageCount
                                    val hasMore = page.hasMorePages &&
                                        (isFallback || effectiveTotal == null || merged.size < effectiveTotal)
                                    item.copy(
                                        attachment = latest.copy(
                                            reservations = merged,
                                            pageNumber = page.pageNumber,
                                            scannedCount = newScanned,
                                            totalCount = effectiveTotal,
                                            hasMorePages = hasMore,
                                            isLoadingMore = false,
                                            isLocalFilterFallback = isFallback,
                                            loadMoreError = null
                                        )
                                    )
                                }
                            }
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    val errMsg = "Unable to load more reservations. Please try again."
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages.map { item ->
                                if (item.id != messageId) {
                                    item
                                } else {
                                    val latest = item.attachment as? ChatAttachment.ReservationsList ?: current
                                    item.copy(
                                        attachment = latest.copy(
                                            isLoadingMore = false,
                                            loadMoreError = errMsg
                                        )
                                    )
                                }
                            }
                        )
                    }
                }
            )
        }
    }

    private fun deduplicateReservations(items: List<ReservationSummary>): List<ReservationSummary> {
        val seen = HashSet<String>(items.size)
        return items.filter { res ->
            res.reservationId.isBlank() || seen.add(res.reservationId)
        }
    }

    private fun mergeUniqueReservations(
        existing: List<ReservationSummary>,
        incoming: List<ReservationSummary>
    ): List<ReservationSummary> {
        val seen = HashSet<String>(existing.size + incoming.size)
        existing.forEach { res ->
            if (res.reservationId.isNotBlank()) seen.add(res.reservationId)
        }
        val appended = incoming.filter { res ->
            res.reservationId.isBlank() || seen.add(res.reservationId)
        }
        return existing + appended
    }

    private fun formatSearchSummary(
        reservations: List<ReservationSummary>,
        filter: ReservationSearchFilter,
        page: ReservationSearchPage
    ): String {
        val filterDesc = filter.describe()
        return when {
            reservations.isEmpty() && page.hasMorePages -> {
                val scannedLabel = page.totalCount?.let { "${page.pageCount} of $it" } ?: "${page.pageCount}"
                "No matches found in the first $scannedLabel reservations for $filterDesc. More pages exist — tap Load More to scan the next page or filter by date range."
            }
            reservations.isEmpty() -> {
                "No reservations matched $filterDesc."
            }
            page.isLocalFilterFallback && page.hasMorePages -> {
                val scannedLabel = page.totalCount?.let { "${page.pageCount} of $it" } ?: "${page.pageCount}"
                "Found ${reservations.size} reservation${if (reservations.size == 1) "" else "s"} in the first $scannedLabel scanned for $filterDesc. More pages remain."
            }
            page.totalCount != null && !page.isLocalFilterFallback && page.totalCount > reservations.size -> {
                "Showing ${reservations.size} of ${page.totalCount} reservations matching $filterDesc."
            }
            else -> {
                "Found ${reservations.size} reservation${if (reservations.size == 1) "" else "s"} matching $filterDesc."
            }
        }
    }

    fun startGuidedBooking() {
        if (_uiState.value.isProcessing || _uiState.value.isSheetSubmitting) return
        closeSheet()
        val selectedPlan = _uiState.value.selectedRatePlan
        val draft = _uiState.value.activeBookingDraft ?: BookingDraft(
            ratePlanId = selectedPlan?.rateId.orEmpty(),
            ratePlanName = selectedPlan?.name.orEmpty()
        )
        _uiState.update { it.copy(activeBookingDraft = draft, isProcessing = true) }
        appendUserMessage("New booking")
        viewModelScope.launch {
            try {
                val (effectiveStart, effectiveEnd) = PmsDateUtils.normalizeIsoDateRange(
                    startDate = draft.checkInDate,
                    endDate = draft.checkOutDate,
                    defaultStartDate = currentPropertyDate()
                )
                loadGuidedBookingCatalog(
                    draft = draft,
                    roomTypesStartDate = draft.checkInDate.takeIf { it.isNotBlank() },
                    roomTypesEndDate = draft.checkOutDate.takeIf { it.isNotBlank() },
                    ratePlansStartDate = effectiveStart,
                    ratePlansEndDate = effectiveEnd,
                    updateActiveDraft = false,
                    promptText = "Tell me what you'd like to book in plain language — for example: \"Book a room for 2 people in one bed for tomorrow for 2 nights\" — and I'll check live availability, match the room, and quote the rate.",
                    toolBadge = "Conversational Booking"
                )
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private suspend fun loadGuidedBookingCatalog(
        draft: BookingDraft,
        roomTypesStartDate: String? = null,
        roomTypesEndDate: String? = null,
        ratePlansStartDate: String,
        ratePlansEndDate: String,
        updateActiveDraft: Boolean,
        promptText: String,
        toolBadge: String
    ) {
        val catalog = fetchBookingCatalog(
            roomStartDate = roomTypesStartDate,
            roomEndDate = roomTypesEndDate,
            rateStartDate = ratePlansStartDate,
            rateEndDate = ratePlansEndDate,
            refreshRoomTypes = true,
            refreshRatePlans = true
        )
        _uiState.update { state ->
            state.copy(
                activeBookingDraft = if (updateActiveDraft) draft else state.activeBookingDraft,
                cachedRoomTypes = catalog.roomTypes,
                cachedRatePlans = catalog.ratePlans
            )
        }
        emitBookingCatalogWarningIfNeeded(
            catalog = catalog,
            startDate = ratePlansStartDate,
            endDate = ratePlansEndDate
        )
        appendAssistantMessage(
            text = promptText,
            toolBadge = toolBadge,
            attachment = ChatAttachment.GuidedBookingCard(
                draft = draft,
                availableRoomTypes = catalog.roomTypes,
                availableRatePlans = catalog.ratePlans
            )
        )
    }

    fun updateBookingDraft(updated: BookingDraft) {
        _uiState.update { state ->
            val newMessages = state.messages.map { msg ->
                if (msg.attachment is ChatAttachment.GuidedBookingCard) {
                    msg.copy(
                        attachment = msg.attachment.copy(
                            draft = updated,
                            availableRoomTypes = state.cachedRoomTypes,
                            availableRatePlans = state.cachedRatePlans
                        )
                    )
                } else {
                    msg
                }
            }
            state.copy(activeBookingDraft = updated, messages = newMessages)
        }
    }

    fun selectBookingRoomType(roomType: RoomTypeInfo) {
        val current = _uiState.value.activeBookingDraft ?: BookingDraft()
        val nights = PmsDateUtils.calculateNights(current.checkInDate, current.checkOutDate)
            .takeIf { it > 0 } ?: current.quotedNights.coerceAtLeast(1)
        val matchingPlan = _uiState.value.cachedRatePlans.firstOrNull {
            it.roomTypeId.equals(roomType.roomTypeId, ignoreCase = true)
        }
        val nightly = roomType.defaultRate ?: matchingPlan?.baseRate ?: current.quotedNightlyRate
        val total = nightly?.let { it * nights }
        updateBookingDraft(
            current.copy(
                roomTypeId = roomType.roomTypeId,
                roomTypeName = roomType.roomTypeName,
                quotedNightlyRate = nightly,
                quotedTotalAmount = total,
                quotedCurrency = roomType.currency.ifBlank { current.quotedCurrency },
                quotedNights = nights,
                substitutionNote = ""
            )
        )
    }

    fun selectBookingRatePlan(ratePlan: RatePlan) {
        _uiState.update { it.copy(selectedRatePlan = ratePlan) }
        val current = _uiState.value.activeBookingDraft ?: BookingDraft()
        val nights = PmsDateUtils.calculateNights(current.checkInDate, current.checkOutDate)
            .takeIf { it > 0 } ?: current.quotedNights.coerceAtLeast(1)
        val nightly = ratePlan.baseRate ?: current.quotedNightlyRate
        val total = nightly?.let { it * nights }
        updateBookingDraft(
            current.copy(
                ratePlanId = ratePlan.rateId,
                ratePlanName = ratePlan.name,
                quotedNightlyRate = nightly,
                quotedTotalAmount = total,
                quotedCurrency = ratePlan.currency.ifBlank { current.quotedCurrency },
                quotedNights = nights
            )
        )
    }

    fun submitBookingDraft() {
        val draft = _uiState.value.activeBookingDraft ?: return
        if (!draft.isReadyToCreate) return
        val sheet = _uiState.value.activeSheet as? ActiveSheet.GuidedBookingEditor
        launchProcessingAction(
            fromSheet = sheet != null,
            beforeLaunch = {
                // This submission replaces a booking the assistant is still waiting on
                cancelSupersededPendingAction { it is PendingPmsAction.SubmitNewReservation }
            }
        ) {
            submitBookingDraftInternal(draft, sheet = sheet)
        }
    }

    private suspend fun submitBookingDraftInternal(
        draft: BookingDraft,
        sheet: ActiveSheet? = null
    ) {
        repository.createReservation(draft).fold(
            onSuccess = { created ->
                closeSheetIfStill(sheet)
                cacheReservations(listOf(created))
                _uiState.update { it.copy(activeBookingDraft = null) }
                appendAssistantMessage(
                    text = "Reservation #${created.reservationId} created in Cloudbeds for ${created.guestName} (${created.checkInDate} → ${created.checkOutDate}).",
                    toolBadge = HospitalityCopyPresenter.badgeForOperation("postReservation"),
                    attachment = ChatAttachment.ReservationDetail(created)
                )
            },
            onFailure = { err ->
                if (HospitalityCopyPresenter.isOutcomeUnknown(err)) {
                    // The room may already be booked, so offer a search, not a resubmit
                    closeSheetIfStill(sheet)
                    val guestName = "${draft.guestFirstName} ${draft.guestLastName}".trim()
                    appendApiError(
                        operation = "postReservation",
                        err = err,
                        retryAction = ErrorRecoveryAction.RetryReservationSearch(
                            ReservationSearchFilter(guestName = guestName)
                        ),
                        retryLabel = "Search bookings"
                    )
                } else if (!showSheetError(sheet, "postReservation", err)) {
                    appendApiError(
                        operation = "postReservation",
                        err = err,
                        retryAction = ErrorRecoveryAction.RetryCreateBooking(draft),
                        canEditDraft = true
                    )
                }
            }
        )
    }

    fun loadRatePlans() {
        launchProcessingAction(
            beforeLaunch = {
                closeSheet()
                appendUserMessage("Show today's rate plans")
            }
        ) {
            val today = currentPropertyDate()
            performLoadRatePlans(
                startDate = today,
                endDate = nextPropertyDate(today)
            )
        }
    }

    private suspend fun performLoadRatePlans(
        startDate: String? = null,
        endDate: String? = null
    ) {
        val (effectiveStart, effectiveEnd) = PmsDateUtils.normalizeIsoDateRange(
            startDate = startDate,
            endDate = endDate,
            defaultStartDate = currentPropertyDate()
        )
        repository.getRatePlans(
            startDate = effectiveStart,
            endDate = effectiveEnd
        ).fold(
            onSuccess = { plans ->
                _uiState.update { it.copy(cachedRatePlans = plans) }
                val summary = if (plans.isEmpty()) {
                    "No rate plans were returned for $effectiveStart → $effectiveEnd."
                } else {
                    "Loaded ${plans.size} rate plan${if (plans.size == 1) "" else "s"} for $effectiveStart → $effectiveEnd. Tap Select Plan on any rate plan to attach it to bookings or rate updates."
                }
                appendAssistantMessage(
                    text = summary,
                    toolBadge = HospitalityCopyPresenter.badgeForOperation("getRatePlans"),
                    attachment = ChatAttachment.RatePlansList(
                        ratePlans = plans,
                        selectedRateId = _uiState.value.selectedRatePlan?.rateId
                    )
                )
            },
            onFailure = { err ->
                appendApiError(
                    operation = "getRatePlans",
                    err = err,
                    retryAction = ErrorRecoveryAction.RetryLoadRatePlans(
                        startDate = effectiveStart,
                        endDate = effectiveEnd
                    )
                )
            }
        )
    }

    fun selectRatePlan(ratePlan: RatePlan) {
        _uiState.update { state ->
            val updatedDraft = state.activeBookingDraft?.copy(
                ratePlanId = ratePlan.rateId,
                ratePlanName = ratePlan.name
            )
            val updatedMessages = state.messages.map { msg ->
                when (val att = msg.attachment) {
                    is ChatAttachment.RatePlansList ->
                        msg.copy(attachment = att.copy(selectedRateId = ratePlan.rateId))
                    is ChatAttachment.GuidedBookingCard ->
                        msg.copy(
                            attachment = att.copy(
                                draft = updatedDraft ?: att.draft
                            )
                        )
                    else -> msg
                }
            }
            state.copy(
                selectedRatePlan = ratePlan,
                activeBookingDraft = updatedDraft,
                messages = updatedMessages
            )
        }
        appendAssistantMessage(
            text = "Selected rate plan \"${ratePlan.name}\" (ID: ${ratePlan.rateId}). It is now active for new bookings and rate adjustments.",
            toolBadge = "Rate Plan Active"
        )
    }

    fun requestCheckInConfirmation(reservation: ReservationSummary) {
        if (_uiState.value.isProcessing) return
        _uiState.update {
            it.copy(pendingConfirmation = PendingReservationAction.CheckIn(reservation))
        }
    }

    fun requestCheckOutConfirmation(reservation: ReservationSummary) {
        if (_uiState.value.isProcessing) return
        _uiState.update {
            it.copy(pendingConfirmation = PendingReservationAction.CheckOut(reservation))
        }
    }

    fun requestCancelReservationConfirmation(
        reservation: ReservationSummary,
        guestFirstName: String?,
        guestLastName: String?,
        guestEmail: String?,
        guestPhone: String?,
        startDate: String?,
        endDate: String?,
        notes: String?
    ) {
        if (_uiState.value.isProcessing) return
        _uiState.update {
            it.copy(
                activeSheet = null,
                sheetError = null,
                pendingConfirmation = PendingReservationAction.CancelReservation(
                    reservation = reservation,
                    guestFirstName = guestFirstName,
                    guestLastName = guestLastName,
                    guestEmail = guestEmail,
                    guestPhone = guestPhone,
                    startDate = startDate,
                    endDate = endDate,
                    notes = notes
                )
            )
        }
    }

    fun dismissPendingConfirmation() {
        _uiState.update { it.copy(pendingConfirmation = null) }
    }

    fun openPaymentFromConfirmation(reservation: ReservationSummary) {
        _uiState.update {
            it.copy(
                pendingConfirmation = null,
                activeSheet = ActiveSheet.ProcessPayment(reservation),
                sheetError = null
            )
        }
    }

    fun confirmPendingAction() {
        val currentState = _uiState.value
        if (currentState.isProcessing) return
        val pending = currentState.pendingConfirmation ?: return
        _uiState.update { it.copy(pendingConfirmation = null, isProcessing = true) }
        viewModelScope.launch {
            try {
                when (pending) {
                    is PendingReservationAction.CheckIn -> {
                        performCheckIn(pending.reservation.reservationId)
                    }

                    is PendingReservationAction.CheckOut -> {
                        performCheckOut(pending.reservation.reservationId)
                    }

                    is PendingReservationAction.CancelReservation -> {
                        performEditReservation(
                            reservationId = pending.reservation.reservationId,
                            status = ReservationStatus.CANCELED.apiValue,
                            guestFirstName = pending.guestFirstName,
                            guestLastName = pending.guestLastName,
                            guestEmail = pending.guestEmail,
                            guestPhone = pending.guestPhone,
                            startDate = pending.startDate,
                            endDate = pending.endDate,
                            notes = pending.notes
                        )
                    }
                }
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    fun checkInReservation(reservationId: String) =
        launchProcessingAction(pendingReservationId = reservationId) { performCheckIn(reservationId) }

    private suspend fun performCheckIn(reservationId: String) =
        performReservationStatusTransition(
            reservationId = reservationId,
            action = { repository.checkInReservation(reservationId) },
            targetStatus = ReservationStatus.CHECKED_IN,
            pastTenseVerb = "Checked in",
            errorLabel = "putReservation (Check-In)",
            retryAction = ErrorRecoveryAction.RetryCheckIn(reservationId)
        )

    fun checkOutReservation(reservationId: String) =
        launchProcessingAction(pendingReservationId = reservationId) { performCheckOut(reservationId) }

    private suspend fun performCheckOut(reservationId: String) =
        performReservationStatusTransition(
            reservationId = reservationId,
            action = { repository.checkOutReservation(reservationId) },
            targetStatus = ReservationStatus.CHECKED_OUT,
            pastTenseVerb = "Checked out",
            errorLabel = "putReservation (Check-Out)",
            retryAction = ErrorRecoveryAction.RetryCheckOut(reservationId)
        )

    private suspend fun performReservationStatusTransition(
        reservationId: String,
        action: suspend () -> Result<ReservationSummary>,
        targetStatus: ReservationStatus,
        pastTenseVerb: String,
        errorLabel: String,
        retryAction: ErrorRecoveryAction
    ) {
        withPendingReservation(reservationId, statusChange = targetStatus) {
            action().fold(
                onSuccess = { updated ->
                    cacheReservations(listOf(updated))
                    syncReservationInMessages(updated)
                    refreshDashboard(postToChat = false)
                    appendAssistantMessage(
                        text = "$pastTenseVerb reservation #${updated.reservationId} (${updated.guestName}).",
                        toolBadge = HospitalityCopyPresenter.badgeForOperation(errorLabel),
                        attachment = ChatAttachment.ReservationDetail(updated)
                    )
                },
                onFailure = { err -> appendApiError(errorLabel, err, retryAction = retryAction) }
            )
        }
    }

    fun editReservation(
        reservationId: String,
        status: String?,
        guestFirstName: String?,
        guestLastName: String?,
        guestEmail: String?,
        guestPhone: String?,
        startDate: String?,
        endDate: String?,
        notes: String?
    ) {
        val sheet = _uiState.value.activeSheet as? ActiveSheet.EditReservation
        launchProcessingAction(
            fromSheet = sheet != null,
            pendingReservationId = reservationId
        ) {
            performEditReservation(
                reservationId = reservationId,
                status = status,
                guestFirstName = guestFirstName,
                guestLastName = guestLastName,
                guestEmail = guestEmail,
                guestPhone = guestPhone,
                startDate = startDate,
                endDate = endDate,
                notes = notes,
                sheet = sheet
            )
        }
    }

    private suspend fun performEditReservation(
        reservationId: String,
        status: String?,
        guestFirstName: String?,
        guestLastName: String?,
        guestEmail: String?,
        guestPhone: String?,
        startDate: String?,
        endDate: String?,
        notes: String?,
        sheet: ActiveSheet? = null
    ) {
        withPendingReservation(reservationId) {
            repository.updateReservation(
                reservationId = reservationId,
                status = status,
                guestFirstName = guestFirstName,
                guestLastName = guestLastName,
                guestEmail = guestEmail,
                guestPhone = guestPhone,
                startDate = startDate,
                endDate = endDate,
                notes = notes
            ).fold(
                onSuccess = { updated ->
                    closeSheetIfStill(sheet)
                    cacheReservations(listOf(updated))
                    syncReservationInMessages(updated)
                    appendAssistantMessage(
                        text = "Updated reservation #${updated.reservationId} in Cloudbeds.",
                        toolBadge = HospitalityCopyPresenter.badgeForOperation("putReservation"),
                        attachment = ChatAttachment.ReservationDetail(updated)
                    )
                },
                onFailure = { err ->
                    if (!showSheetError(sheet, "putReservation", err)) {
                        appendApiError(
                            operation = "putReservation",
                            err = err,
                            retryAction = ErrorRecoveryAction.RetryEditReservation(
                                reservationId = reservationId,
                                status = status,
                                guestFirstName = guestFirstName,
                                guestLastName = guestLastName,
                                guestEmail = guestEmail,
                                guestPhone = guestPhone,
                                startDate = startDate,
                                endDate = endDate,
                                notes = notes
                            )
                        )
                    }
                }
            )
        }
    }

    fun fetchRoomTypesForBooking(
        startDate: String? = null,
        endDate: String? = null
    ) {
        if (_uiState.value.isLoadingRoomTypes) return
        val generation = connectionGeneration.get()
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRoomTypes = true, roomTypesError = null) }
            try {
                val result = repository.getRoomTypes(
                    startDate = startDate?.trim()?.takeIf { it.isNotBlank() },
                    endDate = endDate?.trim()?.takeIf { it.isNotBlank() }
                )
                if (generation != connectionGeneration.get()) {
                    _uiState.update { it.copy(isLoadingRoomTypes = false) }
                    return@launch
                }
                result.fold(
                    onSuccess = { fetched ->
                        _uiState.update {
                            it.copy(
                                cachedRoomTypes = fetched,
                                isLoadingRoomTypes = false,
                                roomTypesError = if (fetched.isEmpty()) {
                                    "No room types returned by Cloudbeds."
                                } else {
                                    null
                                }
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                isLoadingRoomTypes = false,
                                roomTypesError = "Couldn't load room types from Cloudbeds. Check your connection and retry."
                            )
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    suspend fun searchReservationsForPayment(query: String): Result<List<ReservationSummary>> {
        val cleaned = query.trim()
        if (cleaned.isBlank()) return Result.success(_uiState.value.recentReservations)
        val looksLikeId = cleaned.all { it.isDigit() || it == '-' || it == '_' } ||
            cleaned.startsWith("RES", ignoreCase = true)
        val filter = if (looksLikeId) {
            ReservationSearchFilter(reservationId = cleaned)
        } else {
            ReservationSearchFilter(guestName = cleaned)
        }
        val primary = repository.searchReservations(filter)
        val resolved = if (primary.isSuccess && primary.getOrNull().isNullOrEmpty() && looksLikeId) {
            repository.getReservationDetails(cleaned).map { listOf(it) }.recoverCatching {
                repository.searchReservations(ReservationSearchFilter(guestName = cleaned))
                    .getOrDefault(emptyList())
            }
        } else {
            primary
        }
        resolved.getOrNull()?.let { cacheReservations(it) }
        return resolved
    }

    fun updateRatePlan(
        rateId: String,
        startDate: String,
        endDate: String,
        rateAmount: Double?,
        minLos: Int?,
        maxLos: Int?,
        stopSell: Boolean?
    ) {
        val sheet = _uiState.value.activeSheet as? ActiveSheet.EditRatePlan
        launchProcessingAction(
            fromSheet = sheet != null,
            beforeLaunch = {
                // This submission replaces a rate change the assistant is still waiting on
                cancelSupersededPendingAction {
                    it is PendingPmsAction.UpdateRatePlan && it.rateId == rateId
                }
            }
        ) {
            performUpdateRatePlan(
                rateId = rateId,
                startDate = startDate,
                endDate = endDate,
                rateAmount = rateAmount,
                minLos = minLos,
                maxLos = maxLos,
                stopSell = stopSell,
                sheet = sheet
            )
        }
    }

    private suspend fun performUpdateRatePlan(
        rateId: String,
        startDate: String,
        endDate: String,
        rateAmount: Double?,
        minLos: Int? = null,
        maxLos: Int? = null,
        stopSell: Boolean? = null,
        sheet: ActiveSheet? = null
    ) {
        repository.updateRatePlan(
            rateId = rateId,
            startDate = startDate,
            endDate = endDate,
            rateAmount = rateAmount,
            minLos = minLos,
            maxLos = maxLos,
            stopSell = stopSell
        ).fold(
            onSuccess = { msg ->
                closeSheetIfStill(sheet)
                appendAssistantMessage(
                    text = if (startDate == endDate) {
                        "Rate plan #$rateId updated for $startDate."
                    } else {
                        "Rate plan #$rateId updated for $startDate through $endDate."
                    },
                    toolBadge = HospitalityCopyPresenter.badgeForOperation("postRate"),
                    attachment = ChatAttachment.RateUpdateConfirmation(rateId, msg)
                )
            },
            onFailure = { err ->
                if (!showSheetError(sheet, "postRate", err)) {
                    appendApiError(
                        operation = "postRate",
                        err = err,
                        retryAction = ErrorRecoveryAction.RetryUpdateRatePlan(
                            rateId = rateId,
                            startDate = startDate,
                            endDate = endDate,
                            rateAmount = rateAmount,
                            minLos = minLos,
                            maxLos = maxLos,
                            stopSell = stopSell
                        )
                    )
                }
            }
        )
    }

    fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ) {
        val sheet = _uiState.value.activeSheet as? ActiveSheet.ProcessPayment
        launchProcessingAction(
            fromSheet = sheet != null,
            pendingReservationId = reservationId,
            beforeLaunch = {
                // This submission replaces a payment the assistant is still waiting on
                cancelSupersededPendingAction {
                    it is PendingPmsAction.ProcessPayment && it.reservationId == reservationId
                }
            }
        ) {
            performProcessPayment(
                reservationId = reservationId,
                amount = amount,
                paymentType = paymentType,
                description = description,
                isDeposit = isDeposit,
                sheet = sheet
            )
        }
    }

    private suspend fun performProcessPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean,
        sheet: ActiveSheet? = null
    ) {
        withPendingReservation(reservationId) {
            repository.processPayment(
                reservationId = reservationId,
                amount = amount,
                paymentType = paymentType,
                description = description,
                isDeposit = isDeposit
            ).fold(
                onSuccess = { receipt ->
                    closeSheetIfStill(sheet)
                    if (repository.isApiKeyConfigured()) {
                        refreshDashboard(postToChat = false)
                    }
                    val paymentLabel = HospitalityCopyPresenter.paymentMethodLabel(receipt.paymentType)
                    val propertyName = resolveCachedPropertyName()
                    val existingReservation = findCachedReservation(receipt.reservationId)
                    val refreshResult = try {
                        repository.getReservationDetails(receipt.reservationId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }

                    refreshResult.fold(
                        onSuccess = { refreshed ->
                            syncUpdatedReservation(refreshed)
                            val enrichedReceipt = receipt.copy(
                                currency = refreshed.currency.ifBlank { receipt.currency },
                                guestName = refreshed.guestName.takeIf { it.isNotBlank() }
                                    ?: existingReservation?.guestName?.takeIf { it.isNotBlank() },
                                propertyName = propertyName,
                                remainingBalance = refreshed.balanceDue,
                                isBalanceRefreshFailed = false
                            )
                            val formattedAmount = CurrencyFormatter.format(
                                enrichedReceipt.amount,
                                enrichedReceipt.currency
                            )
                            val formattedBalance = CurrencyFormatter.format(
                                refreshed.balanceDue,
                                enrichedReceipt.currency
                            )
                            appendAssistantMessage(
                                text = "Recorded $formattedAmount ($paymentLabel) for reservation #${enrichedReceipt.reservationId}. Updated balance due: $formattedBalance.",
                                toolBadge = HospitalityCopyPresenter.badgeForOperation("postPayment"),
                                attachment = ChatAttachment.PaymentReceiptCard(enrichedReceipt)
                            )
                        },
                        onFailure = {
                            val unverifiedReceipt = receipt.copy(
                                guestName = existingReservation?.guestName?.takeIf { it.isNotBlank() },
                                propertyName = propertyName,
                                remainingBalance = null,
                                isBalanceRefreshFailed = true
                            )
                            val formattedAmount = CurrencyFormatter.format(
                                unverifiedReceipt.amount,
                                unverifiedReceipt.currency
                            )
                            appendAssistantMessage(
                                text = "Recorded $formattedAmount ($paymentLabel) for reservation #${unverifiedReceipt.reservationId}, but could not refresh the updated balance. Tap Retry Refresh on the receipt before collecting again.",
                                toolBadge = HospitalityCopyPresenter.badgeForOperation("postPayment"),
                                attachment = ChatAttachment.PaymentReceiptCard(unverifiedReceipt)
                            )
                        }
                    )
                },
                onFailure = { err ->
                    val retry = ErrorRecoveryAction.RetryProcessPayment(
                        reservationId = reservationId,
                        amount = amount,
                        paymentType = paymentType,
                        description = description,
                        isDeposit = isDeposit
                    )
                    if (HospitalityCopyPresenter.isOutcomeUnknown(err)) {
                        // The charge may already be on the folio, so offer a balance check, not a resubmit
                        closeSheetIfStill(sheet)
                        appendApiError(
                            operation = "postPayment",
                            err = err,
                            retryAction = ErrorRecoveryAction.RetryGetReservation(reservationId),
                            retryLabel = "Check balance"
                        )
                    } else if (!showSheetError(sheet, "postPayment", err)) {
                        appendApiError(operation = "postPayment", err = err, retryAction = retry)
                    }
                }
            )
        }
    }

    private suspend fun withPendingReservation(
        reservationId: String,
        statusChange: ReservationStatus? = null,
        block: suspend () -> Unit
    ) {
        _uiState.update {
            it.copy(
                pendingReservationIds = it.pendingReservationIds + reservationId,
                pendingStatusChange = statusChange
            )
        }
        try {
            block()
        } finally {
            _uiState.update {
                it.copy(
                    pendingReservationIds = it.pendingReservationIds - reservationId,
                    pendingStatusChange = null
                )
            }
        }
    }

    fun retryErrorAction(action: ErrorRecoveryAction) {
        if (_uiState.value.isProcessing || _uiState.value.isSheetSubmitting) return
        // Retries that change a booking, rate or folio go back through manager confirmation
        val confirmation = confirmationFor(action)
        if (confirmation != null) {
            stagePendingAction(action = confirmation.first, introText = confirmation.second)
            return
        }
        when (action) {
            is ErrorRecoveryAction.RetryUserMessage -> sendUserMessage(action.prompt)
            ErrorRecoveryAction.RetryDashboard -> refreshDashboard(postToChat = true)
            else -> launchProcessingAction { repeatLookup(action) }
        }
    }

    /** The confirmation card a retry needs, or null when the retry only reads data. */
    private fun confirmationFor(action: ErrorRecoveryAction): Pair<PendingPmsAction, String>? =
        when (action) {
            is ErrorRecoveryAction.RetryCheckIn -> PendingPmsAction.CheckIn(
                actionId = UUID.randomUUID().toString(),
                reservationId = action.reservationId
            ) to "Please confirm checking in reservation #${action.reservationId}."

            is ErrorRecoveryAction.RetryCheckOut -> PendingPmsAction.CheckOut(
                actionId = UUID.randomUUID().toString(),
                reservationId = action.reservationId
            ) to "Please confirm checking out reservation #${action.reservationId}."

            is ErrorRecoveryAction.RetryEditReservation -> editReservationAction(
                reservationId = action.reservationId,
                status = action.status,
                guestFirstName = action.guestFirstName,
                guestLastName = action.guestLastName,
                guestEmail = action.guestEmail,
                guestPhone = action.guestPhone,
                startDate = action.startDate,
                endDate = action.endDate,
                notes = action.notes
            ) to "Please review and confirm the changes to reservation #${action.reservationId}."

            is ErrorRecoveryAction.RetryCreateBooking -> newReservationAction(action.draft) to
                "Please review and tap Confirm to create this reservation in Cloudbeds."

            is ErrorRecoveryAction.RetryUpdateRatePlan -> ratePlanUpdateAction(
                rateId = action.rateId,
                startDate = action.startDate,
                endDate = action.endDate,
                rateAmount = action.rateAmount,
                minLos = action.minLos,
                maxLos = action.maxLos,
                stopSell = action.stopSell
            ) to "Please review and confirm this rate plan update before it is sent to Cloudbeds."

            is ErrorRecoveryAction.RetryProcessPayment -> paymentAction(
                reservationId = action.reservationId,
                amount = action.amount,
                paymentType = action.paymentType,
                description = action.description,
                isDeposit = action.isDeposit
            ) to "Please review and confirm this payment before posting it to Cloudbeds."

            is ErrorRecoveryAction.RetryMcpTool ->
                if (CloudbedsMcpClient.isReadOnlyToolAllowed(action.toolName)) {
                    null
                } else {
                    mcpToolAction(action.toolName) to
                        "The property tool `${action.toolName}` may change data, so please confirm before I run it."
                }

            is ErrorRecoveryAction.RetryUserMessage,
            is ErrorRecoveryAction.RetryReservationSearch,
            is ErrorRecoveryAction.RetryGetReservation,
            is ErrorRecoveryAction.RetryLoadRatePlans,
            is ErrorRecoveryAction.RetryStreamReply,
            is ErrorRecoveryAction.RetryBookingCatalog,
            ErrorRecoveryAction.RetryPropertyInfo,
            ErrorRecoveryAction.RetryDashboard -> null
        }

    private suspend fun repeatLookup(action: ErrorRecoveryAction) {
        when (action) {
            is ErrorRecoveryAction.RetryReservationSearch -> performReservationSearch(filter = action.filter)

            is ErrorRecoveryAction.RetryGetReservation -> {
                repository.getReservationDetails(action.reservationId).fold(
                    onSuccess = { reservation ->
                        cacheReservations(listOf(reservation))
                        syncReservationInMessages(reservation)
                        if (action.openEditorOnSuccess) {
                            openSheet(ActiveSheet.EditReservation(reservation))
                        }
                        appendAssistantMessage(
                            text = "Loaded reservation #${reservation.reservationId} for ${reservation.guestName}.",
                            toolBadge = HospitalityCopyPresenter.badgeForOperation("getReservation"),
                            attachment = ChatAttachment.ReservationDetail(reservation)
                        )
                    },
                    onFailure = { err ->
                        appendApiError("getReservation", err, retryAction = action)
                    }
                )
            }

            is ErrorRecoveryAction.RetryLoadRatePlans -> performLoadRatePlans(
                startDate = action.startDate,
                endDate = action.endDate
            )

            ErrorRecoveryAction.RetryPropertyInfo -> {
                repository.getPropertyDetails().fold(
                    onSuccess = { prop ->
                        _uiState.update {
                            it.copy(connectionStatus = it.connectionStatus.copy(property = prop))
                        }
                        appendAssistantMessage(
                            text = "${prop.propertyName} (Property ID: ${prop.propertyId}) • Currency: ${prop.currencyCode} (${prop.currencySymbol}) • Timezone: ${prop.timezone.ifBlank { "Default" }}",
                            toolBadge = HospitalityCopyPresenter.badgeForOperation("getHotelDetails")
                        )
                    },
                    onFailure = { err ->
                        appendApiError("getHotelDetails", err, retryAction = action)
                    }
                )
            }

            is ErrorRecoveryAction.RetryMcpTool -> {
                val args = runCatching {
                    if (action.argsJson.isBlank()) JSONObject() else JSONObject(action.argsJson)
                }.getOrDefault(JSONObject())
                repository.invokeMcpTool(action.toolName, args, confirmedByManager = false).fold(
                    onSuccess = { resultText ->
                        appendAssistantMessage(
                            text = "Completed your property tool request.",
                            toolBadge = HospitalityCopyPresenter.badgeForOperation("MCP ${action.toolName}"),
                            attachment = ChatAttachment.McpOutputCard(action.toolName, resultText)
                        )
                    },
                    onFailure = { err ->
                        appendApiError("MCP ${action.toolName}", err, retryAction = action)
                    }
                )
            }

            is ErrorRecoveryAction.RetryStreamReply -> {
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages.map {
                            if (it.id == action.messageId) {
                                it.copy(isStreaming = true, attachment = null)
                            } else {
                                it
                            }
                        }
                    )
                }
                streamReplyToMessage(
                    msgId = action.messageId,
                    originalUserText = action.originalUserText,
                    fallbackText = action.fallbackText
                )
            }

            is ErrorRecoveryAction.RetryBookingCatalog -> {
                val start = action.startDate?.takeIf { it.isNotBlank() } ?: currentPropertyDate()
                val end = action.endDate?.takeIf { it.isNotBlank() && it > start }
                    ?: nextPropertyDate(start)
                val catalog = fetchBookingCatalog(
                    roomStartDate = action.startDate?.takeIf { it.isNotBlank() },
                    roomEndDate = action.endDate?.takeIf { it.isNotBlank() },
                    rateStartDate = start,
                    rateEndDate = end,
                    refreshRoomTypes = true,
                    refreshRatePlans = true
                )
                _uiState.update { state ->
                    val updatedMessages = state.messages.map { msg ->
                        if (msg.attachment is ChatAttachment.GuidedBookingCard) {
                            msg.copy(
                                attachment = msg.attachment.copy(
                                    availableRoomTypes = catalog.roomTypes,
                                    availableRatePlans = catalog.ratePlans
                                )
                            )
                        } else {
                            msg
                        }
                    }
                    state.copy(messages = updatedMessages)
                }
                if (catalog.hasFailures) {
                    emitBookingCatalogWarningIfNeeded(
                        catalog = catalog,
                        startDate = start,
                        endDate = end
                    )
                } else {
                    appendAssistantMessage(
                        text = "Loaded ${catalog.roomTypes.size} room type(s) and ${catalog.ratePlans.size} rate plan(s) from Cloudbeds.",
                        toolBadge = "Rooms & Rates"
                    )
                }
            }

            // Writes are confirmed first, and chat and dashboard retries run elsewhere
            else -> Unit
        }
    }

    private data class BookingCatalogResult(
        val roomTypes: List<RoomTypeInfo>,
        val ratePlans: List<RatePlan>,
        val roomTypesError: String? = null,
        val ratePlansError: String? = null
    ) {
        val hasFailures: Boolean get() = roomTypesError != null || ratePlansError != null
    }

    private suspend fun fetchBookingCatalog(
        roomStartDate: String? = null,
        roomEndDate: String? = null,
        rateStartDate: String,
        rateEndDate: String,
        refreshRoomTypes: Boolean = true,
        refreshRatePlans: Boolean = true
    ): BookingCatalogResult = coroutineScope {
        val cachedRoomTypes = _uiState.value.cachedRoomTypes
        val cachedRatePlans = _uiState.value.cachedRatePlans

        val roomTypesDeferred = if (refreshRoomTypes) {
            async {
                try {
                    repository.getRoomTypes(
                        startDate = roomStartDate,
                        endDate = roomEndDate
                    ).fold(
                        onSuccess = { fetched -> fetched to null },
                        onFailure = { err ->
                            Log.e(TAG, "Room types lookup failed", err)
                            val errorMessage = err.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "Unable to load room types."
                            cachedRoomTypes to errorMessage
                        }
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Room types lookup failed", e)
                    val errorMessage = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Unable to load room types."
                    cachedRoomTypes to errorMessage
                }
            }
        } else {
            null
        }

        val ratePlansDeferred = if (refreshRatePlans) {
            async {
                try {
                    repository.getRatePlans(
                        startDate = rateStartDate,
                        endDate = rateEndDate
                    ).fold(
                        onSuccess = { fetched -> fetched to null },
                        onFailure = { err ->
                            Log.e(TAG, "Rate plans lookup failed", err)
                            val errorMessage = err.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "Unable to load rate plans."
                            cachedRatePlans to errorMessage
                        }
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Rate plans lookup failed", e)
                    val errorMessage = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Unable to load rate plans."
                    cachedRatePlans to errorMessage
                }
            }
        } else {
            null
        }

        val (roomTypes, roomTypesError) = roomTypesDeferred?.await() ?: (cachedRoomTypes to null)
        val (ratePlans, ratePlansError) = ratePlansDeferred?.await() ?: (cachedRatePlans to null)

        if (refreshRoomTypes || refreshRatePlans) {
            _uiState.update { state ->
                state.copy(
                    cachedRoomTypes = if (refreshRoomTypes && roomTypesError == null) roomTypes else state.cachedRoomTypes,
                    cachedRatePlans = if (refreshRatePlans && ratePlansError == null) ratePlans else state.cachedRatePlans
                )
            }
        }

        BookingCatalogResult(
            roomTypes = roomTypes,
            ratePlans = ratePlans,
            roomTypesError = roomTypesError,
            ratePlansError = ratePlansError
        )
    }

    private fun emitBookingCatalogWarningIfNeeded(
        catalog: BookingCatalogResult,
        startDate: String?,
        endDate: String?
    ) {
        if (!catalog.hasFailures) return
        val details = listOfNotNull(
            catalog.roomTypesError?.let { "Room types: $it" },
            catalog.ratePlansError?.let { "Rate plans: $it" }
        ).joinToString(" • ")
        appendAssistantMessage(
            text = "Some live room or rate options could not be loaded from Cloudbeds.",
            toolBadge = "Rooms & Rates",
            attachment = ChatAttachment.ErrorNotice(
                title = "Rooms or rates not loaded",
                message = "Some options may be missing or out of date. Tap Retry to refresh availability or Edit Draft to enter details manually.",
                technicalDetails = "Reference: $details",
                retryAction = ErrorRecoveryAction.RetryBookingCatalog(
                    startDate = startDate,
                    endDate = endDate
                ),
                retryLabel = "Retry",
                canEditDraft = true
            )
        )
    }

    private fun syncReservationInMessages(updated: ReservationSummary) {
        syncUpdatedReservation(updated)
    }

    private fun DailyDashboardSummary.withUpdatedReservation(
        updated: ReservationSummary
    ): DailyDashboardSummary {
        fun List<ReservationSummary>.replaced() =
            map { if (it.reservationId == updated.reservationId) updated else it }
        return copy(
            upcomingCheckIns = upcomingCheckIns.replaced(),
            departures = departures.replaced(),
            inHouseGuests = inHouseGuests.replaced()
        )
    }

    fun retryRefreshBalanceForReceipt(reservationId: String, transactionId: String) {
        viewModelScope.launch {
            val refreshResult = try {
                repository.getReservationDetails(reservationId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }

            refreshResult.onSuccess { refreshed ->
                syncUpdatedReservation(refreshed)
                val propertyName = resolveCachedPropertyName()
                _uiState.update { state ->
                    val updatedMessages = state.messages.map { msg ->
                        val att = msg.attachment
                        if (att is ChatAttachment.PaymentReceiptCard &&
                            att.receipt.reservationId == reservationId &&
                            att.receipt.transactionId == transactionId
                        ) {
                            msg.copy(
                                attachment = att.copy(
                                    receipt = att.receipt.copy(
                                        currency = refreshed.currency.ifBlank { att.receipt.currency },
                                        guestName = refreshed.guestName.takeIf { it.isNotBlank() }
                                            ?: att.receipt.guestName,
                                        propertyName = att.receipt.propertyName ?: propertyName,
                                        remainingBalance = refreshed.balanceDue,
                                        isBalanceRefreshFailed = false
                                    )
                                )
                            )
                        } else {
                            msg
                        }
                    }
                    state.copy(messages = updatedMessages)
                }
            }
        }
    }

    private fun resolveCachedPropertyName(): String? {
        return repository.getCachedProperty()?.propertyName?.takeIf { it.isNotBlank() }
            ?: _uiState.value.connectionStatus.property?.propertyName?.takeIf { it.isNotBlank() }
    }

    private fun findCachedReservation(reservationId: String): ReservationSummary? {
        val state = _uiState.value
        state.recentReservations.firstOrNull { it.reservationId == reservationId }?.let { return it }
        for (msg in state.messages.asReversed()) {
            when (val att = msg.attachment) {
                is ChatAttachment.ReservationDetail -> {
                    if (att.reservation.reservationId == reservationId) return att.reservation
                }
                is ChatAttachment.ReservationsList -> {
                    att.reservations.firstOrNull { it.reservationId == reservationId }?.let { return it }
                }
                else -> Unit
            }
        }
        return null
    }

    private fun syncUpdatedReservation(updated: ReservationSummary) {
        _uiState.update { state ->
            val mergedRecent = (listOf(updated) + state.recentReservations)
                .distinctBy { it.reservationId }
                .take(25)

            val updatedMessages = state.messages.map { msg ->
                when (val att = msg.attachment) {
                    is ChatAttachment.ReservationDetail -> {
                        if (att.reservation.reservationId == updated.reservationId) {
                            msg.copy(attachment = ChatAttachment.ReservationDetail(updated))
                        } else {
                            msg
                        }
                    }
                    is ChatAttachment.ReservationsList -> {
                        if (att.reservations.any { it.reservationId == updated.reservationId }) {
                            msg.copy(
                                attachment = att.copy(
                                    reservations = att.reservations.map { res ->
                                        if (res.reservationId == updated.reservationId) updated else res
                                    }
                                )
                            )
                        } else {
                            msg
                        }
                    }
                    is ChatAttachment.DashboardSummaryCard -> {
                        val summary = att.summary.withUpdatedReservation(updated)
                        if (summary != att.summary) {
                            msg.copy(attachment = att.copy(summary = summary))
                        } else {
                            msg
                        }
                    }
                    else -> msg
                }
            }

            val updatedDashboard = state.dashboardSummary?.withUpdatedReservation(updated)

            val updatedFolio = state.folioState?.let { folio ->
                if (folio.reservation.reservationId == updated.reservationId) {
                    folio.copy(reservation = updated)
                } else {
                    folio
                }
            }

            state.copy(
                recentReservations = mergedRecent,
                messages = updatedMessages,
                dashboardSummary = updatedDashboard,
                folioState = updatedFolio
            )
        }
    }

    private fun cacheReservations(items: List<ReservationSummary>) {
        if (items.isEmpty()) return
        _uiState.update { state ->
            val merged = (items + state.recentReservations)
                .distinctBy { it.reservationId }
                .take(25)
            state.copy(recentReservations = merged)
        }
    }

    private fun appendUserMessage(text: String) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages + ChatMessage(
                    id = UUID.randomUUID().toString(),
                    sender = MessageSender.USER,
                    text = text,
                    timestampLabel = nowLabel()
                )
            )
        }
    }

    private fun appendAssistantMessage(
        text: String,
        toolBadge: String? = null,
        attachment: ChatAttachment? = null
    ) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages + ChatMessage(
                    id = UUID.randomUUID().toString(),
                    sender = MessageSender.ASSISTANT,
                    text = text,
                    timestampLabel = nowLabel(),
                    toolBadge = toolBadge,
                    attachment = attachment
                )
            )
        }
    }

    private fun appendApiError(
        operation: String,
        err: Throwable,
        retryAction: ErrorRecoveryAction? = null,
        retryLabel: String = "Retry",
        canEditDraft: Boolean = false
    ) {
        val presented = HospitalityCopyPresenter.presentApiError(operation, err)
        appendAssistantMessage(
            text = presented.chatSummary,
            toolBadge = presented.badge,
            attachment = ChatAttachment.ErrorNotice(
                title = presented.title,
                message = presented.guidance,
                technicalDetails = presented.technicalDetails,
                retryAction = retryAction,
                retryLabel = retryLabel,
                canEditDraft = canEditDraft
            )
        )
    }

    private fun currentPropertyDate(): String {
        val tzId = _uiState.value.connectionStatus.property?.timezone?.trim().orEmpty()
        return PmsDateUtils.todayIso(tzId)
    }

    private fun nextPropertyDate(isoDate: String): String =
        PmsDateUtils.addDaysIso(isoDate, 1)

    private fun nowLabel(): String {
        val fmt = requireNotNull(timeLabelFormatter.get())
        fmt.timeZone = TimeZone.getDefault()
        return fmt.format(Date())
    }
}
