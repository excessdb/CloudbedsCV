package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.ui.theme.SageEmerald
import com.example.ui.theme.SageEmeraldContainer
import com.example.ui.theme.TerracottaContainer
import com.example.ui.theme.TerracottaRed

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchReservationsSheet(
    onDismiss: () -> Unit,
    onSearch: (ReservationSearchFilter) -> Unit,
    isSubmitting: Boolean = false,
    errorMessage: String? = null,
    onCheckConnection: () -> Unit = {}
) {
    BackHandler { onDismiss() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var guestName by rememberSaveable { mutableStateOf("") }
    var reservationId by rememberSaveable { mutableStateOf("") }
    var checkInFrom by rememberSaveable { mutableStateOf("") }
    var checkInTo by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }

    val submitSearch = {
        onSearch(
            ReservationSearchFilter(
                guestName = guestName.trim(),
                reservationId = reservationId.trim(),
                checkInFrom = checkInFrom.trim(),
                checkInTo = checkInTo.trim(),
                status = status
            )
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SheetHeader(title = "Search Cloudbeds Reservations", onDismiss = onDismiss)

            if (!errorMessage.isNullOrBlank()) {
                SheetInlineErrorBanner(
                    title = "Could not search reservations",
                    message = "$errorMessage Your search filters are still here.",
                    isBusy = isSubmitting,
                    onRetry = submitSearch,
                    onCheckConnection = onCheckConnection
                )
            }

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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = checkInFrom,
                    onValueChange = { checkInFrom = it },
                    label = { Text("Check-in From") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("search_date_from_input")
                )
                OutlinedTextField(
                    value = checkInTo,
                    onValueChange = { checkInTo = it },
                    label = { Text("Check-in To") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("search_date_to_input")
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
                onClick = submitSearch,
                enabled = !isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("execute_search_button")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Searching…")
                } else {
                    Text("Search Reservations")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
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
    ) -> Unit,
    isSubmitting: Boolean = false,
    errorMessage: String? = null,
    onCheckConnection: () -> Unit = {}
) {
    BackHandler { onDismiss() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var firstName by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.guestFirstName) }
    var lastName by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.guestLastName) }
    var email by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.guestEmail) }
    var phone by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.guestPhone) }
    var startDate by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.checkInDate) }
    var endDate by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.checkOutDate) }
    var status by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.status.apiValue) }
    var notes by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.notes) }

    val submitEdit = {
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
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SheetHeader(title = "Edit Reservation #${reservation.reservationId}", onDismiss = onDismiss)

            if (!errorMessage.isNullOrBlank()) {
                SheetInlineErrorBanner(
                    title = "Could not save changes",
                    message = "$errorMessage Your edits are still here.",
                    isBusy = isSubmitting,
                    onRetry = submitEdit,
                    onCheckConnection = onCheckConnection
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = firstName,
                    onValueChange = { firstName = it },
                    label = { Text("First Name") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_first_name_input")
                )
                OutlinedTextField(
                    value = lastName,
                    onValueChange = { lastName = it },
                    label = { Text("Last Name") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_last_name_input")
                )
            }
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Guest Email") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_guest_email_input")
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Guest Phone") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_guest_phone_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = startDate,
                    onValueChange = { startDate = it },
                    label = { Text("Check-in (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_start_date_input")
                )
                OutlinedTextField(
                    value = endDate,
                    onValueChange = { endDate = it },
                    label = { Text("Check-out (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_end_date_input")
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
                        label = { Text(st.displayLabel) },
                        modifier = Modifier.testTag("edit_status_chip_${st.apiValue}")
                    )
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Reservation Notes") },
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_notes_input")
            )

            Button(
                onClick = submitEdit,
                enabled = !isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_reservation_edit_button")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Saving to Cloudbeds…")
                } else {
                    Text("Save Changes to Cloudbeds")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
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
    onSubmitBooking: (BookingDraft) -> Unit,
    isSubmitting: Boolean = false,
    errorMessage: String? = null,
    onCheckConnection: () -> Unit = {}
) {
    BackHandler { onDismiss() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var firstName by rememberSaveable { mutableStateOf(initialDraft.guestFirstName) }
    var lastName by rememberSaveable { mutableStateOf(initialDraft.guestLastName) }
    var email by rememberSaveable { mutableStateOf(initialDraft.guestEmail) }
    var phone by rememberSaveable { mutableStateOf(initialDraft.guestPhone) }
    var checkIn by rememberSaveable { mutableStateOf(initialDraft.checkInDate) }
    var checkOut by rememberSaveable { mutableStateOf(initialDraft.checkOutDate) }
    var adultsText by rememberSaveable { mutableStateOf(initialDraft.adults.toString()) }
    var childrenText by rememberSaveable { mutableStateOf(initialDraft.children.toString()) }
    var selectedRoomId by rememberSaveable { mutableStateOf(initialDraft.roomTypeId) }
    var selectedRoomName by rememberSaveable { mutableStateOf(initialDraft.roomTypeName) }
    var selectedRateId by rememberSaveable { mutableStateOf(initialDraft.ratePlanId) }
    var selectedRateName by rememberSaveable { mutableStateOf(initialDraft.ratePlanName) }
    var notes by rememberSaveable { mutableStateOf(initialDraft.notes) }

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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SheetHeader(title = "New Reservation Details", onDismiss = onDismiss)

            if (!errorMessage.isNullOrBlank()) {
                val retryDraft = buildCurrentDraft()
                SheetInlineErrorBanner(
                    title = "Could not create booking",
                    message = "$errorMessage Your booking details are still here.",
                    isBusy = isSubmitting || !retryDraft.isReadyToCreate,
                    onRetry = { onSubmitBooking(buildCurrentDraft()) },
                    onCheckConnection = onCheckConnection
                )
            }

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
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Guest Email *") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_guest_email_input")
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Guest Phone") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = checkIn,
                    onValueChange = { checkIn = it },
                    label = { Text("Check-in *") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = checkOut,
                    onValueChange = { checkOut = it },
                    label = { Text("Check-out *") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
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
                    enabled = !isSubmitting,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Update Draft")
                }
                Button(
                    onClick = { onSubmitBooking(currentDraft) },
                    enabled = currentDraft.isReadyToCreate && !isSubmitting,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_create_booking_button")
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Creating…")
                    } else {
                        Text("Create Booking")
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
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
    ) -> Unit,
    isSubmitting: Boolean = false,
    errorMessage: String? = null,
    onCheckConnection: () -> Unit = {}
) {
    BackHandler { onDismiss() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var reservationId by rememberSaveable(reservation?.reservationId) {
        mutableStateOf(reservation?.reservationId.orEmpty())
    }
    var amountText by rememberSaveable(reservation?.reservationId) {
        mutableStateOf(
            reservation?.balanceDue?.takeIf { it > 0.0 }?.let {
                String.format(java.util.Locale.US, "%.2f", it)
            }.orEmpty()
        )
    }
    var paymentType by rememberSaveable(reservation?.reservationId) { mutableStateOf("visa") }
    var note by rememberSaveable(reservation?.reservationId) { mutableStateOf("") }
    var isDeposit by rememberSaveable(reservation?.reservationId) { mutableStateOf(false) }

    val parsedAmount = amountText.toDoubleOrNull()
    val canSubmit = reservationId.isNotBlank() && parsedAmount != null && parsedAmount > 0.0
    val submitPayment = {
        val amt = amountText.toDoubleOrNull()
        if (reservationId.isNotBlank() && amt != null && amt > 0.0) {
            onSubmitPayment(
                reservationId.trim(),
                amt,
                paymentType,
                note.trim().takeIf { it.isNotBlank() },
                isDeposit
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SheetHeader(title = "Process Cloudbeds Payment", onDismiss = onDismiss)

            if (!errorMessage.isNullOrBlank()) {
                SheetInlineErrorBanner(
                    title = "Could not post payment",
                    message = "$errorMessage Your payment details are still here.",
                    isBusy = isSubmitting || !canSubmit,
                    onRetry = submitPayment,
                    onCheckConnection = onCheckConnection
                )
            }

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
                    onCheckedChange = { isDeposit = it },
                    modifier = Modifier.testTag("payment_deposit_switch")
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Reconciliation Note / Reference") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("payment_note_input")
            )

            Button(
                onClick = submitPayment,
                enabled = canSubmit && !isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("submit_payment_button")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Posting Payment…")
                } else {
                    Text("Post Payment to Cloudbeds")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionStatusSheet(
    status: CloudbedsConnectionStatus,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onApplyPropertyId: (String) -> Unit = {},
    isRefreshing: Boolean = false,
    refreshError: String? = null
) {
    BackHandler { onDismiss() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var propertyIdInput by rememberSaveable(status.overridePropertyId) {
        mutableStateOf(status.overridePropertyId)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SheetHeader(title = "Cloudbeds PMS & MCP Status", onDismiss = onDismiss)

            if (!refreshError.isNullOrBlank()) {
                SheetInlineErrorBanner(
                    title = "Connection sync failed",
                    message = refreshError,
                    retryLabel = "Retry Sync",
                    isBusy = isRefreshing,
                    onRetry = onRefresh,
                    onCheckConnection = null,
                    bannerTestTag = "connection_sync_error_banner",
                    retryTestTag = "connection_retry_sync_button"
                )
            }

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
                    enabled = !isRefreshing,
                    modifier = Modifier.testTag("refresh_mcp_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Syncing…")
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync")
                    }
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetInlineErrorBanner(
    title: String,
    message: String,
    isBusy: Boolean,
    onRetry: () -> Unit,
    onCheckConnection: (() -> Unit)?,
    retryLabel: String = "Retry",
    bannerTestTag: String = "sheet_inline_error_banner",
    retryTestTag: String = "sheet_error_retry_button",
    connectionTestTag: String = "sheet_error_connection_button"
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(bannerTestTag)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = "Error",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRetry,
                    enabled = !isBusy,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    modifier = Modifier.testTag(retryTestTag)
                ) {
                    Text(retryLabel)
                }
                if (onCheckConnection != null) {
                    OutlinedButton(
                        onClick = onCheckConnection,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier.testTag(connectionTestTag)
                    ) {
                        Text("Check Connection")
                    }
                }
            }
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
