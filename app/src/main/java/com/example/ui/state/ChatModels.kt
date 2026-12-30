package com.example.ui.state

import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.FolioTransaction
import com.example.data.model.PaymentReceipt
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationSearchPage
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo

enum class MessageSender {
    USER,
    ASSISTANT
}

sealed interface ErrorRecoveryAction {
    data class RetryUserMessage(val prompt: String) : ErrorRecoveryAction
    data class RetryReservationSearch(val filter: ReservationSearchFilter) : ErrorRecoveryAction
    data class RetryGetReservation(
        val reservationId: String,
        val openEditorOnSuccess: Boolean = false
    ) : ErrorRecoveryAction
    data class RetryCheckIn(val reservationId: String) : ErrorRecoveryAction
    data class RetryCheckOut(val reservationId: String) : ErrorRecoveryAction
    data class RetryEditReservation(
        val reservationId: String,
        val status: String?,
        val guestFirstName: String?,
        val guestLastName: String?,
        val guestEmail: String?,
        val guestPhone: String?,
        val startDate: String?,
        val endDate: String?,
        val notes: String?
    ) : ErrorRecoveryAction
    data class RetryCreateBooking(val draft: BookingDraft) : ErrorRecoveryAction
    data class RetryLoadRatePlans(
        val startDate: String?,
        val endDate: String?
    ) : ErrorRecoveryAction
    data class RetryUpdateRatePlan(
        val rateId: String,
        val startDate: String,
        val endDate: String,
        val rateAmount: Double?,
        val minLos: Int?,
        val maxLos: Int?,
        val stopSell: Boolean?
    ) : ErrorRecoveryAction
    data class RetryProcessPayment(
        val reservationId: String,
        val amount: Double,
        val paymentType: String,
        val description: String?,
        val isDeposit: Boolean
    ) : ErrorRecoveryAction
    data object RetryPropertyInfo : ErrorRecoveryAction
    data object RetryDashboard : ErrorRecoveryAction
    data class RetryMcpTool(val toolName: String, val argsJson: String) : ErrorRecoveryAction
    data class RetryStreamReply(
        val messageId: String,
        val originalUserText: String,
        val fallbackText: String
    ) : ErrorRecoveryAction
    data class RetryBookingCatalog(
        val startDate: String?,
        val endDate: String?
    ) : ErrorRecoveryAction
}

sealed interface ChatAttachment {
    data class ReservationsList(
        val reservations: List<ReservationSummary>,
        val filter: ReservationSearchFilter,
        val pageNumber: Int = 1,
        val pageSize: Int = ReservationSearchPage.DEFAULT_PAGE_SIZE,
        val scannedCount: Int = reservations.size,
        val totalCount: Int? = null,
        val hasMorePages: Boolean = false,
        val isLoadingMore: Boolean = false,
        val isLocalFilterFallback: Boolean = false,
        val loadMoreError: String? = null
    ) : ChatAttachment

    data class ReservationDetail(
        val reservation: ReservationSummary
    ) : ChatAttachment

    data class GuidedBookingCard(
        val draft: BookingDraft,
        val availableRoomTypes: List<RoomTypeInfo>,
        val availableRatePlans: List<RatePlan>,
        val isSubmitting: Boolean = false
    ) : ChatAttachment

    data class RatePlansList(
        val ratePlans: List<RatePlan>,
        val selectedRateId: String?
    ) : ChatAttachment

    data class PaymentReceiptCard(
        val receipt: PaymentReceipt
    ) : ChatAttachment

    data class DashboardSummaryCard(
        val summary: DailyDashboardSummary
    ) : ChatAttachment

    data class RateUpdateConfirmation(
        val rateId: String,
        val summary: String
    ) : ChatAttachment

    data class McpOutputCard(
        val toolName: String,
        val output: String
    ) : ChatAttachment

    data class ErrorNotice(
        val title: String,
        val message: String,
        val retryAction: ErrorRecoveryAction? = null,
        val retryLabel: String = "Retry",
        val canEditDraft: Boolean = false,
        val showCheckConnection: Boolean = true
    ) : ChatAttachment
}

data class ChatMessage(
    val id: String,
    val sender: MessageSender,
    val text: String,
    val timestampLabel: String,
    val toolBadge: String? = null,
    val isStreaming: Boolean = false,
    val attachment: ChatAttachment? = null
)

sealed interface ActiveSheet {
    data object SearchReservations : ActiveSheet
    data class EditReservation(val reservation: ReservationSummary) : ActiveSheet
    data class ProcessPayment(val reservation: ReservationSummary?) : ActiveSheet
    data class ViewFolio(val reservation: ReservationSummary) : ActiveSheet
    data object GuidedBookingEditor : ActiveSheet
    data object ConnectionStatus : ActiveSheet
    data object AdminSettings : ActiveSheet
}

data class FolioSheetState(
    val reservation: ReservationSummary,
    val transactions: List<FolioTransaction> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class PmsChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isProcessing: Boolean = false,
    val connectionStatus: CloudbedsConnectionStatus = CloudbedsConnectionStatus(
        apiKeyConfigured = false,
        maskedApiKey = "Checking…"
    ),
    val isConnectionRefreshing: Boolean = false,
    val connectionRefreshError: String? = null,
    val dashboardSummary: DailyDashboardSummary? = null,
    val isDashboardLoading: Boolean = false,
    val dashboardError: String? = null,
    val isDashboardExpanded: Boolean = true,
    val selectedRatePlan: RatePlan? = null,
    val activeBookingDraft: BookingDraft? = null,
    val cachedRoomTypes: List<RoomTypeInfo> = emptyList(),
    val cachedRatePlans: List<RatePlan> = emptyList(),
    val recentReservations: List<ReservationSummary> = emptyList(),
    val adminSettings: AdminAutomationSettings = AdminAutomationSettings(),
    val activeSheet: ActiveSheet? = null,
    val isSheetSubmitting: Boolean = false,
    val sheetError: String? = null,
    val folioState: FolioSheetState? = null
)
