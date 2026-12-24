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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.service.ServiceLogEntry
import com.jarvis.assistant.service.WakeServiceStatus
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** Diagnostics screen displaying foreground wake service status, battery button, and live logs. */
@Composable
fun ServiceLogsScreen(
    status: WakeServiceStatus,
    lastError: String?,
    logs: List<ServiceLogEntry>,
    batteryUnrestricted: Boolean,
    micGranted: Boolean,
    onAllowUnrestrictedBattery: () -> Unit,
    onRestartService: () -> Unit,
    onStopService: () -> Unit,
    onClearLogs: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .weight(1f)
        ) {
            SettingsHeader(title = "service & logs", onBack = onBack)
            HairlineDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusLineRow("service status", status.label)
                StatusLineRow("mic permission", if (micGranted) "granted" else "missing")
                StatusLineRow("battery mode", if (batteryUnrestricted) "unrestricted" else "optimized")
                if (!lastError.isNullOrBlank()) {
                    Text(
                        text = "last issue: $lastError",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = palette.foreground
                    )
                }
            }

            HairlineDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("allow_unrestricted_battery_button")
                        .border(onePx, palette.foreground, RoundedCornerShape(6.dp))
                        .clickable(onClick = onAllowUnrestrictedBattery)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (batteryUnrestricted) "battery already unrestricted" else "allow unrestricted battery",
                        style = JarvisStatusStyle,
                        color = palette.foreground
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PlainTextAction(
                        label = "restart service",
                        onClick = onRestartService,
                        testTag = "restart_service_button",
                        emphasized = true
                    )
                    PlainTextAction(
                        label = "stop service",
                        onClick = onStopService,
                        testTag = "stop_service_button"
                    )
                    PlainTextAction(
                        label = "clear logs",
                        onClick = onClearLogs,
                        testTag = "clear_logs_button"
                    )
                }
            }

            HairlineDivider()
            Text(
                text = "live logs (${logs.size})",
                style = JarvisStatusStyle,
                color = palette.secondary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 20.dp),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(logs.asReversed(), key = { it.id }) { entry ->
                    Text(
                        text = "${entry.timestamp} [${entry.tag}] ${entry.message}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = if (entry.tag == "error" || entry.tag == "audio") palette.foreground else palette.secondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatusLineRow(label: String, value: String) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Light,
            fontSize = 15.sp,
            color = palette.secondary
        )
        Text(
            text = value,
            style = JarvisStatusStyle,
            color = palette.foreground
        )
    }
}
