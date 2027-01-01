package com.jarvis.assistant.ui.theme

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Optical rendering backend for [JarvisGlassSurface]. */
enum class GlassEngine(val id: String, val label: String, val subtitle: String) {
    LENS("lens", "Lens", "Android 13+"),
    CLASSIC("classic", "Classic", "Android 8+");

    companion object {
        fun fromId(raw: String?): GlassEngine =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) }
                ?: defaultForSdk(Build.VERSION.SDK_INT)

        fun defaultForSdk(sdkInt: Int): GlassEngine =
            if (sdkInt >= Build.VERSION_CODES.TIRAMISU) LENS else CLASSIC
    }
}

/** Curated presets tuning blur, tint, border sheen, refraction, dispersion, and spring feel. */
enum class GlassPreset(
    val id: String,
    val label: String,
    val blurRadiusDp: Float,
    val tintAlpha: Float,
    val borderSheenAlpha: Float,
    val refractionStrength: Float,
    val dispersionStrength: Float,
    val springDamping: Float
) {
    ORIGINAL(
        id = "original",
        label = "Original",
        blurRadiusDp = 6f,
        tintAlpha = 0.06f,
        borderSheenAlpha = 0.24f,
        refractionStrength = 0.35f,
        dispersionStrength = 0.18f,
        springDamping = 0.62f
    ),
    SOFT(
        id = "soft",
        label = "Soft",
        blurRadiusDp = 12f,
        tintAlpha = 0.10f,
        borderSheenAlpha = 0.18f,
        refractionStrength = 0.22f,
        dispersionStrength = 0.12f,
        springDamping = 0.72f
    ),
    CRYSTAL(
        id = "crystal",
        label = "Crystal",
        blurRadiusDp = 0f,
        tintAlpha = 0.02f,
        borderSheenAlpha = 0.30f,
        refractionStrength = 0.60f,
        dispersionStrength = 0.36f,
        springDamping = 0.56f
    ),
    FROSTED(
        id = "frosted",
        label = "Frosted",
        blurRadiusDp = 20f,
        tintAlpha = 0.16f,
        borderSheenAlpha = 0.26f,
        refractionStrength = 0.28f,
        dispersionStrength = 0.20f,
        springDamping = 0.68f
    );

    companion object {
        fun fromId(raw: String?): GlassPreset =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: CRYSTAL
    }
}

/** Sub-tabs inside the unified Glassmorphic Customizer. */
enum class GlassCustomizerTab(val id: String, val label: String) {
    SHAPE("shape", "Shape"),
    MATERIAL("material", "Material"),
    LENS("lens", "Lens"),
    PILL("pill", "Pill");

    companion object {
        fun fromId(raw: String?): GlassCustomizerTab =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: SHAPE
    }
}

/**
 * Unified Glassmorphic configuration exposed via [LocalJarvisGlassTheme].
 * - Dock-only shape fields (`barWidthFraction`, `barHeightFraction`, `bottomOffsetDp`) apply
 *   exclusively to the floating bottom dock & overlay pill.
 * - Global style fields (`engine`, `preset`, `cornerRoundnessFraction`, Material, Lens, Pill)
 *   apply to BOTH the floating bottom dock AND the entire Settings section.
 */
