package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CurrencyFormatter
import com.example.data.PmsDateUtils
import com.example.data.model.BookingDraft
import com.example.data.model.CloudbedsConnectionStatus
import com.example.data.model.FolioTransaction
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSearchFilter
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomTypeInfo
import com.example.ui.presenter.HospitalityCopyPresenter
import com.example.ui.state.FolioSheetState
import com.example.ui.theme.BedDeskTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchReservationsSheet(
    onDismiss: () -> Unit,
    onSearch: (ReservationSearchFilter) -> Unit,
    isProcessing: Boolean = false
) {
    var guestName by remember { mutableStateOf("") }
    var reservationId by remember { mutableStateOf("") }
    var checkInFrom by remember { mutableStateOf("") }
    var checkInTo by remember { mutableStateOf("") }
    var checkInFromError by remember { mutableStateOf<String?>(null) }
    var checkInToError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }

    PmsModalSheet(
        title = "Search Cloudbeds Reservations",
        onDismiss = onDismiss,
        verticalSpacing = 12.dp
    ) {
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
        val dateRangeError = PmsDateUtils.validateSearchDateRange(checkInFrom, checkInTo)
        val isFromError = (checkInFrom.isNotBlank() && !PmsDateUtils.isValidIsoDate(checkInFrom)) ||
            checkInFromError != null
        val isToError = (checkInTo.isNotBlank() && !PmsDateUtils.isValidIsoDate(checkInTo)) ||
            (dateRangeError != null && !isFromError) ||
            checkInToError != null

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PmsDatePickerField(
                value = checkInFrom,
                onDateSelected = {
                    checkInFrom = it
                    if (checkInFromError != null) checkInFromError = null
                    if (checkInToError != null &&
                        FormValidation.validateIsoDate(checkInTo, "Check-in To") == null
                    ) {
                        checkInToError = null
                    }
                },
                label = "Check-in From",
                errorText = checkInFromError,
                semanticError = checkInFromError ?: if (isFromError) dateRangeError else null,
                isError = isFromError,
                allowClear = true,
                initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(checkInTo),
                fieldTestTag = "search_date_from_input",
                pickerButtonTestTag = "search_date_from_picker_button",
                modifier = Modifier.weight(1f)
            )
            PmsDatePickerField(
                value = checkInTo,
                onDateSelected = {
                    checkInTo = it
                    if (checkInToError != null) checkInToError = null
                },
                label = "Check-in To",
                errorText = checkInToError,
                semanticError = checkInToError ?: if (isToError) dateRangeError else null,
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
            enabled = !isProcessing && dateRangeError == null,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("execute_search_button")
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Searching…")
            } else {
                Text("Search Reservations")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    isProcessing: Boolean = false
) {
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

    PmsModalSheet(
        title = "Edit Reservation #${reservation.reservationId}",
        onDismiss = onDismiss,
        verticalSpacing = 10.dp
    ) {
        val dateRangeError = PmsDateUtils.validateStayDateRange(
            checkInDate = startDate,
            checkOutDate = endDate,
            allowBothBlank = true
        )

        FormErrorSummary(
            errors = listOfNotNull(startDateError, endDateError),
            modifier = Modifier.testTag("edit_reservation_error_summary")
        )

        GuestAndStayDateFields(
            firstName = firstName,
            onFirstNameChange = { firstName = it },
            lastName = lastName,
            onLastNameChange = { lastName = it },
            email = email,
            onEmailChange = { email = it },
            phone = phone,
            onPhoneChange = { phone = it },
            checkInDate = startDate,
            onCheckInDateChange = {
                startDate = it
                if (startDateError != null) startDateError = null
                if (endDateError != null &&
                    FormValidation.validateIsoDate(endDate, "Check-out") == null
                ) {
                    endDateError = null
                }
            },
            checkOutDate = endDate,
            onCheckOutDateChange = {
                endDate = it
                if (endDateError != null) endDateError = null
            },
            requiredForBooking = false,
            testTagPrefix = "edit",
            checkInError = startDateError,
            checkOutError = endDateError,
            dateRangeError = dateRangeError,
            checkInFieldTestTag = "edit_date_checkin_input",
            checkInPickerButtonTestTag = "edit_date_checkin_picker_button",
            checkOutFieldTestTag = "edit_date_checkout_input",
            checkOutPickerButtonTestTag = "edit_date_checkout_picker_button",
            dateErrorTestTag = "edit_date_error_text"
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
            enabled = !isProcessing && dateRangeError == null,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("save_reservation_edit_button")
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Saving…")
            } else {
                Text("Save Changes to Cloudbeds")
            }
        }
    }
}

