package com.example.ai

import android.os.SystemClock
import android.util.Log
import com.example.data.PmsDateUtils
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.BookingDraft
import com.example.data.model.PropertySummary
import com.example.data.model.RatePlan
import com.example.data.model.ReservationSummary
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "BedDeskAiOrchestrator"

enum class PmsIntent {
    SEARCH_RESERVATIONS,
    GET_RESERVATION_DETAILS,
    EDIT_RESERVATION,
    CHECK_IN,
    CHECK_OUT,
    CREATE_RESERVATION_GUIDE,
    SUBMIT_NEW_RESERVATION,
    LIST_RATE_PLANS,
    UPDATE_RATE_PLAN,
    PROCESS_PAYMENT,
    GET_PROPERTY_INFO,
    VIEW_DASHBOARD,
    MCP_TOOL_CALL,
    GENERAL_REPLY;

    companion object {
        fun fromString(raw: String): PmsIntent =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: GENERAL_REPLY
    }
}

data class BedDeskActionPlan(
    val intent: PmsIntent,
    val assistantMessage: String,
    val guestNameQuery: String = "",
    val reservationId: String = "",
    val checkInFrom: String = "",
    val checkInTo: String = "",
    val statusFilter: String = "",
    val editGuestFirstName: String = "",
    val editGuestLastName: String = "",
    val editGuestEmail: String = "",
    val editGuestPhone: String = "",
    val editStartDate: String = "",
    val editEndDate: String = "",
    val editStatus: String = "",
    val editNotes: String = "",
    val draftFirstName: String = "",
    val draftLastName: String = "",
    val draftEmail: String = "",
    val draftPhone: String = "",
    val draftCheckInDate: String = "",
    val draftCheckOutDate: String = "",
    val draftAdults: Int? = null,
    val draftChildren: Int? = null,
    val draftNights: Int? = null,
    val draftBedPreference: String = "",
    val draftRoomTypeName: String = "",
    val draftRatePlanName: String = "",
    val draftNotes: String = "",
    val readyToCreateBooking: Boolean = false,
    val rateId: String = "",
    val rateStartDate: String = "",
    val rateEndDate: String = "",
    val rateAmount: Double? = null,
    val minLos: Int? = null,
    val maxLos: Int? = null,
    val stopSell: Boolean? = null,
    val paymentAmount: Double? = null,
    val paymentType: String = "",
    val paymentDescription: String = "",
    val paymentIsDeposit: Boolean = false,
    val mcpToolName: String = "",
    val mcpToolArgsJson: String = "",
    val sentiment: String = "neutral"
)

