package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.ui.theme.BedDeskTheme
import java.util.Locale
import kotlin.math.roundToInt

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
    isProcessing: Boolean = false,
    pendingReservationIds: Set<String> = emptySet()
) {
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
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .politeLiveRegion(mergeDescendants = true)
                            .testTag("dashboard_status_subtitle")
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isLoading && !isProcessing,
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
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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

                        isLoading && summary == null && errorMessage == null -> {
                            DashboardLoadingSkeleton()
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
                                        enabled = !isLoading && !isProcessing,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("dashboard_error_retry_button")
                                    ) {
                                        Text("Retry Sync")
                                    }
                                    OutlinedButton(
                                        onClick = onOpenConnectionSheet,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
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
                                onInspectReservation = onInspectReservation,
                                isProcessing = isProcessing,
                                pendingReservationIds = pendingReservationIds
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardLoadingSkeleton() {
    val infiniteTransition = rememberInfiniteTransition(label = "dashboard_skeleton_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_alpha"
    )
    val placeholderColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_loading_skeleton")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .graphicsLayer { alpha = pulseAlpha },
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top row matching OccupancyRingGauge + 3 KPI tiles + caption
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(
                    modifier = Modifier
                        .size(92.dp)
                        .testTag("dashboard_skeleton_ring")
                ) {
                    val strokePx = 9.dp.toPx()
                    val diameter = size.minDimension - strokePx
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    drawArc(
                        color = placeholderColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(diameter, diameter),
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        repeat(3) { index ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(68.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .background(placeholderColor)
                                    .testTag("dashboard_skeleton_kpi_$index")
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(placeholderColor)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            // Two arrival row placeholders reserving explicit height
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { index ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(placeholderColor)
                            .testTag("dashboard_skeleton_arrival_$index")
                    )
                }
            }
        }
    }
}

@Composable
fun DashboardContent(
    summary: DailyDashboardSummary,
    onCheckIn: (ReservationSummary) -> Unit,
    onInspectReservation: (ReservationSummary) -> Unit,
    isProcessing: Boolean = false,
    pendingReservationIds: Set<String> = emptySet()
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Occupancy visualization + KPI row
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
                        modifier = Modifier.weight(1f)
                    )
                    DashboardKpiTile(
                        label = "Arrivals",
                        value = summary.arrivalsCount.toString(),
                        icon = Icons.AutoMirrored.Filled.Login,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardKpiTile(
                        label = "Departures",
                        value = summary.departuresCount.toString(),
                        icon = Icons.AutoMirrored.Filled.Logout,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = "${summary.occupiedRooms} occupied • ${summary.availableRooms} available of ${summary.totalRooms} rooms",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

        // Upcoming Check-ins for today
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "UPCOMING CHECK-INS TODAY (${summary.upcomingCheckIns.size})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = summary.dateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (summary.upcomingCheckIns.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No upcoming check-ins scheduled for today (${summary.dateLabel}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summary.upcomingCheckIns.take(4).forEach { res ->
                    UpcomingCheckInRow(
                        reservation = res,
                        isProcessing = isProcessing,
                        isPending = res.reservationId in pendingReservationIds,
                        onCheckIn = { onCheckIn(res) },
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
    modifier: Modifier = Modifier
) {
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

    Box(
        modifier = modifier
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
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UpcomingCheckInRow(
    reservation: ReservationSummary,
    isProcessing: Boolean = false,
    isPending: Boolean = false,
    onCheckIn: () -> Unit,
    onInspect: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isProcessing, onClick = onInspect)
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

            if (reservation.status == ReservationStatus.CONFIRMED ||
                reservation.status == ReservationStatus.PENDING
            ) {
                Button(
                    onClick = onCheckIn,
                    enabled = !isProcessing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BedDeskTheme.extendedColors.positive,
                        contentColor = BedDeskTheme.extendedColors.onPositive,
                        disabledContainerColor = if (isPending) {
                            BedDeskTheme.extendedColors.positive.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        },
                        disabledContentColor = if (isPending) {
                            BedDeskTheme.extendedColors.onPositive
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dashboard_checkin_btn_${reservation.reservationId}")
                ) {
                    if (isPending) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(16.dp)
                                .testTag("dashboard_checkin_progress_${reservation.reservationId}"),
                            strokeWidth = 2.dp,
                            color = BedDeskTheme.extendedColors.onPositive
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Checking in…")
                    } else {
                        Text("Check In")
                    }
                }
            } else {
                ReservationStatusPill(status = reservation.status)
            }
        }
    }
}