@Composable
fun GuidedBookingEditorSheet(
    initialDraft: BookingDraft,
    roomTypes: List<RoomTypeInfo>,
    ratePlans: List<RatePlan>,
    onDismiss: () -> Unit,
    onSaveDraft: (BookingDraft) -> Unit,
    onSubmitBooking: (BookingDraft) -> Unit,
    isProcessing: Boolean = false
) {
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

    PmsModalSheet(
        title = "New Reservation Details",
        onDismiss = onDismiss,
        verticalSpacing = 10.dp
    ) {
        val dateRangeError = PmsDateUtils.validateStayDateRange(
            checkInDate = checkIn,
            checkOutDate = checkOut,
            allowBothBlank = true
        )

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

        GuestAndStayDateFields(
            firstName = firstName,
            onFirstNameChange = {
                firstName = it
                if (firstNameError != null) firstNameError = null
            },
            lastName = lastName,
            onLastNameChange = {
                lastName = it
                if (lastNameError != null) lastNameError = null
            },
            email = email,
            onEmailChange = {
                email = it
                if (contactError != null) contactError = null
            },
            phone = phone,
            onPhoneChange = {
                phone = it
                if (contactError != null) contactError = null
            },
            checkInDate = checkIn,
            onCheckInDateChange = {
                checkIn = it
                if (checkInError != null) checkInError = null
                if (checkOutError != null &&
                    FormValidation.validateIsoDate(checkOut, "Check-out", required = true) == null
                ) {
                    checkOutError = null
                }
            },
            checkOutDate = checkOut,
            onCheckOutDateChange = {
                checkOut = it
                if (checkOutError != null) checkOutError = null
            },
            requiredForBooking = true,
            testTagPrefix = "booking",
            firstNameError = firstNameError,
            lastNameError = lastNameError,
            contactError = contactError,
            checkInError = checkInError,
            checkOutError = checkOutError,
            dateRangeError = dateRangeError,
            checkInFieldTestTag = "booking_date_checkin_input",
            checkInPickerButtonTestTag = "booking_date_checkin_picker_button",
            checkOutFieldTestTag = "booking_date_checkout_input",
            checkOutPickerButtonTestTag = "booking_date_checkout_picker_button",
            dateErrorTestTag = "booking_date_error_text"
        )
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
            HorizontalFilterChipRow(
                items = roomTypes,
                selected = { selectedRoomId == it.roomTypeId },
                onSelect = { room ->
                    selectedRoomId = room.roomTypeId
                    selectedRoomName = room.roomTypeName
                    if (roomTypeError != null) roomTypeError = null
                },
                labelText = { it.roomTypeName }
            )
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
            HorizontalFilterChipRow(
                items = ratePlans,
                selected = { selectedRateId == it.rateId },
                onSelect = { plan ->
                    selectedRateId = plan.rateId
                    selectedRateName = plan.name
                },
                labelText = { it.name },
                sectionLabel = "Rate Plan",
                labelSpacing = 10.dp
            )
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
                enabled = !isProcessing,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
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
                enabled = !isProcessing && dateRangeError == null,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("sheet_create_booking_button")
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Booking…")
                } else {
                    Text("Create Booking")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    isProcessing: Boolean = false
) {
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

    PmsModalSheet(
        title = "Process Cloudbeds Payment",
        onDismiss = onDismiss,
        verticalSpacing = 12.dp
    ) {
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
                    label = { Text(HospitalityCopyPresenter.paymentMethodLabel(method)) }
                )
            }
        }

        AccessibleToggleRow(
            title = "Mark as Booking Deposit",
            checked = isDeposit,
            onCheckedChange = { isDeposit = it },
            titleFontWeight = null,
            testTag = "payment_booking_deposit_toggle"
        )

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
            enabled = !isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("submit_payment_button")
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Processing…")
            } else {
                Text("Post Payment to Cloudbeds")
            }
        }
    }
}

@Composable
fun FolioDetailSheet(
    folioState: FolioSheetState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onPay: (ReservationSummary) -> Unit
) {
    PmsModalSheet(
        title = "Folio #${folioState.reservation.reservationId}",
        onDismiss = onDismiss,
        verticalSpacing = 12.dp
    ) {
        FolioDetailSheetContent(
            folioState = folioState,
            onDismiss = onDismiss,
            onRetry = onRetry,
            onPay = onPay,
            includeChrome = false
        )
    }
}

