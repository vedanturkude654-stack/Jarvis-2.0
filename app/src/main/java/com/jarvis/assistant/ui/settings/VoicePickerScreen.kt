package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** Voice selector with all 8 Gemini Live voices and a live "play" preview button per row. */
@Composable
fun VoicePickerScreen(
    selectedVoice: VoiceOption,
    playingVoice: VoiceOption?,
    previewError: String?,
    onSelectVoice: (VoiceOption) -> Unit,
    onPreviewVoice: (VoiceOption) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
        ) {
            SettingsHeader(title = "voice", onBack = onBack)
            HairlineDivider()

            if (!previewError.isNullOrBlank()) {
                Text(
                    text = previewError,
                    style = JarvisStatusStyle,
                    color = palette.foreground,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
                )
                HairlineDivider()
            }

            VoiceOption.entries.forEach { voice ->
                val isSelected = voice == selectedVoice
                val isPlaying = voice == playingVoice
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .testTag("voice_row_${voice.displayName}")
                        .clickable { onSelectVoice(voice) }
                        .padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isSelected) "${voice.displayName}  *" else voice.displayName,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 18.sp,
                            color = if (isSelected) palette.foreground else palette.secondary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (voice.isFemale) "female" else "male",
                            style = JarvisStatusStyle,
                            color = palette.secondary
                        )
                    }
                    PlainTextAction(
                        label = if (isPlaying) "playing" else "play",
                        testTag = "voice_play_${voice.displayName}",
                        emphasized = isPlaying || isSelected,
                        onClick = { onPreviewVoice(voice) }
                    )
                }
                HairlineDivider()
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}
