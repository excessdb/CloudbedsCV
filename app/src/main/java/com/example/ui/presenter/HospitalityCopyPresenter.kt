package com.example.ui.presenter

import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.Locale
import org.json.JSONException

data class PresentedError(
    val chatSummary: String,
    val badge: String,
    val title: String,
    val guidance: String,
    val technicalDetails: String?
)

/**
 * Shared presenter that translates raw Cloudbeds API operations, payment keys,
 * AI model identifiers, and backend errors into plain hospitality language.
 */
object HospitalityCopyPresenter {

    const val ASSISTANT_BADGE = "Assistant"
    const val PROPERTY_TOOLS_BADGE = "Property Tools"

    private val operationBadges: Map<String, String> = mapOf(
        "getreservation" to "Reservation Lookup",
        "getreservations" to "Reservation Search",
        "postreservation" to "New Reservation",
        "putreservation" to "Reservation Update",
        "putreservation (check-in)" to "Guest Check-In",
        "putreservation (check-out)" to "Guest Check-Out",
        "getrateplans" to "Rate Plans",
        "postrate" to "Rate Update",
        "gethoteldetails" to "Property Details",
        "postpayment" to "Payment Update",
        "getdashboard" to "Daily Summary",
        "dashboard" to "Daily Summary",
        "mcp" to PROPERTY_TOOLS_BADGE
    )

    private val paymentMethodLabels: Map<String, String> = mapOf(
        "visa" to "Visa",
        "master" to "Mastercard",
        "mastercard" to "Mastercard",
        "amex" to "American Express",
        "american_express" to "American Express",
        "cash" to "Cash",
        "bank_transfer" to "Bank Transfer",
        "credit" to "Credit Card",
        "credit_card" to "Credit Card"
    )

    fun badgeForOperation(operation: String): String {
        val cleaned = operation.trim()
        if (cleaned.isBlank()) return ASSISTANT_BADGE
        val normalized = cleaned.lowercase(Locale.US)
        operationBadges[normalized]?.let { return it }

        val withoutPrefix = normalized
            .removePrefix("cloudbeds · ")
            .removePrefix("cloudbeds ")
            .trim()
        operationBadges[withoutPrefix]?.let { return it }

        if (normalized.startsWith("mcp") || normalized.contains("cloudbeds mcp")) {
            return PROPERTY_TOOLS_BADGE
        }
        return ASSISTANT_BADGE
    }

    fun badgeForAiReply(): String = ASSISTANT_BADGE

    fun formatBadge(rawBadge: String): String {
        val cleaned = rawBadge.trim()
        if (cleaned.isBlank()) return ASSISTANT_BADGE
        val normalized = cleaned.lowercase(Locale.US)
        if (normalized.contains("gemini") || normalized == "ai error") {
            return ASSISTANT_BADGE
        }
        if (normalized.startsWith("cloudbeds · ") ||
            normalized.startsWith("mcp ·") ||
            normalized.startsWith("cloudbeds mcp") ||
            operationBadges.containsKey(normalized)
        ) {
            return badgeForOperation(cleaned)
        }
        return cleaned
    }

