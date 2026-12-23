package com.jarvis.assistant.ui.orb

import androidx.compose.ui.graphics.Color

/** All 6 native Compose Canvas orb styles. */
enum class OrbStyle(
    val label: String,
    val defaultPrimaryHex: Long,
    val defaultGlowHex: Long
) {
    DOT_SPHERE("dot sphere", 0xFFFFFFFF, 0xFF94A3B8),
    HEART("heart", 0xFFF472B6, 0xFFFB7185),
    TECH_CORE("tech core", 0xFF22D3EE, 0xFF06B6D4),
    HEX_REACTOR("hex reactor", 0xFFEF4444, 0xFFF97316),
    LIGHT_BURST("light burst", 0xFFF5F3FF, 0xFFA78BFA),
    LIQUID_BLOB("liquid blob", 0xFFA855F7, 0xFF7E22CE);

    companion object {
        fun fromName(raw: String?): OrbStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DOT_SPHERE
    }
}

/** Shape used for orbiting, floating, or sphere particles across orb styles. */
enum class ParticleShape(val label: String) {
    DOT("dot"),
    HEART("heart"),
    STAR("star"),
    SPARK("spark")
}

/** Full user-customizable visual and motion configuration for Jarvis orbs. */
data class OrbConfig(
    val modeStyles: Map<OrbState, OrbStyle> = defaultModeStyles(),
    val useStyleDefaultColors: Boolean = true,
    val primaryColorHex: Long = 0xFFFFFFFF,
    val glowColorHex: Long = 0xFF38BDF8,
    val backgroundColorHex: Long = 0xFF000000,
    val sizeScale: Float = 1.0f,
    val glowStrength: Float = 0.65f,
    val animationSpeed: Float = 1.0f,
    val particleAmount: Float = 1.0f,
    val particleShape: ParticleShape = ParticleShape.DOT,
    val ringCount: Int = 3,
    val rotateClockwise: Boolean = true,
    val micReactionStrength: Float = 1.0f,
    val showRings: Boolean = true,
    val showParticles: Boolean = true,
    val showStatusText: Boolean = true,
    val batterySaver: Boolean = false
) {
    fun styleFor(state: OrbState): OrbStyle =
        modeStyles[state] ?: OrbStyle.DOT_SPHERE

    fun resolvedPrimary(style: OrbStyle): Color =
        Color(if (useStyleDefaultColors) style.defaultPrimaryHex else primaryColorHex)

    fun resolvedGlow(style: OrbStyle): Color =
        Color(if (useStyleDefaultColors) style.defaultGlowHex else glowColorHex)

    fun resolvedBackground(): Color = Color(backgroundColorHex)

    fun withStyleForAllModes(style: OrbStyle): OrbConfig =
        copy(modeStyles = OrbState.entries.associateWith { style })

    fun withStyleForMode(state: OrbState, style: OrbStyle): OrbConfig =
        copy(modeStyles = modeStyles.toMutableMap().apply { put(state, style) })

    companion object {
        fun defaultModeStyles(): Map<OrbState, OrbStyle> = mapOf(
            OrbState.STANDBY to OrbStyle.DOT_SPHERE,
            OrbState.LISTENING to OrbStyle.TECH_CORE,
            OrbState.HEARING_YOU to OrbStyle.HEART,
            OrbState.WAITING_FOR_REPLY to OrbStyle.LIQUID_BLOB,
            OrbState.THINKING to OrbStyle.HEX_REACTOR,
            OrbState.SPEAKING to OrbStyle.LIGHT_BURST
        )

        val DEFAULT = OrbConfig()

        val PRIMARY_SWATCHES: List<Long> = listOf(
            0xFFFFFFFF, // White
            0xFF38BDF8, // Sky
            0xFF22D3EE, // Cyan
            0xFFF472B6, // Pink
            0xFFEF4444, // Red
            0xFFA855F7, // Purple
            0xFFF5F3FF, // White-Purple
            0xFF34D399, // Emerald
            0xFFFBBF24  // Amber
        )

        val GLOW_SWATCHES: List<Long> = listOf(
            0xFF94A3B8, // Slate
            0xFF06B6D4, // Cyan
            0xFFFB7185, // Rose
            0xFFF97316, // Ember
            0xFFA78BFA, // Violet
            0xFF7E22CE, // Deep Purple
            0xFF38BDF8, // Electric Blue
            0xFF10B981, // Teal
            0xFFFFFFFF  // Pure White
        )

        val BACKGROUND_SWATCHES: List<Long> = listOf(
            0xFF000000, // Pure Black
            0xFF070B14, // Midnight Navy
            0xFF0D0614, // Deep Plum
            0xFF12070A, // Dark Crimson
            0xFF061114, // Abyss Teal
            0xFF111111, // Charcoal
            0xFFFFFFFF  // Pure White
        )
    }
}

/** Named user-saved orb configuration preset. */
data class OrbPreset(
    val id: String,
    val name: String,
    val config: OrbConfig
)
