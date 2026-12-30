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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PAYMENT_SEARCH_FAILED =
    "Couldn't search Cloudbeds. Check your connection and try again."

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchReservationsSheet(
    timezoneId: String? = null,
    onDismiss: () -> Unit,
    onSearch: (ReservationSearchFilter) -> Unit,
    isProcessing: Boolean = false,
    errorMessage: String? = null,
    errorDetails: String? = null,
    onCheckConnection: () -> Unit = {}
) {
    var guestName by rememberSaveable { mutableStateOf("") }
    var reservationId by rememberSaveable { mutableStateOf("") }
    var checkInFrom by rememberSaveable { mutableStateOf("") }
    var checkInTo by rememberSaveable { mutableStateOf("") }
    var checkOutFrom by rememberSaveable { mutableStateOf("") }
    var checkOutTo by rememberSaveable { mutableStateOf("") }
    var showCheckOutRange by rememberSaveable { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf("") }

    // The range pickers only produce valid, ordered dates
    val submitSearch = {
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
    }

    PmsModalSheet(
        title = "Search Cloudbeds Reservations",
        onDismiss = onDismiss,
        verticalSpacing = 12.dp
    ) {
        if (!errorMessage.isNullOrBlank()) {
            SheetInlineErrorBanner(
                title = "Could not search reservations",
                message = "$errorMessage Your search filters are still here.",
                technicalDetails = errorDetails,
                isBusy = isProcessing,
                onRetry = submitSearch,
                onCheckConnection = onCheckConnection
            )
        }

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
            onClick = submitSearch,
            enabled = !isProcessing,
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
    ) -> Unit,
    isProcessing: Boolean = false,
    errorMessage: String? = null,
    errorDetails: String? = null,
    onCheckConnection: () -> Unit = {}
) {
    var firstName by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.guestFirstName) }
    var lastName by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.guestLastName) }
    var email by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.guestEmail) }
    var phone by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.guestPhone) }
    var startDate by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.checkInDate) }
    var endDate by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.checkOutDate) }
    var startDateError by remember { mutableStateOf<String?>(null) }
    var endDateError by remember { mutableStateOf<String?>(null) }
    var status by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.status.apiValue) }
    var notes by rememberSaveable(reservation.reservationId) { mutableStateOf(reservation.notes) }

    val submitEdit = {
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
    }

    val datesValid = remember(startDate, endDate) {
        (startDate.isBlank() && endDate.isBlank()) || PmsDateUtils.isValidStayRange(startDate, endDate)
    }

    PmsModalSheet(
        title = "Edit Reservation #${reservation.reservationId}",
        onDismiss = onDismiss,
        verticalSpacing = 10.dp
    ) {
        if (!errorMessage.isNullOrBlank()) {
            SheetInlineErrorBanner(
                title = "Could not save changes",
                message = "$errorMessage Your edits are still here.",
                technicalDetails = errorDetails,
                isBusy = isProcessing,
                onRetry = submitEdit,
                onCheckConnection = onCheckConnection
            )
        }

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
            checkOutDate = endDate,
            onDateRangeSelected = { start, end ->
                startDate = start
                endDate = end
                if (startDateError != null) startDateError = null
                if (endDateError != null) endDateError = null
            },
            requiredForBooking = false,
            testTagPrefix = "edit",
            timezoneId = timezoneId,
            dateFieldTestTag = "edit_stay_date_range_field",
            datePresetTagPrefix = "edit_stay_preset",
            dateError = startDateError ?: endDateError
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
                    label = { Text(st.displayLabel) },
                    modifier = Modifier.testTag("edit_status_chip_${st.apiValue}")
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
            onClick = submitEdit,
            enabled = datesValid && !isProcessing,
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
    isLoadingRoomTypes: Boolean = false,
    roomTypesError: String? = null,
    timezoneId: String? = null,
    onFetchRoomTypes: (startDate: String?, endDate: String?) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
    onSaveDraft: (BookingDraft) -> Unit,
    onSubmitBooking: (BookingDraft) -> Unit,
    isProcessing: Boolean = false,
    errorMessage: String? = null,
    errorDetails: String? = null,
    onCheckConnection: () -> Unit = {}
) {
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

    var firstNameError by remember { mutableStateOf<String?>(null) }
    var lastNameError by remember { mutableStateOf<String?>(null) }
    var contactError by remember { mutableStateOf<String?>(null) }
    var checkInError by remember { mutableStateOf<String?>(null) }
    var checkOutError by remember { mutableStateOf<String?>(null) }
    var roomTypeError by remember { mutableStateOf<String?>(null) }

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
        roomTypeId = selectedRoomId.trim(),
        roomTypeName = selectedRoomName,
        ratePlanId = selectedRateId,
        ratePlanName = selectedRateName,
        notes = notes.trim()
    )

    val hasValidStayDates = remember(checkIn, checkOut) {
        PmsDateUtils.isValidStayRange(checkIn, checkOut)
    }

    PmsModalSheet(
        title = "New Reservation Details",
        onDismiss = onDismiss,
        verticalSpacing = 10.dp
    ) {
        val submitBooking = {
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
                onSubmitBooking(buildCurrentDraft())
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            SheetInlineErrorBanner(
                title = "Could not create booking",
                message = "$errorMessage Your booking details are still here.",
                technicalDetails = errorDetails,
                isBusy = isProcessing,
                onRetry = submitBooking,
                onCheckConnection = onCheckConnection
            )
        }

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
            checkOutDate = checkOut,
            onDateRangeSelected = { start, end ->
                checkIn = start
                checkOut = end
                if (checkInError != null) checkInError = null
                if (checkOutError != null) checkOutError = null
            },
            requiredForBooking = true,
            testTagPrefix = "booking",
            timezoneId = timezoneId,
            dateFieldTestTag = "booking_stay_date_range_field",
            datePresetTagPrefix = "booking_stay_preset",
            firstNameError = firstNameError,
            lastNameError = lastNameError,
            contactError = contactError,
            dateError = checkInError ?: checkOutError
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

        Text(
            text = "Room Type *",
            style = MaterialTheme.typography.labelMedium,
            color = if (roomTypeError != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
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
                                if (roomTypeError != null) roomTypeError = null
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
        roomTypeError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("booking_room_type_error")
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
                onClick = submitBooking,
                enabled = !isProcessing,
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
    recentReservations: List<ReservationSummary> = emptyList(),
    onSearchReservations: suspend (String) -> Result<List<ReservationSummary>> = { Result.success(emptyList()) },
    onDismiss: () -> Unit,
    onSubmitPayment: (
        reservationId: String,
        amount: Double,
        paymentType: String,
        description: String?,
        isDeposit: Boolean
    ) -> Unit,
    isProcessing: Boolean = false,
    errorMessage: String? = null,
    errorDetails: String? = null,
    onCheckConnection: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()

    // IDs are saveable so a rotation keeps the chosen guest along with the typed amount
    var selectedReservationId by rememberSaveable(reservation?.reservationId) {
        mutableStateOf(reservation?.reservationId)
    }
    var lastChosenId by rememberSaveable(reservation?.reservationId) {
        mutableStateOf(reservation?.reservationId)
    }
    var pickedReservation by remember(reservation) { mutableStateOf(reservation) }
    var searchQuery by rememberSaveable(reservation?.reservationId) { mutableStateOf("") }
    var liveResults by remember { mutableStateOf<List<ReservationSummary>>(emptyList()) }
    var isSearchingLive by remember { mutableStateOf(false) }
    var liveSearchError by remember { mutableStateOf<String?>(null) }
    val selectedReservation = pickedReservation?.takeIf { it.reservationId == selectedReservationId }
        ?: recentReservations.firstOrNull { it.reservationId == selectedReservationId }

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
    var reservationIdError by remember { mutableStateOf<String?>(null) }
    var amountError by remember { mutableStateOf<String?>(null) }

    fun selectReservation(res: ReservationSummary) {
        val switchedGuest = lastChosenId != null && lastChosenId != res.reservationId
        if (res.balanceDue > 0.0) {
            amountText = String.format(java.util.Locale.US, "%.2f", res.balanceDue)
        } else if (switchedGuest) {
            // Never carry one guest's amount over to another
            amountText = ""
        }
        pickedReservation = res
        selectedReservationId = res.reservationId
        lastChosenId = res.reservationId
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
                onFailure = {
                    liveSearchError = PAYMENT_SEARCH_FAILED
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
        isSearchingLive = false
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
                onFailure = {
                    liveSearchError = PAYMENT_SEARCH_FAILED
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

    val submitPayment = {
        val chosen = selectedReservation
        val cleanedAmount = amountText.trim().removePrefix("$")
        val nextResErr = if (chosen == null) "Select a reservation before posting payment." else null
        val nextAmountErr = FormValidation.validatePositiveDecimal(cleanedAmount, "Amount")
        reservationIdError = nextResErr
        amountError = nextAmountErr
        if (chosen != null && nextAmountErr == null) {
            onSubmitPayment(
                chosen.reservationId,
                cleanedAmount.toDouble(),
                paymentType,
                note.trim().takeIf { it.isNotBlank() },
                isDeposit
            )
        }
    }

    PmsModalSheet(
        title = "Process Cloudbeds Payment",
        onDismiss = onDismiss,
        verticalSpacing = 14.dp
    ) {
        if (!errorMessage.isNullOrBlank()) {
            SheetInlineErrorBanner(
                title = "Could not post payment",
                message = "$errorMessage Your payment details are still here.",
                technicalDetails = errorDetails,
                isBusy = isProcessing,
                onRetry = submitPayment,
                onCheckConnection = onCheckConnection
            )
        }

        RequiredFieldsLegend(
            modifier = Modifier.testTag("payment_required_legend")
        )

        FormErrorSummary(
            errors = listOfNotNull(reservationIdError, amountError),
            modifier = Modifier.testTag("payment_error_summary")
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Select Reservation *",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            OutlinedTextField(
                value = searchQuery,
                onValueChange = {
                    searchQuery = it
                    // Results from an earlier query must not sit under the new one
                    liveResults = emptyList()
                    liveSearchError = null
                    if (selectedReservation != null && it.isNotBlank()) {
                        selectedReservationId = null
                    }
                    if (reservationIdError != null) reservationIdError = null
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
                                onClick = { selectedReservationId = null },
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
                                    .clickable {
                                        selectReservation(res)
                                        if (reservationIdError != null) reservationIdError = null
                                        if (amountError != null) amountError = null
                                    }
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
                                            MaterialTheme.colorScheme.tertiary
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else if (!isSearchingLive && liveSearchError == null) {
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
            placeholder = "Optional note for shift audit...",
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("payment_note_input")
        )

        val parsedAmount = amountText.trim().removePrefix("$").toDoubleOrNull()
        val chosenRes = selectedReservation
        Button(
            onClick = submitPayment,
            enabled = !isProcessing && chosenRes != null && parsedAmount != null && parsedAmount > 0.0,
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

@OptIn(ExperimentalLayoutApi::class)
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
    ) -> Unit,
    isProcessing: Boolean = false,
    errorMessage: String? = null,
    errorDetails: String? = null,
    onCheckConnection: () -> Unit = {}
) {
    val defaultStart = remember(timezoneId) { PmsDateUtils.todayIso(timezoneId) }
    val defaultEnd = remember(defaultStart) { PmsDateUtils.addDaysIso(defaultStart, 1) }

    // Fields start blank: only what the manager enters is sent, so other dates keep their values
    var startDate by rememberSaveable(ratePlan.rateId) { mutableStateOf(defaultStart) }
    var endDate by rememberSaveable(ratePlan.rateId) { mutableStateOf(defaultEnd) }
    var rateAmountText by rememberSaveable(ratePlan.rateId) { mutableStateOf("") }
    var minLosText by rememberSaveable(ratePlan.rateId) { mutableStateOf("") }
    var maxLosText by rememberSaveable(ratePlan.rateId) { mutableStateOf("") }
    var stopSell by rememberSaveable(ratePlan.rateId) { mutableStateOf<Boolean?>(null) }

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
    val hasAnyUpdate = parsedRate != null || parsedMinLos != null || parsedMaxLos != null || stopSell != null
    val canSubmit = hasValidRange && hasAnyUpdate && !rateInvalid && !minLosInvalid && !maxLosInvalid && !losOrderInvalid

    val submitRateUpdate = {
        if (canSubmit) {
            // The picker reads as check-in to check-out, but Cloudbeds rate end dates are inclusive
            val lastNight = if (endDate > startDate) PmsDateUtils.addDaysIso(endDate, -1) else startDate
            onSubmitRateUpdate(
                ratePlan.rateId,
                startDate.trim(),
                lastNight.trim(),
                parsedRate,
                parsedMinLos,
                parsedMaxLos,
                stopSell
            )
        }
    }

    PmsModalSheet(
        title = "Edit Rate Plan",
        onDismiss = onDismiss,
        verticalSpacing = 12.dp
    ) {
        if (!errorMessage.isNullOrBlank()) {
            SheetInlineErrorBanner(
                title = "Could not update rate plan",
                message = "$errorMessage Your changes are still here.",
                technicalDetails = errorDetails,
                isBusy = isProcessing,
                onRetry = submitRateUpdate,
                onCheckConnection = onCheckConnection
            )
        }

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
                    ratePlan.minLos?.let { add("Min LOS: ${it}n") }
                    ratePlan.maxLos?.let { add("Max LOS: ${it}n") }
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

        Text(
            text = "Applies to the nights shown, so the last date works like a check-out day. " +
                "Leave a field blank to keep its current value.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = rateAmountText,
            onValueChange = { rateAmountText = it },
            label = { Text("Nightly Rate (${ratePlan.currency})") },
            placeholder = { Text("Unchanged") },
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
                placeholder = { Text("Unchanged") },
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
                placeholder = { Text("Unchanged") },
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

        Text(
            text = "Stop Sell",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple(null, "No change", "edit_rate_stop_sell_keep"),
                Triple(true, "Stop new bookings", "edit_rate_stop_sell_on"),
                Triple(false, "Reopen bookings", "edit_rate_stop_sell_off")
            ).forEach { (value, label, tag) ->
                FilterChip(
                    selected = stopSell == value,
                    onClick = { stopSell = value },
                    label = { Text(label) },
                    modifier = Modifier.testTag(tag)
                )
            }
        }

        Button(
            onClick = submitRateUpdate,
            enabled = canSubmit && !isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("submit_rate_plan_update_button")
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Updating…")
            } else {
                Text("Update Rate Plan")
            }
        }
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

@Composable
fun ConnectionStatusSheet(
    status: CloudbedsConnectionStatus,
    isTestingConnection: Boolean = false,
    connectionError: String? = null,
    connectionErrorDetails: String? = null,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onApplyPropertyId: (String) -> Unit = {},
    onSignIn: (email: String, password: String) -> Unit = { _, _ -> },
    onSignOut: () -> Unit = {},
    onClearError: () -> Unit = {},
    isRefreshing: Boolean = false,
    refreshError: String? = null
) {
    // Keep the password in this composition only, never in saved instance state.
    var staffEmailInput by remember(status.staffSignedIn) { mutableStateOf("") }
    var staffPasswordInput by remember(status.staffSignedIn) { mutableStateOf("") }
    var passwordVisible by remember(status.staffSignedIn) { mutableStateOf(false) }
    var propertyIdInput by rememberSaveable(status.staffSignedIn, status.overridePropertyId, status.property?.propertyId) {
        mutableStateOf(
            status.overridePropertyId.ifBlank { status.property?.propertyId.orEmpty() }
        )
    }
    var showTechnicalDetails by remember { mutableStateOf(false) }
    var propertyIdError by remember(status.staffSignedIn, status.overridePropertyId, status.property?.propertyId) {
        mutableStateOf<String?>(null)
    }

    val verifySelection: () -> Unit = {
        val nextError = FormValidation.validateOptionalNumericPropertyId(propertyIdInput)
        propertyIdError = nextError
        if (nextError == null && status.apiKeyConfigured && !isTestingConnection) {
            onApplyPropertyId(propertyIdInput.trim())
        }
    }

    PmsModalSheet(
        title = "Property Connection",
        onDismiss = onDismiss,
        verticalSpacing = 16.dp,
        columnModifier = Modifier.testTag("connection_status_sheet")
    ) {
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
                MaterialTheme.colorScheme.secondaryContainer
            },
            border = BorderStroke(
                1.dp,
                if (status.apiKeyConfigured) {
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("connection_status_card")
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = if (status.apiKeyConfigured) {
                        Icons.Filled.CheckCircle
                    } else {
                        Icons.Filled.VpnKey
                    },
                    contentDescription = null,
                    tint = if (status.apiKeyConfigured) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = when {
                            !status.proxyConfigured -> "Property Connection Setup Required"
                            !status.staffSignedIn -> "Staff Sign-In Required"
                            status.property != null -> "Connected to Live Property"
                            else -> "Authenticated PMS Proxy Active"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = if (status.apiKeyConfigured) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    )
                    val detailLine = if (status.apiKeyConfigured) {
                        val prop = status.property
                        if (prop != null) {
                            buildList {
                                add(prop.propertyName)
                                if (prop.propertyId.isNotBlank()) add("Property ID ${prop.propertyId}")
                                if (prop.currencyCode.isNotBlank()) add(prop.currencyCode)
                                if (prop.timezone.isNotBlank()) add(prop.timezone)
                            }.joinToString(" · ")
                        } else {
                            "Verify your property below to continue."
                        }
                    } else {
                        if (status.proxyConfigured) {
                            "Use your staff account to connect to your property."
                        } else {
                            "Ask your administrator to configure the secure property connection."
                        }
                    }
                    Text(
                        text = detailLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.apiKeyConfigured) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    )
                }
            }
        }

        if (status.proxyConfigured || status.staffSignedIn) {
            // Staff Authentication (Firebase Auth)
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("staff_auth_section")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Staff Authentication",
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (status.staffSignedIn) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Signed in as",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = status.staffEmail?.takeIf { it.isNotBlank() } ?: "Authorized Staff Account",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.testTag("staff_signed_in_email")
                                )
                            }
                            OutlinedButton(
                                onClick = onSignOut,
                                enabled = !isTestingConnection,
                                modifier = Modifier.testTag("staff_sign_out_button")
                            ) {
                                Text("Sign Out")
                            }
                        }
                    } else {
                        status.authErrorMessage?.takeIf { it.isNotBlank() }?.let { errMsg ->
                            Text(
                                text = errMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("staff_auth_error")
                            )
                        }
                        OutlinedTextField(
                            value = staffEmailInput,
                            onValueChange = { staffEmailInput = it },
                            label = { Text("Staff Email") },
                            placeholder = { Text("staff@example.com") },
                            singleLine = true,
                            enabled = !status.isSigningIn,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_email_input")
                        )
                        OutlinedTextField(
                            value = staffPasswordInput,
                            onValueChange = { staffPasswordInput = it },
                            label = { Text("Password") },
                            singleLine = true,
                            enabled = !status.isSigningIn,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.testTag("staff_password_visibility_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) {
                                            Icons.Default.VisibilityOff
                                        } else {
                                            Icons.Default.Visibility
                                        },
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_password_input")
                        )
                        Button(
                            onClick = {
                                val passwordToSubmit = staffPasswordInput
                                staffPasswordInput = ""
                                passwordVisible = false
                                onSignIn(staffEmailInput.trim(), passwordToSubmit)
                            },
                            enabled = !status.isSigningIn && staffEmailInput.isNotBlank() && staffPasswordInput.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_sign_in_button")
                        ) {
                            if (status.isSigningIn) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Signing In…")
                            } else {
                                Text("Sign In")
                            }
                        }
                    }
                }
            }
        }

        if (!connectionError.isNullOrBlank()) {
            SheetInlineErrorBanner(
                title = "Could not connect",
                message = connectionError,
                isBusy = isTestingConnection || isRefreshing,
                onRetry = if (status.apiKeyConfigured) verifySelection else onRefresh,
                onCheckConnection = null,
                technicalDetails = connectionErrorDetails,
                bannerTestTag = "connection_error_banner",
                retryTestTag = "connection_retry_button"
            )
        }

        if (status.apiKeyConfigured) {
            AccessibleOutlinedTextField(
                value = propertyIdInput,
                onValueChange = {
                    propertyIdInput = it
                    if (propertyIdError != null) propertyIdError = null
                    if (connectionError != null) onClearError()
                },
                label = "Property ID (Optional)",
                placeholder = "e.g. 31200",
                helperText = "Leave blank to auto-detect, or enter a numeric property ID. Only verified selections are saved.",
                errorText = propertyIdError,
                singleLine = true,
                enabled = !isTestingConnection,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("connection_property_id_input")
            )

            Button(
                onClick = verifySelection,
                enabled = !isTestingConnection,
                shape = MaterialTheme.shapes.extraSmall,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("test_and_connect_button")
            ) {
                if (isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Verifying Connection…")
                } else {
                    Text(
                        text = "Test & Save Connection",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Keep connection diagnostics available without exposing staff tokens.
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mcp_hub_status_row"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val mcpLabel = if (status.mcpReachable) {
                "MCP Hub Status · Connected (${status.mcpTools.size} tools)"
            } else {
                "MCP Hub Status · ${status.mcpStatusMessage}"
            }
            Text(
                text = mcpLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("refresh_mcp_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh connection and MCP status",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Default.Hub,
                    contentDescription = null,
                    tint = if (status.mcpReachable) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp)
                )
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
                        text = "Authentication: ${status.maskedApiKey}",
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
    columnModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = columnModifier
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
    checkOutDate: String,
    onDateRangeSelected: (start: String, end: String) -> Unit,
    requiredForBooking: Boolean,
    testTagPrefix: String,
    timezoneId: String? = null,
    dateFieldTestTag: String? = null,
    datePresetTagPrefix: String? = null,
    firstNameError: String? = null,
    lastNameError: String? = null,
    contactError: String? = null,
    dateError: String? = null
) {
    val hasContactInfo = email.isNotBlank() || phone.isNotBlank()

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

    if (requiredForBooking) {
        Text(
            text = "Guest Contact * (Email or Phone required)",
            style = MaterialTheme.typography.labelMedium,
            color = when {
                contactError != null -> MaterialTheme.colorScheme.error
                hasContactInfo -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.testTag("booking_contact_group_label")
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
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_phone_input")
    )

    StayDateRangeField(
        label = if (requiredForBooking) "Stay Dates *" else "Stay Dates",
        startDate = checkInDate,
        endDate = checkOutDate,
        onRangeSelected = onDateRangeSelected,
        placeholder = "Select check-in & check-out",
        allowSameDay = false,
        clearable = false,
        showNights = true,
        timezoneId = timezoneId,
        fieldTestTag = dateFieldTestTag,
        presetTagPrefix = datePresetTagPrefix
    )
    dateError?.let { err ->
        Text(
            text = err,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("${testTagPrefix}_stay_dates_error")
        )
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
    technicalDetails: String? = null,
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
            if (!technicalDetails.isNullOrBlank()) {
                TechnicalDetailsDisclosure(
                    details = technicalDetails,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    testTagPrefix = "sheet_"
                )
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
