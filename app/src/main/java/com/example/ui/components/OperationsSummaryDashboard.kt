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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CurrencyFormatter
import com.example.data.model.DailyDashboardSummary
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.ui.presenter.HospitalityCopyPresenter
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
    onPay: (ReservationSummary) -> Unit = {},
    isProcessing: Boolean = false,
    pendingReservationIds: Set<String> = emptySet(),
    pendingStatusChange: ReservationStatus? = null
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
                !apiKeyConfigured -> "Connect your Cloudbeds property to view live metrics"
                isLoading -> "Refreshing today's property summary…"
                errorMessage != null -> "Could not refresh today's summary"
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
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Connect your Cloudbeds property to display live occupancy rates, arrivals, and today's upcoming check-ins.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = onOpenConnectionSheet,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier.testTag("dashboard_connect_property_button")
                                    ) {
                                        Text("Connect Property")
                                    }
                                }
                            }
                        }

                        isLoading && summary == null && errorMessage == null -> {
                            DashboardLoadingSkeleton()
                        }

                        errorMessage != null && summary == null -> {
                            val presentedError = HospitalityCopyPresenter.presentDashboardError(errorMessage)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SimpleInfoAttachmentCard(
                                    title = presentedError.title,
                                    body = presentedError.guidance,
                                    isError = true,
                                    technicalDetails = presentedError.technicalDetails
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
                                onCheckOut = onCheckOut,
                                onPay = onPay,
                                onInspectReservation = onInspectReservation,
                                isProcessing = isProcessing,
                                pendingReservationIds = pendingReservationIds,
                                pendingStatusChange = pendingStatusChange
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(
                    modifier = Modifier
                        .size(84.dp)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardContent(
    summary: DailyDashboardSummary,
    onCheckIn: (ReservationSummary) -> Unit,
    onInspectReservation: (ReservationSummary) -> Unit,
    onCheckOut: (ReservationSummary) -> Unit = {},
    onPay: (ReservationSummary) -> Unit = {},
    isProcessing: Boolean = false,
    pendingReservationIds: Set<String> = emptySet(),
    pendingStatusChange: ReservationStatus? = null
) {
    val fontScale = LocalDensity.current.fontScale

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
    val visibleReservations =
        if (showAll) activeReservations else activeReservations.take(PREVIEW_QUEUE_LIMIT)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Occupancy visualization + KPI row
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
                    DashboardKpiTiles(
                        summary = summary,
                        selectedTab = selectedTab,
                        onSelect = { selectedTab = it },
                        tileModifier = Modifier.widthIn(min = 100.dp)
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
                        DashboardKpiTiles(
                            summary = summary,
                            selectedTab = selectedTab,
                            onSelect = { selectedTab = it },
                            tileModifier = Modifier.weight(1f)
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
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SectionHeading(
                text = sectionTitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .testTag("dashboard_queue_heading")
            )
            if (activeReservations.size > PREVIEW_QUEUE_LIMIT) {
                TextButton(
                    onClick = { showAll = !showAll },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically)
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
                        isProcessing = isProcessing,
                        isPending = res.reservationId in pendingReservationIds,
                        pendingStatusChange = pendingStatusChange,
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
private fun DashboardKpiTiles(
    summary: DailyDashboardSummary,
    selectedTab: DashboardQueueTab,
    onSelect: (DashboardQueueTab) -> Unit,
    tileModifier: Modifier
) {
    DashboardKpiTile(
        label = "In-House",
        value = summary.inHouseCount.toString(),
        icon = Icons.Default.Hotel,
        selected = selectedTab == DashboardQueueTab.IN_HOUSE,
        onClick = { onSelect(DashboardQueueTab.IN_HOUSE) },
        modifier = tileModifier.testTag("dashboard_kpi_in_house")
    )
    DashboardKpiTile(
        label = "Arrivals",
        value = summary.arrivalsCount.toString(),
        icon = Icons.AutoMirrored.Filled.Login,
        selected = selectedTab == DashboardQueueTab.ARRIVALS,
        onClick = { onSelect(DashboardQueueTab.ARRIVALS) },
        modifier = tileModifier.testTag("dashboard_kpi_arrivals")
    )
    DashboardKpiTile(
        label = "Departures",
        value = summary.departuresCount.toString(),
        icon = Icons.AutoMirrored.Filled.Logout,
        selected = selectedTab == DashboardQueueTab.DEPARTURES,
        onClick = { onSelect(DashboardQueueTab.DEPARTURES) },
        modifier = tileModifier.testTag("dashboard_kpi_departures")
    )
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
    val accent = MaterialTheme.colorScheme.primary
    val shape = MaterialTheme.shapes.small

    Surface(
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (selected) {
            BorderStroke(2.dp, accent)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        modifier = modifier
            .clip(shape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .minimumInteractiveComponentSize()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            // Decorative: the label below already names the tile for screen readers
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                // Never break "Departures" mid-word in the narrow three-tile row
                softWrap = false,
                overflow = TextOverflow.Visible
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardReservationRow(
    reservation: ReservationSummary,
    tab: DashboardQueueTab,
    isProcessing: Boolean = false,
    isPending: Boolean = false,
    pendingStatusChange: ReservationStatus? = null,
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
    // At large text sizes the actions move below the details so neither side gets squeezed
    val stackActions = LocalDensity.current.fontScale >= 1.3f

    AccessibleActionSurface(
        actionLabel = "Inspect reservation for ${reservation.guestName}",
        onClick = onInspect,
        enabled = !isProcessing,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(rowTag)
    ) {
        val rowModifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
        if (stackActions) {
            Column(
                modifier = rowModifier,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DashboardReservationDetails(reservation, subtitleText)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DashboardReservationActions(
                        reservation, tab, isProcessing, isPending, pendingStatusChange,
                        onCheckIn, onCheckOut, onPay
                    )
                }
            }
        } else {
            Row(
                modifier = rowModifier,
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DashboardReservationDetails(reservation, subtitleText, Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DashboardReservationActions(
                        reservation, tab, isProcessing, isPending, pendingStatusChange,
                        onCheckIn, onCheckOut, onPay
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardReservationDetails(
    reservation: ReservationSummary,
    subtitleText: String,
    modifier: Modifier = Modifier
) {
    val hasBalanceDue = reservation.balanceDue > 0.0

    Column(
        modifier = modifier,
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
}

@Composable
private fun DashboardReservationActions(
    reservation: ReservationSummary,
    tab: DashboardQueueTab,
    isProcessing: Boolean,
    isPending: Boolean,
    pendingStatusChange: ReservationStatus?,
    onCheckIn: () -> Unit,
    onCheckOut: () -> Unit,
    onPay: () -> Unit
) {
    val buttonModifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 34.dp)
    val checkingIn = isPending && pendingStatusChange == ReservationStatus.CHECKED_IN
    val checkingOut = isPending && pendingStatusChange == ReservationStatus.CHECKED_OUT
    // Payments and edits have no button of their own here, so their progress shows on Pay
    val updating = isPending && pendingStatusChange == null
    val disabledContainer = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val disabledContent = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)

    if (reservation.balanceDue > 0.0) {
        OutlinedButton(
            onClick = onPay,
            enabled = !isProcessing,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = buttonModifier.testTag("dashboard_pay_btn_${reservation.reservationId}")
        ) {
            if (updating) {
                DashboardButtonProgress(
                    label = "Updating…",
                    color = MaterialTheme.colorScheme.primary,
                    tag = "dashboard_pay_progress_${reservation.reservationId}"
                )
            } else {
                Text("Pay")
            }
        }
    }

    when {
        tab == DashboardQueueTab.ARRIVALS &&
            (reservation.status == ReservationStatus.CONFIRMED ||
                reservation.status == ReservationStatus.PENDING) -> {
            val positive = BedDeskTheme.extendedColors.positive
            val onPositive = BedDeskTheme.extendedColors.onPositive
            Button(
                onClick = onCheckIn,
                enabled = !isProcessing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = positive,
                    contentColor = onPositive,
                    disabledContainerColor = if (checkingIn) positive.copy(alpha = 0.72f) else disabledContainer,
                    disabledContentColor = if (checkingIn) onPositive else disabledContent
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = buttonModifier.testTag("dashboard_checkin_btn_${reservation.reservationId}")
            ) {
                if (checkingIn) {
                    DashboardButtonProgress(
                        label = "Checking in…",
                        color = onPositive,
                        tag = "dashboard_checkin_progress_${reservation.reservationId}"
                    )
                } else {
                    Text("Check In")
                }
            }
        }

        tab != DashboardQueueTab.ARRIVALS && reservation.status == ReservationStatus.CHECKED_IN -> {
            val primary = MaterialTheme.colorScheme.primary
            val onPrimary = MaterialTheme.colorScheme.onPrimary
            Button(
                onClick = onCheckOut,
                enabled = !isProcessing,
                colors = ButtonDefaults.buttonColors(
                    disabledContainerColor = if (checkingOut) primary.copy(alpha = 0.72f) else disabledContainer,
                    disabledContentColor = if (checkingOut) onPrimary else disabledContent
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = buttonModifier.testTag("dashboard_checkout_btn_${reservation.reservationId}")
            ) {
                if (checkingOut) {
                    DashboardButtonProgress(
                        label = "Checking out…",
                        color = onPrimary,
                        tag = "dashboard_checkout_progress_${reservation.reservationId}"
                    )
                } else {
                    Text("Check Out")
                }
            }
        }

        else -> ReservationStatusPill(status = reservation.status)
    }
}

@Composable
private fun DashboardButtonProgress(label: String, color: Color, tag: String) {
    CircularProgressIndicator(
        modifier = Modifier
            .size(16.dp)
            .testTag(tag),
        strokeWidth = 2.dp,
        color = color
    )
    Spacer(modifier = Modifier.width(6.dp))
    Text(label)
}
