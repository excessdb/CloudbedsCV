package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PmsDateUtils

private data class DateRangePreset(
    val key: String,
    val label: String,
    val startIso: String,
    val endIso: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StayDateRangeField(
    label: String,
    startDate: String,
    endDate: String,
    onRangeSelected: (startIso: String, endIso: String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Select dates",
    allowSameDay: Boolean = false,
    clearable: Boolean = false,
    showNights: Boolean = true,
    timezoneId: String? = null,
    fieldTestTag: String? = null,
    presetTagPrefix: String? = null
) {
    var showPickerDialog by remember { mutableStateOf(false) }

    val todayIso = remember(timezoneId) { PmsDateUtils.todayIso(timezoneId) }
    val presets = remember(todayIso) {
        val tomorrowIso = PmsDateUtils.addDaysIso(todayIso, 1)
        val (weekendStart, weekendEnd) = PmsDateUtils.weekendRangeIso(todayIso)
        listOf(
            DateRangePreset(
                key = "tonight",
                label = "Tonight",
                startIso = todayIso,
                endIso = tomorrowIso
            ),
            DateRangePreset(
                key = "tomorrow",
                label = "Tomorrow",
                startIso = tomorrowIso,
                endIso = PmsDateUtils.addDaysIso(tomorrowIso, 1)
            ),
            DateRangePreset(
                key = "weekend",
                label = "This Weekend",
                startIso = weekendStart,
                endIso = weekendEnd
            ),
            DateRangePreset(
                key = "next_7_days",
                label = "Next 7 Days",
                startIso = todayIso,
                endIso = PmsDateUtils.addDaysIso(todayIso, 7)
            )
        )
    }

    val validationError = remember(startDate, endDate, allowSameDay) {
        if (allowSameDay) {
            val startClean = startDate.trim()
            val endClean = endDate.trim()
            val startMs = if (startClean.isNotEmpty()) PmsDateUtils.parseIsoDateToUtcMillis(startClean) else null
            val endMs = if (endClean.isNotEmpty()) PmsDateUtils.parseIsoDateToUtcMillis(endClean) else null
            when {
                startClean.isNotEmpty() && startMs == null -> "Start date must be a valid YYYY-MM-DD date."
                endClean.isNotEmpty() && endMs == null -> "End date must be a valid YYYY-MM-DD date."
                startMs != null && endMs != null && endMs < startMs -> "End date must be on or after start date."
                else -> null
            }
        } else {
            PmsDateUtils.validateStayDateRange(
                checkInDate = startDate,
                checkOutDate = endDate,
                allowBothBlank = true
            )
        }
    }
    val isInvalidRange = validationError != null

    val displayText = remember(startDate, endDate, showNights) {
        PmsDateUtils.formatDateRangeLabel(startDate, endDate, showNights = showNights)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isInvalidRange) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )

        val fieldModifier = Modifier
            .fillMaxWidth()
            .then(if (fieldTestTag != null) Modifier.testTag(fieldTestTag) else Modifier)
            .clickable { showPickerDialog = true }

        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                width = 1.dp,
                color = if (isInvalidRange) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.outline
                }
            ),
            modifier = fieldModifier
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = null,
                    tint = if (isInvalidRange) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = displayText.ifBlank { placeholder },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (displayText.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                    color = if (displayText.isNotBlank()) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (clearable && (startDate.isNotBlank() || endDate.isNotBlank())) {
                    IconButton(
                        onClick = { onRangeSelected("", "") },
                        modifier = Modifier
                            .size(24.dp)
                            .then(
                                if (fieldTestTag != null) {
                                    Modifier.testTag("${fieldTestTag}_clear")
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear dates",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        if (validationError != null) {
            Text(
                text = validationError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = if (fieldTestTag != null) {
                    Modifier.testTag("${fieldTestTag}_error")
                } else {
                    Modifier
                }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { preset ->
                val selected = startDate.trim() == preset.startIso && endDate.trim() == preset.endIso
                val chipTag = presetTagPrefix?.let { "${it}_${preset.key}" }
                FilterChip(
                    selected = selected,
                    onClick = { onRangeSelected(preset.startIso, preset.endIso) },
                    label = { Text(preset.label) },
                    modifier = if (chipTag != null) Modifier.testTag(chipTag) else Modifier
                )
            }
        }
    }

    if (showPickerDialog) {
        val initialStartMillis = remember(startDate) { PmsDateUtils.parseIsoDateToUtcMillis(startDate) }
        val initialEndMillis = remember(endDate, initialStartMillis) {
            if (initialStartMillis == null) {
                null
            } else {
                PmsDateUtils.parseIsoDateToUtcMillis(endDate)
                    ?.takeIf { it >= initialStartMillis }
            }
        }
        val pickerState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = initialStartMillis,
            initialSelectedEndDateMillis = initialEndMillis
        )

        DatePickerDialog(
            onDismissRequest = { showPickerDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedStartMillis = pickerState.selectedStartDateMillis
                        if (pickedStartMillis != null) {
                            val pickedStartIso = PmsDateUtils.utcMillisToIso(pickedStartMillis)
                            val pickedEndMillis = pickerState.selectedEndDateMillis
                            val pickedEndIso = when {
                                pickedEndMillis == null -> {
                                    if (allowSameDay) pickedStartIso else PmsDateUtils.addDaysIso(pickedStartIso, 1)
                                }
                                !allowSameDay && pickedEndMillis <= pickedStartMillis -> {
                                    PmsDateUtils.addDaysIso(pickedStartIso, 1)
                                }
                                allowSameDay && pickedEndMillis < pickedStartMillis -> {
                                    pickedStartIso
                                }
                                else -> PmsDateUtils.utcMillisToIso(pickedEndMillis)
                            }
                            onRangeSelected(pickedStartIso, pickedEndIso)
                        }
                        showPickerDialog = false
                    },
                    enabled = pickerState.selectedStartDateMillis != null,
                    modifier = Modifier.testTag("date_range_picker_confirm")
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPickerDialog = false },
                    modifier = Modifier.testTag("date_range_picker_cancel")
                ) {
                    Text("Cancel")
                }
            }
        ) {
            DateRangePicker(
                state = pickerState,
                title = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)
                    )
                },
                headline = {
                    val startPreview = pickerState.selectedStartDateMillis?.let { PmsDateUtils.utcMillisToIso(it) }.orEmpty()
                    val endPreview = pickerState.selectedEndDateMillis?.let { PmsDateUtils.utcMillisToIso(it) }.orEmpty()
                    val summary = PmsDateUtils.formatDateRangeLabel(
                        startIso = startPreview,
                        endIso = endPreview,
                        showNights = showNights
                    ).ifBlank { "Tap start and end dates" }
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                    )
                },
                showModeToggle = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(480.dp)
                    .testTag("m3_date_range_picker")
            )
        }
    }
}