open class BedDeskAiOrchestrator {

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-3.8-flash"
    }

    // Keep the structured schema compact and non-nullable to avoid constrained-decoding latency
    private val plannerSchema = Schema.obj(
        properties = mapOf(
            "intent" to Schema.enumeration(
                values = PmsIntent.entries.map { it.name },
                description = "Primary Cloudbeds PMS operation requested."
            ),
            "assistantMessage" to Schema.string(
                description = "Concise manager-facing response or next guided booking prompt."
            ),
            "reservationId" to Schema.string(description = "Cloudbeds reservationID"),
            "guestName" to Schema.string(description = "Guest full name or search filter"),
            "guestEmail" to Schema.string(description = "Guest email address"),
            "guestPhone" to Schema.string(description = "Guest phone number"),
            "startDate" to Schema.string(description = "Check-in or start date YYYY-MM-DD"),
            "endDate" to Schema.string(description = "Check-out or end date YYYY-MM-DD"),
            "status" to Schema.string(description = "confirmed, checked_in, checked_out, canceled"),
            "adults" to Schema.integer(description = "Number of adult guests"),
            "nights" to Schema.integer(description = "Number of nights requested for the stay"),
            "bedPreference" to Schema.string(description = "Requested bed setup, e.g. '1 bed', '2 beds', 'king', 'queen', 'twin'"),
            "roomTypeName" to Schema.string(description = "Room type name or ID"),
            "ratePlan" to Schema.string(description = "Rate plan name or rate ID"),
            "amount" to Schema.double(description = "Payment amount or nightly rate amount"),
            "minLos" to Schema.integer(description = "Minimum length of stay in nights for rate updates"),
            "maxLos" to Schema.integer(description = "Maximum length of stay in nights for rate updates"),
            "stopSell" to Schema.boolean(description = "True to enable stop-sell restriction, false to lift stop-sell"),
            "paymentType" to Schema.string(description = "visa, master, amex, cash, bank_transfer, credit"),
            "notes" to Schema.string(description = "Reservation notes, payment note, or MCP tool name"),
            "confirmed" to Schema.boolean(description = "True if confirming final booking creation or payment deposit"),
            "sentiment" to Schema.string(description = "Message tone/sentiment: neutral, positive, negative, or urgent")
        ),
        optionalProperties = listOf(
            "reservationId",
            "guestName",
            "guestEmail",
            "guestPhone",
            "startDate",
            "endDate",
            "status",
            "adults",
            "nights",
            "bedPreference",
            "roomTypeName",
            "ratePlan",
            "amount",
            "minLos",
            "maxLos",
            "stopSell",
            "paymentType",
            "notes",
            "confirmed",
            "sentiment"
        )
    )

    private val plannerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = DEFAULT_GEMINI_MODEL,
            generationConfig = generationConfig {
                temperature = 0.1f
                responseMimeType = "application/json"
                responseSchema = plannerSchema
            },
            systemInstruction = content {
                text(
                    """
                    You are BedDesk, an executive AI assistant for a hotel manager using Cloudbeds PMS and Cloudbeds MCP (https://developers.cloudbeds.com/mcp).
                    Map the manager's natural-language message to a structured Cloudbeds PMS action.
                    - Always resolve relative dates ('today', 'tonight', 'tomorrow', 'for 2 nights', 'this weekend', 'next Friday') using Today and Tomorrow from CONTEXT into YYYY-MM-DD startDate and endDate.
                    - For single-night or single-day rate queries like "today's rates" or "tomorrow's rates", set startDate to that date and endDate to startDate + 1 day.
                    - For stay durations like "tomorrow for 2 nights", set startDate to tomorrow, nights=2, and endDate to startDate + 2 days.
                    - SEARCH_RESERVATIONS / GET_RESERVATION_DETAILS: extract guestName, reservationId, startDate/endDate, status.
                    - CREATE_RESERVATION_GUIDE: for conversational booking requests (e.g. "book a room for 2 people in one bed for tomorrow for 2 nights") or follow-up replies providing guest name/email/phone/dates/room for an active booking draft. Extract adults, nights, bedPreference (e.g. "1 bed", "2 beds", "king"), startDate, endDate, roomTypeName, ratePlan, guestName, guestEmail, guestPhone.
                    - SUBMIT_NEW_RESERVATION: when the manager approves/confirms booking an active draft (e.g. "yes", "confirm", "book it", "go ahead", or "book it for Alex Rivera, alex@example.com") OR provides all required fields (guest name, email/phone, dates) and asks to book immediately. Set confirmed=true.
                    - CHECK_IN / CHECK_OUT / EDIT_RESERVATION: extract reservationId and any updated fields.
                    - LIST_RATE_PLANS / UPDATE_RATE_PLAN: extract ratePlan, startDate, endDate, amount, minLos, maxLos, stopSell.
                    - PROCESS_PAYMENT: extract reservationId, amount, paymentType, notes, confirmed (true if deposit).
                    - VIEW_DASHBOARD: when the manager asks for getDashboard, occupancy rates, daily summary, or today's dashboard overview.
                    - Never invent reservation IDs or confirmation numbers.
                    """.trimIndent()
                )
            }
        )
    }

    private val narrationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = DEFAULT_GEMINI_MODEL,
            systemInstruction = content {
                text(
                    """
                    You are BedDesk, a concise, authoritative hotel operations assistant for Cloudbeds PMS.
                    Summarize PMS actions clearly for a hotel manager in 1-3 short sentences without fluff.
                    """.trimIndent()
                )
            }
        )
    }

    open suspend fun planManagerAction(
        userMessage: String,
        recentHistory: List<Pair<String, String>>,
        property: PropertySummary?,
        selectedRatePlan: RatePlan?,
        activeDraft: BookingDraft?,
        recentReservations: List<ReservationSummary>,
        adminSettings: AdminAutomationSettings = AdminAutomationSettings()
    ): Result<BedDeskActionPlan> {
        return try {
            val startMs = SystemClock.elapsedRealtime()
            val tzId = property?.timezone?.takeIf { it.isNotBlank() }
            val todayIso = PmsDateUtils.todayIso(tzId)
            val todayLabel = PmsDateUtils.todayWithWeekday(tzId)
            val tomorrowIso = PmsDateUtils.addDaysIso(todayIso, 1)
            val contextSummary = buildString {
                appendLine("Today: $todayLabel")
                appendLine("Tomorrow: $tomorrowIso")
                appendLine("Tone preference: ${adminSettings.assistantTone.label} — ${adminSettings.assistantTone.guidance}")
                if (adminSettings.automationsEnabled && adminSettings.autoTranslateEnabled) {
                    appendLine("Translation enabled: Understand any input language and write assistantMessage in ${adminSettings.preferredLanguage}.")
                }
                if (adminSettings.propertyKnowledgeSource.isNotBlank()) {
                    appendLine("Property knowledge & policies: ${adminSettings.propertyKnowledgeSource.take(500)}")
                }
                if (adminSettings.automationsEnabled && adminSettings.sentimentEscalationEnabled) {
                    appendLine("Sentiment check enabled: set sentiment='negative' or 'urgent' if the message reports an angry guest, complaint, safety/billing issue, or escalation.")
                }
                property?.let {
                    appendLine("Property: ${it.propertyName} (ID=${it.propertyId}, ${it.currencyCode}, tz=${it.timezone.ifBlank { "default" }})")
                }
                selectedRatePlan?.let {
                    appendLine("Selected rate plan: ${it.name} (ID=${it.rateId})")
                }
                activeDraft?.let {
                    appendLine(
                        "Active booking draft: name='${it.guestFirstName} ${it.guestLastName}', email='${it.guestEmail}', phone='${it.guestPhone}', dates='${it.checkInDate}..${it.checkOutDate}', adults=${it.adults}, bedPref='${it.bedPreference}', room='${it.roomTypeName}', rate='${it.ratePlanName}', quotedTotal=${it.quotedTotalAmount ?: "none"}, substitution='${it.substitutionNote}', missing=[${it.missingFields().joinToString(", ")}]"
                    )
                }
                if (recentReservations.isNotEmpty()) {
                    appendLine("Recent reservations:")
                    recentReservations.take(4).forEach { r ->
                        appendLine("- #${r.reservationId} ${r.guestName} (${r.status.apiValue}, ${r.checkInDate}..${r.checkOutDate})")
                    }
                }
                if (recentHistory.isNotEmpty()) {
                    appendLine("Recent messages:")
                    recentHistory.takeLast(4).forEach { (role, msg) ->
                        appendLine("$role: ${msg.take(160)}")
                    }
                }
            }

            val prompt = "CONTEXT:\n$contextSummary\nMANAGER REQUEST:\n$userMessage"

            val response = withTimeout(60_000L) {
                plannerModel.generateContent(prompt)
            }
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            Log.d(TAG, "AI plan generated in ${elapsedMs}ms")

            val rawJson = response.text ?: throw IllegalStateException("Gemini returned an empty response.")
            Result.success(parsePlanJson(rawJson))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI planning timed out", e)
            Result.failure(Exception("AI request timed out after 60 seconds. Please try again.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI planning failed", e)
            Result.failure(e)
        }
    }

    open fun streamConciseReply(prompt: String): Flow<String> = flow {
        val sb = StringBuilder()
        try {
            withTimeout(60_000L) {
                narrationModel.generateContentStream(prompt).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        sb.append(piece)
                        emit(sb.toString())
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Streaming reply timed out", e)
            throw Exception("AI streaming reply timed out after 60 seconds. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Streaming reply failed", e)
            throw e
        }
    }

    internal fun parsePlanJson(jsonString: String): BedDeskActionPlan {
        val json = JSONObject(jsonString)
        fun optStr(key: String): String =
            if (json.isNull(key) || !json.has(key)) "" else json.optString(key, "").trim()

        fun optIntOrNull(key: String): Int? =
            if (json.isNull(key) || !json.has(key)) null else json.optInt(key)

        fun optDoubleOrNull(key: String): Double? =
            if (json.isNull(key) || !json.has(key)) null else json.optDouble(key).takeIf { !it.isNaN() }

        fun optBooleanOrNull(key: String): Boolean? =
            if (json.isNull(key) || !json.has(key)) null else json.optBoolean(key)

        val intent = PmsIntent.fromString(optStr("intent"))
        val guestName = optStr("guestName")
        val nameParts = guestName.split(Regex("\\s+")).filter { it.isNotBlank() }
        val firstName = nameParts.firstOrNull().orEmpty()
        val lastName = if (nameParts.size > 1) nameParts.drop(1).joinToString(" ") else ""

        val email = optStr("guestEmail")
        val phone = optStr("guestPhone")
        val startDate = optStr("startDate")
        val endDate = optStr("endDate")
        val status = optStr("status")
        val roomTypeName = optStr("roomTypeName")
        val ratePlan = optStr("ratePlan")
        val amount = optDoubleOrNull("amount")
        val paymentType = optStr("paymentType")
        val notes = optStr("notes")
        val confirmed = json.optBoolean("confirmed", false)

        return BedDeskActionPlan(
            intent = intent,
            assistantMessage = optStr("assistantMessage").ifBlank { "Working on that now." },
            guestNameQuery = guestName,
            reservationId = optStr("reservationId"),
            checkInFrom = startDate,
            checkInTo = endDate,
            statusFilter = status,
            editGuestFirstName = firstName,
            editGuestLastName = lastName,
            editGuestEmail = email,
            editGuestPhone = phone,
            editStartDate = startDate,
            editEndDate = endDate,
            editStatus = status,
            editNotes = notes,
            draftFirstName = firstName,
            draftLastName = lastName,
            draftEmail = email,
            draftPhone = phone,
            draftCheckInDate = startDate,
            draftCheckOutDate = endDate,
            draftAdults = optIntOrNull("adults"),
            draftNights = optIntOrNull("nights"),
            draftBedPreference = optStr("bedPreference"),
            draftRoomTypeName = roomTypeName,
            draftRatePlanName = ratePlan,
            draftNotes = notes,
            readyToCreateBooking = confirmed,
            rateId = ratePlan,
            rateStartDate = startDate,
            rateEndDate = endDate,
            rateAmount = amount,
            minLos = optIntOrNull("minLos"),
            maxLos = optIntOrNull("maxLos"),
            stopSell = optBooleanOrNull("stopSell"),
            paymentAmount = amount,
            paymentType = paymentType,
            paymentDescription = notes,
            paymentIsDeposit = confirmed && intent == PmsIntent.PROCESS_PAYMENT,
            mcpToolName = if (intent == PmsIntent.MCP_TOOL_CALL) notes else "",
            sentiment = optStr("sentiment").ifBlank { "neutral" }
        )
    }
}
