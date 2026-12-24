package com.jarvis.assistant.persona

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.ui.orb.OrbStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persists editable profiles for all 5 personalities plus the user's chosen default personality. */
class PersonalityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<Map<Persona, PersonalityProfile>> = _profiles.asStateFlow()

    private val _defaultPersona = MutableStateFlow(
        Persona.fromId(prefs.getString(KEY_DEFAULT_PERSONA, null)) ?: Persona.JARVIS
    )
    val defaultPersona: StateFlow<Persona> = _defaultPersona.asStateFlow()

    fun profileFor(persona: Persona): PersonalityProfile =
        _profiles.value[persona] ?: PersonalityProfile.defaultFor(persona)

    fun saveProfile(profile: PersonalityProfile) {
        val sanitized = sanitize(profile)
        val updated = _profiles.value.toMutableMap().apply { put(sanitized.persona, sanitized) }
        _profiles.value = updated
        persistProfiles(updated)
    }

    fun resetProfile(persona: Persona): PersonalityProfile {
        val def = PersonalityProfile.defaultFor(persona)
        saveProfile(def)
        return def
    }

    fun resetAll() {
        val defs = PersonalityProfile.defaultMap()
        _profiles.value = defs
        persistProfiles(defs)
        setDefaultPersona(Persona.JARVIS)
    }

    fun setDefaultPersona(persona: Persona) {
        _defaultPersona.value = persona
        prefs.edit().putString(KEY_DEFAULT_PERSONA, persona.id).apply()
    }

    private fun persistProfiles(map: Map<Persona, PersonalityProfile>) {
        val dtoList = map.values.map { p ->
            StoredProfileDto(
                personaId = p.persona.id,
                displayName = p.displayName,
                voiceName = p.voice.voiceName,
                speakingSpeed = p.speakingSpeed,
                pitch = p.pitch,
                language = p.language,
                replyLengthId = p.replyLength.id,
                styleDescription = p.styleDescription,
                orbStyleName = p.orbStyle.name,
                listeningStyleName = p.listeningStyle.name,
                thinkingStyleName = p.thinkingStyle.name,
                speakingStyleName = p.speakingStyle.name,
                primaryColorHex = p.primaryColorHex,
                glowColorHex = p.glowColorHex
            )
        }
        prefs.edit().putString(KEY_PROFILES, gson.toJson(dtoList)).apply()
    }

    private fun loadProfiles(): Map<Persona, PersonalityProfile> {
        val defaults = PersonalityProfile.defaultMap().toMutableMap()
        val raw = prefs.getString(KEY_PROFILES, null) ?: return defaults
        val type = object : TypeToken<List<StoredProfileDto>>() {}.type
        val parsed = runCatching { gson.fromJson<List<StoredProfileDto>>(raw, type) }.getOrNull()
            ?: return defaults
        parsed.forEach { dto ->
            val persona = Persona.fromId(dto.personaId) ?: return@forEach
            val base = PersonalityProfile.defaultFor(persona)
            val orb = dto.orbStyleName?.let(OrbStyle::fromName) ?: base.orbStyle
            val profile = PersonalityProfile(
                persona = persona,
                displayName = dto.displayName?.trim()?.ifEmpty { base.displayName } ?: base.displayName,
                voice = VoiceOption.fromName(dto.voiceName) ?: base.voice,
                speakingSpeed = dto.speakingSpeed ?: base.speakingSpeed,
                pitch = dto.pitch ?: base.pitch,
                language = dto.language?.trim()?.ifEmpty { "auto" } ?: "auto",
                replyLength = ReplyLength.fromId(dto.replyLengthId),
                styleDescription = dto.styleDescription?.trim()?.ifEmpty { base.styleDescription }
                    ?: base.styleDescription,
                orbStyle = orb,
                listeningStyle = dto.listeningStyleName?.let(OrbStyle::fromName) ?: base.listeningStyle,
                thinkingStyle = dto.thinkingStyleName?.let(OrbStyle::fromName) ?: base.thinkingStyle,
                speakingStyle = dto.speakingStyleName?.let(OrbStyle::fromName) ?: base.speakingStyle,
                primaryColorHex = dto.primaryColorHex ?: base.primaryColorHex,
                glowColorHex = dto.glowColorHex ?: base.glowColorHex
            )
            defaults[persona] = sanitize(profile)
        }
        return defaults
    }

    private fun sanitize(p: PersonalityProfile): PersonalityProfile {
        val base = PersonalityProfile.defaultFor(p.persona)
        return p.copy(
            displayName = p.displayName.trim().ifEmpty { base.displayName }.take(24),
            speakingSpeed = p.speakingSpeed.coerceIn(0.6f, 1.5f),
            pitch = p.pitch.coerceIn(0.7f, 1.4f),
            language = p.language.trim().ifEmpty { "auto" }.take(12),
            styleDescription = p.styleDescription.trim().ifEmpty { base.styleDescription }.take(280)
        )
    }

    private data class StoredProfileDto(
        val personaId: String? = null,
        val displayName: String? = null,
        val voiceName: String? = null,
        val speakingSpeed: Float? = null,
        val pitch: Float? = null,
        val language: String? = null,
        val replyLengthId: String? = null,
        val styleDescription: String? = null,
        val orbStyleName: String? = null,
        val listeningStyleName: String? = null,
        val thinkingStyleName: String? = null,
        val speakingStyleName: String? = null,
        val primaryColorHex: Long? = null,
        val glowColorHex: Long? = null
    )

    companion object {
        private const val PREFS_NAME = "jarvis_personalities"
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_DEFAULT_PERSONA = "default_persona_id"
    }
}