@Composable
internal fun FolioDetailSheetContent(
    folioState: FolioSheetState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onPay: (ReservationSummary) -> Unit,
    includeChrome: Boolean = true
) {
    val reservation = folioState.reservation
    if (includeChrome) {
        SheetHeader(title = "Folio #${reservation.reservationId}", onDismiss = onDismiss)
    }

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
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                value = CurrencyFormatter.format(reservation.totalAmount, reservation.currency),
                valueColor = MaterialTheme.colorScheme.onSurface
            )
            FolioSummaryMetric(
                label = "Paid",
                value = CurrencyFormatter.format(reservation.paidAmount, reservation.currency),
                valueColor = BedDeskTheme.extendedColors.positive
            )
            FolioSummaryMetric(
                label = "Balance Due",
                value = CurrencyFormatter.format(reservation.balanceDue, reservation.currency),
                valueColor = if (reservation.balanceDue > 0.0) {
                    BedDeskTheme.extendedColors.negative
                } else {
                    BedDeskTheme.extendedColors.positive
                }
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
                            tint = MaterialTheme.colorScheme.onErrorContainer,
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
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                "Pay Balance (${CurrencyFormatter.format(reservation.balanceDue, reservation.currency)})"
            } else {
                "Process Payment"
            }
        )
    }
    if (includeChrome) {
        Spacer(modifier = Modifier.height(16.dp))
    }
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
            text = "$prefix${CurrencyFormatter.format(transaction.amount, transaction.currency)}",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (transaction.isDebit) {
                MaterialTheme.colorScheme.onSurface
            } else {
                BedDeskTheme.extendedColors.positive
            }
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
    var propertyIdInput by remember(status.overridePropertyId) { mutableStateOf(status.overridePropertyId) }
    var showTechnicalDetails by remember { mutableStateOf(false) }
    var propertyIdError by remember(status.overridePropertyId) { mutableStateOf<String?>(null) }

    PmsModalSheet(
        title = "Property Connection",
        onDismiss = onDismiss,
        verticalSpacing = 12.dp
    ) {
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
                    text = if (status.apiKeyConfigured) "Property Connected" else "Connection Needed",
                    style = MaterialTheme.typography.titleSmall,
                    color = fgColor
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (status.apiKeyConfigured) {
                        "BedDesk is connected to your property and ready for front-desk operations."
                    } else {
                        "Your property connection is not set up yet. Contact your administrator to connect BedDesk to your live property."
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
                    text = "Enter your numeric Property ID if your account manages multiple properties.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        status.property?.let { prop ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Live Sync", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (status.mcpReachable) {
                        "Live property sync is active."
                    } else if (status.apiKeyConfigured) {
                        "Connected to your property."
                    } else {
                        "Waiting for property connection."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.mcpReachable) {
                        BedDeskTheme.extendedColors.positive
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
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
                Text("Refresh")
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { showTechnicalDetails = !showTechnicalDetails }
                .padding(vertical = 4.dp, horizontal = 2.dp)
                .testTag("connection_technical_details_toggle")
        ) {
            Text(
                text = if (showTechnicalDetails) "Hide technical details" else "Show technical details",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = if (showTechnicalDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(visible = showTechnicalDetails) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("connection_technical_details_content")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Credential: ${status.maskedApiKey}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Sync status: ${status.mcpStatusMessage}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (status.mcpTools.isNotEmpty()) {
                        Text(
                            text = "Available tools (${status.mcpTools.size}):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        status.mcpTools.take(12).forEach { tool ->
                            Text(
                                text = buildString {
                                    append("• ${tool.name}")
                                    if (tool.description.isNotBlank()) {
                                        append(" — ${tool.description}")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PmsModalSheet(
    title: String,
    onDismiss: () -> Unit,
    verticalSpacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            verticalArrangement = Arrangement.spacedBy(verticalSpacing)
        ) {
            SheetHeader(title = title, onDismiss = onDismiss)
            content()
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GuestAndStayDateFields(
    firstName: String,
    onFirstNameChange: (String) -> Unit,
    lastName: String,
    onLastNameChange: (String) -> Unit,
    email: String,
    onEmailChange: (String) -> Unit,
    phone: String,
    onPhoneChange: (String) -> Unit,
    checkInDate: String,
    onCheckInDateChange: (String) -> Unit,
    checkOutDate: String,
    onCheckOutDateChange: (String) -> Unit,
    requiredForBooking: Boolean,
    testTagPrefix: String,
    firstNameError: String? = null,
    lastNameError: String? = null,
    contactError: String? = null,
    checkInError: String? = null,
    checkOutError: String? = null,
    dateRangeError: String? = null,
    checkInFieldTestTag: String? = "${testTagPrefix}_date_checkin_input",
    checkInPickerButtonTestTag: String? = "${testTagPrefix}_date_checkin_picker_button",
    checkOutFieldTestTag: String? = "${testTagPrefix}_date_checkout_input",
    checkOutPickerButtonTestTag: String? = "${testTagPrefix}_date_checkout_picker_button",
    dateErrorTestTag: String? = "${testTagPrefix}_date_error_text"
) {
    val isCheckInError = (checkInDate.isNotBlank() && !PmsDateUtils.isValidIsoDate(checkInDate)) ||
        (checkInDate.isBlank() && checkOutDate.isNotBlank()) ||
        checkInError != null
    val isCheckOutError = (checkOutDate.isNotBlank() && !PmsDateUtils.isValidIsoDate(checkOutDate)) ||
        (checkOutDate.isBlank() && checkInDate.isNotBlank()) ||
        (dateRangeError != null && !isCheckInError) ||
        checkOutError != null
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AccessibleOutlinedTextField(
            value = firstName,
            onValueChange = onFirstNameChange,
            label = "First Name",
            required = requiredForBooking,
            errorText = firstNameError,
            singleLine = true,
            modifier = Modifier
                .weight(1f)
                .testTag("${testTagPrefix}_first_name_input")
        )
        AccessibleOutlinedTextField(
            value = lastName,
            onValueChange = onLastNameChange,
            label = "Last Name",
            required = requiredForBooking,
            errorText = lastNameError,
            singleLine = true,
            modifier = Modifier
                .weight(1f)
                .testTag("${testTagPrefix}_last_name_input")
        )
    }
    AccessibleOutlinedTextField(
        value = email,
        onValueChange = onEmailChange,
        label = "Guest Email",
        helperText = if (requiredForBooking) "Provide guest email or phone" else null,
        errorText = contactError,
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_email_input")
    )
    AccessibleOutlinedTextField(
        value = phone,
        onValueChange = onPhoneChange,
        label = "Guest Phone",
        helperText = if (requiredForBooking) "Required if guest email is blank" else null,
        errorText = contactError,
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_phone_input")
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PmsDatePickerField(
            value = checkInDate,
            onDateSelected = onCheckInDateChange,
            label = "Check-in",
            required = requiredForBooking,
            errorText = checkInError,
            semanticError = checkInError ?: if (isCheckInError) dateRangeError else null,
            isError = isCheckInError,
            initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(checkOutDate),
            fieldTestTag = checkInFieldTestTag,
            pickerButtonTestTag = checkInPickerButtonTestTag,
            modifier = Modifier.weight(1f)
        )
        PmsDatePickerField(
            value = checkOutDate,
            onDateSelected = onCheckOutDateChange,
            label = "Check-out",
            required = requiredForBooking,
            errorText = checkOutError,
            semanticError = checkOutError ?: if (isCheckOutError) dateRangeError else null,
            isError = isCheckOutError,
            initialDisplayedMonthMillis = PmsDateUtils.parseIsoDateToUtcMillis(checkInDate),
            fieldTestTag = checkOutFieldTestTag,
            pickerButtonTestTag = checkOutPickerButtonTestTag,
            modifier = Modifier.weight(1f)
        )
    }
    if (dateRangeError != null) {
        Text(
            text = dateRangeError,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = if (dateErrorTestTag != null) {
                Modifier.testTag(dateErrorTestTag)
            } else {
                Modifier
            }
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
    required: Boolean = false,
    placeholder: String = "YYYY-MM-DD",
    helperText: String? = null,
    errorText: String? = null,
    semanticError: String? = errorText,
    isError: Boolean = errorText != null,
    allowClear: Boolean = false,
    initialDisplayedMonthMillis: Long? = null,
    fieldTestTag: String? = null,
    pickerButtonTestTag: String? = null
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val displayLabel = if (required) "$label *" else label
    val supportingMessage = errorText ?: helperText?.takeIf { it.isNotBlank() }
    val effectiveIsError = isError || errorText != null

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
        label = {
            Text(
                text = displayLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        placeholder = { Text(placeholder) },
        supportingText = supportingMessage?.let { message ->
            {
                Text(
                    text = message,
                    color = if (errorText != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        },
        singleLine = true,
        isError = effectiveIsError,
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
        modifier = modifier
            .let { if (fieldTestTag != null) it.testTag(fieldTestTag) else it }
            .semantics {
                if (semanticError != null) {
                    error(semanticError)
                }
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
        SectionHeading(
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
