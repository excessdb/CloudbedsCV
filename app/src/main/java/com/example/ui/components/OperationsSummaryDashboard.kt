package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.ui.theme.SageEmerald
import java.util.Locale

enum class DashboardKpiQueue {
    IN_HOUSE,
    ARRIVALS,
    DEPARTURES
}

private const val DASHBOARD_PREVIEW_LIMIT = 4
private const val DASHBOARD_SCROLL_BOUND_THRESHOLD = 8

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
    onCheckOut: (ReservationSummary) -> Unit = {},
    onInspectReservation: (ReservationSummary) -> Unit,
    onOpenConnectionSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("operations_summary_dashboard")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DAILY OPERATIONS SUMMARY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    val subtitle = when {
                        summary != null ->
                            "${summary.dateLabel} • ${String.format(Locale.US, "%.0f%%", summary.occupancyPercent)} Occupied • ${summary.arrivalsCount} Arrivals"
                        !apiKeyConfigured -> "Connect Cloudbeds API key in Secrets panel"
                        isLoading -> "Loading Cloudbeds property metrics…"
                        errorMessage != null -> errorMessage
                        else -> "Tap refresh to sync today's occupancy"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (errorMessage != null && summary == null) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isLoading,
                        modifier = Modifier.testTag("dashboard_refresh_button")
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh daily dashboard"
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.testTag("dashboard_expand_toggle")
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (expanded) "Collapse summary dashboard" else "Expand summary dashboard"
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    when {
                        !apiKeyConfigured -> {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onOpenConnectionSheet)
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
                                onInspectReservation = onInspectReservation
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DashboardContent(
    summary: DailyDashboardSummary,
    onCheckIn: (ReservationSummary) -> Unit,
    onCheckOut: (ReservationSummary) -> Unit = {},
    onInspectReservation: (ReservationSummary) -> Unit
) {
    var selectedQueue by rememberSaveable { mutableStateOf(DashboardKpiQueue.ARRIVALS) }
    var isQueueExpanded by rememberSaveable { mutableStateOf(false) }

    val selectQueue: (DashboardKpiQueue) -> Unit = { queue ->
        if (selectedQueue != queue) {
            selectedQueue = queue
            isQueueExpanded = false
        }
    }

    val activeReservations: List<ReservationSummary>
    val activeKpiCount: Int
    val sectionTitle: String
    val emptyMessage: String
    when (selectedQueue) {
        DashboardKpiQueue.IN_HOUSE -> {
            activeReservations = summary.inHouseReservations
            activeKpiCount = summary.inHouseCount
            sectionTitle = "IN-HOUSE GUESTS (${activeReservations.size})"
            emptyMessage = "No guests are currently checked in (${summary.dateLabel})."
        }
        DashboardKpiQueue.ARRIVALS -> {
            activeReservations = summary.upcomingCheckIns
            activeKpiCount = summary.arrivalsCount
            sectionTitle = "UPCOMING CHECK-INS TODAY (${activeReservations.size})"
            emptyMessage = "No upcoming check-ins scheduled for today (${summary.dateLabel})."
        }
        DashboardKpiQueue.DEPARTURES -> {
            activeReservations = summary.departuresToday
            activeKpiCount = summary.departuresCount
            sectionTitle = "DEPARTURES TODAY (${activeReservations.size})"
            emptyMessage = "No departures scheduled for today (${summary.dateLabel})."
        }
    }

    val hasMoreThanPreview = activeReservations.size > DASHBOARD_PREVIEW_LIMIT
    val visibleReservations = if (isQueueExpanded) {
        activeReservations
    } else {
        activeReservations.take(DASHBOARD_PREVIEW_LIMIT)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Occupancy visualization + interactive KPI row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OccupancyRingGauge(
                occupancyPercent = summary.occupancyPercent,
                occupiedRooms = summary.occupiedRooms,
                totalRooms = summary.totalRooms,
                modifier = Modifier.size(92.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DashboardKpiTile(
                        label = "In-House",
                        value = summary.inHouseCount.toString(),
                        icon = Icons.Default.Hotel,
                        selected = selectedQueue == DashboardKpiQueue.IN_HOUSE,
                        onClick = { selectQueue(DashboardKpiQueue.IN_HOUSE) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_kpi_in_house")
                    )
                    DashboardKpiTile(
                        label = "Arrivals",
                        value = summary.arrivalsCount.toString(),
                        icon = Icons.AutoMirrored.Filled.Login,
                        selected = selectedQueue == DashboardKpiQueue.ARRIVALS,
                        onClick = { selectQueue(DashboardKpiQueue.ARRIVALS) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_kpi_arrivals")
                    )
                    DashboardKpiTile(
                        label = "Departures",
                        value = summary.departuresCount.toString(),
                        icon = Icons.AutoMirrored.Filled.Logout,
                        selected = selectedQueue == DashboardKpiQueue.DEPARTURES,
                        onClick = { selectQueue(DashboardKpiQueue.DEPARTURES) },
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

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        // Active KPI queue header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = sectionTitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = summary.dateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (activeReservations.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_queue_empty_state")
            ) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            val listModifier = if (isQueueExpanded && activeReservations.size > DASHBOARD_SCROLL_BOUND_THRESHOLD) {
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxWidth()
            }

            Column(
                modifier = listModifier,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                visibleReservations.forEach { res ->
                    DashboardReservationRow(
                        reservation = res,
                        queue = selectedQueue,
                        onCheckIn = { onCheckIn(res) },
                        onCheckOut = { onCheckOut(res) },
                        onInspect = { onInspectReservation(res) }
                    )
                }
            }

            if (activeKpiCount > activeReservations.size) {
                Text(
                    text = "Showing ${activeReservations.size} of $activeKpiCount reservations (page limit 50).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("dashboard_queue_overflow_notice")
                )
            }

            if (hasMoreThanPreview) {
                OutlinedButton(
                    onClick = { isQueueExpanded = !isQueueExpanded },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_queue_toggle_button")
                ) {
                    Text(
                        text = if (isQueueExpanded) {
                            "Show Less"
                        } else {
                            "View All (${activeReservations.size})"
                        }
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
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val progressColor = when {
        occupancyPercent >= 85f -> SageEmerald
        occupancyPercent >= 50f -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    Box(
        modifier = modifier.testTag("occupancy_ring_gauge"),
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }
    val borderWidth = if (selected) 1.5.dp else 1.dp

    Surface(
        selected = selected,
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = BorderStroke(borderWidth, borderColor),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DashboardReservationRow(
    reservation: ReservationSummary,
    queue: DashboardKpiQueue,
    onCheckIn: () -> Unit,
    onCheckOut: () -> Unit,
    onInspect: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspect)
            .testTag("dashboard_checkin_row_${reservation.reservationId}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = reservation.guestName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "#${reservation.reservationId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = listOfNotNull(
                        reservation.roomTypeName.takeIf { it.isNotBlank() },
                        "${reservation.checkInDate} → ${reservation.checkOutDate}"
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            when {
                queue == DashboardKpiQueue.ARRIVALS &&
                    (reservation.status == ReservationStatus.CONFIRMED ||
                        reservation.status == ReservationStatus.PENDING) -> {
                    Button(
                        onClick = onCheckIn,
                        colors = ButtonDefaults.buttonColors(containerColor = SageEmerald),
                        modifier = Modifier.testTag("dashboard_checkin_btn_${reservation.reservationId}")
                    ) {
                        Text("Check In")
                    }
                }
                (queue == DashboardKpiQueue.IN_HOUSE || queue == DashboardKpiQueue.DEPARTURES) &&
                    reservation.status == ReservationStatus.CHECKED_IN -> {
                    Button(
                        onClick = onCheckOut,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("dashboard_checkout_btn_${reservation.reservationId}")
                    ) {
                        Text("Check Out")
                    }
                }
                else -> {
                    ReservationStatusPill(status = reservation.status)
                }
            }
        }
    }
}
