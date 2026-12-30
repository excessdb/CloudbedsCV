package com.example.data.model

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SavedCloudbedsConnection(
    val apiKey: String = "",
    val propertyId: String = "",
    val verifiedProperty: PropertySummary? = null,
    val buildConfigKeySuppressed: Boolean = false
) {
    val hasSavedApiKey: Boolean
        get() = apiKey.isNotBlank()
}

interface ApiKeyCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String?
}

interface AesGcmKeyProvider {
    fun getOrCreateSecretKey(): SecretKey
}

class AndroidKeystoreKeyProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : AesGcmKeyProvider {
    override fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "beddesk_cloudbeds_api_key_aes_gcm_v1"
    }
}

class AesGcmApiKeyCipher(
    private val keyProvider: AesGcmKeyProvider = AndroidKeystoreKeyProvider()
) : ApiKeyCipher {

    override fun encrypt(plaintext: String): String {
        val secretKey = keyProvider.getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return VERSION_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun decrypt(ciphertext: String): String? {
        if (!ciphertext.startsWith(VERSION_PREFIX)) return null
        return runCatching {
            val payload = Base64.decode(ciphertext.removePrefix(VERSION_PREFIX), Base64.NO_WRAP)
            if (payload.size <= IV_LENGTH_BYTES) return null
            val iv = payload.copyOfRange(0, IV_LENGTH_BYTES)
            val encrypted = payload.copyOfRange(IV_LENGTH_BYTES, payload.size)
            val secretKey = keyProvider.getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrNull()
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION_PREFIX = "v1:"
        const val IV_LENGTH_BYTES = 12
        const val GCM_TAG_BITS = 128
    }
}

class CloudbedsConnectionStore(
    context: Context?,
    private val cipher: ApiKeyCipher = AesGcmApiKeyCipher()
) {
    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): SavedCloudbedsConnection {
        val storage = prefs ?: return SavedCloudbedsConnection()
        val encryptedKey = storage.getString(KEY_ENCRYPTED_API_KEY, null).orEmpty()
        val decryptedKey = if (encryptedKey.isNotBlank()) {
            cipher.decrypt(encryptedKey).orEmpty().trim()
        } else {
            ""
        }
        val propertyId = storage.getString(KEY_PROPERTY_ID, null).orEmpty().trim()
        val verifiedProperty = storage.getString(KEY_VERIFIED_PROPERTY_JSON, null)
            ?.let(::parsePropertySummary)
        val buildConfigSuppressed = storage.getBoolean(KEY_BUILD_CONFIG_SUPPRESSED, false)

        return SavedCloudbedsConnection(
            apiKey = decryptedKey,
            propertyId = propertyId,
            verifiedProperty = verifiedProperty,
            buildConfigKeySuppressed = buildConfigSuppressed
        )
    }

    fun loadApiKey(): String = load().apiKey

    fun hasSavedApiKey(): Boolean {
        val encrypted = prefs?.getString(KEY_ENCRYPTED_API_KEY, null).orEmpty()
        return encrypted.isNotBlank() && loadApiKey().isNotBlank()
    }

    fun resolveActiveApiKey(buildConfigFallback: () -> String): String {
        val saved = load()
        if (saved.apiKey.isNotBlank()) return saved.apiKey
        if (saved.buildConfigKeySuppressed) return ""
        return buildConfigFallback().trim()
    }

    fun save(
        apiKey: String,
        propertyId: String,
        verifiedProperty: PropertySummary?
    ) {
        val storage = prefs ?: return
        val cleanedKey = apiKey.trim()
        val cleanedPropertyId = propertyId.trim()
        val editor = storage.edit()
        if (cleanedKey.isNotBlank()) {
            editor.putString(KEY_ENCRYPTED_API_KEY, cipher.encrypt(cleanedKey))
            editor.putBoolean(KEY_BUILD_CONFIG_SUPPRESSED, false)
        }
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
            .putBoolean(KEY_BUILD_CONFIG_SUPPRESSED, true)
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
