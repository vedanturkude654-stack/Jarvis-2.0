package com.jarvis.assistant.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.R
import com.jarvis.assistant.service.JarvisUiState
import com.jarvis.assistant.ui.orb.JarvisOrb
import com.jarvis.assistant.ui.orb.OrbConfig
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** Strictly minimal monochrome Home screen: orb, one status line, plain settings link, hidden debug row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    uiState: JarvisUiState,
    orbConfig: OrbConfig,
    onOrbClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleDebug: () -> Unit,
    onSelectDebugState: (OrbState) -> Unit,
    onChangeDebugAudio: (Float) -> Unit,
    onTogglePulse: () -> Unit,
    onCyclePersona: () -> Unit,
    onTapAnswerSource: (String) -> Unit,
    onTapAnswerSuggestion: (String) -> Unit,
    onDismissAnswer: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val settingsCd = stringResource(R.string.cd_settings_link)
    val bgColor = if (uiState.darkTheme) orbConfig.resolvedBackground() else palette.background

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Plain top-right "settings" link (no icon).
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 16.dp)
                .heightIn(min = 48.dp)
                .testTag("settings_link")
                .semantics { contentDescription = settingsCd }
                .clickable(onClick = onOpenSettings)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.settings_link),
                style = JarvisStatusStyle,
                color = palette.secondary
            )
        }

        // Centered orb and optional monospace status line.
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            JarvisOrb(
                state = uiState.orbState,
                audioLevel = uiState.audioLevel,
                dotColor = palette.foreground,
                persona = uiState.activePersona,
                personaDisplayName = uiState.activePersonaDisplayName,
                switchTriggerToken = uiState.personalitySwitchToken,
                accentModeEnabled = uiState.personaAccentsEnabled,
                pulseEnabled = uiState.pulseEnabled,
                orbConfig = orbConfig,
                contentDescriptionText = stringResource(R.string.cd_jarvis_orb),
                onClick = onOrbClick,
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .aspectRatio(1f)
            )

            Spacer(modifier = Modifier.height(24.dp))

            if (orbConfig.showStatusText || uiState.transientError != null || !uiState.hasApiKey) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("status_line")
                        .combinedClickable(
                            onClick = {},
                            onLongClick = onToggleDebug
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = uiState.statusText,
                        style = JarvisStatusStyle,
                        color = if (uiState.transientError != null || !uiState.hasApiKey) {
                            palette.foreground
                        } else {
                            palette.secondary
                        },
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                // Keep hidden long-press target even when status label is hidden.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("status_line")
                        .combinedClickable(
                            onClick = {},
                            onLongClick = onToggleDebug
                        )
                )
            }
        }

        // In-app grounded answer overlay (never opens Chrome automatically).
        AnimatedVisibility(
            visible = uiState.latestAnswer != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .heightIn(max = 360.dp)
        ) {
            uiState.latestAnswer?.let { answer ->
                GroundedAnswerPanel(
                    answer = answer,
                    onTapSource = onTapAnswerSource,
                    onTapSuggestion = onTapAnswerSuggestion,
                    onDismiss = onDismissAnswer
                )
            }
        }

        // Hidden debug strip toggled by long-pressing the status line.
        AnimatedVisibility(
            visible = uiState.debugVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.background)
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OrbState.entries.forEach { state ->
                        val selected = uiState.orbState == state
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("debug_state_${state.name.lowercase()}")
                                .clickable { onSelectDebugState(state) }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = state.statusLabel,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                letterSpacing = 1.6.sp,
                                color = if (selected) palette.foreground else palette.secondary
                            )
                        }
                    }
                }

                Slider(
                    value = uiState.audioLevel,
                    onValueChange = onChangeDebugAudio,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.foreground,
                        activeTrackColor = palette.foreground,
                        inactiveTrackColor = palette.hairline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("debug_audio_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("debug_pulse_toggle")
                            .clickable(onClick = onTogglePulse)
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (uiState.pulseEnabled) "pulse:on" else "pulse:off",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            letterSpacing = 1.8.sp,
                            color = palette.foreground
                        )
                    }

                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("debug_persona_cycle")
                            .clickable(onClick = onCyclePersona)
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "persona:${uiState.activePersona.label}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            letterSpacing = 1.8.sp,
                            color = palette.foreground
                        )
                    }

                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("debug_voice_lock_score")
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "lock:${"%.2f".format(uiState.voiceLockScore)}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            letterSpacing = 1.6.sp,
                            color = palette.secondary
                        )
                    }
                }
            }
        }
    }
}
