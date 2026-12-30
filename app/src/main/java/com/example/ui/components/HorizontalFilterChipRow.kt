package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun <T> HorizontalFilterChipRow(
    items: List<T>,
    selected: (T) -> Boolean,
    onSelect: (T) -> Unit,
    labelText: (T) -> String,
    modifier: Modifier = Modifier,
    sectionLabel: String? = null,
    labelSpacing: Dp = 4.dp,
    itemTestTag: ((T) -> String)? = null
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (sectionLabel != null) {
            Text(
                text = sectionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (labelSpacing > 0.dp) {
                Spacer(modifier = Modifier.height(labelSpacing))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items.forEach { item ->
                val chipModifier = itemTestTag?.let { Modifier.testTag(it(item)) } ?: Modifier
                FilterChip(
                    selected = selected(item),
                    onClick = { onSelect(item) },
                    label = { Text(labelText(item)) },
                    modifier = chipModifier
                )
            }
        }
    }
}
