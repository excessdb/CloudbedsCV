package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchReservationsSheet(
    onDismiss: () -> Unit,
    onSearch: (ReservationSearchFilter) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var guestName by remember { mutableStateOf("") }
    var reservationId by remember { mutableStateOf("") }
    var checkInFrom by remember { mutableStateOf("") }
    var checkInTo by remember { mutableStateOf("") }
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
            val dateRangeError = PmsDateUtils.validateSearchDateRange(checkInFrom, checkInTo)
            val isFromError = checkInFrom.isNotBlank() && !PmsDateUtils.isValidIsoDate(checkInFrom)
            val isToError = (checkInTo.isNotBlank() && !PmsDateUtils.isValidIsoDate(checkInTo)) ||
                (dateRangeError != null && !isFromError)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PmsDatePickerField(
                    value = checkInFrom,
                    onDateSelected = { checkInFrom = it },
                    label = "Check-in From",
                    isError = isFromError,
                    allowClear = true,
                    initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(checkInTo),
                    fieldTestTag = "search_date_from_input",
                    pickerButtonTestTag = "search_date_from_picker_button",
                    modifier = Modifier.weight(1f)
                )
                PmsDatePickerField(
                    value = checkInTo,
                    onDateSelected = { checkInTo = it },
                    label = "Check-in To",
                    isError = isToError,
                    allowClear = true,
                    initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(checkInFrom),
                    fieldTestTag = "search_date_to_input",
                    pickerButtonTestTag = "search_date_to_picker_button",
                    modifier = Modifier.weight(1f)
                )
            }
            if (dateRangeError != null) {
                Text(
                    text = dateRangeError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("search_date_error_text")
                )
            }
            if (checkInFrom.isNotBlank() || checkInTo.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            checkInFrom = ""
                            checkInTo = ""
                        },
                        modifier = Modifier.testTag("search_clear_dates_button")
                    ) {
                        Text("Clear dates")
                    }
                }
            }

            Text(
                text = "Status Filter",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = listOf(
                    "" to "All",
                    "confirmed" to "Confirmed",
                    "checked_in" to "Checked In",
                    "checked_out" to "Checked Out",
                    "canceled" to "Canceled"
                )
                options.forEach { (value, label) ->
                    FilterChip(
                        selected = status == value,
                        onClick = { status = value },
                        label = { Text(label) }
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
                            status = status
                        )
                    )
                },
                enabled = dateRangeError == null,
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
            val dateRangeError = PmsDateUtils.validateStayDateRange(
                checkInDate = startDate,
                checkOutDate = endDate,
                allowBothBlank = true
            )
            val isStartDateError = (startDate.isNotBlank() && !PmsDateUtils.isValidIsoDate(startDate)) ||
                (startDate.isBlank() && endDate.isNotBlank())
            val isEndDateError = (endDate.isNotBlank() && !PmsDateUtils.isValidIsoDate(endDate)) ||
                (endDate.isBlank() && startDate.isNotBlank()) ||
                (dateRangeError != null && !isStartDateError)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PmsDatePickerField(
                    value = startDate,
                    onDateSelected = { startDate = it },
                    label = "Check-in",
                    isError = isStartDateError,
                    initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(endDate),
                    fieldTestTag = "edit_date_checkin_input",
                    pickerButtonTestTag = "edit_date_checkin_picker_button",
                    modifier = Modifier.weight(1f)
                )
                PmsDatePickerField(
                    value = endDate,
                    onDateSelected = { endDate = it },
                    label = "Check-out",
                    isError = isEndDateError,
                    initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(startDate),
                    fieldTestTag = "edit_date_checkout_input",
                    pickerButtonTestTag = "edit_date_checkout_picker_button",
                    modifier = Modifier.weight(1f)
                )
            }
            if (dateRangeError != null) {
                Text(
                    text = dateRangeError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("edit_date_error_text")
                )
            }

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
                        startDate.trim().takeIf { it.isNotBlank() },
                        endDate.trim().takeIf { it.isNotBlank() },
                        notes.takeIf { it.isNotBlank() }
                    )
                },
                enabled = dateRangeError == null,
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
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = lastName,
                    onValueChange = { lastName = it },
                    label = { Text("Last Name *") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Guest Email *") },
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
            val dateRangeError = PmsDateUtils.validateStayDateRange(
                checkInDate = checkIn,
                checkOutDate = checkOut,
                allowBothBlank = true
            )
            val isCheckInError = (checkIn.isNotBlank() && !PmsDateUtils.isValidIsoDate(checkIn)) ||
                (checkIn.isBlank() && checkOut.isNotBlank())
            val isCheckOutError = (checkOut.isNotBlank() && !PmsDateUtils.isValidIsoDate(checkOut)) ||
                (checkOut.isBlank() && checkIn.isNotBlank()) ||
                (dateRangeError != null && !isCheckInError)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PmsDatePickerField(
                    value = checkIn,
                    onDateSelected = { checkIn = it },
                    label = "Check-in *",
                    isError = isCheckInError,
                    initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(checkOut),
                    fieldTestTag = "booking_date_checkin_input",
                    pickerButtonTestTag = "booking_date_checkin_picker_button",
                    modifier = Modifier.weight(1f)
                )
                PmsDatePickerField(
                    value = checkOut,
                    onDateSelected = { checkOut = it },
                    label = "Check-out *",
                    isError = isCheckOutError,
                    initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(checkIn),
                    fieldTestTag = "booking_date_checkout_input",
                    pickerButtonTestTag = "booking_date_checkout_picker_button",
                    modifier = Modifier.weight(1f)
                )
            }
            if (dateRangeError != null) {
                Text(
                    text = dateRangeError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("booking_date_error_text")
                )
            }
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

            if (roomTypes.isNotEmpty()) {
                Text(
                    text = "Room Type *",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                            label = { Text(room.roomTypeName) }
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = selectedRoomId,
                    onValueChange = {
                        selectedRoomId = it
                        selectedRoomName = "Room Type $it"
                    },
                    label = { Text("Room Type ID *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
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
                    enabled = currentDraft.isReadyToCreate,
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProcessPaymentSheet(
    reservation: ReservationSummary?,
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
    var reservationId by remember { mutableStateOf(reservation?.reservationId.orEmpty()) }
    var amountText by remember {
        mutableStateOf(
            reservation?.balanceDue?.takeIf { it > 0.0 }?.let {
                String.format(java.util.Locale.US, "%.2f", it)
            }.orEmpty()
        )
    }
    var paymentType by remember { mutableStateOf("visa") }
    var note by remember { mutableStateOf("") }
    var isDeposit by remember { mutableStateOf(false) }

    PmsBottomSheetContainer(
        onDismiss = onDismiss,
        sheetState = sheetState,
        verticalSpacing = 12.dp
    ) {
        SheetHeader(title = "Process Cloudbeds Payment", onDismiss = onDismiss)

            OutlinedTextField(
                value = reservationId,
                onValueChange = { reservationId = it },
                label = { Text("Reservation ID *") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("payment_reservation_id_input")
            )
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount *") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("payment_amount_input")
            )

            Text(
                text = "Payment Method",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("visa", "master", "amex", "cash", "bank_transfer", "credit").forEach { method ->
                    FilterChip(
                        selected = paymentType == method,
                        onClick = { paymentType = method },
                        label = { Text(method.replace("_", " ").uppercase()) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Mark as Booking Deposit", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = isDeposit,
                    onCheckedChange = { isDeposit = it }
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Reconciliation Note / Reference") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            val parsedAmount = amountText.toDoubleOrNull()
            Button(
                onClick = {
                    if (reservationId.isNotBlank() && parsedAmount != null && parsedAmount > 0.0) {
                        onSubmitPayment(
                            reservationId.trim(),
                            parsedAmount,
                            paymentType,
                            note.trim().takeIf { it.isNotBlank() },
                            isDeposit
                        )
                    }
                },
                enabled = reservationId.isNotBlank() && parsedAmount != null && parsedAmount > 0.0,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PmsDatePickerField(
    value: String,
    onDateSelected: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "YYYY-MM-DD",
    isError: Boolean = false,
    allowClear: Boolean = false,
    initialDisplayedMonthMillis: Long? = null,
    fieldTestTag: String? = null,
    pickerButtonTestTag: String? = null
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                showDatePicker = true
            }
        }
    }

    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        isError = isError,
        interactionSource = interactionSource,
        trailingIcon = {
            IconButton(
                onClick = { showDatePicker = true },
                modifier = if (pickerButtonTestTag != null) {
                    Modifier.testTag(pickerButtonTestTag)
                } else {
                    Modifier
                }
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = stringResource(R.string.cd_select_date)
                )
            }
        },
        modifier = if (fieldTestTag != null) {
            modifier.testTag(fieldTestTag)
        } else {
            modifier
        }
    )

    if (showDatePicker) {
        val initialSelectedMillis = remember(value) {
            PmsDateUtils.parseIsoDateToUtcMillis(value)
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialSelectedMillis,
            initialDisplayedMonthMillis = initialSelectedMillis ?: initialDisplayedMonthMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            onDateSelected(PmsDateUtils.formatUtcMillisToIsoDate(millis))
                        }
                        showDatePicker = false
                    },
                    enabled = datePickerState.selectedDateMillis != null,
                    modifier = Modifier.testTag("date_picker_confirm_button")
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (allowClear && value.isNotBlank()) {
                        TextButton(
                            onClick = {
                                onDateSelected("")
                                showDatePicker = false
                            },
                            modifier = Modifier.testTag("date_picker_clear_button")
                        ) {
                            Text("Clear")
                        }
                    }
                    TextButton(
                        onClick = { showDatePicker = false },
                        modifier = Modifier.testTag("date_picker_cancel_button")
                    ) {
                        Text("Cancel")
                    }
                }
            },
            modifier = Modifier.testTag("pms_date_picker_dialog")
        ) {
            DatePicker(
                state = datePickerState,
                title = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)
                    )
                }
            )
        }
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
