package com.jarvis.assistant.ui.orb

/** Live visualizer states driven by voice session or debug selector. */
enum class OrbState(val statusLabel: String) {
    STANDBY("standby"),
    LISTENING("listening"),
    HEARING_YOU("hearing you"),
    WAITING_FOR_REPLY("waiting for reply"),
    THINKING("thinking"),
    SPEAKING("speaking")
}

/** Optional geometry modes used when Persona Accent Mode is active. */
enum class VisualizerShape {
    PARTICLE_SPHERE,
    HEART_PULSE,
    HUD_RINGS,
    HEX_CORE,
    ORGANIC_BLOB
}
