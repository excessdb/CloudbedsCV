package com.example.data.model

import android.content.Context
import org.json.JSONObject

data class SavedCloudbedsConnection(
    val propertyId: String = "",
    val verifiedProperty: PropertySummary? = null
)

/** Store only the property selection. Authentication belongs to Firebase. */
class CloudbedsConnectionStore(context: Context?) {
    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        // Retire the pre-proxy credential without ever decrypting it on upgrade.
        prefs?.edit()?.remove(KEY_ENCRYPTED_API_KEY)?.remove(KEY_BUILD_CONFIG_SUPPRESSED)?.apply()
    }

    fun load(): SavedCloudbedsConnection {
        val storage = prefs ?: return SavedCloudbedsConnection()
        val propertyId = storage.getString(KEY_PROPERTY_ID, null).orEmpty().trim()
        val verified = storage.getString(KEY_VERIFIED_PROPERTY_JSON, null)
            ?.let(::parsePropertySummary)?.takeIf { it.propertyId == propertyId }
        return SavedCloudbedsConnection(propertyId, verified)
    }

    fun savePropertySelection(
        propertyId: String,
        verifiedProperty: PropertySummary?
    ) {
        val storage = prefs ?: return
        val cleanedPropertyId = propertyId.trim()
        val editor = storage.edit()
        if (cleanedPropertyId.isNotBlank()) {
            editor.putString(KEY_PROPERTY_ID, cleanedPropertyId)
        } else {
            editor.remove(KEY_PROPERTY_ID)
        }
        if (verifiedProperty != null) {
            editor.putString(KEY_VERIFIED_PROPERTY_JSON, serializePropertySummary(verifiedProperty))
        } else {
            editor.remove(KEY_VERIFIED_PROPERTY_JSON)
        }
        editor.apply()
    }

    fun clear() {
        val storage = prefs ?: return
        storage.edit()
            .remove(KEY_ENCRYPTED_API_KEY)
            .remove(KEY_PROPERTY_ID)
            .remove(KEY_VERIFIED_PROPERTY_JSON)
            .remove(KEY_BUILD_CONFIG_SUPPRESSED)
            .apply()
    }

    private fun serializePropertySummary(property: PropertySummary): String {
        return JSONObject().apply {
            put("propertyId", property.propertyId)
            put("propertyName", property.propertyName)
            put("currencyCode", property.currencyCode)
            put("currencySymbol", property.currencySymbol)
            put("timezone", property.timezone)
        }.toString()
    }

    private fun parsePropertySummary(raw: String): PropertySummary? {
        return runCatching {
            val json = JSONObject(raw)
            val id = json.optString("propertyId", "").trim()
            val name = json.optString("propertyName", "").trim()
            if (id.isBlank() && name.isBlank()) return null
            PropertySummary(
                propertyId = id,
                propertyName = name.ifBlank { "Cloudbeds Property" },
                currencyCode = json.optString("currencyCode", "USD").ifBlank { "USD" },
                currencySymbol = json.optString("currencySymbol", "$").ifBlank { "$" },
                timezone = json.optString("timezone", "")
            )
        }.getOrNull()
    }

    companion object {
        internal const val PREFS_NAME = "beddesk_cloudbeds_connection"
        internal const val KEY_ENCRYPTED_API_KEY = "encrypted_api_key_v1"
        internal const val KEY_PROPERTY_ID = "active_property_id_v1"
        internal const val KEY_VERIFIED_PROPERTY_JSON = "verified_property_v1"
        internal const val KEY_BUILD_CONFIG_SUPPRESSED = "build_config_key_suppressed_v1"
    }
}
