package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PriceChange
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.model.AdminSettingsStore
import com.example.data.model.CloudbedsConnectionStore
import com.example.data.model.PaymentReceipt
import com.example.data.model.RatePlan
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.data.remote.CloudbedsApiClient
import com.example.data.repository.CloudbedsRepository
import com.example.ui.components.AccessibleActionSurface
import com.example.ui.components.AccessibleOutlinedTextField
import com.example.ui.components.AdminSettingsSheet
import com.example.ui.components.ConnectionStatusSheet
import com.example.ui.components.DashboardContent
import com.example.ui.components.EditRatePlanSheet
import com.example.ui.components.EditReservationSheet
import com.example.ui.components.FolioDetailSheet
import com.example.ui.components.GuidedBookingAttachmentCard
import com.example.ui.components.GuidedBookingEditorSheet
import com.example.ui.components.OperationsSummaryDashboard
import com.example.ui.components.PaymentReceiptAttachmentCard
import com.example.ui.components.PendingActionConfirmationAttachmentCard
import com.example.ui.components.ProcessPaymentSheet
import com.example.ui.components.RatePlansListAttachmentCard
import com.example.ui.components.ReservationCard
import com.example.ui.components.ReservationsListAttachmentCard
import com.example.ui.components.SearchReservationsSheet
import com.example.ui.components.SectionHeading
import com.example.ui.components.SimpleInfoAttachmentCard
import com.example.ui.components.chatMessageBubbleSemantics
import com.example.ui.components.formatAssistantReplyAnnouncement
import com.example.ui.components.politeLiveRegion
import com.example.ui.presenter.HospitalityCopyPresenter
import com.example.ui.state.ActiveSheet
import com.example.ui.state.ChatAttachment
import com.example.ui.state.ChatMessage
import com.example.ui.state.ErrorRecoveryAction
import com.example.ui.state.LocalRecompositionTracker
import com.example.ui.state.MessageSender
import com.example.ui.state.PendingReservationAction
import com.example.ui.theme.BedDeskTheme
import com.example.ui.theme.SageEmerald
import com.example.ui.theme.TerracottaContainer
import com.example.ui.theme.TerracottaRed
import com.example.viewmodel.PmsChatViewModel
import java.util.Locale
import kotlinx.coroutines.flow.StateFlow

@Composable
fun PmsChatScreen(
    viewModel: PmsChatViewModel? = null
) {
    val context = LocalContext.current.applicationContext
    val resolvedViewModel: PmsChatViewModel = viewModel ?: viewModel {
        val connectionStore = CloudbedsConnectionStore(context)
        val activeKeyProvider = {
            connectionStore.resolveActiveApiKey {
                CloudbedsApiClient.resolveDefaultCloudbedsApiKey()
            }
        }
        val repository = CloudbedsRepository(
            apiClient = CloudbedsApiClient(apiKeyProvider = activeKeyProvider),
            connectionStore = connectionStore
        )
        PmsChatViewModel(
            repository = repository,
            adminSettingsStore = AdminSettingsStore(context)
        )
    }
    PmsChatScreenContent(viewModel = resolvedViewModel)
}

