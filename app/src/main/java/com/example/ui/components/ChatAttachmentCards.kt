package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PriceCheck
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BookingRoomMatcher
import com.example.data.CurrencyFormatter
import com.example.data.PaymentReceiptFormatter
import com.example.data.PmsDateUtils
import kotlinx.coroutines.delay
import com.example.data.model.BookingDraft
import com.example.data.model.PaymentReceipt
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.ui.presenter.HospitalityCopyPresenter
import com.example.ui.state.PendingActionStatus
import com.example.ui.state.PendingPmsAction
import com.example.ui.theme.AmberStatus
import com.example.ui.theme.AmberStatusContainer
import com.example.ui.theme.BedDeskTheme
import com.example.ui.theme.SageEmerald
import com.example.ui.theme.SageEmeraldContainer
import com.example.ui.theme.TerracottaRed
import java.util.Locale

private const val INITIAL_ATTACHMENT_VISIBLE_COUNT = 5

@Composable
fun ReservationsListAttachmentCard(
    reservations: List<ReservationSummary>,
    filter: ReservationSearchFilter,
    onCheckIn: (ReservationSummary) -> Unit,
    onCheckOut: (ReservationSummary) -> Unit,
    onEdit: (ReservationSummary) -> Unit,
    onPay: (ReservationSummary) -> Unit,
    onViewFolio: (ReservationSummary) -> Unit = {},
    onRefineSearch: () -> Unit,
    isProcessing: Boolean = false,
    pendingReservationIds: Set<String> = emptySet(),
    pendingStatusChange: ReservationStatus? = null,
    totalCount: Int? = null,
    scannedCount: Int = reservations.size,
    pageNumber: Int = 1,
    hasMorePages: Boolean = false,
    isLoadingMore: Boolean = false,
    isLocalFilterFallback: Boolean = false,
    loadMoreError: String? = null,
    onLoadMore: () -> Unit = {}
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val headerLabel = when {
        isLocalFilterFallback && totalCount != null ->
            "RESERVATION RESULTS (${reservations.size} MATCHED · $scannedCount OF $totalCount SCANNED)"
        isLocalFilterFallback && hasMorePages ->
            "RESERVATION RESULTS (${reservations.size} MATCHED · $scannedCount SCANNED)"
        totalCount != null && totalCount > reservations.size ->
            "RESERVATION RESULTS (${reservations.size} OF $totalCount)"
        else ->
            "RESERVATION RESULTS (${reservations.size})"
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reservations_list_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    SectionHeading(
                        text = headerLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.testTag("reservations_count_label")
                    )
                    Text(
                        text = filter.describe(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onRefineSearch,
                    enabled = !isProcessing,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("refine_search_button")
                ) {
                    Text("Filter")
                }
            }

            if (hasMorePages && reservations.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reservations_truncation_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "More pages available",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        val bannerText = if (isLocalFilterFallback) {
                            val scannedText = totalCount?.let { "$scannedCount of $it" } ?: "$scannedCount"
                            "Local scan checked $scannedText reservations (page $pageNumber). More pages exist — tap Load More or filter by dates."
                        } else {
                            val loadedText = totalCount?.let { "${reservations.size} of $it" } ?: "${reservations.size}"
                            "Showing $loadedText reservations (page $pageNumber). More pages are available."
                        }
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (reservations.isEmpty()) {
                val isPartialScan = hasMorePages
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isPartialScan) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(
                            if (isPartialScan) {
                                "reservations_partial_scan_warning"
                            } else {
                                "reservations_empty_state"
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isPartialScan) Icons.Default.ErrorOutline else Icons.Default.SearchOff,
                            contentDescription = if (isPartialScan) {
                                "More pages remain to scan"
                            } else {
                                "No matching reservations"
                            },
                            tint = if (isPartialScan) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        val emptyText = if (isPartialScan) {
                            val scannedText = totalCount?.let { "$scannedCount of $it" } ?: "$scannedCount"
                            "No matches found in the first $scannedText reservations (page $pageNumber). More pages exist — tap Load More to scan the next page or filter by date range."
                        } else {
                            "No Cloudbeds reservations matched these criteria. Try broadening the date range or guest name."
                        }
                        Text(
                            text = emptyText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isPartialScan) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            } else {
                val hasMore = reservations.size > INITIAL_ATTACHMENT_VISIBLE_COUNT
                val visibleReservations = if (expanded || !hasMore) {
                    reservations
                } else {
                    reservations.take(INITIAL_ATTACHMENT_VISIBLE_COUNT)
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    visibleReservations.forEach { reservation ->
                        ReservationCard(
                            reservation = reservation,
                            isProcessing = isProcessing,
                            isPending = reservation.reservationId in pendingReservationIds,
                            pendingStatusChange = pendingStatusChange,
                            onCheckIn = { onCheckIn(reservation) },
                            onCheckOut = { onCheckOut(reservation) },
                            onEdit = { onEdit(reservation) },
                            onPay = { onPay(reservation) },
                            onViewFolio = { onViewFolio(reservation) }
                        )
                    }
                    if (hasMore) {
                        val remaining = reservations.size - INITIAL_ATTACHMENT_VISIBLE_COUNT
                        OutlinedButton(
                            onClick = { expanded = !expanded },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reservations_toggle_expand_button")
                        ) {
                            Text(
                                if (expanded) {
                                    "Show fewer reservations"
                                } else {
                                    "Show all ${reservations.size} reservations ($remaining more)"
                                }
                            )
                        }
                    }
                }
            }

            if (!loadMoreError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = loadMoreError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("load_more_error_text")
                )
            }

            if (hasMorePages) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    // Expand first so the newly loaded reservations are visible.
                    onClick = {
                        expanded = true
                        onLoadMore()
                    },
                    enabled = !isLoadingMore,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("load_more_reservations_button")
                ) {
                    if (isLoadingMore) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Loading page ${pageNumber + 1}…")
                    } else {
                        val buttonText = when {
                            isLocalFilterFallback -> "Load More (Scan Page ${pageNumber + 1})"
                            totalCount != null -> "Load More (${reservations.size} of $totalCount)"
                            else -> "Load More"
                        }
                        Text(buttonText)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReservationCard(
    reservation: ReservationSummary,
    onCheckIn: () -> Unit,
    onCheckOut: () -> Unit,
    onEdit: () -> Unit,
    onPay: () -> Unit,
    onViewFolio: () -> Unit = {},
    isProcessing: Boolean = false,
    isPending: Boolean = false,
    pendingStatusChange: ReservationStatus? = null
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reservation_card_${reservation.reservationId}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text(
                            text = "#${reservation.reservationId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = reservation.guestName,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                ReservationStatusPill(status = reservation.status)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = "Stay dates",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${reservation.checkInDate.ifBlank { "—" }} → ${reservation.checkOutDate.ifBlank { "—" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            val roomLine = listOfNotNull(
                reservation.roomTypeName.takeIf { it.isNotBlank() },
                reservation.roomName.takeIf { it.isNotBlank() }?.let { "Room $it" },
                reservation.ratePlanName.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            if (roomLine.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Hotel,
                        contentDescription = "Room details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = roomLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (reservation.guestEmail.isNotBlank() || reservation.guestPhone.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = "Guest contact",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = listOf(reservation.guestEmail, reservation.guestPhone)
                            .filter { it.isNotBlank() }
                            .joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Total ${CurrencyFormatter.format(reservation.totalAmount, reservation.currency)} • Paid ${CurrencyFormatter.format(reservation.paidAmount, reservation.currency)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Balance Due: ${CurrencyFormatter.format(reservation.balanceDue, reservation.currency)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (reservation.balanceDue > 0.0) {
                            BedDeskTheme.extendedColors.negative
                        } else {
                            BedDeskTheme.extendedColors.positive
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val showCheckIn = reservation.status == ReservationStatus.CONFIRMED ||
                    reservation.status == ReservationStatus.PENDING
                val showCheckOut = reservation.status == ReservationStatus.CHECKED_IN
                val checkingIn = showCheckIn && isPending &&
                    pendingStatusChange == ReservationStatus.CHECKED_IN
                val checkingOut = showCheckOut && isPending &&
                    pendingStatusChange == ReservationStatus.CHECKED_OUT
                if (showCheckIn) {
                    Button(
                        onClick = onCheckIn,
                        enabled = !isProcessing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BedDeskTheme.extendedColors.positive,
                            contentColor = BedDeskTheme.extendedColors.onPositive,
                            disabledContainerColor = if (checkingIn) {
                                BedDeskTheme.extendedColors.positive.copy(alpha = 0.72f)
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                            },
                            disabledContentColor = if (checkingIn) {
                                BedDeskTheme.extendedColors.onPositive
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            }
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("checkin_button_${reservation.reservationId}")
                    ) {
                        if (checkingIn) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(16.dp)
                                    .testTag("reservation_action_progress_${reservation.reservationId}"),
                                strokeWidth = 2.dp,
                                color = BedDeskTheme.extendedColors.onPositive
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Checking in…")
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Login,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Check In")
                        }
                    }
                }
                if (showCheckOut) {
                    Button(
                        onClick = onCheckOut,
                        enabled = !isProcessing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            disabledContainerColor = if (checkingOut) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                            },
                            disabledContentColor = if (checkingOut) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            }
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("checkout_button_${reservation.reservationId}")
                    ) {
                        if (checkingOut) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(16.dp)
                                    .testTag("reservation_action_progress_${reservation.reservationId}"),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Checking out…")
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Check Out")
                        }
                    }
                }
                OutlinedButton(
                    onClick = onEdit,
                    enabled = !isProcessing,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("edit_res_button_${reservation.reservationId}")
                ) {
                    if (isPending && !checkingIn && !checkingOut) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(16.dp)
                                .testTag("reservation_action_progress_${reservation.reservationId}"),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Updating…")
                    } else {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Edit")
                    }
                }
                OutlinedButton(
                    onClick = onViewFolio,
                    enabled = !isProcessing,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("folio_res_button_${reservation.reservationId}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Folio")
                }
                OutlinedButton(
                    onClick = onPay,
                    enabled = !isProcessing,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("pay_res_button_${reservation.reservationId}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Payments,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pay")
                }
            }
        }
    }
}

