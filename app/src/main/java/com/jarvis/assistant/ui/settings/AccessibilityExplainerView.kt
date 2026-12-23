package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** Guides users through enabling Accessibility (including Android 13+ restricted settings) and OEM keep-alive. */
@Composable
fun AccessibilityExplainerView(
    accessibilityEnabled: Boolean,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current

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
            SettingsHeader(title = "phone control", onBack = onBack)
            HairlineDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    text = if (accessibilityEnabled) "status: on" else "status: off",
                    style = JarvisStatusStyle,
                    color = palette.foreground
                )

                Text(
                    text = "Jarvis uses Android Accessibility only to inspect and interact with screen controls when you ask for a phone action. Banking, payment, authenticator, and password fields are blocked.",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Light,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = palette.secondary
                )

                HairlineDivider()

                Text(
                    text = "android 13+ sideload steps",
                    style = JarvisStatusStyle,
                    color = palette.foreground
                )
                Text(
                    text = "1. Open App info below.\n2. Tap the three dots in the top corner.\n3. Tap Allow restricted settings.\n4. Return and open Accessibility, then turn on Jarvis.",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Light,
                    fontSize = 15.sp,
                    lineHeight = 24.sp,
                    color = palette.secondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PlainTextAction(
                        label = "app info",
                        testTag = "accessibility_app_info_button",
                        emphasized = true,
                        onClick = {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    )
                    PlainTextAction(
                        label = "open accessibility",
                        testTag = "accessibility_open_settings_button",
                        emphasized = true,
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }
                        }
                    )
                }

                HairlineDivider()

                Text(
                    text = "background keep-alive",
                    style = JarvisStatusStyle,
                    color = palette.foreground
                )
                Text(
                    text = "Set battery usage to Unrestricted, disable pause app activity if unused, enable Autostart on OEM skins, and lock Jarvis in Recents for uninterrupted wake-word listening.",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Light,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = palette.secondary
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