@Immutable
data class GlassDockConfig(
    val engine: GlassEngine = GlassEngine.defaultForSdk(Build.VERSION.SDK_INT),
    val preset: GlassPreset = GlassPreset.CRYSTAL,
    val activeTab: GlassCustomizerTab = GlassCustomizerTab.SHAPE,
    // Dock-only shape controls
    val barWidthFraction: Float = DEFAULT_BAR_WIDTH_FRACTION,
    val barHeightFraction: Float = DEFAULT_BAR_HEIGHT_FRACTION,
    val bottomOffsetDp: Float = DEFAULT_BOTTOM_OFFSET_DP,
    // Global style controls
    val cornerRoundnessFraction: Float = DEFAULT_CORNER_ROUNDNESS_FRACTION,
    val blurRadiusDp: Float = GlassPreset.CRYSTAL.blurRadiusDp,
    val tintAlpha: Float = GlassPreset.CRYSTAL.tintAlpha,
    val borderSheenAlpha: Float = GlassPreset.CRYSTAL.borderSheenAlpha,
    val refractionStrength: Float = GlassPreset.CRYSTAL.refractionStrength,
    val dispersionStrength: Float = GlassPreset.CRYSTAL.dispersionStrength,
    val springDamping: Float = GlassPreset.CRYSTAL.springDamping,
    val pillSpacingDp: Float = DEFAULT_PILL_SPACING_DP,
    val pillPaddingDp: Float = DEFAULT_PILL_PADDING_DP
) {
    /** Effective backend honoring Android version (AGSL RuntimeShader requires API 33+). */
    fun effectiveEngine(sdkInt: Int = Build.VERSION.SDK_INT): GlassEngine =
        if (engine == GlassEngine.LENS && sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            GlassEngine.LENS
        } else {
            GlassEngine.CLASSIC
        }

    /** Clamped corner radius for Settings cards/dialogs (never collapses into an unusable oval). */
    fun cardCornerRadiusDp(maxDp: Float = 24f): Float {
        val round = cornerRoundnessFraction.coerceIn(MIN_CORNER_ROUNDNESS, 1f)
        return (6f + (maxDp - 6f) * round).coerceIn(6f, maxDp)
    }

    /** Full-capsule corner radius for the floating bottom dock & overlay pill. */
    fun dockCornerRadiusDp(maxDp: Float = 32f): Float {
        val round = cornerRoundnessFraction.coerceIn(MIN_CORNER_ROUNDNESS, 1f)
        return (12f + (maxDp - 12f) * round).coerceIn(12f, maxDp)
    }

    /** Applies a preset's material, lens, and spring profile while preserving dock geometry. */
    fun withPreset(target: GlassPreset): GlassDockConfig = copy(
        preset = target,
        blurRadiusDp = target.blurRadiusDp,
        tintAlpha = target.tintAlpha,
        borderSheenAlpha = target.borderSheenAlpha,
        refractionStrength = target.refractionStrength,
        dispersionStrength = target.dispersionStrength,
        springDamping = target.springDamping
    )

    companion object {
        const val DEFAULT_BAR_WIDTH_FRACTION = 1.0f
        const val DEFAULT_BAR_HEIGHT_FRACTION = 1.15f
        const val DEFAULT_BOTTOM_OFFSET_DP = 24f
        const val DEFAULT_CORNER_ROUNDNESS_FRACTION = 1.0f
        const val DEFAULT_PILL_SPACING_DP = 8f
        const val DEFAULT_PILL_PADDING_DP = 12f

        const val MIN_BAR_WIDTH_FRACTION = 0.72f
        const val MAX_BAR_WIDTH_FRACTION = 1.0f
        const val MIN_BAR_HEIGHT_FRACTION = 0.80f
        const val MAX_BAR_HEIGHT_FRACTION = 1.40f
        const val MIN_BOTTOM_OFFSET_DP = 0f
        const val MAX_BOTTOM_OFFSET_DP = 48f
        const val MIN_CORNER_ROUNDNESS = 0.15f
        const val MAX_BLUR_RADIUS_DP = 24f
        const val MIN_TINT_ALPHA = 0.005f
        const val MAX_TINT_ALPHA = 0.28f
        const val MIN_BORDER_SHEEN = 0.06f
        const val MAX_BORDER_SHEEN = 0.65f
        const val MIN_SPRING_DAMPING = 0.40f
        const val MAX_SPRING_DAMPING = 0.95f
        const val MIN_PILL_SPACING_DP = 2f
        const val MAX_PILL_SPACING_DP = 16f
        const val MIN_PILL_PADDING_DP = 6f
        const val MAX_PILL_PADDING_DP = 22f
    }
}

val LocalJarvisGlassTheme = staticCompositionLocalOf { GlassDockConfig() }

/**
 * EncryptedSharedPreferences-backed StateFlow store for [GlassDockConfig].
 * Survives app restarts and safely recovers on devices with flaky Keystore backends.
 */
class GlassDockConfigStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createEncryptedGlassPrefs(appContext)

    private val _config = MutableStateFlow(loadFromPrefs())
    val config: StateFlow<GlassDockConfig> = _config.asStateFlow()

    private fun loadFromPrefs(): GlassDockConfig {
        val defaultPreset = GlassPreset.CRYSTAL
        return GlassDockConfig(
            engine = GlassEngine.fromId(prefs.getString(KEY_ENGINE, null)),
            preset = GlassPreset.fromId(prefs.getString(KEY_PRESET, defaultPreset.id)),
            activeTab = GlassCustomizerTab.fromId(prefs.getString(KEY_ACTIVE_TAB, GlassCustomizerTab.SHAPE.id)),
            barWidthFraction = prefs.getFloat(KEY_BAR_WIDTH, GlassDockConfig.DEFAULT_BAR_WIDTH_FRACTION)
                .coerceIn(GlassDockConfig.MIN_BAR_WIDTH_FRACTION, GlassDockConfig.MAX_BAR_WIDTH_FRACTION),
            barHeightFraction = prefs.getFloat(KEY_BAR_HEIGHT, GlassDockConfig.DEFAULT_BAR_HEIGHT_FRACTION)
                .coerceIn(GlassDockConfig.MIN_BAR_HEIGHT_FRACTION, GlassDockConfig.MAX_BAR_HEIGHT_FRACTION),
            bottomOffsetDp = prefs.getFloat(KEY_BOTTOM_OFFSET, GlassDockConfig.DEFAULT_BOTTOM_OFFSET_DP)
                .coerceIn(GlassDockConfig.MIN_BOTTOM_OFFSET_DP, GlassDockConfig.MAX_BOTTOM_OFFSET_DP),
            cornerRoundnessFraction = prefs.getFloat(KEY_CORNER_ROUNDNESS, GlassDockConfig.DEFAULT_CORNER_ROUNDNESS_FRACTION)
                .coerceIn(GlassDockConfig.MIN_CORNER_ROUNDNESS, 1f),
            blurRadiusDp = prefs.getFloat(KEY_BLUR_RADIUS, defaultPreset.blurRadiusDp)
                .coerceIn(0f, GlassDockConfig.MAX_BLUR_RADIUS_DP),
            tintAlpha = prefs.getFloat(KEY_TINT_ALPHA, defaultPreset.tintAlpha)
                .coerceIn(GlassDockConfig.MIN_TINT_ALPHA, GlassDockConfig.MAX_TINT_ALPHA),
            borderSheenAlpha = prefs.getFloat(KEY_BORDER_SHEEN, defaultPreset.borderSheenAlpha)
                .coerceIn(GlassDockConfig.MIN_BORDER_SHEEN, GlassDockConfig.MAX_BORDER_SHEEN),
            refractionStrength = prefs.getFloat(KEY_REFRACTION, defaultPreset.refractionStrength)
                .coerceIn(0f, 1f),
            dispersionStrength = prefs.getFloat(KEY_DISPERSION, defaultPreset.dispersionStrength)
                .coerceIn(0f, 1f),
            springDamping = prefs.getFloat(KEY_SPRING_DAMPING, defaultPreset.springDamping)
                .coerceIn(GlassDockConfig.MIN_SPRING_DAMPING, GlassDockConfig.MAX_SPRING_DAMPING),
            pillSpacingDp = prefs.getFloat(KEY_PILL_SPACING, GlassDockConfig.DEFAULT_PILL_SPACING_DP)
                .coerceIn(GlassDockConfig.MIN_PILL_SPACING_DP, GlassDockConfig.MAX_PILL_SPACING_DP),
            pillPaddingDp = prefs.getFloat(KEY_PILL_PADDING, GlassDockConfig.DEFAULT_PILL_PADDING_DP)
                .coerceIn(GlassDockConfig.MIN_PILL_PADDING_DP, GlassDockConfig.MAX_PILL_PADDING_DP)
        )
    }

    private fun updateAndPersist(transform: (GlassDockConfig) -> GlassDockConfig) {
        var next = _config.value
        _config.update { current ->
            transform(current).also { next = it }
        }
        prefs.edit()
            .putString(KEY_ENGINE, next.engine.id)
            .putString(KEY_PRESET, next.preset.id)
            .putString(KEY_ACTIVE_TAB, next.activeTab.id)
            .putFloat(KEY_BAR_WIDTH, next.barWidthFraction)
            .putFloat(KEY_BAR_HEIGHT, next.barHeightFraction)
            .putFloat(KEY_BOTTOM_OFFSET, next.bottomOffsetDp)
            .putFloat(KEY_CORNER_ROUNDNESS, next.cornerRoundnessFraction)
            .putFloat(KEY_BLUR_RADIUS, next.blurRadiusDp)
            .putFloat(KEY_TINT_ALPHA, next.tintAlpha)
            .putFloat(KEY_BORDER_SHEEN, next.borderSheenAlpha)
            .putFloat(KEY_REFRACTION, next.refractionStrength)
            .putFloat(KEY_DISPERSION, next.dispersionStrength)
            .putFloat(KEY_SPRING_DAMPING, next.springDamping)
            .putFloat(KEY_PILL_SPACING, next.pillSpacingDp)
            .putFloat(KEY_PILL_PADDING, next.pillPaddingDp)
            .apply()
    }

    fun setEngine(engine: GlassEngine) = updateAndPersist { it.copy(engine = engine) }
    fun selectPreset(preset: GlassPreset) = updateAndPersist { it.withPreset(preset) }
    fun setActiveTab(tab: GlassCustomizerTab) = updateAndPersist { it.copy(activeTab = tab) }

    fun setBarWidthFraction(v: Float) = updateAndPersist {
        it.copy(barWidthFraction = v.coerceIn(GlassDockConfig.MIN_BAR_WIDTH_FRACTION, GlassDockConfig.MAX_BAR_WIDTH_FRACTION))
    }

    fun setBarHeightFraction(v: Float) = updateAndPersist {
        it.copy(barHeightFraction = v.coerceIn(GlassDockConfig.MIN_BAR_HEIGHT_FRACTION, GlassDockConfig.MAX_BAR_HEIGHT_FRACTION))
    }

    fun setBottomOffsetDp(v: Float) = updateAndPersist {
        it.copy(bottomOffsetDp = v.coerceIn(GlassDockConfig.MIN_BOTTOM_OFFSET_DP, GlassDockConfig.MAX_BOTTOM_OFFSET_DP))
    }

    fun setCornerRoundnessFraction(v: Float) = updateAndPersist {
        it.copy(cornerRoundnessFraction = v.coerceIn(GlassDockConfig.MIN_CORNER_ROUNDNESS, 1f))
    }

    fun setBlurRadiusDp(v: Float) = updateAndPersist {
        it.copy(blurRadiusDp = v.coerceIn(0f, GlassDockConfig.MAX_BLUR_RADIUS_DP))
    }

    fun setTintAlpha(v: Float) = updateAndPersist {
        it.copy(tintAlpha = v.coerceIn(GlassDockConfig.MIN_TINT_ALPHA, GlassDockConfig.MAX_TINT_ALPHA))
    }

    fun setBorderSheenAlpha(v: Float) = updateAndPersist {
        it.copy(borderSheenAlpha = v.coerceIn(GlassDockConfig.MIN_BORDER_SHEEN, GlassDockConfig.MAX_BORDER_SHEEN))
    }

    fun setRefractionStrength(v: Float) = updateAndPersist {
        it.copy(refractionStrength = v.coerceIn(0f, 1f))
    }

    fun setDispersionStrength(v: Float) = updateAndPersist {
        it.copy(dispersionStrength = v.coerceIn(0f, 1f))
    }

    fun setSpringDamping(v: Float) = updateAndPersist {
        it.copy(springDamping = v.coerceIn(GlassDockConfig.MIN_SPRING_DAMPING, GlassDockConfig.MAX_SPRING_DAMPING))
    }

    fun setPillSpacingDp(v: Float) = updateAndPersist {
        it.copy(pillSpacingDp = v.coerceIn(GlassDockConfig.MIN_PILL_SPACING_DP, GlassDockConfig.MAX_PILL_SPACING_DP))
    }

    fun setPillPaddingDp(v: Float) = updateAndPersist {
        it.copy(pillPaddingDp = v.coerceIn(GlassDockConfig.MIN_PILL_PADDING_DP, GlassDockConfig.MAX_PILL_PADDING_DP))
    }

    fun resetDefaults() = updateAndPersist { GlassDockConfig() }

    companion object {
        private const val PREFS_NAME = "jarvis_glass_dock_secure"
        private const val KEY_ENGINE = "engine"
        private const val KEY_PRESET = "preset"
        private const val KEY_ACTIVE_TAB = "active_tab"
        private const val KEY_BAR_WIDTH = "bar_width_fraction"
        private const val KEY_BAR_HEIGHT = "bar_height_fraction"
        private const val KEY_BOTTOM_OFFSET = "bottom_offset_dp"
        private const val KEY_CORNER_ROUNDNESS = "corner_roundness_fraction"
        private const val KEY_BLUR_RADIUS = "blur_radius_dp"
        private const val KEY_TINT_ALPHA = "tint_alpha"
        private const val KEY_BORDER_SHEEN = "border_sheen_alpha"
        private const val KEY_REFRACTION = "refraction_strength"
        private const val KEY_DISPERSION = "dispersion_strength"
        private const val KEY_SPRING_DAMPING = "spring_damping"
        private const val KEY_PILL_SPACING = "pill_spacing_dp"
        private const val KEY_PILL_PADDING = "pill_padding_dp"

        private fun createEncryptedGlassPrefs(context: Context): SharedPreferences =
            runCatching { buildEncrypted(context) }
                .recoverCatching {
                    context.deleteSharedPreferences(PREFS_NAME)
                    buildEncrypted(context)
                }
                .getOrElse {
                    context.getSharedPreferences("${PREFS_NAME}_fallback", Context.MODE_PRIVATE)
                }

        private fun buildEncrypted(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }
}
