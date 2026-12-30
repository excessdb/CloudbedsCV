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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
    onSearch: (ReservationSearchFilter) -> Unit
) {
    BackHandler { onDismiss() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var guestName by remember { mutableStateOf("") }
    var reservationId by remember { mutableStateOf("") }
    var checkInFrom by remember { mutableStateOf("") }
    var checkInTo by remember { mutableStateOf("") }
    var checkInFromError by remember { mutableStateOf<String?>(null) }
    var checkInToError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }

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

            FormErrorSummary(
                errors = listOfNotNull(checkInFromError, checkInToError),
                modifier = Modifier.testTag("search_error_summary")
            )

            AccessibleOutlinedTextField(
                value = guestName,
                onValueChange = { guestName = it },
                label = "Guest Name or Email",
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_guest_name_input")
            )
            AccessibleOutlinedTextField(
                value = reservationId,
                onValueChange = { reservationId = it },
                label = "Reservation ID",
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_reservation_id_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AccessibleOutlinedTextField(
                    value = checkInFrom,
                    onValueChange = {
                        checkInFrom = it
                        if (checkInFromError != null) checkInFromError = null
                        if (checkInToError != null &&
                            FormValidation.validateIsoDate(checkInTo, "Check-in To") == null
                        ) {
                            checkInToError = null
                        }
                    },
                    label = "Check-in From",
                    placeholder = "YYYY-MM-DD",
                    errorText = checkInFromError,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("search_date_from_input")
                )
                AccessibleOutlinedTextField(
                    value = checkInTo,
                    onValueChange = {
                        checkInTo = it
                        if (checkInToError != null) checkInToError = null
                    },
                    label = "Check-in To",
                    placeholder = "YYYY-MM-DD",
                    errorText = checkInToError,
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
                onClick = {
                    val fromErr = FormValidation.validateIsoDate(
                        value = checkInFrom,
                        fieldName = "Check-in From",
                        required = false
                    )
                    val toFormatErr = FormValidation.validateIsoDate(
                        value = checkInTo,
                        fieldName = "Check-in To",
                        required = false
                    )
                    val rangeErr = if (fromErr == null && toFormatErr == null) {
                        FormValidation.validateDateRange(
                            startDate = checkInFrom,
                            endDate = checkInTo,
                            allowEqual = true,
                            startLabel = "Check-in From",
                            endLabel = "Check-in To"
                        )
                    } else {
                        null
                    }
                    checkInFromError = fromErr
                    checkInToError = toFormatErr ?: rangeErr
                    if (fromErr == null && checkInToError == null) {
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
    BackHandler { onDismiss() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var firstName by remember { mutableStateOf(reservation.guestFirstName) }
    var lastName by remember { mutableStateOf(reservation.guestLastName) }
    var email by remember { mutableStateOf(reservation.guestEmail) }
    var phone by remember { mutableStateOf(reservation.guestPhone) }
    var startDate by remember { mutableStateOf(reservation.checkInDate) }
    var endDate by remember { mutableStateOf(reservation.checkOutDate) }
    var startDateError by remember { mutableStateOf<String?>(null) }
    var endDateError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf(reservation.status.apiValue) }
    var notes by remember { mutableStateOf(reservation.notes) }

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

            FormErrorSummary(
                errors = listOfNotNull(startDateError, endDateError),
                modifier = Modifier.testTag("edit_reservation_error_summary")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AccessibleOutlinedTextField(
                    value = firstName,
                    onValueChange = { firstName = it },
                    label = "First Name",
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_first_name_input")
                )
                AccessibleOutlinedTextField(
                    value = lastName,
                    onValueChange = { lastName = it },
                    label = "Last Name",
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_last_name_input")
                )
            }
            AccessibleOutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = "Guest Email",
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_email_input")
            )
            AccessibleOutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = "Guest Phone",
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_phone_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AccessibleOutlinedTextField(
                    value = startDate,
                    onValueChange = {
                        startDate = it
                        if (startDateError != null) startDateError = null
                        if (endDateError != null &&
                            FormValidation.validateIsoDate(endDate, "Check-out") == null
                        ) {
                            endDateError = null
                        }
                    },
                    label = "Check-in",
                    placeholder = "YYYY-MM-DD",
                    helperText = "YYYY-MM-DD",
                    errorText = startDateError,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_checkin_input")
                )
                AccessibleOutlinedTextField(
                    value = endDate,
                    onValueChange = {
                        endDate = it
                        if (endDateError != null) endDateError = null
                    },
                    label = "Check-out",
                    placeholder = "YYYY-MM-DD",
                    helperText = "YYYY-MM-DD",
                    errorText = endDateError,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_checkout_input")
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

            AccessibleOutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = "Reservation Notes",
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_notes_input")
            )

            Button(
                onClick = {
                    val startErr = FormValidation.validateIsoDate(
                        value = startDate,
                        fieldName = "Check-in",
                        required = false
                    )
                    val endFormatErr = FormValidation.validateIsoDate(
                        value = endDate,
                        fieldName = "Check-out",
                        required = false
                    )
                    val rangeErr = if (startErr == null && endFormatErr == null) {
                        FormValidation.validateDateRange(
                            startDate = startDate,
                            endDate = endDate,
                            allowEqual = false,
                            startLabel = "Check-in",
                            endLabel = "Check-out"
                        )
                    } else {
                        null
                    }
                    startDateError = startErr
                    endDateError = endFormatErr ?: rangeErr
                    if (startErr == null && endDateError == null) {
                        onSave(
                            status.takeIf { it.isNotBlank() && it != ReservationStatus.UNKNOWN.apiValue },
                            firstName.trim().takeIf { it.isNotBlank() },
                            lastName.trim().takeIf { it.isNotBlank() },
                            email.trim().takeIf { it.isNotBlank() },
                            phone.trim().takeIf { it.isNotBlank() },
                            startDate.trim().takeIf { it.isNotBlank() },
                            endDate.trim().takeIf { it.isNotBlank() },
                            notes.trim().takeIf { it.isNotBlank() }
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_reservation_edit_button")
            ) {
                Text("Save Changes to Cloudbeds")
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
    onSubmitBooking: (BookingDraft) -> Unit
) {
    BackHandler { onDismiss() }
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

    var firstNameError by remember { mutableStateOf<String?>(null) }
    var lastNameError by remember { mutableStateOf<String?>(null) }
    var contactError by remember { mutableStateOf<String?>(null) }
    var checkInError by remember { mutableStateOf<String?>(null) }
    var checkOutError by remember { mutableStateOf<String?>(null) }
    var roomTypeError by remember { mutableStateOf<String?>(null) }

    fun buildCurrentDraft(): BookingDraft = initialDraft.copy(
        guestFirstName = firstName.trim(),
        guestLastName = lastName.trim(),
        guestEmail = email.trim(),
        guestPhone = phone.trim(),
        checkInDate = checkIn.trim(),
        checkOutDate = checkOut.trim(),
        adults = adultsText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
        children = childrenText.toIntOrNull()?.coerceAtLeast(0) ?: 0,
        roomTypeId = selectedRoomId.trim(),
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

            RequiredFieldsLegend(
                text = "Fields marked with * are required. Provide either guest email or phone.",
                modifier = Modifier.testTag("booking_required_legend")
            )

            FormErrorSummary(
                errors = listOfNotNull(
                    firstNameError,
                    lastNameError,
                    contactError,
                    checkInError,
                    checkOutError,
                    roomTypeError
                ),
                modifier = Modifier.testTag("booking_error_summary")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AccessibleOutlinedTextField(
                    value = firstName,
                    onValueChange = {
                        firstName = it
                        if (firstNameError != null) firstNameError = null
                    },
                    label = "First Name",
                    required = true,
                    errorText = firstNameError,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_first_name_input")
                )
                AccessibleOutlinedTextField(
                    value = lastName,
                    onValueChange = {
                        lastName = it
                        if (lastNameError != null) lastNameError = null
                    },
                    label = "Last Name",
                    required = true,
                    errorText = lastNameError,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_last_name_input")
                )
            }
            AccessibleOutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    if (contactError != null) contactError = null
                },
                label = "Guest Email",
                helperText = "Provide guest email or phone",
                errorText = contactError,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_email_input")
            )
            AccessibleOutlinedTextField(
                value = phone,
                onValueChange = {
                    phone = it
                    if (contactError != null) contactError = null
                },
                label = "Guest Phone",
                helperText = "Required if guest email is blank",
                errorText = contactError,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_phone_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AccessibleOutlinedTextField(
                    value = checkIn,
                    onValueChange = {
                        checkIn = it
                        if (checkInError != null) checkInError = null
                        if (checkOutError != null &&
                            FormValidation.validateIsoDate(checkOut, "Check-out", required = true) == null
                        ) {
                            checkOutError = null
                        }
                    },
                    label = "Check-in",
                    required = true,
                    placeholder = "YYYY-MM-DD",
                    errorText = checkInError,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_checkin_input")
                )
                AccessibleOutlinedTextField(
                    value = checkOut,
                    onValueChange = {
                        checkOut = it
                        if (checkOutError != null) checkOutError = null
                    },
                    label = "Check-out",
                    required = true,
                    placeholder = "YYYY-MM-DD",
                    errorText = checkOutError,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_checkout_input")
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AccessibleOutlinedTextField(
                    value = adultsText,
                    onValueChange = { adultsText = it },
                    label = "Adults",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_adults_input")
                )
                AccessibleOutlinedTextField(
                    value = childrenText,
                    onValueChange = { childrenText = it },
                    label = "Children",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_children_input")
                )
            }

            if (roomTypes.isNotEmpty()) {
                Text(
                    text = "Room Type *",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (roomTypeError != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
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
                                if (roomTypeError != null) roomTypeError = null
                            },
                            label = { Text(room.roomTypeName) }
                        )
                    }
                }
                roomTypeError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("booking_room_type_error")
                    )
                }
            } else {
                AccessibleOutlinedTextField(
                    value = selectedRoomId,
                    onValueChange = {
                        selectedRoomId = it
                        selectedRoomName = "Room Type $it"
                        if (roomTypeError != null) roomTypeError = null
                    },
                    label = "Room Type ID",
                    required = true,
                    errorText = roomTypeError,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("booking_room_type_id_input")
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

            AccessibleOutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = "Special Requests / Notes",
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_notes_input")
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
                    onClick = {
                        val nextFirstErr = FormValidation.validateRequiredText(firstName, "First name")
                        val nextLastErr = FormValidation.validateRequiredText(lastName, "Last name")
                        val nextContactErr = FormValidation.validateContactPresence(email, phone)
                        val nextCheckInErr = FormValidation.validateIsoDate(
                            value = checkIn,
                            fieldName = "Check-in date",
                            required = true
                        )
                        val nextCheckOutFormatErr = FormValidation.validateIsoDate(
                            value = checkOut,
                            fieldName = "Check-out date",
                            required = true
                        )
                        val nextDateRangeErr = if (nextCheckInErr == null && nextCheckOutFormatErr == null) {
                            FormValidation.validateDateRange(
                                startDate = checkIn,
                                endDate = checkOut,
                                allowEqual = false,
                                startLabel = "Check-in",
                                endLabel = "Check-out"
                            )
                        } else {
                            null
                        }
                        val nextRoomErr = FormValidation.validateRequiredText(selectedRoomId, "Room type")

                        firstNameError = nextFirstErr
                        lastNameError = nextLastErr
                        contactError = nextContactErr
                        checkInError = nextCheckInErr
                        checkOutError = nextCheckOutFormatErr ?: nextDateRangeErr
                        roomTypeError = nextRoomErr

                        val hasErrors = listOf(
                            firstNameError,
                            lastNameError,
                            contactError,
                            checkInError,
                            checkOutError,
                            roomTypeError
                        ).any { it != null }

                        if (!hasErrors) {
                            onSubmitBooking(currentDraft)
                        }
                    },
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
    BackHandler { onDismiss() }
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
    var reservationIdError by remember { mutableStateOf<String?>(null) }
    var amountError by remember { mutableStateOf<String?>(null) }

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

            RequiredFieldsLegend(
                modifier = Modifier.testTag("payment_required_legend")
            )

            FormErrorSummary(
                errors = listOfNotNull(reservationIdError, amountError),
                modifier = Modifier.testTag("payment_error_summary")
            )

            AccessibleOutlinedTextField(
                value = reservationId,
                onValueChange = {
                    reservationId = it
                    if (reservationIdError != null) reservationIdError = null
                },
                label = "Reservation ID",
                required = true,
                errorText = reservationIdError,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("payment_reservation_id_input")
            )
            AccessibleOutlinedTextField(
                value = amountText,
                onValueChange = {
                    amountText = it
                    if (amountError != null) amountError = null
                },
                label = "Amount",
                required = true,
                errorText = amountError,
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

            AccessibleOutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = "Reconciliation Note / Reference",
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("payment_note_input")
            )

            Button(
                onClick = {
                    val nextResIdErr = FormValidation.validateRequiredText(
                        reservationId,
                        "Reservation ID"
                    )
                    val nextAmountErr = FormValidation.validatePositiveDecimal(
                        amountText,
                        "Amount"
                    )
                    reservationIdError = nextResIdErr
                    amountError = nextAmountErr
                    if (nextResIdErr == null && nextAmountErr == null) {
                        val parsedAmount = amountText.trim().toDouble()
                        onSubmitPayment(
                            reservationId.trim(),
                            parsedAmount,
                            paymentType,
                            note.trim().takeIf { it.isNotBlank() },
                            isDeposit
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("submit_payment_button")
            ) {
                Text("Post Payment to Cloudbeds")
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
    onApplyPropertyId: (String) -> Unit = {}
) {
    BackHandler { onDismiss() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var propertyIdInput by remember(status.overridePropertyId) { mutableStateOf(status.overridePropertyId) }
    var propertyIdError by remember(status.overridePropertyId) { mutableStateOf<String?>(null) }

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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AccessibleOutlinedTextField(
                            value = propertyIdInput,
                            onValueChange = {
                                propertyIdInput = it
                                if (propertyIdError != null) propertyIdError = null
                            },
                            label = "Property ID (Optional)",
                            placeholder = "e.g. 31200 (auto-detect if blank)",
                            errorText = propertyIdError,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("connection_property_id_input")
                        )
                        Button(
                            onClick = {
                                val nextErr = FormValidation.validateOptionalNumericPropertyId(propertyIdInput)
                                propertyIdError = nextErr
                                if (nextErr == null) {
                                    onApplyPropertyId(propertyIdInput.trim())
                                }
                            },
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
