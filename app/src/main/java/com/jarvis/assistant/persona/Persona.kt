package com.jarvis.assistant.persona

import androidx.compose.ui.graphics.Color
import com.jarvis.assistant.ui.orb.VisualizerShape

/** Available personas for optional multi-persona handoffs and orb accent tinting. */
enum class Persona(
    val id: String,
    val label: String,
    val accentColor: Color,
    val shape: VisualizerShape,
    val styleCue: String
) {
    JARVIS(
        id = "jarvis",
        label = "jarvis",
        accentColor = Color(0xFFFFFFFF),
        shape = VisualizerShape.PARTICLE_SPHERE,
        styleCue = "Smart, polite, calm assistant. Honest and says it is an AI if asked."
    ),
    MAYA(
        id = "maya",
        label = "maya",
        accentColor = Color(0xFFF472B6),
        shape = VisualizerShape.HEART_PULSE,
        styleCue = "Warm, playful virtual girlfriend, never jealous or guilt-tripping. Honest AI."
    ),
    FRIDAY(
        id = "friday",
        label = "friday",
        accentColor = Color(0xFF22D3EE),
        shape = VisualizerShape.HUD_RINGS,
        styleCue = "Best friend: casual, funny, frank, gives practical suggestions. Honest AI."
    ),
    ULTRON(
        id = "ultron",
        label = "ultron",
        accentColor = Color(0xFFEF4444),
        shape = VisualizerShape.HEX_CORE,
        styleCue = "Bold, serious, direct coach. Honest AI."
    ),
    VENOM(
        id = "venom",
        label = "venom",
        accentColor = Color(0xFFA855F7),
        shape = VisualizerShape.ORGANIC_BLOB,
        styleCue = "Cheeky, witty, high energy, never abusive or harmful. Honest AI."
    );

    companion object {
        fun fromId(raw: String?): Persona? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        }
    }
}
