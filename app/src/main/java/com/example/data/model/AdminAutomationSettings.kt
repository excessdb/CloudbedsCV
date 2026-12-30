package com.example.data.model

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

enum class RoomSubstitutionPolicy(val label: String, val description: String) {
    QUOTE_HIGHER_PRICED(
        label = "Quote Higher-Priced Room",
        description = "Note unavailability (e.g. only 2-bed rooms left) and automatically quote the higher-priced available room."
    ),
    QUOTE_LOWEST_AVAILABLE(
        label = "Quote Lowest Available",
        description = "Note unavailability and quote the lowest-priced available alternative."
    ),
    NOTIFY_ONLY(
        label = "Notify Only",
        description = "Explain what is unavailable without auto-selecting a substitute room."
    );

    companion object {
        fun fromName(raw: String?): RoomSubstitutionPolicy =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: QUOTE_HIGHER_PRICED
    }
}

enum class AssistantTone(val label: String, val guidance: String) {
    PROFESSIONAL(
        label = "Professional",
        guidance = "Use a formal, courteous, and precise hospitality tone."
    ),
    WARM_HOSPITALITY(
        label = "Warm & Friendly",
        guidance = "Use a welcoming, personable boutique-hotel hospitality tone."
    ),
    EXECUTIVE_CONCISE(
        label = "Executive Concise",
        guidance = "Be ultra-brief, direct, and action-oriented for busy front-desk managers."
    );

    companion object {
        fun fromName(raw: String?): AssistantTone =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: PROFESSIONAL
    }
}

data class KeywordCommandRule(
    val trigger: String,
    val replyOrAction: String,
    val isBuiltIn: Boolean = false
)

data class AdminAutomationSettings(
    val automationsEnabled: Boolean = true,
    val roomSubstitutionPolicy: RoomSubstitutionPolicy = RoomSubstitutionPolicy.QUOTE_HIGHER_PRICED,
    val autoBookExactMatches: Boolean = true,
    val assistantTone: AssistantTone = AssistantTone.PROFESSIONAL,
    val autoTranslateEnabled: Boolean = false,
    val preferredLanguage: String = "English",
    val propertyKnowledgeSource: String = "",
    val sentimentEscalationEnabled: Boolean = true,
    val keywordRules: List<KeywordCommandRule> = defaultKeywordRules()
) {
    companion object {
        const val ACTION_DASHBOARD = "ACTION:DASHBOARD"
        const val ACTION_RATES = "ACTION:RATES"
        const val ACTION_ARRIVALS = "ACTION:ARRIVALS"
        const val ACTION_BOOK = "ACTION:BOOK"

        val supportedLanguages = listOf("English", "Spanish", "French", "German", "Portuguese", "Japanese")

        fun defaultKeywordRules(): List<KeywordCommandRule> = listOf(
            KeywordCommandRule("/today", ACTION_DASHBOARD, isBuiltIn = true),
            KeywordCommandRule("/rates", ACTION_RATES, isBuiltIn = true),
            KeywordCommandRule("/arrivals", ACTION_ARRIVALS, isBuiltIn = true),
            KeywordCommandRule("/book", ACTION_BOOK, isBuiltIn = true)
        )
    }
}

open class AdminSettingsStore(context: Context?) {
    private val appContext = context?.applicationContext
    private val prefs by lazy {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    open fun load(): AdminAutomationSettings {
        val raw = prefs?.getString(KEY_SETTINGS_JSON, null) ?: return AdminAutomationSettings()
        return runCatching {
            val json = JSONObject(raw)
            val rulesArray = json.optJSONArray("keywordRules")
            val rules = if (rulesArray != null) {
                buildList {
                    for (i in 0 until rulesArray.length()) {
                        val item = rulesArray.optJSONObject(i) ?: continue
                        val trigger = item.optString("trigger", "").trim()
                        val reply = item.optString("replyOrAction", "").trim()
                        if (trigger.isNotBlank() && reply.isNotBlank()) {
                            add(
                                KeywordCommandRule(
                                    trigger = trigger,
                                    replyOrAction = reply,
                                    isBuiltIn = item.optBoolean("isBuiltIn", false)
                                )
                            )
                        }
                    }
                }.ifEmpty { AdminAutomationSettings.defaultKeywordRules() }
            } else {
                AdminAutomationSettings.defaultKeywordRules()
            }

            AdminAutomationSettings(
                automationsEnabled = json.optBoolean("automationsEnabled", true),
                roomSubstitutionPolicy = RoomSubstitutionPolicy.fromName(json.optString("roomSubstitutionPolicy")),
                autoBookExactMatches = json.optBoolean("autoBookExactMatches", true),
                assistantTone = AssistantTone.fromName(json.optString("assistantTone")),
                autoTranslateEnabled = json.optBoolean("autoTranslateEnabled", false),
                preferredLanguage = json.optString("preferredLanguage", "English").ifBlank { "English" },
                propertyKnowledgeSource = json.optString("propertyKnowledgeSource", ""),
                sentimentEscalationEnabled = json.optBoolean("sentimentEscalationEnabled", true),
                keywordRules = rules
            )
        }.getOrElse { AdminAutomationSettings() }
    }

    fun save(settings: AdminAutomationSettings) {
        val sharedPrefs = prefs ?: return
        val rulesArray = JSONArray().apply {
            settings.keywordRules.forEach { rule ->
                put(
                    JSONObject().apply {
                        put("trigger", rule.trigger)
                        put("replyOrAction", rule.replyOrAction)
                        put("isBuiltIn", rule.isBuiltIn)
                    }
                )
            }
        }
        val json = JSONObject().apply {
            put("automationsEnabled", settings.automationsEnabled)
            put("roomSubstitutionPolicy", settings.roomSubstitutionPolicy.name)
            put("autoBookExactMatches", settings.autoBookExactMatches)
            put("assistantTone", settings.assistantTone.name)
            put("autoTranslateEnabled", settings.autoTranslateEnabled)
            put("preferredLanguage", settings.preferredLanguage)
            put("propertyKnowledgeSource", settings.propertyKnowledgeSource)
            put("sentimentEscalationEnabled", settings.sentimentEscalationEnabled)
            put("keywordRules", rulesArray)
        }
        sharedPrefs.edit {
            putString(KEY_SETTINGS_JSON, json.toString())
        }
    }

    private companion object {
        const val PREFS_NAME = "beddesk_admin_settings"
        const val KEY_SETTINGS_JSON = "automation_settings_v1"
    }
}
