package com.example.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.example.ui.state.MessageSender

/**
 * Shared Jetpack Compose accessibility semantics helpers aligned with:
 * - WCAG 2.2 SC 4.1.3 Status Messages (techniques ARIA22, ARIA19, ARIA23)
 * - WCAG 2.2 SC 1.3.1 Info and Relationships (techniques G115, G117)
 * - WCAG 2.2 SC 4.1.2 Name, Role, Value (technique G135)
 */
fun Modifier.politeLiveRegion(mergeDescendants: Boolean = false): Modifier =
    semantics(mergeDescendants = mergeDescendants) {
        liveRegion = LiveRegionMode.Polite
    }

fun Modifier.assertiveLiveRegion(mergeDescendants: Boolean = false): Modifier =
    semantics(mergeDescendants = mergeDescendants) {
        liveRegion = LiveRegionMode.Assertive
    }

fun Modifier.statusLiveRegion(
    isError: Boolean = false,
    mergeDescendants: Boolean = false
): Modifier = if (isError) {
    assertiveLiveRegion(mergeDescendants = mergeDescendants)
} else {
    politeLiveRegion(mergeDescendants = mergeDescendants)
}

fun Modifier.loadingActionSemantics(
    actionLabel: String,
    isLoading: Boolean,
    loadingStateDescription: String
): Modifier = semantics {
    contentDescription = actionLabel
    if (isLoading) {
        stateDescription = loadingStateDescription
    }
}

fun Modifier.chatMessageBubbleSemantics(sender: MessageSender): Modifier =
    semantics(mergeDescendants = true) {
        contentDescription = chatSenderLabel(sender)
    }

fun chatSenderLabel(sender: MessageSender): String = when (sender) {
    MessageSender.USER -> "You"
    MessageSender.ASSISTANT -> "BedDesk"
}

fun formatAssistantReplyAnnouncement(
    text: String,
    toolBadge: String? = null
): String {
    val cleanText = text.trim()
    if (cleanText.isEmpty()) return ""
    val cleanBadge = toolBadge?.trim().orEmpty()
    return if (cleanBadge.isNotEmpty()) {
        "BedDesk, $cleanBadge: $cleanText"
    } else {
        "BedDesk: $cleanText"
    }
}
