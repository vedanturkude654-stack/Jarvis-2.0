package com.jarvis.assistant.ui.settings

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.ai.AiProviderConfig
import com.jarvis.assistant.ai.AiProviderErrorClassifier
import com.jarvis.assistant.ai.AiProviderPreset
import com.jarvis.assistant.ai.AiProviderRegistry
import com.jarvis.assistant.ai.AiProviderStore
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlinx.coroutines.launch

/**
 * Multi-provider AI settings screen supporting Groq, Gemini, OpenRouter, OpenAI, APInex, and Custom
 * OpenAI-compatible endpoints via the separated [AiProviderRegistry] adapter layer.
 * Keys are trimmed and stored encrypted via Android Keystore in [AiProviderStore].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiProviderSettingsScreen(
    store: AiProviderStore,
    onSaved: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val onePx = with(LocalDensity.current) { 1.toDp() }

    val initialPreset = remember { store.activePreset.value }
    var selectedPreset by remember { mutableStateOf(initialPreset) }
    var baseUrl by remember { mutableStateOf(store.getBaseUrlFor(initialPreset)) }
    var apiKeyInput by remember { mutableStateOf("") }
    var maskedSavedKey by remember { mutableStateOf(store.maskKey(store.getApiKeyFor(initialPreset))) }
    var modelId by remember { mutableStateOf(store.getModelFor(initialPreset)) }

    var loadedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelFilter by remember { mutableStateOf("") }
    var loadingModels by remember { mutableStateOf(false) }
    var modelsStatus by remember { mutableStateOf<String?>(null) }

    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testSucceeded by remember { mutableStateOf<Boolean?>(null) }

    fun selectPreset(preset: AiProviderPreset) {
        haptics.tap()
        selectedPreset = preset
        val storedUrl = store.getBaseUrlFor(preset)
        baseUrl = if (preset == AiProviderPreset.CUSTOM) storedUrl else storedUrl.ifBlank { preset.defaultBaseUrl }
        apiKeyInput = ""
        maskedSavedKey = store.maskKey(store.getApiKeyFor(preset))
        modelId = store.getModelFor(preset)
        loadedModels = emptyList()
        modelFilter = ""
        modelsStatus = null
        testStatus = null
        testSucceeded = null
    }

    fun buildCandidateConfig(): AiProviderConfig {
        val cleanUrl = AiProviderErrorClassifier.normalizeBaseUrl(
            baseUrl.ifBlank { selectedPreset.defaultBaseUrl }
        )
        val cleanKey = if (apiKeyInput.isNotBlank()) {
            AiProviderErrorClassifier.sanitizeKey(apiKeyInput)
        } else {
            store.getApiKeyFor(selectedPreset)
        }
        return AiProviderConfig(
            provider = selectedPreset,
            baseUrl = cleanUrl,
            apiKey = cleanKey,
            model = modelId.trim()
        )
    }

    val displayedPresets = remember {
        listOf(
            AiProviderPreset.GROQ,
            AiProviderPreset.GEMINI,
            AiProviderPreset.OPENROUTER,
            AiProviderPreset.OPENAI,
            AiProviderPreset.APINEX,
            AiProviderPreset.CUSTOM
        )
    }

    val filteredModels = remember(loadedModels, modelFilter) {
        val q = modelFilter.trim().lowercase()
        val list = if (q.isEmpty()) loadedModels else loadedModels.filter { it.lowercase().contains(q) }
        list.take(60)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        com.jarvis.assistant.ui.theme.CrystalGlassBackdrop(
            persona = com.jarvis.assistant.persona.Persona.JARVIS,
            auraCenterYFraction = 0.22f
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 48.dp)
            ) {
                SettingsHeader(title = "ai provider", onBack = onBack)

                com.jarvis.assistant.ui.theme.JarvisGlassSurface(
                    isBottomDock = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                // 1. Provider Presets
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "provider preset",
                        style = JarvisStatusStyle,
                        color = palette.secondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        displayedPresets.forEach { preset ->
                            val selected = preset == selectedPreset
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(19.dp))
                                    .background(if (selected) palette.foreground else palette.background)
                                    .border(onePx, if (selected) palette.foreground else palette.hairline, RoundedCornerShape(19.dp))
                                    .testTag("ai_preset_${preset.id}")
                                    .clickable { selectPreset(preset) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = preset.displayName.lowercase(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    letterSpacing = 1.2.sp,
                                    color = if (selected) palette.background else palette.foreground
                                )
                            }
                        }
                    }
                }

                // 2. Base URL
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "base url",
                        style = JarvisStatusStyle,
                        color = palette.secondary
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(onePx, palette.hairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        if (baseUrl.isEmpty()) {
                            Text(
                                text = "https://your-openai-compatible-host/v1",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = palette.secondary
                            )
                        }
                        BasicTextField(
                            value = baseUrl,
                            onValueChange = {
                                baseUrl = it
                                testStatus = null
                                modelsStatus = null
                            },
                            singleLine = true,
                            cursorBrush = SolidColor(palette.foreground),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = palette.foreground
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_base_url_input")
                        )
                    }
                    Text(
                        text = "Uses POST /chat/completions and GET /models with Bearer auth.",
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Light,
                        fontSize = 11.sp,
                        color = palette.secondary
                    )
                }

                // 3. Encrypted API Key
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "api key (encrypted)",
                            style = JarvisStatusStyle,
                            color = palette.secondary
                        )
                        Text(
                            text = "saved: $maskedSavedKey",
                            style = JarvisStatusStyle,
                            color = palette.secondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(onePx, palette.hairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        if (apiKeyInput.isEmpty()) {
                            Text(
                                text = if (selectedPreset.requiresApiKey) {
                                    "paste ${selectedPreset.displayName} api key"
                                } else {
                                    "optional api key (leave blank if not required)"
                                },
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Light,
                                fontSize = 13.sp,
                                color = palette.secondary
                            )
                        }
                        BasicTextField(
                            value = apiKeyInput,
                            onValueChange = {
                                apiKeyInput = it
                                testStatus = null
                                modelsStatus = null
                            },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            cursorBrush = SolidColor(palette.foreground),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = palette.foreground
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_api_key_input")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PlainTextAction(
                            label = "paste",
                            testTag = "ai_key_paste_button",
                            onClick = {
                                haptics.tap()
                                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                                if (!clip.isNullOrBlank()) {
                                    apiKeyInput = AiProviderErrorClassifier.sanitizeKey(clip)
                                    testStatus = null
                                }
                            }
                        )
                        PlainTextAction(
                            label = "clear saved",
                            testTag = "ai_key_clear_button",
                            onClick = {
                                haptics.tap()
                                apiKeyInput = ""
                                store.clearApiKey(selectedPreset)
                                maskedSavedKey = store.maskKey("")
                                testStatus = "key cleared"
                                testSucceeded = null
                                onSaved()
                            }
                        )
                    }
                }

                // 4. Model ID + Load Models (GET /models)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "model id",
                            style = JarvisStatusStyle,
                            color = palette.secondary
                        )
                        PlainTextAction(
                            label = if (loadingModels) "loading..." else "load models",
                            testTag = "ai_load_models_button",
                            emphasized = !loadingModels,
                            onClick = {
                                if (loadingModels) return@PlainTextAction
                                haptics.tap()
                                loadingModels = true
                                modelsStatus = null
                                val cfg = buildCandidateConfig()
                                baseUrl = cfg.baseUrl
                                scope.launch {
                                    val adapter = AiProviderRegistry.adapterFor(cfg.provider)
                                    val res = adapter.listModels(cfg)
                                    loadingModels = false
                                    if (res.ok) {
                                        loadedModels = res.models
                                        modelsStatus = "loaded ${res.models.size} models — tap one or type below"
                                        if (modelId.isBlank() && res.models.isNotEmpty()) {
                                            modelId = res.models.first()
                                        }
                                        haptics.confirm()
                                    } else {
                                        loadedModels = emptyList()
                                        modelsStatus = res.error?.userMessage
                                            ?: "Could not load models. Type a model ID manually."
                                        haptics.error()
                                    }
                                }
                            }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(onePx, palette.hairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        if (modelId.isEmpty()) {
                            Text(
                                text = "type model id manually (e.g. llama-3.3-70b-versatile)",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = palette.secondary
                            )
                        }
                        BasicTextField(
                            value = modelId,
                            onValueChange = {
                                modelId = it
                                testStatus = null
                            },
                            singleLine = true,
                            cursorBrush = SolidColor(palette.foreground),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = palette.foreground
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_model_input")
                        )
                    }

                    if (!modelsStatus.isNullOrBlank()) {
                        Text(
                            text = modelsStatus.orEmpty(),
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = if (loadedModels.isNotEmpty()) palette.foreground else palette.secondary,
                            modifier = Modifier.testTag("ai_models_status")
                        )
                    }

                    if (loadedModels.size > 12) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(onePx, palette.hairline, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            if (modelFilter.isEmpty()) {
                                Text(
                                    text = "filter ${loadedModels.size} models...",
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 12.sp,
                                    color = palette.secondary
                                )
                            }
                            BasicTextField(
                                value = modelFilter,
                                onValueChange = { modelFilter = it },
                                singleLine = true,
                                cursorBrush = SolidColor(palette.foreground),
                                textStyle = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = palette.foreground
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_model_filter_input")
                            )
                        }
                    }

                    if (filteredModels.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            filteredModels.forEach { id ->
                                val isSelected = id == modelId.trim()
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (isSelected) palette.foreground else palette.background)
                                        .border(onePx, if (isSelected) palette.foreground else palette.hairline, RoundedCornerShape(14.dp))
                                        .clickable {
                                            haptics.tap()
                                            modelId = id
                                            testStatus = null
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = id,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (isSelected) palette.background else palette.foreground
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Test Connection
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .border(onePx, palette.foreground, RoundedCornerShape(22.dp))
                                .testTag("ai_test_connection_button")
                                .clickable {
                                    if (testing) return@clickable
                                    haptics.tap()
                                    testing = true
                                    testStatus = "testing..."
                                    testSucceeded = null
                                    val cfg = buildCandidateConfig()
                                    baseUrl = cfg.baseUrl
                                    scope.launch {
                                        val adapter = AiProviderRegistry.adapterFor(cfg.provider)
                                        val res = adapter.testConnection(cfg)
                                        testing = false
                                        testSucceeded = res.ok
                                        testStatus = if (res.ok) {
                                            haptics.confirm()
                                            res.message
                                        } else {
                                            haptics.error()
                                            val detail = res.error?.httpStatus?.let { "HTTP $it · " }.orEmpty()
                                            if (res.message.contains("HTTP ")) res.message else "$detail${res.message}"
                                        }
                                    }
                                }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (testing) "testing..." else "test connection",
                                style = JarvisStatusStyle,
                                color = palette.foreground
                            )
                        }
                    }

                    if (!testStatus.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    onePx,
                                    if (testSucceeded == true) palette.foreground else palette.hairline,
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("ai_test_result")
                        ) {
                            Text(
                                text = testStatus.orEmpty(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = if (testSucceeded == false) palette.foreground else palette.secondary
                            )
                        }
                    }
                }

                HairlineDivider()

                Text(
                    text = "Note: Agent Mode and in-app research use the selected AI provider. Real-time Gemini Live voice continues using your saved Gemini key when configured.",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Light,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = palette.secondary
                )

                // 6. Save / Cancel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PlainTextAction(
                        label = "cancel",
                        testTag = "ai_cancel_button",
                        onClick = {
                            haptics.tap()
                            onBack()
                        }
                    )
                    PlainTextAction(
                        label = "save & activate",
                        testTag = "ai_save_button",
                        emphasized = true,
                        onClick = {
                            val cleanUrl = AiProviderErrorClassifier.normalizeBaseUrl(
                                baseUrl.ifBlank { selectedPreset.defaultBaseUrl }
                            )
                            val cleanKey = if (apiKeyInput.isNotBlank()) apiKeyInput else null
                            store.saveConfig(
                                preset = selectedPreset,
                                rawBaseUrl = cleanUrl,
                                rawApiKey = cleanKey,
                                rawModel = modelId
                            )
                            haptics.confirm()
                            onSaved()
                            onBack()
                        }
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}
