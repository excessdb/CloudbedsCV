package com.example.ui.state

import androidx.compose.runtime.Immutable
import com.example.data.model.ReservationStatus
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
import com.example.ui.presenter.PresentedError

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
        val minLos: Int? = null,
        val maxLos: Int? = null,
        val stopSell: Boolean? = null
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

enum class PendingActionStatus {
    PENDING,
    CONFIRMED,
    CANCELED
}

sealed interface PendingPmsAction {
    val actionId: String
    val title: String
    val summary: String
    val details: List<Pair<String, String>>

    data class CheckIn(
        override val actionId: String,
        val reservationId: String,
        override val title: String = "Confirm Check-In",
        override val summary: String = "Check in reservation #$reservationId in Cloudbeds.",
        override val details: List<Pair<String, String>> = listOf(
            "Action" to "Check In (putReservation)",
            "Reservation ID" to "#$reservationId"
        )
    ) : PendingPmsAction

    data class CheckOut(
        override val actionId: String,
        val reservationId: String,
        override val title: String = "Confirm Check-Out",
        override val summary: String = "Check out reservation #$reservationId in Cloudbeds.",
        override val details: List<Pair<String, String>> = listOf(
            "Action" to "Check Out (putReservation)",
            "Reservation ID" to "#$reservationId"
        )
    ) : PendingPmsAction

    data class EditReservation(
        override val actionId: String,
        val reservationId: String,
        val status: String?,
        val guestFirstName: String?,
        val guestLastName: String?,
        val guestEmail: String?,
        val guestPhone: String?,
        val startDate: String?,
        val endDate: String?,
        val notes: String?,
        override val title: String,
        override val summary: String,
        override val details: List<Pair<String, String>>
    ) : PendingPmsAction

    data class UpdateRatePlan(
        override val actionId: String,
        val rateId: String,
        val startDate: String,
        val endDate: String,
        val rateAmount: Double?,
        val minLos: Int? = null,
        val maxLos: Int? = null,
        val stopSell: Boolean? = null,
        override val title: String,
        override val summary: String,
        override val details: List<Pair<String, String>>
    ) : PendingPmsAction

    data class ProcessPayment(
        override val actionId: String,
        val reservationId: String,
        val amount: Double,
        val paymentType: String,
        val description: String?,
        val isDeposit: Boolean,
        override val title: String,
        override val summary: String,
        override val details: List<Pair<String, String>>
    ) : PendingPmsAction

    data class SubmitNewReservation(
        override val actionId: String,
        val draft: BookingDraft,
        override val title: String,
        override val summary: String,
        override val details: List<Pair<String, String>>
    ) : PendingPmsAction

    data class McpToolCall(
        override val actionId: String,
        val toolName: String,
        override val title: String,
        override val summary: String,
        override val details: List<Pair<String, String>>
    ) : PendingPmsAction
}

@Immutable
sealed interface ChatAttachment {
    @Immutable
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

    @Immutable
    data class ReservationDetail(
        val reservation: ReservationSummary
    ) : ChatAttachment

    @Immutable
    data class GuidedBookingCard(
        val draft: BookingDraft,
        val availableRoomTypes: List<RoomTypeInfo>,
        val availableRatePlans: List<RatePlan>,
        val isSubmitting: Boolean = false
    ) : ChatAttachment

    @Immutable
    data class RatePlansList(
        val ratePlans: List<RatePlan>,
        val selectedRateId: String?
    ) : ChatAttachment

    @Immutable
    data class PaymentReceiptCard(
        val receipt: PaymentReceipt
    ) : ChatAttachment

    @Immutable
    data class DashboardSummaryCard(
        val summary: DailyDashboardSummary
    ) : ChatAttachment

    @Immutable
    data class RateUpdateConfirmation(
        val rateId: String,
        val summary: String
    ) : ChatAttachment

    @Immutable
    data class McpOutputCard(
        val toolName: String,
        val output: String
    ) : ChatAttachment

    @Immutable
    data class PendingActionConfirmationCard(
        val action: PendingPmsAction,
        val status: PendingActionStatus = PendingActionStatus.PENDING
    ) : ChatAttachment

    @Immutable
    data class ErrorNotice(
        val title: String,
        val message: String,
        val technicalDetails: String? = null,
        val retryAction: ErrorRecoveryAction? = null,
        val retryLabel: String = "Retry",
        val canEditDraft: Boolean = false,
        val showCheckConnection: Boolean = true
    ) : ChatAttachment
}

@Immutable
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
    data class EditRatePlan(val ratePlan: RatePlan) : ActiveSheet
    data class ViewFolio(val reservation: ReservationSummary) : ActiveSheet
    data object GuidedBookingEditor : ActiveSheet
    data object ConnectionStatus : ActiveSheet
    data object AdminSettings : ActiveSheet
}

sealed interface PendingReservationAction {
    val reservation: ReservationSummary

    data class CheckIn(
        override val reservation: ReservationSummary
    ) : PendingReservationAction

    data class CheckOut(
        override val reservation: ReservationSummary
    ) : PendingReservationAction

    data class CancelReservation(
        override val reservation: ReservationSummary,
        val guestFirstName: String?,
        val guestLastName: String?,
        val guestEmail: String?,
        val guestPhone: String?,
        val startDate: String?,
        val endDate: String?,
        val notes: String?
    ) : PendingReservationAction
}

data class FolioSheetState(
    val reservation: ReservationSummary,
    val transactions: List<FolioTransaction> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class PmsChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isProcessing: Boolean = false,
    val pendingReservationIds: Set<String> = emptySet(),
    /** Target of an in-flight check-in or check-out; null while another kind of update runs. */
    val pendingStatusChange: ReservationStatus? = null,
    val connectionStatus: CloudbedsConnectionStatus = CloudbedsConnectionStatus(
        apiKeyConfigured = false,
        maskedApiKey = "Checking…"
    ),
    val isTestingConnection: Boolean = false,
    val connectionError: String? = null,
    val connectionErrorDetails: String? = null,
    val isConnectionRefreshing: Boolean = false,
    val connectionRefreshError: String? = null,
    val dashboardSummary: DailyDashboardSummary? = null,
    val isDashboardLoading: Boolean = false,
    val dashboardError: String? = null,
    val isDashboardExpanded: Boolean = false,
    val selectedRatePlan: RatePlan? = null,
    val activeBookingDraft: BookingDraft? = null,
    val cachedRoomTypes: List<RoomTypeInfo> = emptyList(),
    val isLoadingRoomTypes: Boolean = false,
    val roomTypesError: String? = null,
    val cachedRatePlans: List<RatePlan> = emptyList(),
    val recentReservations: List<ReservationSummary> = emptyList(),
    val adminSettings: AdminAutomationSettings = AdminAutomationSettings(),
    val pendingAction: PendingPmsAction? = null,
    val activeSheet: ActiveSheet? = null,
    val isSheetSubmitting: Boolean = false,
    val sheetError: PresentedError? = null,
    val pendingConfirmation: PendingReservationAction? = null,
    val folioState: FolioSheetState? = null
)
