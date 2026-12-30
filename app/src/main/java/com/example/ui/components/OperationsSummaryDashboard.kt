package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CurrencyFormatter
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.ui.state.LocalRecompositionTracker
import com.example.ui.theme.BedDeskTheme
import java.util.Locale
import kotlin.math.roundToInt

private const val PREVIEW_QUEUE_LIMIT = 4

enum class DashboardQueueTab {
    IN_HOUSE,
    ARRIVALS,
    DEPARTURES
}

@Composable
fun OperationsSummaryDashboard(
    summary: DailyDashboardSummary?,
    apiKeyConfigured: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRefresh: () -> Unit,
    onCheckIn: (ReservationSummary) -> Unit,
    onInspectReservation: (ReservationSummary) -> Unit,
    onOpenConnectionSheet: () -> Unit,
    modifier: Modifier = Modifier,
    onCheckOut: (ReservationSummary) -> Unit = {},
    onPay: (ReservationSummary) -> Unit = {}
) {
    LocalRecompositionTracker.current?.let { track ->
        SideEffect { track("OperationsSummaryDashboard") }
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("operations_summary_dashboard")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            val subtitle = when {
                summary != null ->
                    "${summary.dateLabel} • ${String.format(Locale.US, "%.0f%%", summary.occupancyPercent)} Occupied • ${summary.arrivalsCount} Arrivals"
                !apiKeyConfigured -> "Connect Cloudbeds API key in Secrets panel"
                isLoading -> "Loading Cloudbeds property metrics…"
                errorMessage != null -> errorMessage
                else -> "Tap refresh to sync today's occupancy"
            }
            ExpandableSectionHeader(
                title = "DAILY OPERATIONS SUMMARY",
                subtitle = subtitle,
                subtitleMaxLines = Int.MAX_VALUE,
                subtitleModifier = Modifier
                    .politeLiveRegion(mergeDescendants = true)
                    .testTag("dashboard_status_subtitle"),
                expanded = expanded,
                onToggleExpand = onToggleExpand,
                expandActionLabel = "Expand summary dashboard",
                collapseActionLabel = "Collapse summary dashboard",
                toggleModifier = Modifier.testTag("dashboard_expand_toggle"),
                trailingActions = {
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isLoading,
                        modifier = Modifier
                            .testTag("dashboard_refresh_button")
                            .loadingActionSemantics(
                                actionLabel = "Refresh daily dashboard",
                                isLoading = isLoading,
                                loadingStateDescription = "Refreshing daily dashboard"
                            )
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null
                            )
                        }
                    }
                }
            )

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    when {
                        !apiKeyConfigured -> {
                            AccessibleActionSurface(
                                actionLabel = "Open connection status",
                                onClick = onOpenConnectionSheet,
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Add CLOUDBEDS_API_KEY in the AI Studio Secrets panel and rebuild to display live occupancy rates and today's upcoming check-ins.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        errorMessage != null && summary == null -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SimpleInfoAttachmentCard(
                                    title = "Dashboard Sync Error",
                                    body = errorMessage,
                                    isError = true
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onRefresh,
                                        enabled = !isLoading,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("dashboard_error_retry_button")
                                    ) {
                                        Text("Retry Sync")
                                    }
                                    OutlinedButton(
                                        onClick = onOpenConnectionSheet,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("dashboard_error_connection_button")
                                    ) {
                                        Text("Check Connection")
                                    }
                                }
                            }
                        }

                        summary != null -> {
                            DashboardContent(
                                summary = summary,
                                onCheckIn = onCheckIn,
                                onCheckOut = onCheckOut,
                                onPay = onPay,
                                onInspectReservation = onInspectReservation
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
fun DashboardContent(
    summary: DailyDashboardSummary,
    onCheckIn: (ReservationSummary) -> Unit,
    onInspectReservation: (ReservationSummary) -> Unit,
    onCheckOut: (ReservationSummary) -> Unit = {},
    onPay: (ReservationSummary) -> Unit = {}
) {
    var selectedTab by rememberSaveable { mutableStateOf(DashboardQueueTab.ARRIVALS) }
    var showAll by rememberSaveable(selectedTab) { mutableStateOf(false) }

    val activeReservations = when (selectedTab) {
        DashboardQueueTab.ARRIVALS -> summary.upcomingCheckIns
        DashboardQueueTab.DEPARTURES -> summary.departures
        DashboardQueueTab.IN_HOUSE -> summary.inHouseGuests
    }
    val sectionTitle = when (selectedTab) {
        DashboardQueueTab.ARRIVALS -> "ARRIVALS TODAY (${activeReservations.size})"
        DashboardQueueTab.DEPARTURES -> "DEPARTURES TODAY (${activeReservations.size})"
        DashboardQueueTab.IN_HOUSE -> "IN-HOUSE GUESTS (${activeReservations.size})"
    }
    val emptyStateMessage = when (selectedTab) {
        DashboardQueueTab.ARRIVALS -> "No arrivals scheduled for today (${summary.dateLabel})."
        DashboardQueueTab.DEPARTURES -> "No departures scheduled for today (${summary.dateLabel})."
        DashboardQueueTab.IN_HOUSE -> "No in-house guests currently checked in (${summary.dateLabel})."
    }
    val remainingCount = (activeReservations.size - PREVIEW_QUEUE_LIMIT).coerceAtLeast(0)
    val visibleReservations = if (showAll) activeReservations else activeReservations.take(PREVIEW_QUEUE_LIMIT)
    val fontScale = LocalDensity.current.fontScale

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Occupancy visualization + interactive KPI row
        if (fontScale >= 1.3f) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OccupancyRingGauge(
                    occupancyPercent = summary.occupancyPercent,
                    occupiedRooms = summary.occupiedRooms,
                    totalRooms = summary.totalRooms,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DashboardKpiTile(
                        label = "In-House",
                        value = summary.inHouseCount.toString(),
                        icon = Icons.Default.Hotel,
                        selected = selectedTab == DashboardQueueTab.IN_HOUSE,
                        onClick = { selectedTab = DashboardQueueTab.IN_HOUSE },
                        modifier = Modifier
                            .widthIn(min = 100.dp)
                            .testTag("dashboard_kpi_in_house")
                    )
                    DashboardKpiTile(
                        label = "Arrivals",
                        value = summary.arrivalsCount.toString(),
                        icon = Icons.AutoMirrored.Filled.Login,
                        selected = selectedTab == DashboardQueueTab.ARRIVALS,
                        onClick = { selectedTab = DashboardQueueTab.ARRIVALS },
                        modifier = Modifier
                            .widthIn(min = 100.dp)
                            .testTag("dashboard_kpi_arrivals")
                    )
                    DashboardKpiTile(
                        label = "Departures",
                        value = summary.departuresCount.toString(),
                        icon = Icons.AutoMirrored.Filled.Logout,
                        selected = selectedTab == DashboardQueueTab.DEPARTURES,
                        onClick = { selectedTab = DashboardQueueTab.DEPARTURES },
                        modifier = Modifier
                            .widthIn(min = 100.dp)
                            .testTag("dashboard_kpi_departures")
                    )
                }

                Text(
                    text = "${summary.occupiedRooms} occupied • ${summary.availableRooms} available of ${summary.totalRooms} rooms",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OccupancyRingGauge(
                    occupancyPercent = summary.occupancyPercent,
                    occupiedRooms = summary.occupiedRooms,
                    totalRooms = summary.totalRooms,
                    baseDiameter = 84.dp
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DashboardKpiTile(
                            label = "In-House",
                            value = summary.inHouseCount.toString(),
                            icon = Icons.Default.Hotel,
                            selected = selectedTab == DashboardQueueTab.IN_HOUSE,
                            onClick = { selectedTab = DashboardQueueTab.IN_HOUSE },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_kpi_in_house")
                        )
                        DashboardKpiTile(
                            label = "Arrivals",
                            value = summary.arrivalsCount.toString(),
                            icon = Icons.AutoMirrored.Filled.Login,
                            selected = selectedTab == DashboardQueueTab.ARRIVALS,
                            onClick = { selectedTab = DashboardQueueTab.ARRIVALS },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_kpi_arrivals")
                        )
                        DashboardKpiTile(
                            label = "Departures",
                            value = summary.departuresCount.toString(),
                            icon = Icons.AutoMirrored.Filled.Logout,
                            selected = selectedTab == DashboardQueueTab.DEPARTURES,
                            onClick = { selectedTab = DashboardQueueTab.DEPARTURES },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_kpi_departures")
                        )
                    }

                    Text(
                        text = "${summary.occupiedRooms} occupied • ${summary.availableRooms} available of ${summary.totalRooms} rooms",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

        // Active queue header + View All / Show Less toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeading(
                text = sectionTitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.testTag("dashboard_queue_heading")
            )
            if (activeReservations.size > PREVIEW_QUEUE_LIMIT) {
                TextButton(
                    onClick = { showAll = !showAll },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 1.dp, minHeight = 30.dp)
                        .testTag("dashboard_view_all_toggle")
                ) {
                    Text(
                        text = if (showAll) "Show Less" else "View All ($remainingCount more)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Text(
                    text = summary.dateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (activeReservations.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = emptyStateMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(12.dp)
                        .testTag("dashboard_queue_empty_state")
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleReservations.forEach { res ->
                    DashboardReservationRow(
                        reservation = res,
                        tab = selectedTab,
                        onCheckIn = { onCheckIn(res) },
                        onCheckOut = { onCheckOut(res) },
                        onPay = { onPay(res) },
                        onInspect = { onInspectReservation(res) }
                    )
                }
            }
        }
    }
}

@Composable
private fun OccupancyRingGauge(
    occupancyPercent: Float,
    occupiedRooms: Int,
    totalRooms: Int,
    modifier: Modifier = Modifier,
    baseDiameter: Dp = 92.dp
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val desiredDiameter = baseDiameter * fontScale
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val progressColor = when {
        occupancyPercent >= 85f -> BedDeskTheme.extendedColors.positive
        occupancyPercent >= 50f -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    val clampedPercent = if (occupancyPercent.isNaN()) 0f else occupancyPercent.coerceIn(0f, 100f)
    val progressCurrent = if (totalRooms > 0) clampedPercent else 0f
    val gaugeDescription = if (totalRooms > 0) {
        stringResource(
            R.string.cd_occupancy_gauge,
            clampedPercent.roundToInt(),
            occupiedRooms.coerceAtLeast(0),
            totalRooms
        )
    } else {
        stringResource(R.string.cd_occupancy_gauge_empty)
    }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val clampedDiameter = if (maxWidth != Dp.Infinity) {
            minOf(desiredDiameter, maxWidth)
        } else {
            desiredDiameter
        }

        Box(
            modifier = Modifier
                .size(clampedDiameter)
                .semantics(mergeDescendants = true) {
                    contentDescription = gaugeDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = progressCurrent,
                        range = 0f..100f
                    )
                }
                .testTag("occupancy_ring_gauge"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 9.dp.toPx()
                val diameter = size.minDimension - strokePx
                val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                val arcSize = Size(diameter, diameter)

                drawArc(
                    color = trackColor,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                val sweep = (occupancyPercent.coerceIn(0f, 100f) / 100f) * 270f
                drawArc(
                    color = progressColor,
                    startAngle = 135f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%.0f%%", occupancyPercent),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$occupiedRooms/$totalRooms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DashboardKpiTile(
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderStroke = if (selected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    val iconTint = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondary
    }
    val valueColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val labelColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = borderStroke,
        modifier = modifier.selectable(
            selected = selected,
            role = Role.Tab,
            onClick = onClick
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = valueColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = labelColor
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardReservationRow(
    reservation: ReservationSummary,
    tab: DashboardQueueTab,
    onCheckIn: () -> Unit,
    onCheckOut: () -> Unit,
    onPay: () -> Unit,
    onInspect: () -> Unit
) {
    val rowTag = when (tab) {
        DashboardQueueTab.ARRIVALS -> "dashboard_checkin_row_${reservation.reservationId}"
        DashboardQueueTab.DEPARTURES -> "dashboard_departure_row_${reservation.reservationId}"
        DashboardQueueTab.IN_HOUSE -> "dashboard_inhouse_row_${reservation.reservationId}"
    }
    val formattedRoomName = reservation.roomName.trim().takeIf { it.isNotBlank() }?.let { name ->
        if (name.startsWith("Room", ignoreCase = true)) name else "Room $name"
    }
    val stayDates = if (reservation.checkInDate.isNotBlank() || reservation.checkOutDate.isNotBlank()) {
        "${reservation.checkInDate} → ${reservation.checkOutDate}"
    } else {
        null
    }
    val subtitleText = listOfNotNull(
        reservation.roomTypeName.takeIf { it.isNotBlank() },
        formattedRoomName,
        stayDates
    ).joinToString(" • ")

    val hasBalanceDue = reservation.balanceDue > 0.0

    AccessibleActionSurface(
        actionLabel = "Inspect reservation for ${reservation.guestName}",
        onClick = onInspect,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(rowTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = reservation.guestName,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text(
                            text = "#${reservation.reservationId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (subtitleText.isNotBlank()) {
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = if (hasBalanceDue) {
                        BedDeskTheme.extendedColors.negativeContainer
                    } else {
                        BedDeskTheme.extendedColors.positiveContainer
                    },
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (hasBalanceDue) {
                            "${CurrencyFormatter.format(reservation.balanceDue, reservation.currency)} due"
                        } else {
                            "Paid"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasBalanceDue) {
                            BedDeskTheme.extendedColors.onNegativeContainer
                        } else {
                            BedDeskTheme.extendedColors.onPositiveContainer
                        },
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .testTag("dashboard_balance_badge_${reservation.reservationId}")
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasBalanceDue) {
                    OutlinedButton(
                        onClick = onPay,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 1.dp, minHeight = 34.dp)
                            .testTag("dashboard_pay_btn_${reservation.reservationId}")
                    ) {
                        Text(
                            text = "Pay",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                when {
                    tab == DashboardQueueTab.ARRIVALS &&
                        (reservation.status == ReservationStatus.CONFIRMED ||
                            reservation.status == ReservationStatus.PENDING) -> {
                        Button(
                            onClick = onCheckIn,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BedDeskTheme.extendedColors.positive,
                                contentColor = BedDeskTheme.extendedColors.onPositive
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 1.dp, minHeight = 34.dp)
                                .testTag("dashboard_checkin_btn_${reservation.reservationId}")
                        ) {
                            Text(
                                text = "Check In",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    (tab == DashboardQueueTab.DEPARTURES || tab == DashboardQueueTab.IN_HOUSE) &&
                        reservation.status == ReservationStatus.CHECKED_IN -> {
                        Button(
                            onClick = onCheckOut,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 1.dp, minHeight = 34.dp)
                                .testTag("dashboard_checkout_btn_${reservation.reservationId}")
                        ) {
                            Text(
                                text = "Check Out",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    else -> {
                        ReservationStatusPill(status = reservation.status)
                    }
                }
            }
        }
    }
}
