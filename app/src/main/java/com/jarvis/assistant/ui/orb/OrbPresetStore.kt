package com.jarvis.assistant.ui.orb

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Persists the active OrbConfig and user-saved presets locally via SharedPreferences + Gson. */
class OrbPresetStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<OrbConfig> = _config.asStateFlow()

    private val _presets = MutableStateFlow(loadPresets())
    val presets: StateFlow<List<OrbPreset>> = _presets.asStateFlow()

    fun updateConfig(next: OrbConfig) {
        val sanitized = sanitize(next)
        _config.value = sanitized
        prefs.edit().putString(KEY_ACTIVE_CONFIG, gson.toJson(sanitized)).apply()
    }

    fun resetToDefault() {
        updateConfig(OrbConfig.DEFAULT)
    }

    fun savePreset(rawName: String): OrbPreset {
        val name = rawName.trim().ifEmpty { "preset ${_presets.value.size + 1}" }.take(24)
        val preset = OrbPreset(
            id = UUID.randomUUID().toString(),
            name = name,
            config = _config.value
        )
        val updated = (_presets.value + preset).takeLast(MAX_PRESETS)
        _presets.value = updated
        prefs.edit().putString(KEY_PRESETS, gson.toJson(updated)).apply()
        return preset
    }

    fun loadPreset(preset: OrbPreset) {
        updateConfig(preset.config)
    }

    fun deletePreset(id: String) {
        val updated = _presets.value.filterNot { it.id == id }
        _presets.value = updated
        prefs.edit().putString(KEY_PRESETS, gson.toJson(updated)).apply()
    }

    private fun loadConfig(): OrbConfig {
        val raw = prefs.getString(KEY_ACTIVE_CONFIG, null) ?: return OrbConfig.DEFAULT
        return runCatching { sanitize(gson.fromJson(raw, OrbConfig::class.java)) }
            .getOrDefault(OrbConfig.DEFAULT)
    }

    private fun loadPresets(): List<OrbPreset> {
        val raw = prefs.getString(KEY_PRESETS, null) ?: return defaultStarterPresets()
        val type = object : TypeToken<List<OrbPreset>>() {}.type
        return runCatching {
            val loaded: List<OrbPreset> = gson.fromJson(raw, type) ?: emptyList()
            loaded.map { it.copy(config = sanitize(it.config)) }
        }.getOrDefault(defaultStarterPresets())
    }

    private fun defaultStarterPresets(): List<OrbPreset> = listOf(
        OrbPreset(
            id = "starter_mono",
            name = "dot sphere",
            config = OrbConfig.DEFAULT.withStyleForAllModes(OrbStyle.DOT_SPHERE)
                .copy(useStyleDefaultColors = true, particleShape = ParticleShape.DOT)
        ),
        OrbPreset(
            id = "starter_heart",
            name = "pink heart",
            config = OrbConfig.DEFAULT.withStyleForAllModes(OrbStyle.HEART)
                .copy(useStyleDefaultColors = true, particleShape = ParticleShape.HEART, backgroundColorHex = 0xFF0D0614)
        ),
        OrbPreset(
            id = "starter_cyber",
            name = "tech core",
            config = OrbConfig.DEFAULT.withStyleForAllModes(OrbStyle.TECH_CORE)
                .copy(useStyleDefaultColors = true, ringCount = 4, particleShape = ParticleShape.SPARK, backgroundColorHex = 0xFF061114)
        )
    )

    private fun sanitize(c: OrbConfig): OrbConfig {
        val mergedModes = OrbConfig.defaultModeStyles().toMutableMap().apply {
            c.modeStyles.forEach { (k, v) -> put(k, v) }
        }
        return c.copy(
            modeStyles = mergedModes,
            sizeScale = c.sizeScale.coerceIn(0.60f, 1.25f),
            glowStrength = c.glowStrength.coerceIn(0f, 1f),
            animationSpeed = c.animationSpeed.coerceIn(0.4f, 2.2f),
            particleAmount = c.particleAmount.coerceIn(0.2f, 1.5f),
            ringCount = c.ringCount.coerceIn(0, 6),
            micReactionStrength = c.micReactionStrength.coerceIn(0.2f, 2.0f)
        )
    }

    companion object {
        private const val PREFS_NAME = "jarvis_orb_prefs"
        private const val KEY_ACTIVE_CONFIG = "active_orb_config"
        private const val KEY_PRESETS = "saved_orb_presets"
        private const val MAX_PRESETS = 12
    }
}
