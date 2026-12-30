package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.BedDeskActionPlan
import com.example.ai.BedDeskAiOrchestrator
import com.example.ai.PmsIntent
import com.example.data.BookingRoomMatcher
import com.example.data.PaymentReceiptFormatter
import com.example.data.PmsDateUtils
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.AdminSettingsStore
import com.example.data.model.BookingDraft
import com.example.data.model.KeywordCommandRule
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.remote.CloudbedsMcpClient
import com.example.data.repository.CloudbedsRepository
import com.example.ui.state.ActiveSheet
import com.example.ui.state.ChatAttachment
import com.example.ui.state.ChatMessage
import com.example.ui.state.FolioSheetState
import com.example.ui.state.MessageSender
import com.example.ui.state.PendingActionStatus
import com.example.ui.state.PendingPmsAction
import com.example.ui.state.PmsChatUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val TAG = "PmsChatViewModel"

class PmsChatViewModel(
    private val repository: CloudbedsRepository = CloudbedsRepository(),
    private val aiOrchestrator: BedDeskAiOrchestrator = BedDeskAiOrchestrator(),
    private val adminSettingsStore: AdminSettingsStore? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PmsChatUiState(
            connectionStatus = com.example.data.model.CloudbedsConnectionStatus(
                apiKeyConfigured = repository.isApiKeyConfigured(),
                maskedApiKey = repository.maskedApiKey(),
                overridePropertyId = repository.getOverridePropertyId()
            ),
            adminSettings = adminSettingsStore?.load() ?: AdminAutomationSettings()
        )
    )
    val uiState: StateFlow<PmsChatUiState> = _uiState.asStateFlow()

    init {
        appendAssistantMessage(
            text = "Welcome to BedDesk. I'm connected to Cloudbeds PMS and the Cloudbeds MCP hub. Ask me to search reservations, start a guided booking, review rate plans, check guests in/out, or post a payment.",
            toolBadge = "BedDesk Ready"
        )
        refreshConnectionStatus()
        if (repository.isApiKeyConfigured()) {
            refreshDashboard(postToChat = false)
        }
    }

    fun updateInputText(text: String) {
        _uiState.update { it.copy(inputText = text) }
    }

    fun openSheet(sheet: ActiveSheet) {
        if (sheet is ActiveSheet.ViewFolio) {
            openFolioSheet(sheet.reservation)
            return
        }
        _uiState.update { it.copy(activeSheet = sheet) }
    }

    fun closeSheet() {
        _uiState.update { it.copy(activeSheet = null, folioState = null) }
    }

    fun openFolioSheet(reservation: ReservationSummary) {
        val latestReservation = findCachedReservation(reservation.reservationId) ?: reservation
        _uiState.update {
            it.copy(
                activeSheet = ActiveSheet.ViewFolio(latestReservation),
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

    fun updatePropertyIdOverride(propertyId: String) {
        val cleaned = propertyId.trim()
        repository.setOverridePropertyId(cleaned)
        _uiState.update {
            it.copy(
                connectionStatus = it.connectionStatus.copy(
                    overridePropertyId = cleaned,
                    property = if (cleaned != it.connectionStatus.property?.propertyId) null else it.connectionStatus.property
                ),
                dashboardSummary = null,
                dashboardError = null
            )
        }
        refreshConnectionStatus()
        if (repository.isApiKeyConfigured()) {
            refreshDashboard(postToChat = false)
        }
    }

    fun updateAdminSettings(updated: AdminAutomationSettings) {
        adminSettingsStore?.save(updated)
        _uiState.update { it.copy(adminSettings = updated) }
    }

    fun addKeywordRule(trigger: String, reply: String) {
        val cleanTrigger = trigger.trim()
        val cleanReply = reply.trim()
        if (cleanTrigger.isBlank() || cleanReply.isBlank()) return
        val current = _uiState.value.adminSettings
        val filtered = current.keywordRules.filterNot {
            it.trigger.equals(cleanTrigger, ignoreCase = true)
        }
        updateAdminSettings(
            current.copy(
                keywordRules = filtered + KeywordCommandRule(
                    trigger = cleanTrigger,
                    replyOrAction = cleanReply,
                    isBuiltIn = false
                )
            )
        )
    }

    fun removeKeywordRule(trigger: String) {
        val current = _uiState.value.adminSettings
        updateAdminSettings(
            current.copy(
                keywordRules = current.keywordRules.filterNot {
                    !it.isBuiltIn && it.trigger.equals(trigger, ignoreCase = true)
                }
            )
        )
    }

    fun resetAdminSettings() {
        updateAdminSettings(AdminAutomationSettings())
    }

    fun refreshConnectionStatus() {
        viewModelScope.launch {
            try {
                val status = repository.refreshConnectionStatus()
                _uiState.update { it.copy(connectionStatus = status) }
                if (status.apiKeyConfigured && _uiState.value.dashboardSummary == null && !_uiState.value.isDashboardLoading) {
                    refreshDashboard(postToChat = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Connection refresh failed", e)
            }
        }
    }

    fun refreshDashboard(postToChat: Boolean = false) {
        if (_uiState.value.isDashboardLoading) return
        val today = currentPropertyDate()
        viewModelScope.launch {
            _uiState.update { it.copy(isDashboardLoading = true, dashboardError = null) }
            try {
                repository.getDailyDashboard(today).fold(
                    onSuccess = { summary ->
                        cacheReservations(summary.upcomingCheckIns)
                        val resolvedProp = repository.getCachedProperty()
                        _uiState.update {
                            it.copy(
                                dashboardSummary = summary,
                                isDashboardLoading = false,
                                dashboardError = null,
                                connectionStatus = if (resolvedProp != null && it.connectionStatus.property == null) {
                                    it.connectionStatus.copy(property = resolvedProp)
                                } else {
                                    it.connectionStatus
                                }
                            )
                        }
                        if (postToChat) {
                            appendAssistantMessage(
                                text = "Daily occupancy is ${String.format(Locale.US, "%.0f%%", summary.occupancyPercent)} (${summary.occupiedRooms}/${summary.totalRooms} rooms) with ${summary.arrivalsCount} arrivals today.",
                                toolBadge = "Cloudbeds · Dashboard",
                                attachment = ChatAttachment.DashboardSummaryCard(summary)
                            )
                        }
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: "Failed to load daily summary."
                        val resolvedProp = repository.getCachedProperty()
                        _uiState.update {
                            it.copy(
                                isDashboardLoading = false,
                                dashboardError = msg,
                                connectionStatus = if (resolvedProp != null && it.connectionStatus.property == null) {
                                    it.connectionStatus.copy(property = resolvedProp)
                                } else {
                                    it.connectionStatus
                                }
                            )
                        }
                        if (postToChat) {
                            appendApiError("getDashboard", err)
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun sendUserMessage(overrideText: String? = null) {
        val text = (overrideText ?: _uiState.value.inputText).trim()
        if (text.isBlank() || _uiState.value.isProcessing) return

        _uiState.update { state ->
            val canceledMessages = if (state.pendingAction != null) {
                markPendingCardStatus(state.messages, state.pendingAction.actionId, PendingActionStatus.CANCELED)
            } else {
                state.messages
            }
            state.copy(
                messages = canceledMessages,
                inputText = if (overrideText == null) "" else state.inputText,
                pendingAction = null,
                isProcessing = true
            )
        }

        appendUserMessage(text)

        viewModelScope.launch {
            try {
                val current = _uiState.value
                val adminSettings = current.adminSettings

                // 1. Intercept configured Keyword & Quick Command automations first
                if (adminSettings.automationsEnabled) {
                    val matchedRule = findMatchingKeywordRule(text, adminSettings.keywordRules)
                    if (matchedRule != null) {
                        executeKeywordRule(matchedRule)
                        return@launch
                    }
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
                        if (adminSettings.automationsEnabled &&
                            adminSettings.sentimentEscalationEnabled &&
                            (plan.sentiment.equals("negative", ignoreCase = true) ||
                                plan.sentiment.equals("urgent", ignoreCase = true))
                        ) {
                            appendAssistantMessage(
                                text = "Manager attention recommended — detected ${plan.sentiment.lowercase(Locale.US)} sentiment in this request.",
                                toolBadge = "Sentiment Escalation",
                                attachment = ChatAttachment.ErrorNotice(
                                    title = "Escalation Alert (${plan.sentiment.replaceFirstChar { it.uppercase() }})",
                                    message = "Review guest impact and consider a direct front-desk follow-up or service recovery gesture."
                                )
                            )
                        }
                        executePlannedAction(plan, text)
                    },
                    onFailure = { error ->
                        appendAssistantMessage(
                            text = "I couldn't process that request through Gemini AI Logic.",
                            toolBadge = "AI Error",
                            attachment = ChatAttachment.ErrorNotice(
                                title = "AI Orchestration Error",
                                message = error.localizedMessage ?: "Unknown AI error."
                            )
                        )
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected chat error", e)
                appendAssistantMessage(
                    text = "An unexpected error occurred while handling your request.",
                    attachment = ChatAttachment.ErrorNotice(
                        title = "Operation Failed",
                        message = e.localizedMessage ?: "Unknown error."
                    )
                )
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private fun findMatchingKeywordRule(
        userText: String,
        rules: List<KeywordCommandRule>
    ): KeywordCommandRule? {
        val normalized = userText.trim().lowercase(Locale.US)
        if (normalized.isBlank()) return null
        return rules.firstOrNull { rule ->
            val trigger = rule.trigger.trim().lowercase(Locale.US)
            if (trigger.startsWith("/")) {
                normalized == trigger || normalized.startsWith("$trigger ")
            } else {
                normalized == trigger || normalized.contains(trigger)
            }
        }
    }

    private suspend fun executeKeywordRule(rule: KeywordCommandRule) {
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
                    introText = "Fetching today's rate plans from Cloudbeds…",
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
                    ),
                    introText = "Searching today's confirmed arrivals…"
                )
            }
            AdminAutomationSettings.ACTION_BOOK -> {
                val today = currentPropertyDate()
                val catalog = fetchBookingCatalog(
                    rateStartDate = today,
                    rateEndDate = nextPropertyDate(today)
                )
                val draft = _uiState.value.activeBookingDraft ?: BookingDraft()
                _uiState.update {
                    it.copy(
                        activeBookingDraft = draft,
                        cachedRoomTypes = catalog.roomTypes,
                        cachedRatePlans = catalog.ratePlans
                    )
                }
                appendAssistantMessage(
                    text = "Tell me what you'd like to book in plain language — for example: \"Book a room for 2 people in one bed for tomorrow for 2 nights\" — and I'll match availability and quote the rate.",
                    toolBadge = "Command · /book",
                    attachment = ChatAttachment.GuidedBookingCard(
                        draft = draft,
                        availableRoomTypes = catalog.roomTypes,
                        availableRatePlans = catalog.ratePlans
                    )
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
                performReservationSearch(filter, introText = plan.assistantMessage)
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
                                toolBadge = "Cloudbeds · getReservation",
                                attachment = ChatAttachment.ReservationDetail(reservation)
                            )
                        },
                        onFailure = { err ->
                            appendApiError("getReservation", err)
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
                                _uiState.update { it.copy(activeSheet = ActiveSheet.EditReservation(reservation)) }
                                appendAssistantMessage(
                                    text = "Opened the editor for reservation #${reservation.reservationId}.",
                                    toolBadge = "Cloudbeds · getReservation",
                                    attachment = ChatAttachment.ReservationDetail(reservation)
                                )
                            },
                            onFailure = { err -> appendApiError("getReservation", err) }
                        )
                    } else {
                        val details = buildList {
                            add("Action" to "Edit Reservation (putReservation)")
                            add("Reservation ID" to "#${plan.reservationId}")
                            plan.editStatus.takeIf { it.isNotBlank() }?.let { add("Status" to it) }
                            val fullName = listOf(plan.editGuestFirstName, plan.editGuestLastName)
                                .filter { it.isNotBlank() }
                                .joinToString(" ")
                            if (fullName.isNotBlank()) add("Guest Name" to fullName)
                            plan.editGuestEmail.takeIf { it.isNotBlank() }?.let { add("Email" to it) }
                            plan.editGuestPhone.takeIf { it.isNotBlank() }?.let { add("Phone" to it) }
                            if (plan.editStartDate.isNotBlank() || plan.editEndDate.isNotBlank()) {
                                add("Dates" to "${plan.editStartDate.ifBlank { "unchanged" }} → ${plan.editEndDate.ifBlank { "unchanged" }}")
                            }
                            plan.editNotes.takeIf { it.isNotBlank() }?.let { add("Notes" to it.take(160)) }
                        }
                        val action = PendingPmsAction.EditReservation(
                            actionId = UUID.randomUUID().toString(),
                            reservationId = plan.reservationId,
                            status = plan.editStatus.takeIf { it.isNotBlank() },
                            guestFirstName = plan.editGuestFirstName.takeIf { it.isNotBlank() },
                            guestLastName = plan.editGuestLastName.takeIf { it.isNotBlank() },
                            guestEmail = plan.editGuestEmail.takeIf { it.isNotBlank() },
                            guestPhone = plan.editGuestPhone.takeIf { it.isNotBlank() },
                            startDate = plan.editStartDate.takeIf { it.isNotBlank() },
                            endDate = plan.editEndDate.takeIf { it.isNotBlank() },
                            notes = plan.editNotes.takeIf { it.isNotBlank() },
                            title = "Confirm Reservation Edit",
                            summary = "Update reservation #${plan.reservationId} in Cloudbeds.",
                            details = details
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
                    introText = plan.assistantMessage,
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
                    val currency = _uiState.value.connectionStatus.property?.currencyCode?.ifBlank { "USD" } ?: "USD"
                    val details = buildList {
                        add("Action" to "Update Rate Plan (postRate)")
                        add("Rate Plan ID" to "#$targetRateId")
                        add("Dates" to "${plan.rateStartDate} → ${plan.rateEndDate}")
                        plan.rateAmount?.let { add("Rate Amount" to PmsDateUtils.formatCurrency(it, currency)) }
                        plan.minLos?.let { add("Min LOS" to "$it nights") }
                        plan.maxLos?.let { add("Max LOS" to "$it nights") }
                        plan.stopSell?.let { add("Stop Sell" to if (it) "Yes" else "No") }
                    }
                    val action = PendingPmsAction.UpdateRatePlan(
                        actionId = UUID.randomUUID().toString(),
                        rateId = targetRateId,
                        startDate = plan.rateStartDate,
                        endDate = plan.rateEndDate,
                        rateAmount = plan.rateAmount,
                        minLos = plan.minLos,
                        maxLos = plan.maxLos,
                        stopSell = plan.stopSell,
                        title = "Confirm Rate Plan Update",
                        summary = "Update rate plan #$targetRateId for ${plan.rateStartDate} → ${plan.rateEndDate}.",
                        details = details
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
                        _uiState.update { it.copy(activeSheet = ActiveSheet.ProcessPayment(res)) }
                    }
                    appendAssistantMessage(
                        text = plan.assistantMessage.ifBlank {
                            "Please specify the reservation ID, payment amount, and payment method (e.g., Visa, MasterCard, Cash) to process a payment."
                        }
                    )
                } else {
                    val resolvedType = plan.paymentType.ifBlank { "credit" }
                    val currency = _uiState.value.connectionStatus.property?.currencyCode?.ifBlank { "USD" } ?: "USD"
                    val details = buildList {
                        add("Action" to "Process Payment (postPayment)")
                        add("Reservation ID" to "#${plan.reservationId}")
                        add("Amount" to PmsDateUtils.formatCurrency(plan.paymentAmount, currency))
                        add("Method" to resolvedType.uppercase(Locale.US))
                        add("Type" to if (plan.paymentIsDeposit) "Deposit" else "Payment")
                        plan.paymentDescription.takeIf { it.isNotBlank() }?.let { add("Note" to it.take(160)) }
                    }
                    val action = PendingPmsAction.ProcessPayment(
                        actionId = UUID.randomUUID().toString(),
                        reservationId = plan.reservationId,
                        amount = plan.paymentAmount,
                        paymentType = resolvedType,
                        description = plan.paymentDescription.takeIf { it.isNotBlank() },
                        isDeposit = plan.paymentIsDeposit,
                        title = "Confirm Payment",
                        summary = "Post ${PmsDateUtils.formatCurrency(plan.paymentAmount, currency)} ($resolvedType) to reservation #${plan.reservationId}.",
                        details = details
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
                            toolBadge = "Cloudbeds · getHotelDetails"
                        )
                    },
                    onFailure = { err -> appendApiError("getHotelDetails", err) }
                )
            }

            PmsIntent.VIEW_DASHBOARD -> {
                val today = currentPropertyDate()
                repository.getDailyDashboard(today).fold(
                    onSuccess = { summary ->
                        cacheReservations(summary.upcomingCheckIns)
                        _uiState.update {
                            it.copy(
                                dashboardSummary = summary,
                                dashboardError = null,
                                isDashboardExpanded = true
                            )
                        }
                        appendAssistantMessage(
                            text = "Daily occupancy is ${String.format(Locale.US, "%.0f%%", summary.occupancyPercent)} (${summary.occupiedRooms}/${summary.totalRooms} rooms) with ${summary.upcomingCheckIns.size} check-in(s) scheduled today.",
                            toolBadge = "Cloudbeds · Dashboard",
                            attachment = ChatAttachment.DashboardSummaryCard(summary)
                        )
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: "Failed to load daily summary."
                        _uiState.update {
                            it.copy(
                                dashboardError = msg,
                                isDashboardExpanded = true
                            )
                        }
                        appendApiError("getDashboard", err)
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
                    _uiState.update { it.copy(activeSheet = ActiveSheet.ConnectionStatus) }
                    appendAssistantMessage(
                        text = "Opened the Cloudbeds MCP inspector to view available tools at https://developers.cloudbeds.com/mcp.",
                        toolBadge = "Cloudbeds MCP"
                    )
                } else if (CloudbedsMcpClient.isReadOnlyToolAllowed(toolName)) {
                    val args = runCatching {
                        if (plan.mcpToolArgsJson.isBlank()) JSONObject() else JSONObject(plan.mcpToolArgsJson)
                    }.getOrDefault(JSONObject())
                    repository.invokeMcpTool(toolName, args, confirmedByManager = false).fold(
                        onSuccess = { resultText ->
                            appendAssistantMessage(
                                text = "Executed Cloudbeds MCP tool `$toolName`.",
                                toolBadge = "MCP · $toolName",
                                attachment = ChatAttachment.McpOutputCard(toolName, resultText)
                            )
                        },
                        onFailure = { err -> appendApiError("MCP $toolName", err) }
                    )
                } else {
                    val normalizedArgsJson = runCatching {
                        if (plan.mcpToolArgsJson.isBlank()) "{}" else JSONObject(plan.mcpToolArgsJson).toString()
                    }.getOrDefault("{}")
                    val safeArgsSummary = sanitizeMcpArgsForDisplay(normalizedArgsJson)
                    val action = PendingPmsAction.McpToolCall(
                        actionId = UUID.randomUUID().toString(),
                        toolName = toolName,
                        argumentsJson = normalizedArgsJson,
                        title = "Confirm MCP Tool Call",
                        summary = "Execute unlisted or state-changing MCP tool `$toolName`.",
                        details = listOf(
                            "Action" to "MCP Tool Call (tools/call)",
                            "Tool Name" to toolName,
                            "Arguments" to safeArgsSummary
                        )
                    )
                    stagePendingAction(
                        action = action,
                        introText = "MCP tool `$toolName` is not on the read-only allowlist. Please confirm if you want to run it."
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
                            toolBadge = "Gemini 3.8 Flash",
                            isStreaming = true
                        )
                    )
                }
                try {
                    val adminSettings = _uiState.value.adminSettings
                    val narrationPrompt = buildString {
                        appendLine("Manager asked: $originalUserText")
                        appendLine("Tone: ${adminSettings.assistantTone.label} (${adminSettings.assistantTone.guidance})")
                        if (adminSettings.automationsEnabled && adminSettings.autoTranslateEnabled) {
                            appendLine("Respond in ${adminSettings.preferredLanguage}.")
                        }
                        if (adminSettings.propertyKnowledgeSource.isNotBlank()) {
                            appendLine("Property knowledge/policies: ${adminSettings.propertyKnowledgeSource.take(500)}")
                        }
                        append("Provide a concise, helpful response tailored to Cloudbeds PMS operations.")
                    }
                    aiOrchestrator.streamConciseReply(narrationPrompt).collect { partial ->
                        _uiState.update { state ->
                            state.copy(
                                messages = state.messages.map {
                                    if (it.id == msgId) it.copy(text = partial, isStreaming = true) else it
                                }
                            )
                        }
                    }
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages.map {
                                if (it.id == msgId) it.copy(isStreaming = false) else it
                            }
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages.map {
                                if (it.id == msgId) it.copy(isStreaming = false) else it
                            }
                        )
                    }
                }
            }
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
        val resolvedChildren = plan.draftChildren ?: existingDraft.children
        val resolvedBedPref = plan.draftBedPreference.trim().ifBlank { existingDraft.bedPreference }

        val datesChanged = resolvedCheckIn.isNotBlank() && resolvedCheckOut.isNotBlank() &&
            (resolvedCheckIn != existingDraft.checkInDate || resolvedCheckOut != existingDraft.checkOutDate)

        // Fetch live availability & rate plans for the requested stay window
        val effectiveRateStart = resolvedCheckIn.ifBlank { currentPropertyDate() }
        val effectiveRateEnd = if (resolvedCheckOut.isNotBlank() && resolvedCheckOut > effectiveRateStart) {
            resolvedCheckOut
        } else {
            nextPropertyDate(effectiveRateStart)
        }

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
        if (refreshRoomTypes || refreshRatePlans) {
            _uiState.update {
                it.copy(
                    cachedRoomTypes = if (refreshRoomTypes) catalog.roomTypes else it.cachedRoomTypes,
                    cachedRatePlans = if (refreshRatePlans) catalog.ratePlans else it.cachedRatePlans
                )
            }
        }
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
        val quoteMatch = if (shouldMatchRoom && roomTypes.isNotEmpty() &&
            (resolvedCheckIn.isNotBlank() || resolvedBedPref.isNotBlank() || plan.draftRoomTypeName.isNotBlank())
        ) {
            BookingRoomMatcher.matchAndQuote(
                roomTypes = roomTypes,
                ratePlans = ratePlans,
                adults = resolvedAdults,
                children = resolvedChildren,
                checkInDate = resolvedCheckIn,
                checkOutDate = resolvedCheckOut,
                bedPreference = resolvedBedPref,
                explicitRoomTypeQuery = plan.draftRoomTypeName,
                explicitRatePlanQuery = plan.draftRatePlanName.ifBlank { existingDraft.ratePlanName },
                fallbackCurrency = propertyCurrency,
                substitutionPolicy = adminSettings.roomSubstitutionPolicy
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
            children = resolvedChildren,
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
            val guestName = listOf(updatedDraft.guestFirstName, updatedDraft.guestLastName)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            val guestContact = listOf(updatedDraft.guestEmail, updatedDraft.guestPhone)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            val details = buildList {
                add("Action" to "Create Reservation (postReservation)")
                add("Guest" to guestName)
                if (guestContact.isNotBlank()) add("Contact" to guestContact)
                add("Stay" to "${updatedDraft.checkInDate} → ${updatedDraft.checkOutDate}")
                add("Room" to "${updatedDraft.roomTypeName} (ID: ${updatedDraft.roomTypeId})")
                if (updatedDraft.ratePlanName.isNotBlank()) add("Rate Plan" to updatedDraft.ratePlanName)
                updatedDraft.quotedTotalAmount?.let { total ->
                    add("Estimated Total" to PmsDateUtils.formatCurrency(total, updatedDraft.quotedCurrency))
                }
            }
            val action = PendingPmsAction.SubmitNewReservation(
                actionId = UUID.randomUUID().toString(),
                draft = updatedDraft,
                title = "Confirm New Reservation",
                summary = "Create reservation for $guestName (${updatedDraft.checkInDate} → ${updatedDraft.checkOutDate}).",
                details = details
            )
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
                append(" at ${PmsDateUtils.formatCurrency(nightly, draft.quotedCurrency)}/night")
                if (total != null && nights > 0) {
                    append(" (${PmsDateUtils.formatCurrency(total, draft.quotedCurrency)} est. total)")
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
                        val args = runCatching { JSONObject(pending.argumentsJson) }.getOrDefault(JSONObject())
                        repository.invokeMcpTool(
                            toolName = pending.toolName,
                            arguments = args,
                            confirmedByManager = true
                        ).fold(
                            onSuccess = { resultText ->
                                appendAssistantMessage(
                                    text = "Executed Cloudbeds MCP tool `${pending.toolName}`.",
                                    toolBadge = "MCP · ${pending.toolName}",
                                    attachment = ChatAttachment.McpOutputCard(pending.toolName, resultText)
                                )
                            },
                            onFailure = { err -> appendApiError("MCP ${pending.toolName}", err) }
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

    private fun sanitizeMcpArgsForDisplay(argsJson: String): String {
        val parsed = runCatching { JSONObject(argsJson) }.getOrNull() ?: return "{}"
        val redacted = JSONObject()
        val sensitiveKeys = setOf("apikey", "api_key", "token", "secret", "password", "authorization")
        val keys = parsed.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val normalizedKey = key.lowercase(Locale.US)
            if (sensitiveKeys.any { normalizedKey.contains(it) }) {
                redacted.put(key, "[REDACTED]")
            } else {
                redacted.put(key, parsed.opt(key))
            }
        }
        return redacted.toString().take(240)
    }

    // Direct UI actions
    fun searchReservations(filter: ReservationSearchFilter) {
        if (_uiState.value.isProcessing) return
        closeSheet()
        appendUserMessage("Search reservations (${filter.describe()})")
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                performReservationSearch(
                    filter = filter,
                    introText = "Searching Cloudbeds reservations for ${filter.describe()}…"
                )
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private suspend fun performReservationSearch(
        filter: ReservationSearchFilter,
        introText: String
    ) {
        repository.searchReservationsPage(
            filter = filter,
            pageNumber = 1,
            pageSize = ReservationSearchPage.DEFAULT_PAGE_SIZE
        ).fold(
            onSuccess = { page ->
                val uniqueReservations = deduplicateReservations(page.reservations)
                cacheReservations(uniqueReservations)
                val summary = formatSearchSummary(
                    reservations = uniqueReservations,
                    filter = filter,
                    page = page
                )
                appendAssistantMessage(
                    text = summary.ifBlank { introText },
                    toolBadge = "Cloudbeds · getReservations",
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
            onFailure = { err -> appendApiError("getReservations", err) }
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
        if (_uiState.value.isProcessing) return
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
                val effectiveStart = draft.checkInDate.ifBlank { currentPropertyDate() }
                val effectiveEnd = if (draft.checkOutDate.isNotBlank() && draft.checkOutDate > effectiveStart) {
                    draft.checkOutDate
                } else {
                    nextPropertyDate(effectiveStart)
                }
                val catalog = fetchBookingCatalog(
                    roomStartDate = draft.checkInDate.takeIf { it.isNotBlank() },
                    roomEndDate = draft.checkOutDate.takeIf { it.isNotBlank() },
                    rateStartDate = effectiveStart,
                    rateEndDate = effectiveEnd
                )
                _uiState.update {
                    it.copy(
                        cachedRoomTypes = catalog.roomTypes,
                        cachedRatePlans = catalog.ratePlans
                    )
                }
                appendAssistantMessage(
                    text = "Tell me what you'd like to book in plain language — for example: \"Book a room for 2 people in one bed for tomorrow for 2 nights\" — and I'll check live availability, match the room, and quote the rate.",
                    toolBadge = "Conversational Booking",
                    attachment = ChatAttachment.GuidedBookingCard(
                        draft = draft,
                        availableRoomTypes = catalog.roomTypes,
                        availableRatePlans = catalog.ratePlans
                    )
                )
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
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
        if (!draft.isReadyToCreate || _uiState.value.isProcessing) return
        closeSheet()
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                submitBookingDraftInternal(draft)
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private suspend fun submitBookingDraftInternal(draft: BookingDraft) {
        repository.createReservation(draft).fold(
            onSuccess = { created ->
                cacheReservations(listOf(created))
                _uiState.update { it.copy(activeBookingDraft = null) }
                appendAssistantMessage(
                    text = "Reservation #${created.reservationId} created in Cloudbeds for ${created.guestName} (${created.checkInDate} → ${created.checkOutDate}).",
                    toolBadge = "Cloudbeds · postReservation",
                    attachment = ChatAttachment.ReservationDetail(created)
                )
            },
            onFailure = { err -> appendApiError("postReservation", err) }
        )
    }

    fun loadRatePlans() {
        if (_uiState.value.isProcessing) return
        closeSheet()
        appendUserMessage("Show today's rate plans")
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                val today = currentPropertyDate()
                performLoadRatePlans(
                    introText = "Fetching today's rate plans from Cloudbeds…",
                    startDate = today,
                    endDate = nextPropertyDate(today)
                )
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private suspend fun performLoadRatePlans(
        introText: String,
        startDate: String? = null,
        endDate: String? = null
    ) {
        val effectiveStart = startDate?.trim()?.takeIf { it.isNotBlank() } ?: currentPropertyDate()
        val candidateEnd = endDate?.trim()?.takeIf { it.isNotBlank() }
        val effectiveEnd = if (candidateEnd != null && candidateEnd > effectiveStart) {
            candidateEnd
        } else {
            nextPropertyDate(effectiveStart)
        }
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
                    text = summary.ifBlank { introText },
                    toolBadge = "Cloudbeds · getRatePlans",
                    attachment = ChatAttachment.RatePlansList(
                        ratePlans = plans,
                        selectedRateId = _uiState.value.selectedRatePlan?.rateId
                    )
                )
            },
            onFailure = { err -> appendApiError("getRatePlans", err) }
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

    fun checkInReservation(reservationId: String) {
        if (_uiState.value.isProcessing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                performCheckIn(reservationId)
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private suspend fun performCheckIn(reservationId: String) {
        repository.checkInReservation(reservationId).fold(
            onSuccess = { updated ->
                cacheReservations(listOf(updated))
                refreshDashboard(postToChat = false)
                appendAssistantMessage(
                    text = "Checked in reservation #${updated.reservationId} (${updated.guestName}).",
                    toolBadge = "Cloudbeds · putReservation",
                    attachment = ChatAttachment.ReservationDetail(updated)
                )
            },
            onFailure = { err -> appendApiError("putReservation (Check-In)", err) }
        )
    }

    fun checkOutReservation(reservationId: String) {
        if (_uiState.value.isProcessing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                performCheckOut(reservationId)
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private suspend fun performCheckOut(reservationId: String) {
        repository.checkOutReservation(reservationId).fold(
            onSuccess = { updated ->
                cacheReservations(listOf(updated))
                refreshDashboard(postToChat = false)
                appendAssistantMessage(
                    text = "Checked out reservation #${updated.reservationId} (${updated.guestName}).",
                    toolBadge = "Cloudbeds · putReservation",
                    attachment = ChatAttachment.ReservationDetail(updated)
                )
            },
            onFailure = { err -> appendApiError("putReservation (Check-Out)", err) }
        )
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
        if (_uiState.value.isProcessing) return
        closeSheet()
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                performEditReservation(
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
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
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
        notes: String?
    ) {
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
                cacheReservations(listOf(updated))
                appendAssistantMessage(
                    text = "Updated reservation #${updated.reservationId} in Cloudbeds.",
                    toolBadge = "Cloudbeds · putReservation",
                    attachment = ChatAttachment.ReservationDetail(updated)
                )
            },
            onFailure = { err -> appendApiError("putReservation", err) }
        )
    }

    private suspend fun performUpdateRatePlan(
        rateId: String,
        startDate: String,
        endDate: String,
        rateAmount: Double?,
        minLos: Int?,
        maxLos: Int?,
        stopSell: Boolean?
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
                appendAssistantMessage(
                    text = "Rate plan #$rateId updated for $startDate → $endDate.",
                    toolBadge = "Cloudbeds · postRate",
                    attachment = ChatAttachment.RateUpdateConfirmation(rateId, msg)
                )
            },
            onFailure = { err -> appendApiError("postRate", err) }
        )
    }

    fun processPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ) {
        if (_uiState.value.isProcessing) return
        closeSheet()
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                performProcessPayment(
                    reservationId = reservationId,
                    amount = amount,
                    paymentType = paymentType,
                    description = description,
                    isDeposit = isDeposit
                )
            } finally {
                _uiState.update { it.copy(isProcessing = false) }
            }
        }
    }

    private suspend fun performProcessPayment(
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ) {
        repository.processPayment(
            reservationId = reservationId,
            amount = amount,
            paymentType = paymentType,
            description = description,
            isDeposit = isDeposit
        ).fold(
            onSuccess = { receipt ->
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
                        val formattedAmount = PaymentReceiptFormatter.formatMoney(
                            enrichedReceipt.amount,
                            enrichedReceipt.currency
                        )
                        val formattedBalance = PaymentReceiptFormatter.formatMoney(
                            refreshed.balanceDue,
                            enrichedReceipt.currency
                        )
                        appendAssistantMessage(
                            text = "Processed $formattedAmount (${enrichedReceipt.paymentType}) for reservation #${enrichedReceipt.reservationId}. Updated balance due: $formattedBalance.",
                            toolBadge = "Cloudbeds · postPayment",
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
                        val formattedAmount = PaymentReceiptFormatter.formatMoney(
                            unverifiedReceipt.amount,
                            unverifiedReceipt.currency
                        )
                        appendAssistantMessage(
                            text = "Processed $formattedAmount (${unverifiedReceipt.paymentType}) for reservation #${unverifiedReceipt.reservationId}, but could not refresh the updated balance. Tap Retry Refresh on the receipt before collecting again.",
                            toolBadge = "Cloudbeds · postPayment",
                            attachment = ChatAttachment.PaymentReceiptCard(unverifiedReceipt)
                        )
                    }
                )
            },
            onFailure = { err -> appendApiError("postPayment", err) }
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
                    else -> msg
                }
            }

            val updatedDashboard = state.dashboardSummary?.let { dash ->
                if (dash.upcomingCheckIns.any { it.reservationId == updated.reservationId }) {
                    dash.copy(
                        upcomingCheckIns = dash.upcomingCheckIns.map { res ->
                            if (res.reservationId == updated.reservationId) updated else res
                        }
                    )
                } else {
                    dash
                }
            }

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

    private fun appendApiError(operation: String, err: Throwable) {
        val msg = err.localizedMessage ?: "Cloudbeds API request failed."
        appendAssistantMessage(
            text = "Cloudbeds $operation returned an error.",
            toolBadge = "Cloudbeds Error",
            attachment = ChatAttachment.ErrorNotice(
                title = "$operation Failed",
                message = msg
            )
        )
    }

    private data class BookingCatalog(
        val roomTypes: List<RoomTypeInfo>,
        val ratePlans: List<RatePlan>
    )

    private suspend fun fetchBookingCatalog(
        roomStartDate: String? = null,
        roomEndDate: String? = null,
        rateStartDate: String,
        rateEndDate: String,
        refreshRoomTypes: Boolean = true,
        refreshRatePlans: Boolean = true
    ): BookingCatalog = coroutineScope {
        val cachedRoomTypes = _uiState.value.cachedRoomTypes
        val cachedRatePlans = _uiState.value.cachedRatePlans

        val roomTypesDeferred = if (refreshRoomTypes) {
            async {
                try {
                    repository.getRoomTypes(
                        startDate = roomStartDate,
                        endDate = roomEndDate
                    ).getOrDefault(cachedRoomTypes)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to fetch room types; using cached room types", e)
                    cachedRoomTypes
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
                    ).getOrDefault(cachedRatePlans)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to fetch rate plans; using cached rate plans", e)
                    cachedRatePlans
                }
            }
        } else {
            null
        }

        BookingCatalog(
            roomTypes = roomTypesDeferred?.await() ?: cachedRoomTypes,
            ratePlans = ratePlansDeferred?.await() ?: cachedRatePlans
        )
    }

    private fun currentPropertyDate(): String {
        val tzId = _uiState.value.connectionStatus.property?.timezone?.trim().orEmpty()
        return PmsDateUtils.todayIso(tzId)
    }

    private fun nextPropertyDate(isoDate: String): String =
        PmsDateUtils.addDaysIso(isoDate, 1)

    private fun nowLabel(): String =
        SimpleDateFormat("HH:mm", Locale.US).format(Date())
}
