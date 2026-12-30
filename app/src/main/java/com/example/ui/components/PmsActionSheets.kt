package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PaymentReceiptFormatter
import com.example.data.PmsDateUtils
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.FolioTransaction
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.ui.state.FolioSheetState
import com.example.ui.theme.SageEmerald
import com.example.ui.theme.TerracottaRed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchReservationsSheet(
    timezoneId: String? = null,
    onDismiss: () -> Unit,
    onSearch: (ReservationSearchFilter) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var guestName by remember { mutableStateOf("") }
    var reservationId by remember { mutableStateOf("") }
    var checkInFrom by remember { mutableStateOf("") }
    var checkInTo by remember { mutableStateOf("") }
    var checkOutFrom by remember { mutableStateOf("") }
    var checkOutTo by remember { mutableStateOf("") }
    var showCheckOutRange by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    PmsBottomSheetContainer(
        onDismiss = onDismiss,
        sheetState = sheetState,
        verticalSpacing = 12.dp
    ) {
        SheetHeader(title = "Search Cloudbeds Reservations", onDismiss = onDismiss)

            OutlinedTextField(
                value = guestName,
                onValueChange = { guestName = it },
                label = { Text("Guest Name or Email") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_guest_name_input")
            )
            OutlinedTextField(
                value = reservationId,
                onValueChange = { reservationId = it },
                label = { Text("Reservation ID") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_reservation_id_input")
            )

            StayDateRangeField(
                label = "Check-in Date Range",
                startDate = checkInFrom,
                endDate = checkInTo,
                onRangeSelected = { start, end ->
                    checkInFrom = start
                    checkInTo = end
                },
                placeholder = "Any check-in dates",
                allowSameDay = true,
                clearable = true,
                showNights = false,
                timezoneId = timezoneId,
                fieldTestTag = "search_checkin_date_range_field",
                presetTagPrefix = "search_checkin_preset"
            )

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showCheckOutRange = !showCheckOutRange }
                    .testTag("toggle_checkout_date_range")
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
                            text = "Check-out Date Range (Optional)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val summary = PmsDateUtils.formatDateRangeLabel(
                            startIso = checkOutFrom,
                            endIso = checkOutTo,
                            showNights = false
                        )
                        if (summary.isNotBlank()) {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Icon(
                        imageVector = if (showCheckOutRange) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showCheckOutRange) "Collapse check-out dates" else "Expand check-out dates",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = showCheckOutRange) {
                StayDateRangeField(
                    label = "Check-out Date Range",
                    startDate = checkOutFrom,
                    endDate = checkOutTo,
                    onRangeSelected = { start, end ->
                        checkOutFrom = start
                        checkOutTo = end
                    },
                    placeholder = "Any check-out dates",
                    allowSameDay = true,
                    clearable = true,
                    showNights = false,
                    timezoneId = timezoneId,
                    fieldTestTag = "search_checkout_date_range_field",
                    presetTagPrefix = "search_checkout_preset"
                )
            }

            Text(
                text = "Status Filter",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = listOf(
                    "" to "All",
                    ReservationStatus.CONFIRMED.apiValue to ReservationStatus.CONFIRMED.displayLabel,
                    ReservationStatus.CHECKED_IN.apiValue to ReservationStatus.CHECKED_IN.displayLabel,
                    ReservationStatus.CHECKED_OUT.apiValue to ReservationStatus.CHECKED_OUT.displayLabel,
                    ReservationStatus.PENDING.apiValue to ReservationStatus.PENDING.displayLabel,
                    ReservationStatus.NO_SHOW.apiValue to ReservationStatus.NO_SHOW.displayLabel,
                    ReservationStatus.CANCELED.apiValue to ReservationStatus.CANCELED.displayLabel
                )
                options.forEach { (value, label) ->
                    FilterChip(
                        selected = status == value,
                        onClick = { status = value },
                        label = { Text(label) },
                        modifier = Modifier.testTag("search_status_chip_${value.ifBlank { "all" }}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = {
                    onSearch(
                        ReservationSearchFilter(
                            guestName = guestName.trim(),
                            reservationId = reservationId.trim(),
                            checkInFrom = checkInFrom.trim(),
                            checkInTo = checkInTo.trim(),
                            checkOutFrom = checkOutFrom.trim(),
                            checkOutTo = checkOutTo.trim(),
                            status = status
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("execute_search_button")
            ) {
                Text("Search Reservations")
            }
            Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditReservationSheet(
    reservation: ReservationSummary,
    timezoneId: String? = null,
    onDismiss: () -> Unit,
    onSave: (
        status: String?,
        firstName: String?,
        lastName: String?,
        email: String?,
        phone: String?,
        startDate: String?,
        endDate: String?,
        notes: String?
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var firstName by remember { mutableStateOf(reservation.guestFirstName) }
    var lastName by remember { mutableStateOf(reservation.guestLastName) }
    var email by remember { mutableStateOf(reservation.guestEmail) }
    var phone by remember { mutableStateOf(reservation.guestPhone) }
    var startDate by remember { mutableStateOf(reservation.checkInDate) }
    var endDate by remember { mutableStateOf(reservation.checkOutDate) }
    var status by remember { mutableStateOf(reservation.status.apiValue) }
    var notes by remember { mutableStateOf(reservation.notes) }

    val datesValid = remember(startDate, endDate) {
        if (startDate.isBlank() && endDate.isBlank()) {
            true
        } else {
            val s = PmsDateUtils.isoToUtcMillis(startDate)
            val e = PmsDateUtils.isoToUtcMillis(endDate)
            s != null && e != null && e > s
        }
    }

    PmsBottomSheetContainer(
        onDismiss = onDismiss,
        sheetState = sheetState,
        verticalSpacing = 10.dp
    ) {
        SheetHeader(title = "Edit Reservation #${reservation.reservationId}", onDismiss = onDismiss)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = firstName,
                    onValueChange = { firstName = it },
                    label = { Text("First Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = lastName,
                    onValueChange = { lastName = it },
                    label = { Text("Last Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Guest Email") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Guest Phone") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            StayDateRangeField(
                label = "Stay Dates",
                startDate = startDate,
                endDate = endDate,
                onRangeSelected = { start, end ->
                    startDate = start
                    endDate = end
                },
                placeholder = "Select check-in & check-out",
                allowSameDay = false,
                clearable = false,
                showNights = true,
                timezoneId = timezoneId,
                fieldTestTag = "edit_stay_date_range_field",
                presetTagPrefix = "edit_stay_preset"
            )

            Text(
                text = "Reservation Status",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ReservationStatus.CONFIRMED,
                    ReservationStatus.CHECKED_IN,
                    ReservationStatus.CHECKED_OUT,
                    ReservationStatus.PENDING,
                    ReservationStatus.NO_SHOW,
                    ReservationStatus.CANCELED
                ).forEach { st ->
                    FilterChip(
                        selected = status == st.apiValue,
                        onClick = { status = st.apiValue },
                        label = { Text(st.displayLabel) }
                    )
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Reservation Notes") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    onSave(
                        status.takeIf { it.isNotBlank() && it != ReservationStatus.UNKNOWN.apiValue },
                        firstName.takeIf { it.isNotBlank() },
                        lastName.takeIf { it.isNotBlank() },
                        email.takeIf { it.isNotBlank() },
                        phone.takeIf { it.isNotBlank() },
                        startDate.takeIf { it.isNotBlank() },
                        endDate.takeIf { it.isNotBlank() },
                        notes.takeIf { it.isNotBlank() }
                    )
                },
                enabled = datesValid,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_reservation_edit_button")
            ) {
                Text("Save Changes to Cloudbeds")
            }
            Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuidedBookingEditorSheet(
    initialDraft: BookingDraft,
    roomTypes: List<RoomTypeInfo>,
    ratePlans: List<RatePlan>,
    isLoadingRoomTypes: Boolean = false,
    roomTypesError: String? = null,
    timezoneId: String? = null,
    onFetchRoomTypes: (startDate: String?, endDate: String?) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
    onSaveDraft: (BookingDraft) -> Unit,
    onSubmitBooking: (BookingDraft) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var firstName by remember { mutableStateOf(initialDraft.guestFirstName) }
    var lastName by remember { mutableStateOf(initialDraft.guestLastName) }
    var email by remember { mutableStateOf(initialDraft.guestEmail) }
    var phone by remember { mutableStateOf(initialDraft.guestPhone) }
    var checkIn by remember { mutableStateOf(initialDraft.checkInDate) }
    var checkOut by remember { mutableStateOf(initialDraft.checkOutDate) }
    var adultsText by remember { mutableStateOf(initialDraft.adults.toString()) }
    var childrenText by remember { mutableStateOf(initialDraft.children.toString()) }
    var selectedRoomId by remember { mutableStateOf(initialDraft.roomTypeId) }
    var selectedRoomName by remember { mutableStateOf(initialDraft.roomTypeName) }
    var selectedRateId by remember { mutableStateOf(initialDraft.ratePlanId) }
    var selectedRateName by remember { mutableStateOf(initialDraft.ratePlanName) }
    var notes by remember { mutableStateOf(initialDraft.notes) }

    LaunchedEffect(Unit) {
        if (roomTypes.isEmpty() && !isLoadingRoomTypes) {
            onFetchRoomTypes(
                checkIn.takeIf { it.isNotBlank() },
                checkOut.takeIf { it.isNotBlank() }
            )
        }
    }

    fun buildCurrentDraft(): BookingDraft = initialDraft.copy(
        guestFirstName = firstName.trim(),
        guestLastName = lastName.trim(),
        guestEmail = email.trim(),
        guestPhone = phone.trim(),
        checkInDate = checkIn.trim(),
        checkOutDate = checkOut.trim(),
        adults = adultsText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
        children = childrenText.toIntOrNull()?.coerceAtLeast(0) ?: 0,
        roomTypeId = selectedRoomId,
        roomTypeName = selectedRoomName,
        ratePlanId = selectedRateId,
        ratePlanName = selectedRateName,
        notes = notes.trim()
    )

    val hasContactInfo = email.isNotBlank() || phone.isNotBlank()
    val hasValidStayDates = remember(checkIn, checkOut) {
        val s = PmsDateUtils.isoToUtcMillis(checkIn)
        val e = PmsDateUtils.isoToUtcMillis(checkOut)
        s != null && e != null && e > s
    }

    PmsBottomSheetContainer(
        onDismiss = onDismiss,
        sheetState = sheetState,
        verticalSpacing = 10.dp
    ) {
        SheetHeader(title = "New Reservation Details", onDismiss = onDismiss)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = firstName,
                    onValueChange = { firstName = it },
                    label = { Text("First Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_first_name_input")
                )
                OutlinedTextField(
                    value = lastName,
                    onValueChange = { lastName = it },
                    label = { Text("Last Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_last_name_input")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Guest Contact * (Email or Phone required)",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (hasContactInfo) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.testTag("booking_contact_group_label")
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Guest Email") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("booking_guest_email_input")
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Guest Phone") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("booking_guest_phone_input")
                )
            }

            StayDateRangeField(
                label = "Stay Dates *",
                startDate = checkIn,
                endDate = checkOut,
                onRangeSelected = { start, end ->
                    checkIn = start
                    checkOut = end
                },
                placeholder = "Select check-in & check-out",
                allowSameDay = false,
                clearable = false,
                showNights = true,
                timezoneId = timezoneId,
                fieldTestTag = "booking_stay_date_range_field",
                presetTagPrefix = "booking_stay_preset"
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = adultsText,
                    onValueChange = { adultsText = it },
                    label = { Text("Adults") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = childrenText,
                    onValueChange = { childrenText = it },
                    label = { Text("Children") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = "Room Type *",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when {
                roomTypes.isNotEmpty() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        roomTypes.forEach { room ->
                            FilterChip(
                                selected = selectedRoomId == room.roomTypeId,
                                onClick = {
                                    selectedRoomId = room.roomTypeId
                                    selectedRoomName = room.roomTypeName
                                },
                                label = { Text(room.roomTypeName) },
                                modifier = Modifier.testTag("sheet_room_type_chip_${room.roomTypeId}")
                            )
                        }
                    }
                }

                isLoadingRoomTypes -> {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("booking_room_types_loading")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Loading available room types from Cloudbeds…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                else -> {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (roomTypesError != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("booking_room_types_empty_state")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = roomTypesError ?: "Room types haven't loaded yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (roomTypesError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    onFetchRoomTypes(
                                        checkIn.takeIf { it.isNotBlank() },
                                        checkOut.takeIf { it.isNotBlank() }
                                    )
                                },
                                modifier = Modifier.testTag("retry_room_types_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Retry")
                            }
                        }
                    }
                }
            }

            if (ratePlans.isNotEmpty()) {
                Text(
                    text = "Rate Plan",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ratePlans.forEach { plan ->
                        FilterChip(
                            selected = selectedRateId == plan.rateId,
                            onClick = {
                                selectedRateId = plan.rateId
                                selectedRateName = plan.name
                            },
                            label = { Text(plan.name) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Special Requests / Notes") },
                modifier = Modifier.fillMaxWidth()
            )

            val currentDraft = buildCurrentDraft()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onSaveDraft(currentDraft) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Update Draft")
                }
                Button(
                    onClick = { onSubmitBooking(currentDraft) },
                    enabled = currentDraft.isReadyToCreate && hasValidStayDates,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_create_booking_button")
                ) {
                    Text("Create Booking")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessPaymentSheet(
    reservation: ReservationSummary?,
    recentReservations: List<ReservationSummary> = emptyList(),
    onSearchReservations: suspend (String) -> Result<List<ReservationSummary>> = { Result.success(emptyList()) },
    onDismiss: () -> Unit,
    onSubmitPayment: (
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var selectedReservation by remember(reservation) { mutableStateOf(reservation) }
    var searchQuery by remember { mutableStateOf("") }
    var liveResults by remember { mutableStateOf<List<ReservationSummary>>(emptyList()) }
    var isSearchingLive by remember { mutableStateOf(false) }
    var liveSearchError by remember { mutableStateOf<String?>(null) }

    var amountText by remember(reservation) {
        mutableStateOf(
            reservation?.balanceDue?.takeIf { it > 0.0 }?.let {
                String.format(java.util.Locale.US, "%.2f", it)
            }.orEmpty()
        )
    }
    var paymentType by remember { mutableStateOf("visa") }
    var note by remember { mutableStateOf("") }
    var isDeposit by remember { mutableStateOf(false) }

    fun selectReservation(res: ReservationSummary) {
        selectedReservation = res
        if (res.balanceDue > 0.0) {
            amountText = String.format(java.util.Locale.US, "%.2f", res.balanceDue)
        }
    }

    fun triggerLiveSearch(query: String) {
        val cleaned = query.trim()
        if (cleaned.length < 2) return
        scope.launch {
            isSearchingLive = true
            liveSearchError = null
            onSearchReservations(cleaned).fold(
                onSuccess = { results ->
                    liveResults = results
                    isSearchingLive = false
                },
                onFailure = { err ->
                    liveSearchError = err.localizedMessage ?: "Live search failed."
                    isSearchingLive = false
                }
            )
        }
    }

    val filteredLocal = remember(recentReservations, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            recentReservations
        } else {
            recentReservations.filter { res ->
                res.guestName.contains(q, ignoreCase = true) ||
                    res.reservationId.contains(q, ignoreCase = true) ||
                    res.roomTypeName.contains(q, ignoreCase = true) ||
                    res.roomName.contains(q, ignoreCase = true)
            }
        }
    }

    LaunchedEffect(searchQuery, selectedReservation) {
        val cleaned = searchQuery.trim()
        if (selectedReservation != null || cleaned.length < 2) {
            if (cleaned.isBlank()) {
                liveResults = emptyList()
                liveSearchError = null
            }
            return@LaunchedEffect
        }
        if (filteredLocal.isEmpty()) {
            delay(250)
            isSearchingLive = true
            liveSearchError = null
            onSearchReservations(cleaned).fold(
                onSuccess = { results ->
                    liveResults = results
                    isSearchingLive = false
                },
                onFailure = { err ->
                    liveSearchError = err.localizedMessage ?: "Live search failed."
                    isSearchingLive = false
                }
            )
        }
    }

    val displayedReservations = remember(filteredLocal, liveResults, searchQuery) {
        if (searchQuery.isBlank()) {
            recentReservations
        } else {
            (filteredLocal + liveResults).distinctBy { it.reservationId }
        }
    }

    PmsBottomSheetContainer(
        onDismiss = onDismiss,
        sheetState = sheetState,
        verticalSpacing = 14.dp
    ) {
        SheetHeader(title = "Process Cloudbeds Payment", onDismiss = onDismiss)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Select Reservation",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        if (selectedReservation != null && it.isNotBlank()) {
                            selectedReservation = null
                        }
                    },
                    placeholder = { Text("Search guest name or room...") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = {
                                searchQuery = ""
                                liveResults = emptyList()
                                liveSearchError = null
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { triggerLiveSearch(searchQuery) }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payment_reservation_search_input")
                )

                val activeReservation = selectedReservation
                if (activeReservation != null) {
                    val staySummary = buildString {
                        if (activeReservation.roomTypeName.isNotBlank()) {
                            append(activeReservation.roomTypeName)
                        }
                        val datesText = PmsDateUtils.formatDateRangeLabel(
                            startIso = activeReservation.checkInDate,
                            endIso = activeReservation.checkOutDate,
                            showNights = true
                        )
                        if (datesText.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(datesText)
                        }
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_selected_guest_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = activeReservation.guestName.ifBlank { "Guest" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer
                                ) {
                                    Text(
                                        text = "#${activeReservation.reservationId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (staySummary.isNotBlank()) {
                                Text(
                                    text = staySummary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Balance Due: ${PmsDateUtils.formatCurrency(activeReservation.balanceDue, activeReservation.currency)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TextButton(
                                    onClick = { selectedReservation = null },
                                    modifier = Modifier.testTag("payment_change_reservation_button")
                                ) {
                                    Text(
                                        text = "Change",
                                        color = MaterialTheme.colorScheme.secondary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                } else {
                    if (isSearchingLive) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Searching Cloudbeds reservations…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    liveSearchError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (displayedReservations.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            displayedReservations.take(6).forEach { res ->
                                val resDates = PmsDateUtils.formatDateRangeLabel(
                                    startIso = res.checkInDate,
                                    endIso = res.checkOutDate,
                                    showNights = true
                                )
                                val subtitle = listOf(res.roomTypeName, resDates)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · ")
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectReservation(res) }
                                        .testTag("payment_reservation_option_${res.reservationId}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = res.guestName.ifBlank { "Guest #${res.reservationId}" },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "#${res.reservationId}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (subtitle.isNotBlank()) {
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = "Balance Due: ${PmsDateUtils.formatCurrency(res.balanceDue, res.currency)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (res.balanceDue > 0.0) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                SageEmerald
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    } else if (!isSearchingLive) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (searchQuery.isBlank()) {
                                    "Choose a recent guest or search by name, room, or reservation ID."
                                } else {
                                    "No reservations matched \"${searchQuery.trim()}\"."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    if (searchQuery.trim().length >= 2 && !isSearchingLive) {
                        OutlinedButton(
                            onClick = { triggerLiveSearch(searchQuery) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("payment_live_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Search Cloudbeds for \"${searchQuery.trim()}\"")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("payment_amount_input")
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Payment Method",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("visa", "master", "amex", "cash", "bank_transfer", "credit").forEach { method ->
                        FilterChip(
                            selected = paymentType == method,
                            onClick = { paymentType = method },
                            label = { Text(method.replace("_", " ").uppercase()) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Mark as Booking Deposit", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = isDeposit,
                    onCheckedChange = { isDeposit = it }
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Reconciliation Note") },
                placeholder = { Text("Optional note for shift audit...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            val parsedAmount = amountText.trim().removePrefix("$").toDoubleOrNull()
            val chosenRes = selectedReservation
            Button(
                onClick = {
                    if (chosenRes != null && parsedAmount != null && parsedAmount > 0.0) {
                        onSubmitPayment(
                            chosenRes.reservationId,
                            parsedAmount,
                            paymentType,
                            note.trim().takeIf { it.isNotBlank() },
                            isDeposit
                        )
                    }
                },
                enabled = chosenRes != null && parsedAmount != null && parsedAmount > 0.0,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("submit_payment_button")
            ) {
                Text("Post Payment to Cloudbeds")
            }
            Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRatePlanSheet(
    ratePlan: RatePlan,
    timezoneId: String? = null,
    onDismiss: () -> Unit,
    onSubmitRateUpdate: (
        rateId: String,
        startDate: String,
        endDate: String,
        rateAmount: Double?,
        minLos: Int?,
        maxLos: Int?,
        stopSell: Boolean?
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val defaultStart = remember(timezoneId) { PmsDateUtils.todayIso(timezoneId) }
    val defaultEnd = remember(defaultStart) { PmsDateUtils.addDaysIso(defaultStart, 1) }

    var startDate by remember { mutableStateOf(defaultStart) }
    var endDate by remember { mutableStateOf(defaultEnd) }
    var rateAmountText by remember(ratePlan.rateId) {
        mutableStateOf(
            ratePlan.baseRate?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty()
        )
    }
    var minLosText by remember(ratePlan.rateId) {
        mutableStateOf(ratePlan.minLos?.toString().orEmpty())
    }
    var maxLosText by remember(ratePlan.rateId) {
        mutableStateOf(ratePlan.maxLos?.toString().orEmpty())
    }
    var stopSell by remember(ratePlan.rateId) { mutableStateOf(false) }

    val parsedRate = rateAmountText.trim().takeIf { it.isNotBlank() }?.toDoubleOrNull()
    val parsedMinLos = minLosText.trim().takeIf { it.isNotBlank() }?.toIntOrNull()
    val parsedMaxLos = maxLosText.trim().takeIf { it.isNotBlank() }?.toIntOrNull()

    val rateInvalid = rateAmountText.isNotBlank() && (parsedRate == null || parsedRate <= 0.0)
    val minLosInvalid = minLosText.isNotBlank() && (parsedMinLos == null || parsedMinLos < 1)
    val maxLosInvalid = maxLosText.isNotBlank() && (parsedMaxLos == null || parsedMaxLos < 1)
    val losOrderInvalid = parsedMinLos != null && parsedMaxLos != null && parsedMaxLos < parsedMinLos
    val hasValidRange = remember(startDate, endDate) {
        val s = PmsDateUtils.isoToUtcMillis(startDate)
        val e = PmsDateUtils.isoToUtcMillis(endDate)
        s != null && e != null && e >= s
    }
    val hasAnyUpdate = parsedRate != null || parsedMinLos != null || parsedMaxLos != null || stopSell
    val canSubmit = hasValidRange && hasAnyUpdate && !rateInvalid && !minLosInvalid && !maxLosInvalid && !losOrderInvalid

    PmsBottomSheetContainer(
        onDismiss = onDismiss,
        sheetState = sheetState,
        verticalSpacing = 12.dp
    ) {
        SheetHeader(title = "Edit Rate Plan", onDismiss = onDismiss)

        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("edit_rate_plan_context_card")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ratePlan.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "ID ${ratePlan.rateId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
                val meta = buildList {
                    if (ratePlan.roomTypeName.isNotBlank()) add(ratePlan.roomTypeName)
                    ratePlan.baseRate?.let {
                        add("Current: ${PmsDateUtils.formatCurrency(it, ratePlan.currency)}/night")
                    }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        StayDateRangeField(
            label = "Effective Date Range *",
            startDate = startDate,
            endDate = endDate,
            onRangeSelected = { start, end ->
                startDate = start
                endDate = end
            },
            placeholder = "Select effective dates",
            allowSameDay = true,
            clearable = false,
            showNights = true,
            timezoneId = timezoneId,
            fieldTestTag = "edit_rate_date_range_field",
            presetTagPrefix = "edit_rate_preset"
        )

        OutlinedTextField(
            value = rateAmountText,
            onValueChange = { rateAmountText = it },
            label = { Text("Nightly Rate (${ratePlan.currency})") },
            placeholder = { Text("e.g. 219.00") },
            isError = rateInvalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("edit_rate_amount_input")
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = minLosText,
                onValueChange = { minLosText = it },
                label = { Text("Min LOS (nights)") },
                placeholder = { Text("e.g. 2") },
                isError = minLosInvalid || losOrderInvalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("edit_rate_min_los_input")
            )
            OutlinedTextField(
                value = maxLosText,
                onValueChange = { maxLosText = it },
                label = { Text("Max LOS (nights)") },
                placeholder = { Text("e.g. 7") },
                isError = maxLosInvalid || losOrderInvalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("edit_rate_max_los_input")
            )
        }

        if (losOrderInvalid) {
            Text(
                text = "Max LOS must be greater than or equal to Min LOS.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Stop Sell", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = "Prevent new bookings on these dates",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = stopSell,
                onCheckedChange = { stopSell = it },
                modifier = Modifier.testTag("edit_rate_stop_sell_switch")
            )
        }

        Button(
            onClick = {
                if (canSubmit) {
                    onSubmitRateUpdate(
                        ratePlan.rateId,
                        startDate.trim(),
                        endDate.trim(),
                        parsedRate,
                        parsedMinLos,
                        parsedMaxLos,
                        stopSell
                    )
                }
            },
            enabled = canSubmit,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("submit_rate_plan_update_button")
        ) {
            Text("Update Rate Plan")
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolioDetailSheet(
    folioState: FolioSheetState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onPay: (ReservationSummary) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    PmsBottomSheetContainer(
        onDismiss = onDismiss,
        sheetState = sheetState,
        verticalSpacing = 12.dp
    ) {
        FolioDetailSheetContent(
            folioState = folioState,
            onDismiss = onDismiss,
            onRetry = onRetry,
            onPay = onPay
        )
    }
}

@Composable
internal fun FolioDetailSheetContent(
    folioState: FolioSheetState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onPay: (ReservationSummary) -> Unit
) {
    val reservation = folioState.reservation
    SheetHeader(title = "Folio #${reservation.reservationId}", onDismiss = onDismiss)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = reservation.guestName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (reservation.checkInDate.isNotBlank() || reservation.checkOutDate.isNotBlank()) {
            Text(
                text = "${reservation.checkInDate.ifBlank { "—" }} → ${reservation.checkOutDate.ifBlank { "—" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // Summary totals
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("folio_summary_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            FolioSummaryMetric(
                label = "Total",
                value = PaymentReceiptFormatter.formatMoney(reservation.totalAmount, reservation.currency),
                valueColor = MaterialTheme.colorScheme.onSurface
            )
            FolioSummaryMetric(
                label = "Paid",
                value = PaymentReceiptFormatter.formatMoney(reservation.paidAmount, reservation.currency),
                valueColor = SageEmerald
            )
            FolioSummaryMetric(
                label = "Balance Due",
                value = PaymentReceiptFormatter.formatMoney(reservation.balanceDue, reservation.currency),
                valueColor = if (reservation.balanceDue > 0.0) TerracottaRed else SageEmerald
            )
        }
    }

    when {
        folioState.isLoading -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp)
                    .testTag("folio_loading"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Loading itemized folio…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        folioState.errorMessage != null -> {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("folio_error")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Folio error",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = folioState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    OutlinedButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("folio_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry")
                    }
                }
            }
        }

        folioState.transactions.isEmpty() -> {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("folio_empty")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "No itemized charges or payments were returned for this reservation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        else -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("folio_transaction_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "ITEMIZED TRANSACTIONS (${folioState.transactions.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                folioState.transactions.forEachIndexed { index, txn ->
                    FolioTransactionRow(transaction = txn)
                    if (index < folioState.transactions.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }

    Button(
        onClick = { onPay(reservation) },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("folio_pay_button")
    ) {
        Icon(
            imageVector = Icons.Default.Payments,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            if (reservation.balanceDue > 0.0) {
                "Pay Balance (${PaymentReceiptFormatter.formatMoney(reservation.balanceDue, reservation.currency)})"
            } else {
                "Process Payment"
            }
        )
    }
    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
private fun FolioSummaryMetric(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
    }
}

@Composable
private fun FolioTransactionRow(transaction: FolioTransaction) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = transaction.description,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (transaction.isDebit) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    }
                ) {
                    Text(
                        text = transaction.transactionType.displayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (transaction.isDebit) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                val metaText = listOf(
                    transaction.category.takeIf {
                        it.isNotBlank() && !it.equals(transaction.transactionType.displayLabel, ignoreCase = true)
                    },
                    transaction.dateTime.takeIf { it.isNotBlank() }
                ).filterNotNull().joinToString(" • ")
                if (metaText.isNotBlank()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val prefix = if (transaction.isDebit) "" else "-"
        Text(
            text = "$prefix${PaymentReceiptFormatter.formatMoney(transaction.amount, transaction.currency)}",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (transaction.isDebit) MaterialTheme.colorScheme.onSurface else SageEmerald
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionStatusSheet(
    status: CloudbedsConnectionStatus,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onApplyPropertyId: (String) -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var propertyIdInput by remember(status.overridePropertyId) { mutableStateOf(status.overridePropertyId) }

    PmsBottomSheetContainer(
        onDismiss = onDismiss,
        sheetState = sheetState,
        verticalSpacing = 12.dp
    ) {
        SheetHeader(title = "Cloudbeds PMS & MCP Status", onDismiss = onDismiss)

            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (status.apiKeyConfigured) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.errorContainer
                },
                border = BorderStroke(
                    1.dp,
                    if (status.apiKeyConfigured) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                val fgColor = if (status.apiKeyConfigured) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                }
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (status.apiKeyConfigured) "Cloudbeds API Key Active" else "Cloudbeds API Key Needed",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (status.apiKeyConfigured) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (status.apiKeyConfigured) {
                            "Key loaded via BuildConfig (${status.maskedApiKey})"
                        } else {
                            "Set CLOUDBEDS_API_KEY in the AI Studio Secrets panel and rebuild to authenticate live Cloudbeds requests."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = fgColor
                    )
                }
            }

            if (status.apiKeyConfigured) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Property ID (Optional)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = propertyIdInput,
                            onValueChange = { propertyIdInput = it },
                            placeholder = { Text("e.g. 31200 (auto-detect if blank)") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("connection_property_id_input")
                        )
                        Button(
                            onClick = { onApplyPropertyId(propertyIdInput) },
                            modifier = Modifier.testTag("apply_property_id_button")
                        ) {
                            Text("Apply")
                        }
                    }
                    Text(
                        text = "If your key is scoped to one property, enter the numeric Property ID from your Cloudbeds URL (hotels.cloudbeds.com/connect/<ID>).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            status.property?.let { prop ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(text = prop.propertyName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Property ID: ${prop.propertyId} • ${prop.currencyCode} • ${prop.timezone.ifBlank { "Default TZ" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Cloudbeds MCP Server", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "https://developers.cloudbeds.com/mcp",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = status.mcpStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.mcpReachable) SageEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("refresh_mcp_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sync")
                }
            }

            if (status.mcpTools.isNotEmpty()) {
                Text(
                    text = "Discovered MCP Tools (${status.mcpTools.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    status.mcpTools.take(12).forEach { tool ->
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(tool.name, style = MaterialTheme.typography.labelSmall)
                                if (tool.description.isNotBlank()) {
                                    Text(
                                        text = tool.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PmsBottomSheetContainer(
    onDismiss: () -> Unit,
    sheetState: SheetState,
    verticalSpacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            content = content
        )
    }
}

@Composable
private fun SheetHeader(title: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.cd_close_sheet)
            )
        }
    }
}
