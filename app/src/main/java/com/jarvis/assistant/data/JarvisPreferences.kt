package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jarvis.assistant.persona.Persona
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stores settings locally and keeps API key + voiceprint exclusively in EncryptedSharedPreferences. */
class JarvisPreferences(context: Context) {

    private val appContext = context.applicationContext

    private val plainPrefs: SharedPreferences =
        appContext.getSharedPreferences(PLAIN_PREFS_NAME, Context.MODE_PRIVATE)

    private val securePrefs: SharedPreferences = createEncryptedPrefs(appContext)

    private val _selectedVoice = MutableStateFlow(loadEncryptedVoice())
    val selectedVoice: StateFlow<VoiceOption> = _selectedVoice.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_WAKE_WORD_ENABLED, true)
    )
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _wakeLanguageMode = MutableStateFlow(
        WakeLanguageMode.fromId(plainPrefs.getString(KEY_WAKE_LANGUAGE, null))
    )
    val wakeLanguageMode: StateFlow<WakeLanguageMode> = _wakeLanguageMode.asStateFlow()

    private val _wakeWordSensitivity = MutableStateFlow(
        plainPrefs.getFloat(KEY_WAKE_SENSITIVITY, DEFAULT_WAKE_SENSITIVITY)
            .coerceIn(0.20f, 0.90f)
    )
    val wakeWordSensitivity: StateFlow<Float> = _wakeWordSensitivity.asStateFlow()

    private val _darkTheme = MutableStateFlow(
        plainPrefs.getBoolean(KEY_DARK_THEME, true)
    )
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    // Persona handoffs and orb accent/arrival mode are ON by default; user can lock strict monochrome.
    private val _personaHandoffsEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_PERSONA_HANDOFFS, true)
    )
    val personaHandoffsEnabled: StateFlow<Boolean> = _personaHandoffsEnabled.asStateFlow()

    private val _personaAccentsEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_PERSONA_ACCENTS, true)
    )
    val personaAccentsEnabled: StateFlow<Boolean> = _personaAccentsEnabled.asStateFlow()

    private val _activePersona = MutableStateFlow(
        Persona.fromId(plainPrefs.getString(KEY_ACTIVE_PERSONA, null)) ?: Persona.JARVIS
    )
    val activePersona: StateFlow<Persona> = _activePersona.asStateFlow()

    private val _voiceLockEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_VOICE_LOCK_ENABLED, false)
    )
    val voiceLockEnabled: StateFlow<Boolean> = _voiceLockEnabled.asStateFlow()

    private val _voiceLockStrict = MutableStateFlow(
        plainPrefs.getBoolean(KEY_VOICE_LOCK_STRICT, false)
    )
    val voiceLockStrict: StateFlow<Boolean> = _voiceLockStrict.asStateFlow()

    private val _voiceLockThreshold = MutableStateFlow(
        plainPrefs.getFloat(KEY_VOICE_LOCK_THRESHOLD, DEFAULT_VOICE_LOCK_THRESHOLD)
    )
    val voiceLockThreshold: StateFlow<Float> = _voiceLockThreshold.asStateFlow()

    private val _gamingModeEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_GAMING_MODE, false)
    )
    val gamingModeEnabled: StateFlow<Boolean> = _gamingModeEnabled.asStateFlow()

    private val _visionModeEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_VISION_MODE, false)
    )
    val visionModeEnabled: StateFlow<Boolean> = _visionModeEnabled.asStateFlow()

    private val _notificationReaderEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_NOTIFICATION_READER, false)
    )
    val notificationReaderEnabled: StateFlow<Boolean> = _notificationReaderEnabled.asStateFlow()

    private val _openSearchInChrome = MutableStateFlow(
        plainPrefs.getBoolean(KEY_OPEN_SEARCH_IN_CHROME, false)
    )
    val openSearchInChrome: StateFlow<Boolean> = _openSearchInChrome.asStateFlow()

    // Enabled by default so high-pass rumble filtering & adaptive noise gating protect users in crowded areas.
    private val _crowdModeEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_CROWD_MODE_ENABLED, true)
    )
    val crowdModeEnabled: StateFlow<Boolean> = _crowdModeEnabled.asStateFlow()

    // Liquid Glass frosted UI and tactile haptic feedback enabled by default with user controls in Settings.
    private val _liquidGlassEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_LIQUID_GLASS_ENABLED, true)
    )
    val liquidGlassEnabled: StateFlow<Boolean> = _liquidGlassEnabled.asStateFlow()

    private val _liquidGlassIntensity = MutableStateFlow(
        plainPrefs.getFloat(KEY_LIQUID_GLASS_INTENSITY, DEFAULT_GLASS_INTENSITY)
    )
    val liquidGlassIntensity: StateFlow<Float> = _liquidGlassIntensity.asStateFlow()

    private val _hapticFeedbackEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_HAPTIC_FEEDBACK_ENABLED, true)
    )
    val hapticFeedbackEnabled: StateFlow<Boolean> = _hapticFeedbackEnabled.asStateFlow()

    // Full Transparent Crystal Glass UI: 0.dp pure clear default up to 22.dp frosted blur.
    private val _glassClarityBlurDp = MutableStateFlow(
        plainPrefs.getFloat(KEY_GLASS_CLARITY_BLUR_DP, DEFAULT_GLASS_CLARITY_BLUR_DP)
    )
    val glassClarityBlurDp: StateFlow<Float> = _glassClarityBlurDp.asStateFlow()

    private val _elasticBounceEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_ELASTIC_BOUNCE_ENABLED, true)
    )
    val elasticBounceEnabled: StateFlow<Boolean> = _elasticBounceEnabled.asStateFlow()

    private val _sfxMuted = MutableStateFlow(
        plainPrefs.getBoolean(KEY_SFX_MUTED, false)
    )
    val sfxMuted: StateFlow<Boolean> = _sfxMuted.asStateFlow()

    private val _hasApiKey = MutableStateFlow(hasStoredApiKey())
    val hasApiKey: StateFlow<Boolean> = _hasApiKey.asStateFlow()

    private val _maskedApiKey = MutableStateFlow(computeMaskedKey())
    val maskedApiKey: StateFlow<String> = _maskedApiKey.asStateFlow()

    fun getApiKey(): String? {
        val stored = runCatching { securePrefs.getString(KEY_GEMINI_API_KEY, null) }
            .onFailure { err ->
                runCatching {
                    android.util.Log.e("JarvisNet", "Failed reading stored API key: ${err.javaClass.simpleName}")
                }
            }
            .getOrNull()
            ?.trim()
            ?.replace(Regex("[\\r\\n\\s]+"), "")
            ?.takeIf { it.isNotEmpty() }
        if (stored != null) return stored
        return readBuildConfigKeyFallback()
    }

    fun hasStoredApiKey(): Boolean = getApiKey() != null

    fun saveApiKey(value: String) {
        val cleaned = value.trim().replace(Regex("[\\r\\n\\s]+"), "")
        if (cleaned.isEmpty()) {
            clearApiKey()
            return
        }
        securePrefs.edit().putString(KEY_GEMINI_API_KEY, cleaned).apply()
        _hasApiKey.value = true
        _maskedApiKey.value = mask(cleaned)
    }

    fun clearApiKey() {
        securePrefs.edit().remove(KEY_GEMINI_API_KEY).apply()
        val fallback = readBuildConfigKeyFallback()
        _hasApiKey.value = fallback != null
        _maskedApiKey.value = fallback?.let(::mask) ?: NOT_SET_LABEL
    }

    fun saveVoiceprintJson(json: String) {
        securePrefs.edit().putString(KEY_VOICEPRINT, json).apply()
    }

    fun getVoiceprintJson(): String? =
        runCatching { securePrefs.getString(KEY_VOICEPRINT, null) }.getOrNull()?.takeIf { it.isNotBlank() }

    fun clearVoiceprint() {
        securePrefs.edit().remove(KEY_VOICEPRINT).apply()
        setVoiceLockEnabled(false)
    }

    fun hasVoiceprint(): Boolean = getVoiceprintJson() != null

    fun getLockedVoiceName(): String = _selectedVoice.value.voiceName

    private fun loadEncryptedVoice(): VoiceOption {
        val secureRaw = runCatching { securePrefs.getString(KEY_VOICE, null) }.getOrNull()
        VoiceOption.fromName(secureRaw)?.let { return it }
        // One-time seamless migration from legacy plainPrefs into EncryptedSharedPreferences.
        val legacyRaw = plainPrefs.getString(KEY_VOICE, null)
        val migrated = VoiceOption.fromName(legacyRaw) ?: VoiceOption.DEFAULT
        runCatching {
            securePrefs.edit().putString(KEY_VOICE, migrated.voiceName).apply()
            if (legacyRaw != null) plainPrefs.edit().remove(KEY_VOICE).apply()
        }
        return migrated
    }

    fun setVoice(voice: VoiceOption) {
        runCatching {
            securePrefs.edit().putString(KEY_VOICE, voice.voiceName).apply()
        }
        _selectedVoice.value = voice
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_WAKE_WORD_ENABLED, enabled).apply()
        _wakeWordEnabled.value = enabled
    }

    fun setWakeLanguageMode(mode: WakeLanguageMode) {
        plainPrefs.edit().putString(KEY_WAKE_LANGUAGE, mode.id).apply()
        _wakeLanguageMode.value = mode
    }

    fun setDarkTheme(dark: Boolean) {
        plainPrefs.edit().putBoolean(KEY_DARK_THEME, dark).apply()
        _darkTheme.value = dark
    }

    fun setPersonaHandoffsEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_PERSONA_HANDOFFS, enabled).apply()
        _personaHandoffsEnabled.value = enabled
        if (!enabled) setActivePersona(Persona.JARVIS)
    }

    fun setPersonaAccentsEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_PERSONA_ACCENTS, enabled).apply()
        _personaAccentsEnabled.value = enabled
    }

    fun setActivePersona(persona: Persona) {
        plainPrefs.edit().putString(KEY_ACTIVE_PERSONA, persona.id).apply()
        _activePersona.value = persona
    }

    fun setVoiceLockEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_VOICE_LOCK_ENABLED, enabled).apply()
        _voiceLockEnabled.value = enabled
    }

    fun setVoiceLockStrict(strict: Boolean) {
        plainPrefs.edit().putBoolean(KEY_VOICE_LOCK_STRICT, strict).apply()
        _voiceLockStrict.value = strict
    }

    fun setVoiceLockThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0.40f, 0.85f)
        plainPrefs.edit().putFloat(KEY_VOICE_LOCK_THRESHOLD, clamped).apply()
        _voiceLockThreshold.value = clamped
    }

    fun setWakeWordSensitivity(sensitivity: Float) {
        val clamped = sensitivity.coerceIn(0.20f, 0.90f)
        plainPrefs.edit().putFloat(KEY_WAKE_SENSITIVITY, clamped).apply()
        _wakeWordSensitivity.value = clamped
    }

    fun setGamingModeEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_GAMING_MODE, enabled).apply()
        _gamingModeEnabled.value = enabled
    }

    fun setVisionModeEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_VISION_MODE, enabled).apply()
        _visionModeEnabled.value = enabled
    }

    fun setNotificationReaderEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_NOTIFICATION_READER, enabled).apply()
        _notificationReaderEnabled.value = enabled
    }

    fun setOpenSearchInChrome(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_OPEN_SEARCH_IN_CHROME, enabled).apply()
        _openSearchInChrome.value = enabled
    }

    fun setCrowdModeEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_CROWD_MODE_ENABLED, enabled).apply()
        _crowdModeEnabled.value = enabled
    }

    fun setLiquidGlassEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_LIQUID_GLASS_ENABLED, enabled).apply()
        _liquidGlassEnabled.value = enabled
    }

    fun setLiquidGlassIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0.25f, 1.0f)
        plainPrefs.edit().putFloat(KEY_LIQUID_GLASS_INTENSITY, clamped).apply()
        _liquidGlassIntensity.value = clamped
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_HAPTIC_FEEDBACK_ENABLED, enabled).apply()
        _hapticFeedbackEnabled.value = enabled
    }

    fun setGlassClarityBlurDp(blurDp: Float) {
        val clamped = blurDp.coerceIn(0f, 22f)
        plainPrefs.edit().putFloat(KEY_GLASS_CLARITY_BLUR_DP, clamped).apply()
        _glassClarityBlurDp.value = clamped
    }

    fun setElasticBounceEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_ELASTIC_BOUNCE_ENABLED, enabled).apply()
        _elasticBounceEnabled.value = enabled
    }

    fun setSfxMuted(muted: Boolean) {
        plainPrefs.edit().putBoolean(KEY_SFX_MUTED, muted).apply()
        _sfxMuted.value = muted
    }

    fun isSetupGuideCompleted(): Boolean =
        plainPrefs.getBoolean(KEY_SETUP_GUIDE_COMPLETED, false)

    fun markSetupGuideCompleted() {
        plainPrefs.edit().putBoolean(KEY_SETUP_GUIDE_COMPLETED, true).apply()
    }

    fun getUserName(): String? =
        plainPrefs.getString(KEY_USER_NAME, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun setUserName(name: String) {
        plainPrefs.edit().putString(KEY_USER_NAME, name.trim()).apply()
    }

    fun getLanguage(): String =
        plainPrefs.getString(KEY_LANGUAGE, DEFAULT_LANGUAGE)?.trim()?.ifEmpty { DEFAULT_LANGUAGE }
            ?: DEFAULT_LANGUAGE

    fun wasBatteryPromptShown(): Boolean =
        plainPrefs.getBoolean(KEY_BATTERY_PROMPT_SHOWN, false)

    fun markBatteryPromptShown() {
        plainPrefs.edit().putBoolean(KEY_BATTERY_PROMPT_SHOWN, true).apply()
    }

    private fun computeMaskedKey(): String = getApiKey()?.let(::mask) ?: NOT_SET_LABEL

    private fun mask(key: String): String =
        if (key.length <= 4) "........" else "........" + key.takeLast(4)

    companion object {
        private const val PLAIN_PREFS_NAME = "jarvis_prefs"
        private const val SECURE_PREFS_NAME = "jarvis_secure_prefs"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_VOICEPRINT = "speaker_voiceprint"
        private const val KEY_VOICE = "selected_voice"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_WAKE_LANGUAGE = "wake_language_mode"
        private const val KEY_WAKE_SENSITIVITY = "wake_word_sensitivity"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_PERSONA_HANDOFFS = "persona_handoffs_enabled"
        private const val KEY_PERSONA_ACCENTS = "persona_accents_enabled"
        private const val KEY_ACTIVE_PERSONA = "active_persona"
        private const val KEY_VOICE_LOCK_ENABLED = "voice_lock_enabled"
        private const val KEY_VOICE_LOCK_STRICT = "voice_lock_strict"
        private const val KEY_VOICE_LOCK_THRESHOLD = "voice_lock_threshold"
        private const val KEY_GAMING_MODE = "gaming_mode_enabled"
        private const val KEY_VISION_MODE = "vision_mode_enabled"
        private const val KEY_NOTIFICATION_READER = "notification_reader_enabled"
        private const val KEY_OPEN_SEARCH_IN_CHROME = "open_search_in_chrome"
        private const val KEY_CROWD_MODE_ENABLED = "crowd_mode_enabled"
        private const val KEY_LIQUID_GLASS_ENABLED = "liquid_glass_enabled"
        private const val KEY_LIQUID_GLASS_INTENSITY = "liquid_glass_intensity"
        private const val KEY_HAPTIC_FEEDBACK_ENABLED = "haptic_feedback_enabled"
        private const val KEY_GLASS_CLARITY_BLUR_DP = "glass_clarity_blur_dp"
        private const val KEY_ELASTIC_BOUNCE_ENABLED = "elastic_bounce_enabled"
        private const val KEY_SFX_MUTED = "sfx_muted"
        private const val KEY_SETUP_GUIDE_COMPLETED = "setup_guide_completed"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_BATTERY_PROMPT_SHOWN = "battery_prompt_shown"
        private const val DEFAULT_LANGUAGE = "auto"
        const val DEFAULT_VOICE_LOCK_THRESHOLD = 0.62f
        const val DEFAULT_WAKE_SENSITIVITY = 0.55f
        const val DEFAULT_GLASS_INTENSITY = 0.70f
        const val DEFAULT_GLASS_CLARITY_BLUR_DP = 0f
        const val NOT_SET_LABEL = "not set"

        private fun readBuildConfigKeyFallback(): String? = runCatching {
            val clazz = Class.forName("com.jarvis.assistant.BuildConfig")
            val field = clazz.getField("GEMINI_API_KEY")
            val raw = (field.get(null) as? String)?.trim().orEmpty()
            raw.takeIf { it.isNotEmpty() && !it.equals("MY_GEMINI_API_KEY", ignoreCase = true) && !it.equals("null", ignoreCase = true) }
        }.getOrNull()

        private fun createEncryptedPrefs(context: Context): SharedPreferences {
            return runCatching {
                buildEncryptedPrefs(context)
            }.recoverCatching { err ->
                runCatching {
                    android.util.Log.e("JarvisNet", "Encrypted prefs recovery after ${err.javaClass.simpleName}")
                }
                context.deleteSharedPreferences(SECURE_PREFS_NAME)
                buildEncryptedPrefs(context)
            }.getOrElse {
                context.getSharedPreferences(SECURE_PREFS_NAME + "_fallback", Context.MODE_PRIVATE)
            }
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
