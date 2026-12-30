package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.AssistantTone
import com.example.data.model.KeywordCommandRule
import com.example.data.model.RoomSubstitutionPolicy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminSettingsSheet(
    settings: AdminAutomationSettings,
    onDismiss: () -> Unit,
    onUpdateSettings: (AdminAutomationSettings) -> Unit,
    onAddKeywordRule: (String, String) -> Unit,
    onRemoveKeywordRule: (String) -> Unit,
    onResetDefaults: () -> Unit
) {
    var knowledgeDraft by rememberSaveable(settings.propertyKnowledgeSource) {
        mutableStateOf(settings.propertyKnowledgeSource)
    }
    var newTrigger by rememberSaveable { mutableStateOf("") }
    var newReply by rememberSaveable { mutableStateOf("") }
    var triggerError by remember { mutableStateOf<String?>(null) }
    var replyError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = {
            if (knowledgeDraft != settings.propertyKnowledgeSource) {
                onUpdateSettings(settings.copy(propertyKnowledgeSource = knowledgeDraft.trim()))
            }
            onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("admin_settings_sheet")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Advanced Admin Settings",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "AI booking policies, tone, translations, keywords & sentiment alerts",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        knowledgeDraft = ""
                        onResetDefaults()
                    },
                    modifier = Modifier.testTag("admin_reset_defaults_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 1. Master Automations Toggle
            AdminSettingToggleCard(
                title = "Enable AI Automations",
                subtitle = "Activate keyword commands, smart room quotes, translations & sentiment alerts",
                checked = settings.automationsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(automationsEnabled = it)) },
                testTag = "admin_automations_toggle"
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 2. Conversational Booking & Upsell Policy
            AdminSectionHeader(
                icon = Icons.Default.Hotel,
                title = "Booking & Room Substitution Policy"
            )
            Spacer(modifier = Modifier.height(8.dp))

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "When requested bed setup is unavailable",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    RoomSubstitutionPolicy.entries.forEach { policy ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.roomSubstitutionPolicy == policy,
                                onClick = {
                                    onUpdateSettings(settings.copy(roomSubstitutionPolicy = policy))
                                },
                                modifier = Modifier.testTag("admin_policy_${policy.name}")
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = policy.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = policy.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Instant Booking for Exact Matches",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Higher-priced room substitutions always ask confirmation first",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = settings.autoBookExactMatches,
                            onCheckedChange = {
                                onUpdateSettings(settings.copy(autoBookExactMatches = it))
                            },
                            modifier = Modifier.testTag("admin_auto_book_toggle")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 3. Tone, Translation & Content Sources
            AdminSectionHeader(
                icon = Icons.Default.Translate,
                title = "Tone, Translations & Content Source"
            )
            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Assistant Tone",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistantTone.entries.forEach { tone ->
                    FilterChip(
                        selected = settings.assistantTone == tone,
                        onClick = { onUpdateSettings(settings.copy(assistantTone = tone)) },
                        label = { Text(tone.label) },
                        modifier = Modifier.testTag("admin_tone_${tone.name}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            AdminSettingToggleCard(
                title = "Automatic Translations (Inbound & Outbound)",
                subtitle = "Detect non-English prompts and respond in your preferred language",
                checked = settings.autoTranslateEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(autoTranslateEnabled = it)) },
                testTag = "admin_translate_toggle"
            )

            if (settings.autoTranslateEnabled) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AdminAutomationSettings.supportedLanguages.forEach { lang ->
                        FilterChip(
                            selected = settings.preferredLanguage.equals(lang, ignoreCase = true),
                            onClick = { onUpdateSettings(settings.copy(preferredLanguage = lang)) },
                            label = { Text(lang) },
                            modifier = Modifier.testTag("admin_lang_$lang")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            AccessibleOutlinedTextField(
                value = knowledgeDraft,
                onValueChange = { knowledgeDraft = it },
                label = "Content Source / Property Policies",
                placeholder = "e.g. TripAdvisor URL, check-in 3 PM, late checkout $40, pet policy…",
                placeholderMaxLines = 2,
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_knowledge_input")
            )
            if (knowledgeDraft.trim() != settings.propertyKnowledgeSource.trim()) {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        onUpdateSettings(settings.copy(propertyKnowledgeSource = knowledgeDraft.trim()))
                    },
                    modifier = Modifier.testTag("admin_save_knowledge_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Property Context")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 4. Sentiment & Escalation Actions
            AdminSectionHeader(
                icon = Icons.Default.NotificationsActive,
                title = "Sentiment & Escalation Actions"
            )
            Spacer(modifier = Modifier.height(8.dp))
            AdminSettingToggleCard(
                title = "Flag Negative or Urgent Sentiment",
                subtitle = "Highlight frustrated guest requests or complaints with a manager escalation alert",
                checked = settings.sentimentEscalationEnabled,
                onCheckedChange = {
                    onUpdateSettings(settings.copy(sentimentEscalationEnabled = it))
                },
                testTag = "admin_sentiment_toggle"
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 5. Keywords & Commands
            AdminSectionHeader(
                icon = Icons.Default.Tag,
                title = "Keywords & Quick Commands"
            )
            Spacer(modifier = Modifier.height(8.dp))

            settings.keywordRules.forEach { rule ->
                KeywordRuleRow(
                    rule = rule,
                    onDelete = if (rule.isBuiltIn) null else ({ onRemoveKeywordRule(rule.trigger) })
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Add Custom Keyword Rule",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    RequiredFieldsLegend(
                        modifier = Modifier.testTag("admin_keyword_required_legend")
                    )
                    val keywordErrors = listOfNotNull(triggerError, replyError)
                    if (keywordErrors.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        FormErrorSummary(
                            errors = keywordErrors,
                            modifier = Modifier.testTag("admin_keyword_error_summary")
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    AccessibleOutlinedTextField(
                        value = newTrigger,
                        onValueChange = {
                            newTrigger = it
                            if (triggerError != null) triggerError = null
                        },
                        label = "Trigger phrase or /command",
                        required = true,
                        errorText = triggerError,
                        placeholder = "e.g. late checkout or /wifi",
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_keyword_trigger_input")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    AccessibleOutlinedTextField(
                        value = newReply,
                        onValueChange = {
                            newReply = it
                            if (replyError != null) replyError = null
                        },
                        label = "Automated reply",
                        required = true,
                        errorText = replyError,
                        placeholder = "e.g. Late checkout until 1 PM is $40 subject to availability.",
                        placeholderMaxLines = 2,
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_keyword_reply_input")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            val nextTriggerError = FormValidation.validateRequiredText(
                                newTrigger,
                                "Trigger phrase or /command"
                            )
                            val nextReplyError = FormValidation.validateRequiredText(
                                newReply,
                                "Automated reply"
                            )
                            triggerError = nextTriggerError
                            replyError = nextReplyError
                            if (nextTriggerError == null && nextReplyError == null) {
                                onAddKeywordRule(newTrigger.trim(), newReply.trim())
                                newTrigger = ""
                                newReply = ""
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_add_keyword_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Keyword Automation")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (knowledgeDraft.trim() != settings.propertyKnowledgeSource.trim()) {
                        onUpdateSettings(settings.copy(propertyKnowledgeSource = knowledgeDraft.trim()))
                    }
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_settings_done_button")
            ) {
                Text("Done")
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun AdminSectionHeader(
    icon: ImageVector,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AdminSettingToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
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
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

@Composable
private fun KeywordRuleRow(
    rule: KeywordCommandRule,
    onDelete: (() -> Unit)?
) {
    val displayAction = when (rule.replyOrAction) {
        AdminAutomationSettings.ACTION_DASHBOARD -> "Runs Today's Occupancy & Check-Ins Dashboard"
        AdminAutomationSettings.ACTION_RATES -> "Loads Today's Live Rate Plans"
        AdminAutomationSettings.ACTION_ARRIVALS -> "Lists Today's Confirmed Arrivals"
        AdminAutomationSettings.ACTION_BOOK -> "Starts Conversational Booking"
        else -> rule.replyOrAction
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rule.trigger,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = displayAction,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_keyword_${rule.trigger}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete keyword rule ${rule.trigger}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
