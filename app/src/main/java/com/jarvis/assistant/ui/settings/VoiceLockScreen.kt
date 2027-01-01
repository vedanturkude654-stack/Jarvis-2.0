package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.voiceauth.SpeakerVoiceLock
import kotlinx.coroutines.launch

/** Monochrome 3-phrase local speaker enrollment and threshold screen. */
@Composable
fun VoiceLockScreen(
    voiceLock: SpeakerVoiceLock,
    voiceLockEnabled: Boolean,
    voiceLockStrict: Boolean,
    voiceLockThreshold: Float,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleStrict: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onRefreshState: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val scope = rememberCoroutineScope()
    val enrolledCount by voiceLock.enrolledCount.collectAsState()
    val isEnrolled by voiceLock.isEnrolled.collectAsState()
    val liveLevel by voiceLock.liveLevel.collectAsState()
    val lastScore by voiceLock.lastScore.collectAsState()

    var recording by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    val nextPhraseIndex = enrolledCount.coerceIn(0, SpeakerVoiceLock.ENROLLMENT_PHRASES.lastIndex)
    val nextPhrase = SpeakerVoiceLock.ENROLLMENT_PHRASES[nextPhraseIndex]

    Box(modifier = Modifier.fillMaxSize()) {
        com.jarvis.assistant.ui.theme.CrystalGlassBackdrop(
            persona = com.jarvis.assistant.persona.Persona.JARVIS,
            auraCenterYFraction = 0.25f
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            ) {
                SettingsHeader(title = "voice lock", onBack = onBack)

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
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = if (isEnrolled) "status: enrolled" else "status: $enrolledCount / 3 phrases",
                            style = JarvisStatusStyle,
                            color = palette.foreground
                        )

                Text(
                    text = "Speak naturally at normal volume. Samples are gain-normalized and stored only as an encrypted local template.",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Light,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = palette.secondary
                )

                Text(
                    text = "\"$nextPhrase\"",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Light,
                    fontSize = 20.sp,
                    color = palette.foreground
                )

                // Flat monochrome live level bar.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(palette.hairline)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(liveLevel.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(palette.foreground)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PlainTextAction(
                        label = if (recording) "recording" else "record phrase",
                        testTag = "voice_lock_record_button",
                        emphasized = !recording,
                        onClick = {
                            if (recording) return@PlainTextAction
                            recording = true
                            statusMessage = "listening"
                            scope.launch {
                                val ok = voiceLock.recordEnrollmentSample()
                                recording = false
                                statusMessage = if (ok) "captured" else "try again"
                                onRefreshState()
                            }
                        }
                    )
                    PlainTextAction(
                        label = "clear",
                        testTag = "voice_lock_clear_button",
                        onClick = {
                            voiceLock.clearEnrollment()
                            statusMessage = "cleared"
                            onRefreshState()
                        }
                    )
                }

                if (statusMessage != null) {
                    Text(
                        text = statusMessage.orEmpty(),
                        style = JarvisStatusStyle,
                        color = palette.secondary
                    )
                }

                HairlineDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "enable voice lock",
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Light,
                        fontSize = 16.sp,
                        color = palette.foreground
                    )
                    MonochromeSwitch(
                        checked = voiceLockEnabled && isEnrolled,
                        onCheckedChange = { if (isEnrolled) onToggleEnabled(it) },
                        testTag = "voice_lock_enabled_switch",
                        contentDescriptionText = "Enable voice lock"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (voiceLockStrict) "strict speaker lock" else "relaxed fallback",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 16.sp,
                            color = palette.foreground
                        )
                        Text(
                            text = "last match: ${"%.2f".format(lastScore)}",
                            style = JarvisStatusStyle,
                            color = palette.secondary
                        )
                    }
                    MonochromeSwitch(
                        checked = voiceLockStrict,
                        onCheckedChange = onToggleStrict,
                        testTag = "voice_lock_strict_switch",
                        contentDescriptionText = "Strict speaker lock"
                    )
                }

                com.jarvis.assistant.ui.theme.LiquidSphereSlider(
                    label = "Match Threshold",
                    value = voiceLockThreshold,
                    onValueChange = onThresholdChange,
                    valueRange = 0.40f..0.85f,
                    valueLabel = "%.2f".format(voiceLockThreshold),
                    accent = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                    testTag = "voice_lock_threshold_slider",
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}
