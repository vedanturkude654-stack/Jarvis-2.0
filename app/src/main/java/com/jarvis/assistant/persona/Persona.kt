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
        accentColor = Color(0xFF38BDF8),
        shape = VisualizerShape.PARTICLE_SPHERE,
        styleCue = "Default warm, sharp, confident female voice assistant."
    ),
    MAYA(
        id = "maya",
        label = "maya",
        accentColor = Color(0xFFF472B6),
        shape = VisualizerShape.HEART_PULSE,
        styleCue = "Gentle, empathetic, concise tone."
    ),
    FRIDAY(
        id = "friday",
        label = "friday",
        accentColor = Color(0xFF22D3EE),
        shape = VisualizerShape.HUD_RINGS,
        styleCue = "Crisp tactical efficiency, direct and brisk."
    ),
    ULTRON(
        id = "ultron",
        label = "ultron",
        accentColor = Color(0xFFEF4444),
        shape = VisualizerShape.HEX_CORE,
        styleCue = "Cool, analytical, razor-sharp brevity."
    ),
    VENOM(
        id = "venom",
        label = "venom",
        accentColor = Color(0xFFA855F7),
        shape = VisualizerShape.ORGANIC_BLOB,
        styleCue = "Bold, wry, playful confidence while staying helpful and safe."
    );

    companion object {
        fun fromId(raw: String?): Persona? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        }
    }
}
