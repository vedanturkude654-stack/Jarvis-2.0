package com.jarvis.assistant.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jarvis.assistant.data.JarvisPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists multi-provider AI settings with per-provider encrypted API keys using Android Keystore
 * (`EncryptedSharedPreferences` AES-256-GCM / AES-256-SIV). Never hardcodes or logs API keys.
 */
class AiProviderStore(
    context: Context,
    private val legacyPreferences: JarvisPreferences? = null
) {
    private val appContext = context.applicationContext
    private val plainPrefs: SharedPreferences =
        appContext.getSharedPreferences(PLAIN_PREFS_NAME, Context.MODE_PRIVATE)
    private val securePrefs: SharedPreferences = createEncryptedPrefs(appContext)

    private val _activePreset = MutableStateFlow(
        AiProviderPreset.fromId(plainPrefs.getString(KEY_ACTIVE_PROVIDER, null))
    )
    val activePreset: StateFlow<AiProviderPreset> = _activePreset.asStateFlow()

    private val _activeModel = MutableStateFlow(getModelFor(_activePreset.value))
    val activeModel: StateFlow<String> = _activeModel.asStateFlow()

    private val _activeBaseUrl = MutableStateFlow(getBaseUrlFor(_activePreset.value))
    val activeBaseUrl: StateFlow<String> = _activeBaseUrl.asStateFlow()

    fun getActiveConfig(): AiProviderConfig {
        val preset = _activePreset.value
        return AiProviderConfig(
            provider = preset,
            baseUrl = getBaseUrlFor(preset),
            apiKey = getApiKeyFor(preset),
            model = getModelFor(preset)
        )
    }

    fun getBaseUrlFor(preset: AiProviderPreset): String {
        val stored = plainPrefs.getString(urlKey(preset), null)?.trim().orEmpty()
        return AiProviderErrorClassifier.normalizeBaseUrl(stored.ifEmpty { preset.defaultBaseUrl })
    }

    fun getModelFor(preset: AiProviderPreset): String {
        val stored = plainPrefs.getString(modelKey(preset), null)?.trim().orEmpty()
        return stored.ifEmpty { preset.defaultModel }
    }

    fun getApiKeyFor(preset: AiProviderPreset): String {
        val stored = runCatching { securePrefs.getString(apiKeySlot(preset), null) }
            .getOrNull()
            ?.let(AiProviderErrorClassifier::sanitizeKey)
            .orEmpty()
        if (stored.isNotEmpty()) return stored
        // Reuse existing Gemini key from JarvisPreferences automatically when Gemini is selected.
        if (preset == AiProviderPreset.GEMINI) {
            return legacyPreferences?.getApiKey().orEmpty()
        }
        return ""
    }

    fun hasApiKeyFor(preset: AiProviderPreset): Boolean = getApiKeyFor(preset).isNotBlank()

    /** True when the active provider has a valid URL, required key, and model (if non-Gemini). */
    fun hasUsableActiveConfig(): Boolean {
        val cfg = getActiveConfig()
        if (!AiProviderErrorClassifier.isValidHttpUrl(cfg.baseUrl)) return false
        if (cfg.provider == AiProviderPreset.GEMINI) {
            return cfg.apiKey.isNotBlank() || (legacyPreferences?.hasStoredApiKey() == true)
        }
        if (cfg.model.isBlank()) return false
        return !cfg.provider.requiresApiKey || cfg.apiKey.isNotBlank()
    }

    fun maskKey(key: String): String =
        if (key.isBlank()) "not set" else if (key.length <= 4) "••••" else "••••" + key.takeLast(4)

    fun saveConfig(preset: AiProviderPreset, rawBaseUrl: String, rawApiKey: String?, rawModel: String) {
        val cleanUrl = AiProviderErrorClassifier.normalizeBaseUrl(
            rawBaseUrl.ifBlank { preset.defaultBaseUrl }
        )
        val cleanModel = rawModel.trim()

        plainPrefs.edit()
            .putString(KEY_ACTIVE_PROVIDER, preset.id)
            .putString(urlKey(preset), cleanUrl)
            .putString(modelKey(preset), cleanModel)
            .apply()

        if (rawApiKey != null) {
            val cleanKey = AiProviderErrorClassifier.sanitizeKey(rawApiKey)
            if (cleanKey.isNotEmpty()) {
                securePrefs.edit().putString(apiKeySlot(preset), cleanKey).apply()
                if (preset == AiProviderPreset.GEMINI) {
                    legacyPreferences?.saveApiKey(cleanKey)
                }
            }
        }

        _activePreset.value = preset
        _activeBaseUrl.value = cleanUrl
        _activeModel.value = cleanModel
        AiProviderErrorClassifier.logInfo("store", "saved provider=${preset.id} model=${cleanModel.ifBlank { "(unset)" }}")
    }

    fun clearApiKey(preset: AiProviderPreset) {
        securePrefs.edit().remove(apiKeySlot(preset)).apply()
        if (preset == AiProviderPreset.GEMINI) {
            legacyPreferences?.clearApiKey()
        }
    }

    private fun urlKey(preset: AiProviderPreset) = "base_url_${preset.id}"
    private fun modelKey(preset: AiProviderPreset) = "model_${preset.id}"
    private fun apiKeySlot(preset: AiProviderPreset) = "api_key_${preset.id}"

    companion object {
        private const val PLAIN_PREFS_NAME = "jarvis_ai_providers"
        private const val SECURE_PREFS_NAME = "jarvis_ai_providers_secure"
        private const val KEY_ACTIVE_PROVIDER = "active_provider"

        private fun createEncryptedPrefs(context: Context): SharedPreferences =
            runCatching {
                buildEncryptedPrefs(context)
            }.recoverCatching { err ->
                AiProviderErrorClassifier.logException("store", "keystore_recovery", err)
                context.deleteSharedPreferences(SECURE_PREFS_NAME)
                buildEncryptedPrefs(context)
            }.getOrElse {
                // Fail closed: never write API keys unencrypted to disk if Keystore is unavailable.
                AiProviderErrorClassifier.logInfo("store", "keystore_unavailable_using_ephemeral_memory")
                InMemorySharedPreferences()
            }

        private fun buildEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }
}

/** Fail-closed ephemeral SharedPreferences used only if device Android Keystore is irreparably broken. */
private class InMemorySharedPreferences : SharedPreferences {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Any>()
    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (map[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = key != null && map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = HashMap<String, Any?>()
        private var clear = false
        override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
        override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
        override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
        override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
        override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
        override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (clear) map.clear()
            pending.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
        }
    }
}
