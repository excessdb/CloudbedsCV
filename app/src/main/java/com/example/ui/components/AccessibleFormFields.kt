package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Shared accessible wrapper around Material 3 [OutlinedTextField].
 *
 * Requires a non-empty [label] so every text input exposes a persistent visible and programmatic
 * label to TalkBack and Compose semantics tests. Maps [errorText] to Material 3 error styling,
 * inline [supportingText], and [androidx.compose.ui.semantics.SemanticsProperties.Error].
 */
@Composable
fun AccessibleOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    required: Boolean = false,
    helperText: String? = null,
    errorText: String? = null,
    placeholder: String? = null,
    placeholderMaxLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    enabled: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    textStyle: TextStyle = LocalTextStyle.current,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors()
) {
    require(label.isNotBlank()) { "AccessibleOutlinedTextField requires a non-blank label." }

    val displayLabel = if (required) "$label *" else label
    val supportingMessage = errorText ?: helperText?.takeIf { it.isNotBlank() }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = displayLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        placeholder = placeholder?.takeIf { it.isNotBlank() }?.let { text ->
            {
                Text(
                    text = text,
                    maxLines = placeholderMaxLines,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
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
        isError = errorText != null,
        enabled = enabled,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        shape = shape,
        colors = colors,
        modifier = modifier.semantics {
            if (errorText != null) {
                error(errorText)
            }
        }
    )
}

/**
 * Displays a concise legend explaining `*` required-field markers above form inputs.
 */
@Composable
fun RequiredFieldsLegend(
    modifier: Modifier = Modifier,
    text: String = "Fields marked with * are required."
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

/**
 * Displays a submit-time form error summary announced politely via Compose live region semantics.
 */
@Composable
fun FormErrorSummary(
    errors: List<String>,
    modifier: Modifier = Modifier,
    title: String = "Please review the highlighted fields:"
) {
    if (errors.isEmpty()) return

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            }
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            errors.distinct().forEach { errorMessage ->
                Text(
                    text = "• $errorMessage",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}
