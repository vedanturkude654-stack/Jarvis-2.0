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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.routines.JarvisRoutine
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** Lists built-in and custom voice routines with one-tap run and step previews. */
@Composable
fun RoutinesScreen(
    routines: List<JarvisRoutine>,
    onRunRoutine: (JarvisRoutine) -> Unit,
    onDeleteRoutine: (String) -> Unit,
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
            SettingsHeader(title = "routines", onBack = onBack)
            HairlineDivider()

            Text(
                text = "say a trigger phrase or tap run to execute all steps at once. ask jarvis to save a new routine anytime.",
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = palette.secondary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
            )

            HairlineDivider()

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(routines, key = { it.id }) { routine ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = routine.name.lowercase(),
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = 17.sp,
                                        color = palette.foreground
                                    )
                                    Text(
                                        text = if (routine.isBuiltIn) "built-in" else "custom",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        letterSpacing = 1.2.sp,
                                        color = palette.secondary
                                    )
                                }
                                Text(
                                    text = routine.description,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 13.sp,
                                    color = palette.secondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!routine.isBuiltIn) {
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .clickable { onDeleteRoutine(routine.id) }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "del",
                                            style = JarvisStatusStyle,
                                            color = palette.secondary
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .testTag("run_routine_${routine.id}")
                                        .border(onePx, palette.foreground, RoundedCornerShape(22.dp))
                                        .clickable { onRunRoutine(routine) }
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "run",
                                        style = JarvisStatusStyle,
                                        color = palette.foreground
                                    )
                                }
                            }
                        }

                        if (routine.triggers.isNotEmpty()) {
                            Text(
                                text = "say: " + routine.triggers.take(3).joinToString(" / ") { "\"$it\"" },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = palette.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            routine.steps.forEachIndexed { idx, step ->
                                Text(
                                    text = "${idx + 1}. ${step.label}",
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 12.sp,
                                    color = palette.secondary
                                )
                            }
                        }
                    }
                    HairlineDivider()
                }
                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}
