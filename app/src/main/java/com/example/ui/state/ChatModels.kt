package com.example.ui.state

import androidx.compose.runtime.Immutable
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
    data class ErrorNotice(
        val title: String,
        val message: String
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
    val isProcessing: Boolean = false,
    val connectionStatus: CloudbedsConnectionStatus = CloudbedsConnectionStatus(
        apiKeyConfigured = false,
        maskedApiKey = "Checking…"
    ),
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
    val folioState: FolioSheetState? = null
)