    fun paymentMethodLabel(rawKey: String): String {
        val normalized = rawKey.trim().lowercase(Locale.US)
        if (normalized.isBlank()) return "Payment"
        paymentMethodLabels[normalized]?.let { return it }
        return normalized
            .replace("_", " ")
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                }
            }
    }

    fun connectionSubtitle(propertyName: String, isConnected: Boolean): String {
        val cleanName = propertyName.trim().ifBlank { "Your Property" }
        val statusText = if (isConnected) "Connected" else "Connection needed"
        return "$cleanName · $statusText"
    }

    private val httpStatusPattern = Regex("""\(HTTP (\d{3})""")

    /**
     * True when a write may have reached the property system but no clear answer came back,
     * so repeating it could charge a guest or book a room twice.
     */
    fun isOutcomeUnknown(err: Throwable): Boolean {
        // These fail before anything is sent
        if (err is UnknownHostException || err is ConnectException) return false
        if (err is IOException || err is JSONException) return true
        val message = err.message.orEmpty()
        val status = httpStatusPattern.find(message)?.groupValues?.get(1)?.toInt() ?: return false
        return status == 408 || status >= 500 || (status in 200..299 && "non-JSON" in message)
    }

    fun presentApiError(operation: String, err: Throwable): PresentedError {
        val normalized = operation.trim().lowercase(Locale.US)
        val rawMessage = err.localizedMessage?.trim().orEmpty()
        val badge = badgeForOperation(operation)

        val outcomeUnknown = (normalized == "postpayment" || normalized == "postreservation") &&
            isOutcomeUnknown(err)

        val (chatSummary, title, defaultGuidance) = when {
            outcomeUnknown && normalized == "postpayment" -> Triple(
                "I could not confirm whether that payment went through.",
                "Payment status unknown",
                "Check the reservation balance and folio in Cloudbeds before collecting or recording this payment again."
            )
            outcomeUnknown -> Triple(
                "I could not confirm whether that reservation was created.",
                "Reservation status unknown",
                "Search for the reservation before trying again, so the room is not booked twice."
            )
            normalized == "postpayment" -> Triple(
                "I could not record that payment.",
                "Could not record payment",
                "Confirm the payment details with the guest and try again, or choose another payment method."
            )
            normalized == "getreservation" -> Triple(
                "I could not load that reservation right now.",
                "Could not load reservation",
                "Check the reservation number and try again in a moment."
            )
            normalized == "getreservations" -> Triple(
                "I could not search reservations right now.",
                "Could not search reservations",
                "Try adjusting your search filters or check your property connection."
            )
            normalized == "postreservation" -> Triple(
                "I could not create that reservation.",
                "Could not create reservation",
                "Verify the guest details, stay dates, and room availability, then try again."
            )
            normalized == "putreservation (check-in)" -> Triple(
                "I could not check in that guest.",
                "Could not check in guest",
                "Confirm the reservation status and room assignment, then try again."
            )
            normalized == "putreservation (check-out)" -> Triple(
                "I could not check out that guest.",
                "Could not check out guest",
                "Confirm the guest folio and reservation status, then try again."
            )
            normalized == "putreservation" -> Triple(
                "I could not update that reservation.",
                "Could not update reservation",
                "Check the reservation details and try saving your changes again."
            )
            normalized == "getrateplans" -> Triple(
                "I could not load rate plans right now.",
                "Could not load rate plans",
                "Try refreshing rate plans or check your property connection."
            )
            normalized == "postrate" -> Triple(
                "I could not update that rate plan.",
                "Could not update rate plan",
                "Verify the date range and rate values, then try again."
            )
            normalized == "gethoteldetails" -> Triple(
                "I could not load property details right now.",
                "Could not load property details",
                "Check your property connection and try again."
            )
            normalized == "getdashboard" -> Triple(
                "I could not refresh today's summary right now.",
                "Could not load daily summary",
                "Try refreshing in a moment or check your property connection."
            )
            normalized.startsWith("mcp") -> Triple(
                "I could not complete that property tool request.",
                "Could not complete request",
                "Please try again or check your property connection."
            )
            else -> Triple(
                "I could not complete that front-desk request.",
                "Action could not be completed",
                "Please try again or check your property connection."
            )
        }

        // Generic "try again" advice would be unsafe when the write may already have happened
        val guidance = if (outcomeUnknown) {
            defaultGuidance
        } else {
            buildActionableGuidance(
                normalizedOperation = normalized,
                rawMessage = rawMessage,
                defaultGuidance = defaultGuidance
            )
        }

        val technicalDetails = buildString {
            append("Reference: ")
            append(rawMessage.ifBlank { err.javaClass.simpleName })
            if (operation.isNotBlank()) {
                append(" · Operation: ")
                append(operation.trim())
            }
        }

        return PresentedError(
            chatSummary = chatSummary,
            badge = badge,
            title = title,
            guidance = guidance,
            technicalDetails = technicalDetails
        )
    }

    fun presentAiError(err: Throwable): PresentedError {
        val raw = err.localizedMessage?.trim().takeIf { !it.isNullOrBlank() } ?: err.javaClass.simpleName
        return PresentedError(
            chatSummary = "I could not understand or process that request right now.",
            badge = ASSISTANT_BADGE,
            title = "Assistant temporarily unavailable",
            guidance = "Try sending your message again in a moment, or use the quick action buttons below.",
            technicalDetails = "Reference: $raw"
        )
    }

    fun presentUnexpectedError(err: Throwable): PresentedError {
        val raw = err.localizedMessage?.trim().takeIf { !it.isNullOrBlank() } ?: err.javaClass.simpleName
        return PresentedError(
            chatSummary = "Something went wrong while handling your request.",
            badge = ASSISTANT_BADGE,
            title = "Action could not be completed",
            guidance = "Please try again. If the issue continues, share the technical details below with support.",
            technicalDetails = "Reference: $raw"
        )
    }

    fun presentConnectionError(err: Throwable): PresentedError {
        val raw = err.localizedMessage?.trim().takeIf { !it.isNullOrBlank() } ?: err.javaClass.simpleName
        val lower = raw.lowercase(Locale.US)
        val guidance = when {
            // Our own form validation, already in plain language
            raw.startsWith("Please enter") -> raw
            err is IOException ->
                "Could not reach Cloudbeds. Check your internet connection and try again."
            lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") ||
                lower.contains("api key") || lower.contains("access") ->
                "Cloudbeds did not accept that API key or property ID. Check that the key belongs to " +
                    "an active admin user with access to this property."
            else -> "Could not verify that connection. Check the API key and property ID, then try again."
        }
        return PresentedError(
            chatSummary = "Could not connect your property.",
            badge = PROPERTY_TOOLS_BADGE,
            title = "Could not connect",
            guidance = guidance,
            technicalDetails = "Reference: $raw".takeIf { raw != guidance }
        )
    }

    fun presentDashboardError(rawError: String): PresentedError {
        val cleaned = rawError.trim()
        val guidance = buildActionableGuidance(
            normalizedOperation = "getdashboard",
            rawMessage = cleaned,
            defaultGuidance = "Today's occupancy and arrival counts could not be refreshed. Try again or check your property connection."
        )
        return PresentedError(
            chatSummary = "Could not refresh today's summary.",
            badge = "Daily Summary",
            title = "Could not load daily summary",
            guidance = guidance,
            technicalDetails = cleaned.takeIf { it.isNotBlank() }?.let { "Reference: $it" }
        )
    }

    private fun buildActionableGuidance(
        normalizedOperation: String,
        rawMessage: String,
        defaultGuidance: String
    ): String {
        val lower = rawMessage.lowercase(Locale.US)
        return when {
            normalizedOperation == "postpayment" &&
                (lower.contains("http 402") || lower.contains("(402)") || lower.contains("declined")) ->
                "The payment processor rejected this card. Confirm the card details with the guest or choose another payment method."
            lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") ||
                lower.contains("access_token") || lower.contains("api key") ->
                "Your property connection needs attention. Open Property Connection to verify access or contact your administrator."
            lower.contains("429") || lower.contains("rate limit") || lower.contains("too many requests") ->
                "The property system is temporarily busy. Wait a moment and try again."
            lower.contains("timeout") || lower.contains("unable to resolve host") ||
                lower.contains("network") || lower.contains("connect") ->
                "Could not reach the property system. Check your internet connection and try again."
            lower.contains("404") || lower.contains("not found") ->
                "That record could not be found in your property system. Double-check the details and try again."
            else -> defaultGuidance
        }
    }
}