@Composable
private fun PmsChatScreenContent(
    viewModel: PmsChatViewModel
) {
    LocalRecompositionTracker.current?.let { track ->
        SideEffect { track("PmsChatScreenContent") }
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val streamingReplyState by viewModel.streamingReplyState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var isHeroBannerDismissed by rememberSaveable { mutableStateOf(false) }
    val hasUserSentMessage = uiState.messages.any { it.sender == MessageSender.USER }
    val showHeroBanner = !isHeroBannerDismissed && !hasUserSentMessage
    val latestAssistantMessage = remember(uiState.messages) {
        uiState.messages.lastOrNull {
            it.sender == MessageSender.ASSISTANT && !it.isStreaming && it.text.isNotBlank()
        }
    }
    val initialAssistantMessageId = remember { latestAssistantMessage?.id }
    var announcedAssistantMessageId by remember { mutableStateOf<String?>(null) }
    var latestAssistantAnnouncement by remember { mutableStateOf("") }

    LaunchedEffect(latestAssistantMessage?.id) {
        val message = latestAssistantMessage ?: return@LaunchedEffect
        if (message.id != initialAssistantMessageId && message.id != announcedAssistantMessageId) {
            announcedAssistantMessageId = message.id
            latestAssistantAnnouncement = formatAssistantReplyAnnouncement(
                text = message.text,
                toolBadge = message.toolBadge
            )
        }
    }

    val backgroundColor = MaterialTheme.colorScheme.background
    val surfaceContainerLowColor = MaterialTheme.colorScheme.surfaceContainerLow
    val backgroundBrush = remember(backgroundColor, surfaceContainerLowColor) {
        Brush.verticalGradient(
            colors = listOf(
                backgroundColor,
                surfaceContainerLowColor.copy(alpha = 0.5f),
                backgroundColor
            )
        )
    }

    val onCheckIn = remember(viewModel) { { res: ReservationSummary -> viewModel.requestCheckInConfirmation(res) } }
    val onCheckOut = remember(viewModel) { { res: ReservationSummary -> viewModel.requestCheckOutConfirmation(res) } }
    val onEditReservation = remember(viewModel) {
        { res: ReservationSummary -> viewModel.openSheet(ActiveSheet.EditReservation(res)) }
    }
    val onPayReservation = remember(viewModel) {
        { res: ReservationSummary -> viewModel.openSheet(ActiveSheet.ProcessPayment(res)) }
    }
    val onViewFolio = remember(viewModel) {
        { res: ReservationSummary -> viewModel.openFolioSheet(res) }
    }
    val onRetryRefreshBalance = remember(viewModel) {
        { receipt: PaymentReceipt ->
            viewModel.retryRefreshBalanceForReceipt(
                reservationId = receipt.reservationId,
                transactionId = receipt.transactionId
            )
        }
    }
    val onRefineSearch = remember(viewModel) { { viewModel.openSheet(ActiveSheet.SearchReservations) } }
    val onLoadMoreReservations = remember(viewModel) {
        { messageId: String -> viewModel.loadMoreReservations(messageId) }
    }
    val onSelectRoomType = remember(viewModel) { { room: RoomTypeInfo -> viewModel.selectBookingRoomType(room) } }
    val onSelectBookingRatePlan = remember(viewModel) { { plan: RatePlan -> viewModel.selectBookingRatePlan(plan) } }
    val onOpenBookingEditor = remember(viewModel) { { viewModel.openSheet(ActiveSheet.GuidedBookingEditor) } }
    val onConfirmCreateBooking = remember(viewModel) { { viewModel.submitBookingDraft() } }
    val onSelectRatePlan = remember(viewModel) { { plan: RatePlan -> viewModel.selectRatePlan(plan) } }
    val onEditRatePlan = remember(viewModel) {
        { plan: RatePlan -> viewModel.openSheet(ActiveSheet.EditRatePlan(plan)) }
    }
    val onConfirmPendingAction = remember(viewModel) {
        { actionId: String -> viewModel.confirmPendingAction(actionId) }
    }
    val onCancelPendingAction = remember(viewModel) {
        { actionId: String -> viewModel.cancelPendingAction(actionId) }
    }
    val onRetryError = remember(viewModel) {
        { action: ErrorRecoveryAction -> viewModel.retryErrorAction(action) }
    }
    val onOpenConnectionSheet = remember(viewModel) { { viewModel.openSheet(ActiveSheet.ConnectionStatus) } }

    val lastMessage = uiState.messages.lastOrNull()
    val lastMessageTextLength = if (lastMessage != null && lastMessage.id == streamingReplyState.messageId) {
        streamingReplyState.text.length
    } else {
        lastMessage?.text?.length ?: 0
    }
    val isLastMessageStreaming = lastMessage?.isStreaming == true
    var previousMessageCount by remember { mutableIntStateOf(uiState.messages.size) }
    var previousIsProcessing by remember { mutableStateOf(uiState.isProcessing) }

    LaunchedEffect(uiState.messages.size, lastMessageTextLength, uiState.isProcessing) {
        val messageCountChanged = uiState.messages.size != previousMessageCount
        val processingStarted = uiState.isProcessing && !previousIsProcessing
        previousMessageCount = uiState.messages.size
        previousIsProcessing = uiState.isProcessing

        val shouldAutoScroll = uiState.isProcessing || uiState.messages.size > 1
        if (!shouldAutoScroll) return@LaunchedEffect

        val totalItemsCount = listState.layoutInfo.totalItemsCount
        if (totalItemsCount <= 0) return@LaunchedEffect

        val targetIndex = totalItemsCount - 1
        val isStreamingOrIdleUpdate = !messageCountChanged && !processingStarted
        if (isStreamingOrIdleUpdate) {
            if (!isLastMessageStreaming) return@LaunchedEffect
            val lastVisibleIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (lastVisibleIndex < targetIndex - 1) return@LaunchedEffect
        }

        listState.animateScrollToItem(targetIndex)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(backgroundBrush),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 840.dp)
            ) {
                // Top Operations Header
                TopOperationsBar(
                    propertyName = uiState.connectionStatus.property?.propertyName
                        ?: "Your Property",
                    apiConfigured = uiState.connectionStatus.apiKeyConfigured,
                    mcpReachable = uiState.connectionStatus.mcpReachable,
                    isProcessing = uiState.isProcessing,
                    onConnectionClick = { viewModel.openSheet(ActiveSheet.ConnectionStatus) },
                    onAdminSettingsClick = { viewModel.openSheet(ActiveSheet.AdminSettings) }
                )

                if (!uiState.connectionStatus.apiKeyConfigured) {
                    AccessibleActionSurface(
                        actionLabel = "Open connection status",
                        onClick = { viewModel.openSheet(ActiveSheet.ConnectionStatus) },
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("secrets_warning_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.secrets_missing_banner),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Connect Property",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Dedicated polite live-region host for new assistant replies outside LazyColumn
                Box(
                    modifier = Modifier
                        .size(0.dp)
                        .testTag("assistant_reply_live_region")
                        .politeLiveRegion()
                        .semantics {
                            contentDescription = latestAssistantAnnouncement
                        }
                )

                // Chat stream
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("chat_message_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (showHeroBanner) {
                        item(key = "hero_welcome") {
                            ConciergeHeroBanner(
                                onPromptClick = { prompt -> viewModel.sendUserMessage(prompt) },
                                onDismiss = { isHeroBannerDismissed = true },
                                isProcessing = uiState.isProcessing
                            )
                        }
                    }

                    item(key = "operations_dashboard") {
                        OperationsSummaryDashboard(
                            summary = uiState.dashboardSummary,
                            apiKeyConfigured = uiState.connectionStatus.apiKeyConfigured,
                            isLoading = uiState.isDashboardLoading,
                            errorMessage = uiState.dashboardError,
                            expanded = uiState.isDashboardExpanded,
                            isProcessing = uiState.isProcessing,
                            pendingReservationIds = uiState.pendingReservationIds,
                            pendingStatusChange = uiState.pendingStatusChange,
                            onToggleExpand = { viewModel.toggleDashboardExpanded() },
                            onRefresh = { viewModel.refreshDashboard(postToChat = false) },
                            onCheckIn = { res -> viewModel.requestCheckInConfirmation(res) },
                            onCheckOut = { res -> viewModel.requestCheckOutConfirmation(res) },
                            onPay = { res -> viewModel.openSheet(ActiveSheet.ProcessPayment(res)) },
                            onInspectReservation = { res ->
                                viewModel.openSheet(ActiveSheet.EditReservation(res))
                            },
                            onOpenConnectionSheet = {
                                viewModel.openSheet(ActiveSheet.ConnectionStatus)
                            }
                        )
                    }

                    items(uiState.messages, key = { it.id }) { message ->
                        val displayMessage = if (message.id == streamingReplyState.messageId) {
                            message.copy(text = streamingReplyState.text)
                        } else {
                            message
                        }
                        val needsProcessingState = message.attachment is ChatAttachment.ReservationsList ||
                            message.attachment is ChatAttachment.ReservationDetail ||
                            message.attachment is ChatAttachment.GuidedBookingCard ||
                            message.attachment is ChatAttachment.DashboardSummaryCard ||
                            message.attachment is ChatAttachment.PendingActionConfirmationCard ||
                            message.attachment is ChatAttachment.ErrorNotice
                        ChatMessageRow(
                            message = displayMessage,
                            isProcessing = if (needsProcessingState) uiState.isProcessing else false,
                            pendingReservationIds = if (needsProcessingState) uiState.pendingReservationIds else emptySet(),
                            pendingStatusChange = if (needsProcessingState) uiState.pendingStatusChange else null,
                            onCheckIn = onCheckIn,
                            onCheckOut = onCheckOut,
                            onEditReservation = onEditReservation,
                            onPayReservation = onPayReservation,
                            onViewFolio = onViewFolio,
                            onRetryRefreshBalance = onRetryRefreshBalance,
                            onRefineSearch = onRefineSearch,
                            onLoadMoreReservations = onLoadMoreReservations,
                            onSelectRoomType = onSelectRoomType,
                            onSelectBookingRatePlan = onSelectBookingRatePlan,
                            onOpenBookingEditor = onOpenBookingEditor,
                            onConfirmCreateBooking = onConfirmCreateBooking,
                            onSelectRatePlan = onSelectRatePlan,
                            onEditRatePlan = onEditRatePlan,
                            onConfirmPendingAction = onConfirmPendingAction,
                            onCancelPendingAction = onCancelPendingAction,
                            onRetryError = onRetryError,
                            onOpenConnectionSheet = onOpenConnectionSheet
                        )
                    }

                    if (uiState.isProcessing) {
                        item(key = "processing_indicator") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .padding(vertical = 4.dp)
                                    .politeLiveRegion(mergeDescendants = true)
                                    .testTag("processing_indicator")
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "BedDesk is querying Cloudbeds…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Active Context Ribbon
                if (uiState.selectedRatePlan != null || uiState.activeBookingDraft != null) {
                    ActiveContextRibbon(
                        selectedRatePlanName = uiState.selectedRatePlan?.name,
                        bookingDraft = uiState.activeBookingDraft,
                        onClearRatePlan = { viewModel.clearSelectedRatePlan() },
                        onOpenBookingEditor = { viewModel.openSheet(ActiveSheet.GuidedBookingEditor) },
                        onClearBooking = { viewModel.clearBookingDraft() }
                    )
                }

                // Bottom Composer & Quick Actions
                ChatComposerBar(
                    viewModel = viewModel,
                    isProcessing = uiState.isProcessing
                )
            }
        }
    }

    // Active Modal Bottom Sheets
    val propertyTimezone = uiState.connectionStatus.property?.timezone?.takeIf { it.isNotBlank() }
    when (val sheet = uiState.activeSheet) {
        ActiveSheet.SearchReservations -> {
            SearchReservationsSheet(
                timezoneId = propertyTimezone,
                isProcessing = uiState.isProcessing,
                onDismiss = { viewModel.closeSheet() },
                onSearch = { filter -> viewModel.searchReservations(filter) },
                errorMessage = uiState.sheetError?.guidance,
                errorDetails = uiState.sheetError?.technicalDetails,
                onCheckConnection = { viewModel.openSheet(ActiveSheet.ConnectionStatus) }
            )
        }

        is ActiveSheet.EditReservation -> {
            EditReservationSheet(
                reservation = sheet.reservation,
                timezoneId = propertyTimezone,
                isProcessing = uiState.isProcessing,
                onDismiss = { viewModel.closeSheet() },
                onSave = { status, first, last, email, phone, start, end, notes ->
                    val isCanceling = ReservationStatus.fromApi(status) == ReservationStatus.CANCELED &&
                        sheet.reservation.status != ReservationStatus.CANCELED
                    if (isCanceling) {
                        viewModel.requestCancelReservationConfirmation(
                            reservation = sheet.reservation,
                            guestFirstName = first,
                            guestLastName = last,
                            guestEmail = email,
                            guestPhone = phone,
                            startDate = start,
                            endDate = end,
                            notes = notes
                        )
                    } else {
                        viewModel.editReservation(
                            reservationId = sheet.reservation.reservationId,
                            status = status,
                            guestFirstName = first,
                            guestLastName = last,
                            guestEmail = email,
                            guestPhone = phone,
                            startDate = start,
                            endDate = end,
                            notes = notes
                        )
                    }
                },
                errorMessage = uiState.sheetError?.guidance,
                errorDetails = uiState.sheetError?.technicalDetails,
                onCheckConnection = { viewModel.openSheet(ActiveSheet.ConnectionStatus) }
            )
        }

        ActiveSheet.GuidedBookingEditor -> {
            val draft = uiState.activeBookingDraft ?: com.example.data.model.BookingDraft(
                ratePlanId = uiState.selectedRatePlan?.rateId.orEmpty(),
                ratePlanName = uiState.selectedRatePlan?.name.orEmpty()
            )
            GuidedBookingEditorSheet(
                initialDraft = draft,
                roomTypes = uiState.cachedRoomTypes,
                ratePlans = uiState.cachedRatePlans,
                isLoadingRoomTypes = uiState.isLoadingRoomTypes,
                roomTypesError = uiState.roomTypesError,
                timezoneId = propertyTimezone,
                onFetchRoomTypes = { start, end ->
                    viewModel.fetchRoomTypesForBooking(start, end)
                },
                isProcessing = uiState.isProcessing,
                onDismiss = { viewModel.closeSheet() },
                onSaveDraft = { updated ->
                    viewModel.updateBookingDraft(updated)
                    viewModel.closeSheet()
                },
                onSubmitBooking = { updated ->
                    viewModel.updateBookingDraft(updated)
                    viewModel.submitBookingDraft()
                },
                errorMessage = uiState.sheetError?.guidance,
                errorDetails = uiState.sheetError?.technicalDetails,
                onCheckConnection = { viewModel.openSheet(ActiveSheet.ConnectionStatus) }
            )
        }

        is ActiveSheet.ProcessPayment -> {
            ProcessPaymentSheet(
                reservation = sheet.reservation,
                recentReservations = uiState.recentReservations,
                onSearchReservations = { query ->
                    viewModel.searchReservationsForPayment(query)
                },
                isProcessing = uiState.isProcessing,
                onDismiss = { viewModel.closeSheet() },
                onSubmitPayment = { resId, amount, method, note, isDeposit ->
                    viewModel.processPayment(resId, amount, method, note, isDeposit)
                },
                errorMessage = uiState.sheetError?.guidance,
                errorDetails = uiState.sheetError?.technicalDetails,
                onCheckConnection = { viewModel.openSheet(ActiveSheet.ConnectionStatus) }
            )
        }

        is ActiveSheet.EditRatePlan -> {
            EditRatePlanSheet(
                ratePlan = sheet.ratePlan,
                timezoneId = propertyTimezone,
                onDismiss = { viewModel.closeSheet() },
                onSubmitRateUpdate = { rateId, start, end, amount, minLos, maxLos, stopSell ->
                    viewModel.updateRatePlan(
                        rateId = rateId,
                        startDate = start,
                        endDate = end,
                        rateAmount = amount,
                        minLos = minLos,
                        maxLos = maxLos,
                        stopSell = stopSell
                    )
                },
                isProcessing = uiState.isProcessing,
                errorMessage = uiState.sheetError?.guidance,
                errorDetails = uiState.sheetError?.technicalDetails,
                onCheckConnection = { viewModel.openSheet(ActiveSheet.ConnectionStatus) }
            )
        }

        is ActiveSheet.ViewFolio -> {
            val folioState = uiState.folioState
                ?: com.example.ui.state.FolioSheetState(reservation = sheet.reservation)
            FolioDetailSheet(
                folioState = folioState,
                onDismiss = { viewModel.closeSheet() },
                onRetry = { viewModel.retryLoadFolio() },
                onPay = { res ->
                    viewModel.openSheet(ActiveSheet.ProcessPayment(res))
                }
            )
        }

        ActiveSheet.ConnectionStatus -> {
            ConnectionStatusSheet(
                status = uiState.connectionStatus,
                isTestingConnection = uiState.isTestingConnection,
                connectionError = uiState.connectionError,
                connectionErrorDetails = uiState.connectionErrorDetails,
                onDismiss = { viewModel.closeSheet() },
                onRefresh = { viewModel.refreshConnectionStatus() },
                onTestAndConnect = { apiKey, propId ->
                    viewModel.connectProperty(apiKey = apiKey, propertyId = propId)
                },
                onDisconnect = { viewModel.disconnectProperty() },
                onClearError = { viewModel.clearConnectionError() },
                isRefreshing = uiState.isConnectionRefreshing,
                refreshError = uiState.connectionRefreshError
            )
        }

        ActiveSheet.AdminSettings -> {
            AdminSettingsSheet(
                settings = uiState.adminSettings,
                onDismiss = { viewModel.closeSheet() },
                onUpdateSettings = { updated -> viewModel.updateAdminSettings(updated) },
                onResetDefaults = { viewModel.resetAdminSettings() }
            )
        }

        null -> Unit
    }

    uiState.pendingConfirmation?.let { pending ->
        ReservationActionConfirmationDialog(
            pendingAction = pending,
            isProcessing = uiState.isProcessing,
            onConfirm = { viewModel.confirmPendingAction() },
            onDismiss = { viewModel.dismissPendingConfirmation() },
            onCollectPayment = { reservation -> viewModel.openPaymentFromConfirmation(reservation) }
        )
    }
}

@Composable
private fun ReservationActionConfirmationDialog(
    pendingAction: PendingReservationAction,
    isProcessing: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onCollectPayment: (ReservationSummary) -> Unit
) {
    val reservation = pendingAction.reservation
    val hasUnpaidBalance = pendingAction is PendingReservationAction.CheckOut && reservation.balanceDue > 0.0
    val isDestructive = pendingAction is PendingReservationAction.CancelReservation || hasUnpaidBalance

    val titleText = when (pendingAction) {
        is PendingReservationAction.CheckIn -> "Confirm Check-In"
        is PendingReservationAction.CheckOut -> "Confirm Check-Out"
        is PendingReservationAction.CancelReservation -> "Cancel Reservation?"
    }
    val confirmLabel = when (pendingAction) {
        is PendingReservationAction.CheckIn -> "Confirm Check-In"
        is PendingReservationAction.CheckOut -> if (hasUnpaidBalance) "Check Out Anyway" else "Confirm Check-Out"
        is PendingReservationAction.CancelReservation -> "Cancel Reservation"
    }
    val dismissLabel = when (pendingAction) {
        is PendingReservationAction.CancelReservation -> "Keep Reservation"
        else -> "Cancel"
    }
    val iconVector = when (pendingAction) {
        is PendingReservationAction.CheckIn -> Icons.AutoMirrored.Filled.Login
        is PendingReservationAction.CheckOut -> if (hasUnpaidBalance) {
            Icons.Default.WarningAmber
        } else {
            Icons.AutoMirrored.Filled.Logout
        }
        is PendingReservationAction.CancelReservation -> Icons.Default.WarningAmber
    }
    val iconTint = when {
        isDestructive -> TerracottaRed
        pendingAction is PendingReservationAction.CheckIn -> SageEmerald
        else -> MaterialTheme.colorScheme.primary
    }
    val confirmContainerColor = when {
        isDestructive -> TerracottaRed
        pendingAction is PendingReservationAction.CheckIn -> SageEmerald
        else -> MaterialTheme.colorScheme.primary
    }

    val stayDetails = listOfNotNull(
        reservation.roomTypeName.takeIf { it.isNotBlank() },
        if (reservation.checkInDate.isNotBlank() || reservation.checkOutDate.isNotBlank()) {
            "${reservation.checkInDate} → ${reservation.checkOutDate}"
        } else {
            null
        }
    ).joinToString(" • ")

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("reservation_confirmation_dialog"),
        icon = {
            Icon(
                imageVector = iconVector,
                contentDescription = null,
                tint = iconTint
            )
        },
        title = { Text(text = titleText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = when (pendingAction) {
                        is PendingReservationAction.CheckIn ->
                            "Check in ${reservation.guestName} (#${reservation.reservationId}) in Cloudbeds PMS?"
                        is PendingReservationAction.CheckOut ->
                            "Check out ${reservation.guestName} (#${reservation.reservationId}) in Cloudbeds PMS?"
                        is PendingReservationAction.CancelReservation ->
                            "Cancel reservation #${reservation.reservationId} for ${reservation.guestName}? This updates live Cloudbeds status to Canceled."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "${reservation.guestName} · #${reservation.reservationId}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (stayDetails.isNotBlank()) {
                            Text(
                                text = stayDetails,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (hasUnpaidBalance) {
                    val formattedBalance = String.format(
                        Locale.US,
                        "%s %.2f",
                        reservation.currency.ifBlank { "USD" },
                        reservation.balanceDue
                    )
                    Surface(
                        color = TerracottaContainer,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, TerracottaRed.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("checkout_unpaid_balance_warning")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = TerracottaRed,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Unpaid Balance: $formattedBalance",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TerracottaRed
                                )
                            }
                            Text(
                                text = "Reconcile this guest folio before check-out or proceed if payment will be settled later.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedButton(
                                onClick = { onCollectPayment(reservation) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("confirmation_collect_payment_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Payments,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Collect Payment")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isProcessing,
                colors = ButtonDefaults.buttonColors(containerColor = confirmContainerColor),
                modifier = Modifier.testTag("confirmation_confirm_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("confirmation_dismiss_button")
            ) {
                Text(dismissLabel)
            }
        }
    )
}

@Composable
private fun ChatComposerBar(
    viewModel: PmsChatViewModel,
    isProcessing: Boolean
) {
    val onInputTextChange = remember(viewModel) { { text: String -> viewModel.updateInputText(text) } }
    val onSendClick = remember(viewModel) { { viewModel.sendUserMessage() } }
    val onSearchClick = remember(viewModel) {
        { viewModel.openSheet(ActiveSheet.SearchReservations) }
    }
    val onNewBookingClick = remember(viewModel) { { viewModel.startGuidedBooking() } }
    val onRatePlansClick = remember(viewModel) { { viewModel.loadRatePlans() } }
    val onPaymentClick = remember(viewModel) {
        {
            viewModel.openSheet(ActiveSheet.ProcessPayment(null))
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)) {
            QuickActionChipsRow(
                isProcessing = isProcessing,
                onSearchClick = onSearchClick,
                onNewBookingClick = onNewBookingClick,
                onRatePlansClick = onRatePlansClick,
                onPaymentClick = onPaymentClick
            )

            Spacer(modifier = Modifier.height(6.dp))

            ChatComposer(
                inputTextFlow = viewModel.inputText,
                isProcessing = isProcessing,
                onInputTextChange = onInputTextChange,
                onSendClick = onSendClick
            )
        }
    }
}

@Composable
private fun ChatComposer(
    inputTextFlow: StateFlow<String>,
    isProcessing: Boolean,
    onInputTextChange: (String) -> Unit,
    onSendClick: () -> Unit
) {
    LocalRecompositionTracker.current?.let { track ->
        SideEffect { track("ChatComposer") }
    }
    val inputText by inputTextFlow.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AccessibleOutlinedTextField(
            value = inputText,
            onValueChange = onInputTextChange,
            label = stringResource(R.string.label_chat_input),
            placeholder = stringResource(R.string.hint_chat_input),
            placeholderMaxLines = Int.MAX_VALUE,
            maxLines = 4,
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(
                onSend = { onSendClick() }
            ),
            modifier = Modifier
                .weight(1f)
                .testTag("chat_input_field")
        )
        FilledIconButton(
            onClick = onSendClick,
            enabled = inputText.isNotBlank() && !isProcessing,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier
                .size(48.dp)
                .testTag("send_message_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = stringResource(R.string.cd_send_message)
            )
        }
    }
}

@Composable
private fun QuickActionChipsRow(
    isProcessing: Boolean,
    onSearchClick: () -> Unit,
    onNewBookingClick: () -> Unit,
    onRatePlansClick: () -> Unit,
    onPaymentClick: () -> Unit
) {
    LocalRecompositionTracker.current?.let { track ->
        SideEffect { track("QuickActionChipsRow") }
    }
    val quickActions = listOf(
        QuickActionChipItem(
            label = "Search",
            icon = Icons.Default.Search,
            testTag = "quick_search_chip",
            onClick = onSearchClick
        ),
        QuickActionChipItem(
            label = "New Booking",
            icon = Icons.Default.AddCircleOutline,
            testTag = "quick_new_booking_chip",
            onClick = onNewBookingClick
        ),
        QuickActionChipItem(
            label = "Rate Plans",
            icon = Icons.Default.PriceChange,
            testTag = "quick_rate_plans_chip",
            onClick = onRatePlansClick
        ),
        QuickActionChipItem(
            label = "Payment",
            icon = Icons.Default.Payments,
            testTag = "quick_payment_chip",
            onClick = onPaymentClick
        )
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        quickActions.forEach { action ->
            AssistChip(
                onClick = action.onClick,
                enabled = !isProcessing,
                label = { Text(action.label) },
                leadingIcon = {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.testTag(action.testTag)
            )
        }
    }
}

@Composable
private fun TopOperationsBar(
    propertyName: String,
    apiConfigured: Boolean,
    mcpReachable: Boolean,
    isProcessing: Boolean = false,
    onConnectionClick: () -> Unit,
    onAdminSettingsClick: () -> Unit
) {
    LocalRecompositionTracker.current?.let { track ->
        SideEffect { track("TopOperationsBar") }
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionHeading(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "PMS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    val apiStatusLabel = stringResource(
                        if (apiConfigured) R.string.api_status_ready else R.string.api_status_missing
                    )
                    val connectionSubtitleText = HospitalityCopyPresenter.connectionSubtitle(
                        propertyName = propertyName,
                        isConnected = apiConfigured
                    )
                    val connectionStatusDescription = stringResource(
                        R.string.cd_connection_status_summary,
                        propertyName,
                        apiStatusLabel
                    )
                    AccessibleActionSurface(
                        actionLabel = "Open connection status",
                        onClick = onConnectionClick,
                        enabled = !isProcessing,
                        color = Color.Transparent,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .semantics(mergeDescendants = true) {
                                contentDescription = connectionStatusDescription
                            }
                            .testTag("connection_status_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = if (apiConfigured) Icons.Default.CheckCircle else Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (apiConfigured) {
                                    BedDeskTheme.extendedColors.positive
                                } else {
                                    BedDeskTheme.extendedColors.warning
                                },
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = connectionSubtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                OutlinedButton(
                    onClick = onAdminSettingsClick,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("topbar_admin_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ConciergeHeroBanner(
    onPromptClick: (String) -> Unit,
    onDismiss: () -> Unit,
    isProcessing: Boolean = false
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("concierge_hero_banner")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_concierge_emblem),
                    contentDescription = stringResource(R.string.cd_concierge_emblem),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(MaterialTheme.shapes.medium)
                )
                Column(modifier = Modifier.weight(1f)) {
                    SectionHeading(
                        text = "Cloudbeds Operations Desk",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Manage reservations, check-in/out, rate plans, and guest payments from one front-desk workspace.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("hero_banner_dismiss_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_dismiss_welcome_banner),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Show confirmed arrivals today",
                    "Check property details"
                ).forEachIndexed { index, prompt ->
                    AccessibleActionSurface(
                        actionLabel = "Send quick prompt",
                        onClick = { onPromptClick(prompt) },
                        enabled = !isProcessing,
                        shape = RoundedCornerShape(999.dp),
                        color = if (isProcessing) {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isProcessing) {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        ),
                        modifier = Modifier.testTag("hero_prompt_pill_$index")
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isProcessing) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveContextRibbon(
    selectedRatePlanName: String?,
    bookingDraft: com.example.data.model.BookingDraft?,
    onClearRatePlan: () -> Unit,
    onOpenBookingEditor: () -> Unit,
    onClearBooking: () -> Unit
) {
    LocalRecompositionTracker.current?.let { track ->
        SideEffect { track("ActiveContextRibbon") }
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            selectedRatePlanName?.let { name ->
                DismissibleContextPill(
                    label = "Rate Plan: $name",
                    containerColor = MaterialTheme.colorScheme.surface,
                    dismissContentDescription = stringResource(R.string.cd_clear_rate_plan),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary),
                    fontWeight = FontWeight.SemiBold,
                    onDismiss = onClearRatePlan
                )
            }

            bookingDraft?.let { draft ->
                val badgeText = if (draft.isReadyToCreate) {
                    "Booking Draft (Ready)"
                } else {
                    "Booking Draft (${draft.requiredStepsCompletedCount}/3 required)"
                }
                DismissibleContextPill(
                    label = badgeText,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    dismissContentDescription = stringResource(R.string.cd_clear_booking_draft),
                    textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    labelModifier = Modifier.testTag("active_booking_draft_ribbon"),
                    onClick = onOpenBookingEditor,
                    onClickLabel = "Edit booking draft",
                    onDismiss = onClearBooking
                )
            }
        }
    }
}

private data class QuickActionChipItem(
    val label: String,
    val icon: ImageVector,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
private fun DismissibleContextPill(
    label: String,
    containerColor: Color,
    dismissContentDescription: String,
    onDismiss: () -> Unit,
    border: BorderStroke? = null,
    textColor: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    labelModifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null
) {
    val labelContent: @Composable () -> Unit = {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            fontWeight = fontWeight
        )
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = border
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = if (onClick == null) 12.dp else 0.dp, end = 4.dp)
        ) {
            if (onClick == null) {
                labelContent()
            } else {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = labelModifier
                        .clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
                        .minimumInteractiveComponentSize()
                        .padding(start = 12.dp, end = 4.dp)
                ) {
                    labelContent()
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = dismissContentDescription,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
internal fun ChatMessageRow(
    message: ChatMessage,
    isProcessing: Boolean,
    pendingReservationIds: Set<String> = emptySet(),
    pendingStatusChange: com.example.data.model.ReservationStatus? = null,
    onCheckIn: (com.example.data.model.ReservationSummary) -> Unit,
    onCheckOut: (com.example.data.model.ReservationSummary) -> Unit,
    onEditReservation: (com.example.data.model.ReservationSummary) -> Unit,
    onPayReservation: (com.example.data.model.ReservationSummary) -> Unit,
    onViewFolio: (com.example.data.model.ReservationSummary) -> Unit,
    onRetryRefreshBalance: (com.example.data.model.PaymentReceipt) -> Unit,
    onRefineSearch: () -> Unit,
    onLoadMoreReservations: (String) -> Unit,
    onSelectRoomType: (com.example.data.model.RoomTypeInfo) -> Unit,
    onSelectBookingRatePlan: (com.example.data.model.RatePlan) -> Unit,
    onOpenBookingEditor: () -> Unit,
    onConfirmCreateBooking: () -> Unit,
    onSelectRatePlan: (com.example.data.model.RatePlan) -> Unit,
    onEditRatePlan: (com.example.data.model.RatePlan) -> Unit = {},
    onConfirmPendingAction: (String) -> Unit = {},
    onCancelPendingAction: (String) -> Unit = {},
    onRetryError: (ErrorRecoveryAction) -> Unit = {},
    onOpenConnectionSheet: () -> Unit = {}
) {
    LocalRecompositionTracker.current?.let { track ->
        SideEffect { track("ChatMessageRow") }
    }
    val isUser = message.sender == MessageSender.USER
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = if (isUser) {
                RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)
            } else {
                RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
            },
            color = if (isUser) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = if (isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .widthIn(max = 620.dp)
                .chatMessageBubbleSemantics(message.sender)
                .testTag("chat_message_bubble_${message.id}")
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!isUser && !message.toolBadge.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = HospitalityCopyPresenter.formatBadge(message.toolBadge).uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = message.timestampLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }

                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )

                if (isUser) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = message.timestampLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f),
                        modifier = Modifier.align(Alignment.End)
                    )
                } else if (message.toolBadge.isNullOrBlank() && message.timestampLabel.isNotBlank()) {
                    Spacer(
                        modifier = Modifier
                            .size(0.dp)
                            .semantics {
                                contentDescription = message.timestampLabel
                            }
                    )
                }
            }
        }

        message.attachment?.let { attachment ->
            Spacer(modifier = Modifier.height(8.dp))
            when (attachment) {
                is ChatAttachment.ReservationsList -> {
                    ReservationsListAttachmentCard(
                        reservations = attachment.reservations,
                        filter = attachment.filter,
                        isProcessing = isProcessing,
                        pendingReservationIds = pendingReservationIds,
                        pendingStatusChange = pendingStatusChange,
                        onCheckIn = onCheckIn,
                        onCheckOut = onCheckOut,
                        onEdit = onEditReservation,
                        onPay = onPayReservation,
                        onViewFolio = onViewFolio,
                        onRefineSearch = onRefineSearch,
                        totalCount = attachment.totalCount,
                        scannedCount = attachment.scannedCount,
                        pageNumber = attachment.pageNumber,
                        hasMorePages = attachment.hasMorePages,
                        isLoadingMore = attachment.isLoadingMore,
                        isLocalFilterFallback = attachment.isLocalFilterFallback,
                        loadMoreError = attachment.loadMoreError,
                        onLoadMore = { onLoadMoreReservations(message.id) }
                    )
                }

                is ChatAttachment.ReservationDetail -> {
                    ReservationCard(
                        reservation = attachment.reservation,
                        isProcessing = isProcessing,
                        isPending = attachment.reservation.reservationId in pendingReservationIds,
                        pendingStatusChange = pendingStatusChange,
                        onCheckIn = { onCheckIn(attachment.reservation) },
                        onCheckOut = { onCheckOut(attachment.reservation) },
                        onEdit = { onEditReservation(attachment.reservation) },
                        onPay = { onPayReservation(attachment.reservation) },
                        onViewFolio = { onViewFolio(attachment.reservation) }
                    )
                }

                is ChatAttachment.GuidedBookingCard -> {
                    GuidedBookingAttachmentCard(
                        draft = attachment.draft,
                        roomTypes = attachment.availableRoomTypes,
                        ratePlans = attachment.availableRatePlans,
                        isSubmitting = isProcessing || attachment.isSubmitting,
                        onSelectRoomType = onSelectRoomType,
                        onSelectRatePlan = onSelectBookingRatePlan,
                        onOpenDetailsEditor = onOpenBookingEditor,
                        onConfirmCreate = onConfirmCreateBooking
                    )
                }

                is ChatAttachment.RatePlansList -> {
                    RatePlansListAttachmentCard(
                        ratePlans = attachment.ratePlans,
                        selectedRateId = attachment.selectedRateId,
                        onSelectRatePlan = onSelectRatePlan,
                        onEditRatePlan = onEditRatePlan
                    )
                }

                is ChatAttachment.PaymentReceiptCard -> {
                    PaymentReceiptAttachmentCard(
                        receipt = attachment.receipt,
                        onRetryRefreshBalance = onRetryRefreshBalance
                    )
                }

                is ChatAttachment.DashboardSummaryCard -> {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_dashboard_summary_card")
                    ) {
                        Box(modifier = Modifier.padding(14.dp)) {
                            DashboardContent(
                                summary = attachment.summary,
                                isProcessing = isProcessing,
                                pendingReservationIds = pendingReservationIds,
                                pendingStatusChange = pendingStatusChange,
                                onCheckIn = onCheckIn,
                                onCheckOut = onCheckOut,
                                onPay = onPayReservation,
                                onInspectReservation = onEditReservation
                            )
                        }
                    }
                }

                is ChatAttachment.RateUpdateConfirmation -> {
                    SimpleInfoAttachmentCard(
                        title = "Rate Plan #${attachment.rateId} Updated",
                        body = attachment.summary
                    )
                }

                is ChatAttachment.McpOutputCard -> {
                    SimpleInfoAttachmentCard(
                        title = "Property Tool Result",
                        body = attachment.output,
                        technicalDetails = attachment.toolName.takeIf { it.isNotBlank() }?.let { "Tool: $it" }
                    )
                }

                is ChatAttachment.PendingActionConfirmationCard -> {
                    PendingActionConfirmationAttachmentCard(
                        action = attachment.action,
                        status = attachment.status,
                        isProcessing = isProcessing,
                        onConfirm = { onConfirmPendingAction(attachment.action.actionId) },
                        onCancel = { onCancelPendingAction(attachment.action.actionId) }
                    )
                }

                is ChatAttachment.ErrorNotice -> {
                    SimpleInfoAttachmentCard(
                        title = attachment.title,
                        body = attachment.message,
                        isError = true,
                        technicalDetails = attachment.technicalDetails,
                        isBusy = isProcessing,
                        retryLabel = attachment.retryLabel,
                        onRetry = attachment.retryAction?.let { action ->
                            { onRetryError(action) }
                        },
                        onEditDraft = if (attachment.canEditDraft) onOpenBookingEditor else null,
                        onCheckConnection = if (attachment.showCheckConnection) onOpenConnectionSheet else null
                    )
                }
            }
        }
    }
}