@Composable
fun ReservationStatusPill(status: ReservationStatus) {
    val (bg, fg) = when (status) {
        ReservationStatus.CHECKED_IN ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ReservationStatus.CONFIRMED ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ReservationStatus.CHECKED_OUT ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        ReservationStatus.CANCELED, ReservationStatus.NO_SHOW ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        ReservationStatus.PENDING, ReservationStatus.UNKNOWN ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = status.displayLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun GuidedBookingAttachmentCard(
    draft: BookingDraft,
    roomTypes: List<RoomTypeInfo>,
    ratePlans: List<RatePlan>,
    isSubmitting: Boolean,
    onSelectRoomType: (RoomTypeInfo) -> Unit,
    onSelectRatePlan: (RatePlan) -> Unit,
    onOpenDetailsEditor: () -> Unit,
    onConfirmCreate: () -> Unit
) {
    val nights = remember(draft.quotedNights, draft.checkInDate, draft.checkOutDate) {
        draft.quotedNights.takeIf { it > 0 }
            ?: PmsDateUtils.calculateNights(draft.checkInDate, draft.checkOutDate)
    }
    val guestFullName = remember(draft.guestFirstName, draft.guestLastName) {
        listOf(draft.guestFirstName, draft.guestLastName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }
    val guestContact = remember(draft.guestEmail, draft.guestPhone) {
        listOf(draft.guestEmail, draft.guestPhone)
            .filter { it.isNotBlank() }
            .joinToString(" • ")
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("guided_booking_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeading(
                    text = if (draft.isDatesComplete || draft.isRoomTypeSelected) {
                        "BOOKING QUOTE"
                    } else {
                        "CONVERSATIONAL BOOKING"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                val (badgeBg, badgeFg, badgeLabel) = when {
                    draft.isReadyToCreate -> Triple(
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.onTertiaryContainer,
                        "Ready to Book"
                    )
                    draft.substitutionNote.isNotBlank() -> Triple(
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer,
                        resolveSubstitutionBadgeLabel(draft)
                    )
                    else -> Triple(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        "Reply in Chat"
                    )
                }
                Surface(
                    color = badgeBg,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            if (draft.substitutionNote.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("booking_substitution_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Room availability note",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = draft.substitutionNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            if (draft.quotedNightlyRate != null || draft.quotedTotalAmount != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("booking_quote_summary")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = draft.roomTypeName.ifBlank { "Selected Room" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            val rateLine = buildString {
                                draft.quotedNightlyRate?.let {
                                    append("${CurrencyFormatter.format(it, draft.quotedCurrency)}/night")
                                }
                                if (nights > 0) {
                                    if (isNotEmpty()) append(" • ")
                                    append(if (nights == 1) "1 night" else "$nights nights")
                                }
                                if (draft.ratePlanName.isNotBlank()) {
                                    if (isNotEmpty()) append(" • ")
                                    append(draft.ratePlanName)
                                }
                            }
                            if (rateLine.isNotBlank()) {
                                Text(
                                    text = rateLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                )
                            }
                        }
                        draft.quotedTotalAmount?.let { total ->
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Est. Total",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                                Text(
                                    text = CurrencyFormatter.format(total, draft.quotedCurrency),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            BookingFieldRow(
                label = "Stay",
                value = if (draft.isDatesComplete) {
                    val guestsText = buildString {
                        append("${draft.adults} ${if (draft.adults == 1) "adult" else "adults"}")
                        if (draft.children > 0) append(", ${draft.children} child")
                        if (draft.bedPreference.isNotBlank()) append(" • ${draft.bedPreference}")
                    }
                    "${draft.checkInDate} → ${draft.checkOutDate} ($guestsText)"
                } else {
                    "Say dates & guests in chat (e.g. tomorrow for 2 nights)"
                },
                complete = draft.isDatesComplete
            )
            BookingFieldRow(
                label = "Room",
                value = draft.roomTypeName.ifBlank { "Auto-matched from availability or tap below" },
                complete = draft.isRoomTypeSelected
            )
            BookingFieldRow(
                label = "Guest",
                value = when {
                    draft.isGuestComplete -> "$guestFullName ($guestContact)"
                    guestFullName.isNotBlank() -> "$guestFullName — reply with email or phone"
                    else -> "Reply in chat with guest name & email or phone"
                },
                complete = draft.isGuestComplete
            )
            if (draft.isRatePlanSelected && draft.quotedNightlyRate == null) {
                BookingFieldRow(
                    label = "Rate Plan",
                    value = draft.ratePlanName,
                    complete = true
                )
            }

            if (roomTypes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalFilterChipRow(
                    items = roomTypes,
                    selected = { draft.roomTypeId == it.roomTypeId },
                    onSelect = onSelectRoomType,
                    labelText = { room ->
                        val priceTag = room.defaultRate?.let {
                            " • ${CurrencyFormatter.format(it, room.currency)}"
                        }.orEmpty()
                        val avail = if (room.roomsAvailable > 0) " (${room.roomsAvailable})" else ""
                        "${room.roomTypeName}$priceTag$avail"
                    },
                    sectionLabel = "Available Rooms",
                    labelSpacing = 4.dp,
                    itemTestTag = { "room_type_chip_${it.roomTypeId}" }
                )
            }

            if (ratePlans.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalFilterChipRow(
                    items = ratePlans,
                    selected = { draft.ratePlanId == it.rateId },
                    onSelect = onSelectRatePlan,
                    labelText = { it.name },
                    sectionLabel = "Rate Plans",
                    labelSpacing = 4.dp,
                    itemTestTag = { "booking_rate_chip_${it.rateId}" }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenDetailsEditor,
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("guided_booking_edit_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Edit")
                }
                Button(
                    onClick = onConfirmCreate,
                    enabled = draft.isReadyToCreate && !isSubmitting,
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 48.dp)
                        .testTag("confirm_create_booking_button")
                ) {
                    Text(if (isSubmitting) "Booking…" else "Confirm & Book")
                }
            }
        }
    }
}

@Composable
internal fun BookingFieldRow(
    label: String,
    value: String,
    complete: Boolean
) {
    val fontScale = LocalDensity.current.fontScale
    if (fontScale >= 1.3f) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (complete) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = if (complete) "$label complete" else "$label pending",
                tint = if (complete) BedDeskTheme.extendedColors.positive else MaterialTheme.colorScheme.outline,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(16.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "$label:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (complete) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (complete) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = if (complete) "$label complete" else "$label pending",
                tint = if (complete) BedDeskTheme.extendedColors.positive else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "$label:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(min = 78.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = if (complete) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun RatePlansListAttachmentCard(
    ratePlans: List<RatePlan>,
    selectedRateId: String?,
    onSelectRatePlan: (RatePlan) -> Unit,
    onEditRatePlan: (RatePlan) -> Unit = {}
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rate_plans_list_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            SectionHeading(
                text = "AVAILABLE RATE PLANS (${ratePlans.size})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (ratePlans.isEmpty()) {
                Text(
                    text = "No rate plans returned by Cloudbeds for this property.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                var expanded by rememberSaveable { mutableStateOf(false) }
                val hasMore = ratePlans.size > INITIAL_ATTACHMENT_VISIBLE_COUNT
                val visibleRatePlans = if (expanded || !hasMore) {
                    ratePlans
                } else {
                    ratePlans.take(INITIAL_ATTACHMENT_VISIBLE_COUNT)
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    visibleRatePlans.forEach { plan ->
                        val isSelected = selectedRateId == plan.rateId
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("rate_plan_card_${plan.rateId}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = plan.name,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        if (plan.publicName.isNotBlank() && plan.publicName != plan.name) {
                                            Text(
                                                text = "Public: ${plan.publicName}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "ID ${plan.rateId}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                if (plan.description.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = plan.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                val detailsText = remember(plan) {
                                    buildList {
                                        if (plan.roomTypeName.isNotBlank()) add("Room: ${plan.roomTypeName}")
                                        plan.baseRate?.let { add("Base: ${CurrencyFormatter.format(it, plan.currency)}") }
                                        if (plan.isDerived) {
                                            add("Derived${if (plan.derivedRule.isNotBlank()) " (${plan.derivedRule})" else ""}")
                                        }
                                        if (plan.mealPlan.isNotBlank()) add("Meal: ${plan.mealPlan}")
                                        if (plan.cancellationPolicy.isNotBlank()) add("Cancel: ${plan.cancellationPolicy}")
                                        plan.minLos?.let { add("Min LOS: ${it}n") }
                                        plan.maxLos?.let { add("Max LOS: ${it}n") }
                                    }.joinToString(" • ")
                                }
                                if (detailsText.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = detailsText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                                ) {
                                    OutlinedButton(
                                        onClick = { onEditRatePlan(plan) },
                                        modifier = Modifier.testTag("edit_rate_plan_button_${plan.rateId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Edit Rate")
                                    }
                                    Button(
                                        onClick = { onSelectRatePlan(plan) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isSelected) {
                                                BedDeskTheme.extendedColors.positive
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            contentColor = if (isSelected) {
                                                BedDeskTheme.extendedColors.onPositive
                                            } else {
                                                MaterialTheme.colorScheme.onPrimary
                                            }
                                        ),
                                        modifier = Modifier.testTag("select_rate_plan_button_${plan.rateId}")
                                    ) {
                                        Icon(
                                            imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.PriceCheck,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isSelected) "Selected" else "Select Rate Plan")
                                    }
                                }
                            }
                        }
                    }
                    if (hasMore) {
                        val remaining = ratePlans.size - INITIAL_ATTACHMENT_VISIBLE_COUNT
                        OutlinedButton(
                            onClick = { expanded = !expanded },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("rate_plans_toggle_expand_button")
                        ) {
                            Text(
                                if (expanded) {
                                    "Show fewer rate plans"
                                } else {
                                    "Show all ${ratePlans.size} rate plans ($remaining more)"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaymentReceiptAttachmentCard(
    receipt: PaymentReceipt,
    onRetryRefreshBalance: ((PaymentReceipt) -> Unit)? = null,
    onShareReceipt: ((String) -> Unit)? = null,
    onCopyReceipt: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    var copied by remember(receipt.transactionId) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2000L)
            copied = false
        }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .politeLiveRegion(mergeDescendants = true)
            .testTag("payment_receipt_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            SectionHeading(
                text = if (!receipt.propertyName.isNullOrBlank()) {
                    "PAYMENT POSTED • ${receipt.propertyName.uppercase(Locale.US)}"
                } else {
                    "PAYMENT POSTED"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                leadingIcon = Icons.Default.AttachMoney,
                leadingIconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                leadingIconSize = 24.dp,
                leadingIconContentDescription = "Payment recorded"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${CurrencyFormatter.format(receipt.amount, receipt.currency)} via ${HospitalityCopyPresenter.paymentMethodLabel(receipt.paymentType)}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            if (!receipt.guestName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Guest: ${receipt.guestName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Text(
                text = "Reservation #${receipt.reservationId} • Txn ${receipt.transactionId}${if (receipt.isDeposit) " • Deposit" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
            )
            when {
                receipt.remainingBalance != null -> {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Remaining Balance: ${CurrencyFormatter.format(receipt.remainingBalance, receipt.currency)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (receipt.remainingBalance > 0.0) {
                            BedDeskTheme.extendedColors.negative
                        } else {
                            BedDeskTheme.extendedColors.positive
                        }
                    )
                }
                receipt.isBalanceRefreshFailed -> {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Remaining Balance: Unverified (refresh failed)",
                        style = MaterialTheme.typography.labelMedium,
                        color = BedDeskTheme.extendedColors.negative
                    )
                }
            }
            val cleanNote = PaymentReceiptFormatter.sanitizeUserText(receipt.note)
            if (cleanNote.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Note: $cleanNote",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val plainText = PaymentReceiptFormatter.formatPlainText(receipt)
                        if (onShareReceipt != null) {
                            onShareReceipt(plainText)
                        } else {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_SUBJECT,
                                    PaymentReceiptFormatter.formatShareSubject(receipt)
                                )
                                putExtra(Intent.EXTRA_TEXT, plainText)
                            }
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(sendIntent, "Share Payment Receipt")
                                )
                            }
                        }
                    },
                    modifier = Modifier.testTag("share_receipt_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share")
                }

                OutlinedButton(
                    onClick = {
                        val plainText = PaymentReceiptFormatter.formatPlainText(receipt)
                        if (onCopyReceipt != null) {
                            onCopyReceipt(plainText)
                        } else {
                            runCatching {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(
                                    ClipData.newPlainText("Payment Receipt", plainText)
                                )
                            }
                            runCatching {
                                Toast.makeText(
                                    context,
                                    "Receipt copied to clipboard",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        copied = true
                    },
                    modifier = Modifier.testTag("copy_receipt_button")
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (copied) "Copied" else "Copy")
                }

                if (receipt.isBalanceRefreshFailed && onRetryRefreshBalance != null) {
                    OutlinedButton(
                        onClick = { onRetryRefreshBalance(receipt) },
                        modifier = Modifier.testTag("retry_refresh_receipt_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry Refresh")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PendingActionConfirmationAttachmentCard(
    action: PendingPmsAction,
    status: PendingActionStatus,
    isProcessing: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val (bg, border, accent, badgeLabel) = when (status) {
        PendingActionStatus.PENDING -> Quad(
            AmberStatusContainer,
            AmberStatus,
            AmberStatus,
            "Awaiting Approval"
        )
        PendingActionStatus.CONFIRMED -> Quad(
            SageEmeraldContainer,
            SageEmerald,
            SageEmerald,
            "Confirmed"
        )
        PendingActionStatus.CANCELED -> Quad(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.outline,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Canceled"
        )
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = bg,
        border = BorderStroke(1.5.dp, border),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pending_action_confirmation_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = "Confirmation required",
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "CONFIRMATION REQUIRED",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, border.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = action.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = action.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (action.details.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        action.details.forEach { (label, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "$label:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(108.dp)
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            if (status == PendingActionStatus.PENDING) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !isProcessing,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pending_action_cancel_button")
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = onConfirm,
                        enabled = !isProcessing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("pending_action_confirm_button")
                    ) {
                        Text(if (isProcessing) "Working…" else "Confirm")
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SimpleInfoAttachmentCard(
    title: String,
    body: String,
    isError: Boolean = false,
    technicalDetails: String? = null,
    isBusy: Boolean = false,
    retryLabel: String = "Retry",
    onRetry: (() -> Unit)? = null,
    onEditDraft: (() -> Unit)? = null,
    onCheckConnection: (() -> Unit)? = null
) {
    val bg: Color = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border: Color = if (isError) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val titleColor: Color = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.primary
    }
    val bodyColor: Color = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val hasActions = onRetry != null || onEditDraft != null || onCheckConnection != null
    val cleanDetails = technicalDetails?.trim().takeIf { !it.isNullOrBlank() }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .fillMaxWidth()
            .statusLiveRegion(isError = isError, mergeDescendants = true)
            .testTag(if (isError) "error_info_card" else "info_card")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                if (isError) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Error notice",
                        tint = titleColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                SelectionContainer {
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        SectionHeading(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = titleColor
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = bodyColor
                        )
                    }
                }
            }

            if (cleanDetails != null) {
                Spacer(modifier = Modifier.height(8.dp))
                TechnicalDetailsDisclosure(
                    details = cleanDetails,
                    contentColor = if (isError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            if (hasActions) {
                val actionBorderColor = if (isError) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.outline
                }
                val actionColors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = if (isError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onRetry != null) {
                        OutlinedButton(
                            onClick = onRetry,
                            enabled = !isBusy,
                            border = BorderStroke(1.dp, actionBorderColor),
                            colors = actionColors,
                            modifier = Modifier.testTag("error_card_retry_button")
                        ) {
                            Text(retryLabel)
                        }
                    }
                    if (onEditDraft != null) {
                        OutlinedButton(
                            onClick = onEditDraft,
                            enabled = !isBusy,
                            border = BorderStroke(1.dp, actionBorderColor),
                            colors = actionColors,
                            modifier = Modifier.testTag("error_card_edit_draft_button")
                        ) {
                            Text("Edit Draft")
                        }
                    }
                    if (onCheckConnection != null) {
                        OutlinedButton(
                            onClick = onCheckConnection,
                            border = BorderStroke(1.dp, actionBorderColor),
                            colors = actionColors,
                            modifier = Modifier.testTag("error_card_connection_button")
                        ) {
                            Text("Check Connection")
                        }
                    }
                }
            }
        }
    }
}

/** Keeps the raw reason behind a toggle so error text can stay in plain language. */
@Composable
internal fun TechnicalDetailsDisclosure(
    details: String,
    contentColor: Color,
    testTagPrefix: String = ""
) {
    var expanded by rememberSaveable(details) { mutableStateOf(false) }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp, horizontal = 2.dp)
                .testTag("${testTagPrefix}technical_details_toggle")
        ) {
            Text(
                text = if (expanded) "Hide technical details" else "Show technical details",
                style = MaterialTheme.typography.labelMedium,
                color = contentColor
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .testTag("${testTagPrefix}technical_details_content")
            ) {
                SelectionContainer {
                    Text(
                        text = details,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

private val substitutionBedCountRegex = Regex(
    """only\s+(\d+)-bed""",
    RegexOption.IGNORE_CASE
)

internal fun resolveSubstitutionBadgeLabel(draft: BookingDraft): String {
    val note = draft.substitutionNote.trim()
    if (note.isBlank()) return ""

    if (note.contains("choose an available room", ignoreCase = true)) {
        return "Select Alternate"
    }

    val bedMatch = substitutionBedCountRegex.find(note)
    if (bedMatch != null) {
        val bedCount = bedMatch.groupValues[1]
        return "$bedCount-Bed Substitution"
    }

    if (draft.roomTypeName.isNotBlank() && draft.bedPreference.isNotBlank()) {
        val targetBeds = BookingRoomMatcher.inferBedCount(draft.roomTypeName)
        val requestedBeds = BookingRoomMatcher.parseRequestedBedCount(draft.bedPreference)
        if (targetBeds != null && requestedBeds != null && targetBeds != requestedBeds) {
            return "$targetBeds-Bed Substitution"
        }
    }

    return "Room Substitution"
}
