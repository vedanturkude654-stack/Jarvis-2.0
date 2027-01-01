package com.jarvis.assistant.ui.settings

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.live.GeminiLiveClient
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlinx.coroutines.launch

/** Monochrome API key editor with paste, clear, save, cancel, and 9-second Live WebSocket test. */
@Composable
fun ApiKeyEditorScreen(
    maskedCurrentKey: String,
    selectedVoice: VoiceOption,
    onReadStoredKey: () -> String?,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val onePx = with(LocalDensity.current) { 1.toDp() }

    var input by remember { mutableStateOf("") }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        com.jarvis.assistant.ui.theme.CrystalGlassBackdrop(
            persona = com.jarvis.assistant.persona.Persona.JARVIS,
            auraCenterYFraction = 0.25f
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            ) {
                SettingsHeader(title = "api key", onBack = onBack)

                com.jarvis.assistant.ui.theme.JarvisGlassSurface(
                    isBottomDock = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Text(
                            text = "current: $maskedCurrentKey",
                            style = JarvisStatusStyle,
                            color = palette.secondary
                        )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(onePx, palette.hairline)
                        .padding(horizontal = 16.dp, vertical = 18.dp)
                ) {
                    if (input.isEmpty()) {
                        Text(
                            text = "paste gemini api key",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 15.sp,
                            color = palette.secondary
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it; testStatus = null },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        cursorBrush = SolidColor(palette.foreground),
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            color = palette.foreground
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_key_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PlainTextAction(
                        label = "paste",
                        testTag = "api_key_paste_button",
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (!clip.isNullOrBlank()) {
                                input = clip.trim()
                                testStatus = null
                            }
                        }
                    )
                    PlainTextAction(
                        label = "clear",
                        testTag = "api_key_clear_button",
                        onClick = {
                            input = ""
                            onClear()
                            testStatus = "cleared"
                        }
                    )
                    PlainTextAction(
                        label = if (testing) "testing" else "test",
                        testTag = "api_key_test_button",
                        emphasized = !testing,
                        onClick = {
                            if (testing) return@PlainTextAction
                            val candidate = input.trim().ifEmpty { onReadStoredKey().orEmpty() }
                            if (candidate.isBlank()) {
                                testStatus = "failed"
                                return@PlainTextAction
                            }
                            testing = true
                            testStatus = "testing"
                            scope.launch {
                                val result = GeminiLiveClient.testConnectionDetailed(candidate, selectedVoice)
                                testing = false
                                testStatus = result.message
                            }
                        }
                    )
                }

                if (testStatus != null) {
                    Text(
                        text = testStatus.orEmpty(),
                        style = JarvisStatusStyle,
                        color = palette.foreground,
                        modifier = Modifier.testTag("api_key_test_status")
                    )
                }

                Text(
                    text = "stored locally with aes-256 encryption. never logged or synced.",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Light,
                    fontSize = 13.sp,
                    color = palette.secondary
                )

                Spacer(modifier = Modifier.height(8.dp))
                HairlineDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PlainTextAction(
                        label = "cancel",
                        testTag = "api_key_cancel_button",
                        onClick = onBack
                    )
                    PlainTextAction(
                        label = "save",
                        testTag = "api_key_save_button",
                        emphasized = true,
                        onClick = {
                            if (input.isNotBlank()) {
                                onSave(input)
                            }
                            onBack()
                        }
                    )
                }
            }
        }
            }
        }
    }
}
