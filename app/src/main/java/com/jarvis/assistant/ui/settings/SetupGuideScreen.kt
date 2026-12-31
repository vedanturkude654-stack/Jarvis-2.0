package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.service.JarvisUiState
import com.jarvis.assistant.ui.theme.CrystalGlassInsetSection
import com.jarvis.assistant.ui.theme.CrystalHairline
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.crystalGlassCard
import com.jarvis.assistant.ui.theme.jellyPress

/**
 * Interactive setup checklist and complete feature guide for new users.
 * Shows live status of every permission/feature with one-tap setup actions,
 * crowded-area tuning tips, and example voice prompts for every Jarvis capability.
 */
@Composable
fun SetupGuideScreen(
    uiState: JarvisUiState,
    micGranted: Boolean,
    notifGranted: Boolean,
    isFirstRun: Boolean,
    onOpenApiKey: () -> Unit,
    onRequestMicAndNotif: () -> Unit,
    onAllowUnrestrictedBattery: () -> Unit,
    onOpenScreenVision: () -> Unit,
    onOpenVoiceLock: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onToggleCrowdMode: (Boolean) -> Unit,
    onTryCommand: (String) -> Unit,
    onComplete: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }

    val requiredDone = listOf(
        uiState.hasApiKey,
        micGranted,
        notifGranted,
        uiState.batteryUnrestricted,
        uiState.overlayGranted,
        uiState.voiceLockEnrolled
    ).count { it }
    val totalChecklist = 6

    Box(modifier = Modifier.fillMaxSize()) {
        com.jarvis.assistant.ui.theme.CrystalGlassBackdrop(
            persona = uiState.activePersona,
            auraCenterYFraction = 0.20f
        )
        val aura = if (uiState.personaAccentsEnabled) {
            com.jarvis.assistant.ui.theme.crystalAuraColorsFor(uiState.activePersona)
        } else {
            com.jarvis.assistant.ui.theme.PersonaAuraColors(
                primary = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.40f),
                secondary = androidx.compose.ui.graphics.Color(0xFF94A3B8).copy(alpha = 0.30f),
                badgeAccent = androidx.compose.ui.graphics.Color.White
            )
        }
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
                    .weight(1f)
            ) {
                SettingsHeader(
                    title = if (isFirstRun) "welcome" else "setup & guide",
                    onBack = if (isFirstRun) onComplete else onBack
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp)
                ) {
                    // Live readiness progress bar inside a transparent crystal glass card.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .crystalGlassCard(shape = RoundedCornerShape(22.dp), emphasized = true)
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "READINESS",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                letterSpacing = 1.6.sp,
                                color = palette.secondary
                            )
                            Text(
                                text = "$requiredDone / $totalChecklist Ready",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                                fontSize = 11.sp,
                                letterSpacing = 1.0.sp,
                                color = aura.badgeAccent
                            )
                        }
                        Text(
                            text = "Set up Jarvis once so wake word, autonomous tasks, in-app research, and crowded-area filtering all work smoothly.",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = palette.foreground
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((requiredDone.toFloat() / totalChecklist).coerceIn(0.05f, 1f))
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(aura.badgeAccent)
                            )
                        }
                    }

                CrystalGlassInsetSection(header = "1 · Interactive Setup") {
                    SetupStepRow(
                        title = "gemini api key",
                        tag = "required",
                        detail = "Powers live voice, autonomous multi-step tasks, and live research right inside Jarvis (encrypted on device).",
                        done = uiState.hasApiKey,
                        actionLabel = if (uiState.hasApiKey) "edit" else "add key",
                        onClick = onOpenApiKey
                    )
                    CrystalHairline()

                    SetupStepRow(
                        title = "microphone permission",
                        tag = "required",
                        detail = "Needed for hands-free \"Hey Jarvis\" detection and live voice conversations.",
                        done = micGranted,
                        actionLabel = if (micGranted) "granted" else "allow",
                        onClick = onRequestMicAndNotif
                    )
                    CrystalHairline()

                    SetupStepRow(
                        title = "notifications",
                        tag = "recommended",
                        detail = "Shows the background listening bar with one-tap Talk and Stop buttons.",
                        done = notifGranted,
                        actionLabel = if (notifGranted) "granted" else "allow",
                        onClick = onRequestMicAndNotif
                    )
                    CrystalHairline()

                    SetupStepRow(
                        title = "unrestricted battery",
                        tag = "recommended",
                        detail = "Stops Android 12+ from putting background wake listening to sleep when your screen is off.",
                        done = uiState.batteryUnrestricted,
                        actionLabel = if (uiState.batteryUnrestricted) "done" else "enable",
                        onClick = onAllowUnrestrictedBattery
                    )
                    CrystalHairline()

                    SetupStepRow(
                        title = "screen vision & floating button",
                        tag = "optional",
                        detail = "Lets Jarvis read your screen on demand (after Android's capture popup) via a floating J button — never taps or types in other apps, and never saves screenshots.",
                        done = uiState.overlayGranted,
                        actionLabel = if (uiState.overlayGranted) "ready" else "allow",
                        onClick = onOpenScreenVision
                    )
                    CrystalHairline()

                    SetupStepRow(
                        title = "voice lock",
                        tag = "best for crowds",
                        detail = "Enrolls your voiceprint so strangers or TV audio won't trigger Jarvis or switch personas in crowded places.",
                        done = uiState.voiceLockEnrolled,
                        actionLabel = if (uiState.voiceLockEnrolled) "enrolled" else "enroll",
                        onClick = onOpenVoiceLock
                    )
                    CrystalHairline()

                    SetupStepRow(
                        title = "notification reader",
                        tag = "optional",
                        detail = "Lets Morning and Driving routines read unread alerts when you ask.",
                        done = uiState.notificationListenerEnabled,
                        actionLabel = if (uiState.notificationListenerEnabled) "on" else "open",
                        onClick = onOpenNotificationSettings
                    )
                    CrystalHairline()

                    // Inline Crowd Filter toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "crowd noise filter",
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Normal,
                                fontSize = 15.sp,
                                color = palette.foreground
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "Cuts wind/traffic rumble, disables gain boost on background chatter, and applies an adaptive speech gate for noisy areas.",
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Light,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = palette.secondary
                            )
                        }
                        MonochromeSwitch(
                            checked = uiState.crowdModeEnabled,
                            onCheckedChange = onToggleCrowdMode,
                            testTag = "guide_crowd_mode_switch",
                            contentDescriptionText = "Crowd noise filter"
                        )
                    }
                }

                CrystalGlassInsetSection(header = "2 · Using Jarvis in Crowded Areas") {
                    GuideParagraph(
                        heading = "Noise-ready activation",
                        body = "• Keep \"crowd noise filter\" ON (enabled by default).\n" +
                            "• Enroll Voice Lock so nearby voices don't trigger Jarvis.\n" +
                            "• In very loud traffic or markets, swipe down and tap the Jarvis Quick Settings tile (or tap Talk / use \"ask or command...\" silent typing).\n" +
                            "• Speak clearly ~20–30 cm from your phone's bottom mic, or wear earphones/Bluetooth buds for best accuracy."
                    )
                }

                CrystalGlassInsetSection(header = "3 · Background Voice Activation") {
                    GuideParagraph(
                        heading = "Wake phrases & shortcuts",
                        body = "• Say \"Hey Jarvis\" or \"Ok Jarvis\" (or \"Are Jarvis\" / \"Jarvis aik\" in hinglish+marathi wake pack).\n" +
                            "• Say \"Activate Friday\" or \"Send Maya\" to switch persona (requires enrolled Voice Lock).\n" +
                            "• Add the Jarvis Quick Settings tile: swipe down twice → Edit → drag Jarvis into your tiles.\n" +
                            "• Wake listening pauses automatically during phone calls and resumes when the call ends.\n" +
                            "• If you reboot your phone, open the notification banner once if Android pauses mic auto-start."
                    )
                }

                CrystalGlassInsetSection(header = "4 · Agent Mode & Smart Tasks") {
                    GuideParagraph(
                        heading = "Safe tool-only multi-step goals",
                        body = "Give a full goal in Marathi, Hindi, or English — Jarvis shows the plan on screen, runs direct app tools, speaks short updates, lets you steer mid-run, and records deletable task history. Jarvis does NOT use Accessibility permission or tap inside other apps:\n" +
                            "• \"उद्या सकाळी ७ चा अलार्म लाव आणि अभ्यासाची नोट बनव\"\n" +
                            "• \"Use Spotify from now\" or \"गाण्यासाठी YouTube वापर\"\n" +
                            "• \"Play lo-fi study beats\" (remembers your preferred music app)\n" +
                            "Say \"stop\" or \"थांब\" anytime to cancel remaining steps."
                    )
                }

                CrystalGlassInsetSection(header = "5 · Screen & Image Vision") {
                    GuideParagraph(
                        heading = "Camera, gallery, Share menu & floating J",
                        body = "• Tap camera/gallery on Home, or Share any image to Jarvis to read Hindi, Marathi, or English text, documents, and questions.\n" +
                            "• Say \"look at my screen\" to start MediaProjection with a visible Stop notification and optional floating J button.\n" +
                            "• Only one frame is sent when you ask — never saved to disk. Say \"stop looking\" to end screen access."
                    )
                }

                CrystalGlassInsetSection(header = "6 · Try a Quick Example") {
                    listOf(
                        "उद्या सकाळी ७ चा अलार्म लाव आणि अभ्यासाची नोट बनव" to "Marathi Agent Mode multi-step plan",
                        "check phone status" to "Check battery, network & volumes",
                        "focus mode" to "Run Focus routine (mute, 25m timer)",
                        "calculate 1450 * 1.18" to "Instant offline math calculator"
                    ).forEachIndexed { idx, (cmd, desc) ->
                        if (idx > 0) CrystalHairline()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .jellyPress { onTryCommand(cmd) }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = cmd,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.sp,
                                    color = palette.foreground
                                )
                                Text(
                                    text = desc,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 11.sp,
                                    color = palette.secondary
                                )
                            }
                            Text(
                                text = "try",
                                style = JarvisStatusStyle,
                                color = aura.badgeAccent
                            )
                        }
                    }
                }

                CrystalGlassInsetSection(header = "7 · Safety Rules") {
                    GuideParagraph(
                        heading = "Always protected",
                        body = "Jarvis never opens banking, UPI, wallet, authenticator, or password apps, never types passwords/PINs/OTPs, and always asks before sending messages, posting, buying, paying, deleting, or calling unknown numbers."
                    )
                }
            }

            CrystalHairline()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("setup_guide_done_button")
                        .crystalGlassCard(shape = RoundedCornerShape(25.dp), emphasized = true, tintColor = aura.badgeAccent)
                        .jellyPress(onClick = onComplete),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isFirstRun) "start using jarvis" else "done",
                        style = JarvisStatusStyle,
                        color = palette.foreground
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val palette = LocalJarvisPalette.current
    Text(
        text = text,
        style = JarvisStatusStyle,
        color = palette.secondary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun SetupStepRow(
    title: String,
    tag: String,
    detail: String,
    done: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .jellyPress(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (done) "✓" else "·",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = if (done) palette.foreground else palette.secondary
                )
                Text(
                    text = title,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Normal,
                    fontSize = 15.sp,
                    color = palette.foreground
                )
                Text(
                    text = tag,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    letterSpacing = 1.0.sp,
                    color = palette.secondary
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = detail,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = palette.secondary
            )
        }

        Box(
            modifier = Modifier
                .heightIn(min = 38.dp)
                .clip(RoundedCornerShape(19.dp))
                .border(
                    onePx,
                    if (done) palette.hairline else palette.foreground,
                    RoundedCornerShape(19.dp)
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = actionLabel,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 1.3.sp,
                color = if (done) palette.secondary else palette.foreground
            )
        }
    }
}

@Composable
private fun GuideParagraph(heading: String, body: String) {
    val palette = LocalJarvisPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = heading,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            color = palette.foreground
        )
        Text(
            text = body,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Light,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = palette.secondary
        )
    }
}
