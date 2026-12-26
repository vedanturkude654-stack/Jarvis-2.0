package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.memory.ConversationTurn
import com.jarvis.assistant.memory.MemoryCategory
import com.jarvis.assistant.memory.MemoryItem
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** Privacy-safe encrypted memory & preferences dashboard to view, edit, add, filter, and delete everything remembered. */
@Composable
fun MemorySettingsScreen(
    memories: List<MemoryItem>,
    recentTurns: List<ConversationTurn>,
    learningEnabled: Boolean,
    preferredMusicApp: String? = null,
    installedMusicApps: List<String> = emptyList(),
    onSelectMusicApp: (String) -> Unit = {},
    onClearMusicApp: () -> Unit = {},
    onToggleLearning: (Boolean) -> Unit,
    onAddMemory: (MemoryCategory, String, String) -> Boolean,
    onEditMemory: (String, MemoryCategory, String, String) -> Boolean = { _, _, _, _ -> false },
    onDeleteMemory: (String) -> Unit,
    onClearMemories: () -> Unit,
    onClearHistory: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }

    var filter by remember { mutableStateOf<MemoryCategory?>(null) }
    var newCategory by remember { mutableStateOf(MemoryCategory.PREFERENCE) }
    var newKey by remember { mutableStateOf("") }
    var newValue by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }

    val visibleMemories = remember(memories, filter) {
        if (filter == null) memories else memories.filter { it.category == filter }
    }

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
            SettingsHeader(title = "memory & prefs", onBack = onBack)
            HairlineDivider()

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "auto-learn from chats",
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 17.sp,
                                    color = palette.foreground
                                )
                                Text(
                                    text = "stored encrypted on this phone; sensitive codes skipped",
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 12.sp,
                                    color = palette.secondary
                                )
                            }
                            MonochromeSwitch(
                                checked = learningEnabled,
                                onCheckedChange = onToggleLearning,
                                testTag = "memory_learning_switch",
                                contentDescriptionText = "Toggle automatic memory learning"
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "saved: ${memories.size}",
                                style = JarvisStatusStyle,
                                color = palette.secondary
                            )
                            Text(
                                text = "recent turns: ${recentTurns.size}",
                                style = JarvisStatusStyle,
                                color = palette.secondary
                            )
                        }

                        HairlineDivider()

                        // Preferred music app (learned or user-selected)
                        Text("saved music app", style = JarvisStatusStyle, color = palette.secondary)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = preferredMusicApp ?: "not set (Jarvis asks once)",
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Normal,
                                fontSize = 15.sp,
                                color = palette.foreground,
                                modifier = Modifier.weight(1f)
                            )
                            if (!preferredMusicApp.isNullOrBlank()) {
                                PlainTextAction(
                                    label = "clear",
                                    onClick = onClearMusicApp,
                                    testTag = "memory_clear_music_app"
                                )
                            }
                        }
                        if (installedMusicApps.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                installedMusicApps.forEach { appLabel ->
                                    MemoryChip(
                                        label = appLabel,
                                        selected = preferredMusicApp.equals(appLabel, ignoreCase = true),
                                        testTag = "music_app_${appLabel.lowercase().replace(' ', '_')}",
                                        onClick = { onSelectMusicApp(appLabel) }
                                    )
                                }
                            }
                        }

                        HairlineDivider()

                        Text(if (editingId != null) "edit memory" else "add memory", style = JarvisStatusStyle, color = palette.secondary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MemoryCategory.entries.forEach { cat ->
                                MemoryChip(
                                    label = cat.label,
                                    selected = newCategory == cat,
                                    testTag = "memory_new_cat_${cat.id}",
                                    onClick = { newCategory = cat }
                                )
                            }
                        }

                        val fieldColors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.foreground,
                            unfocusedBorderColor = palette.hairline,
                            focusedTextColor = palette.foreground,
                            unfocusedTextColor = palette.foreground,
                            focusedLabelColor = palette.foreground,
                            unfocusedLabelColor = palette.secondary,
                            cursorColor = palette.foreground
                        )

                        OutlinedTextField(
                            value = newKey,
                            onValueChange = { newKey = it.take(48) },
                            label = { Text("topic (e.g. coffee, goal)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("memory_key_input")
                        )

                        OutlinedTextField(
                            value = newValue,
                            onValueChange = { newValue = it.take(200) },
                            label = { Text("what should Jarvis remember?") },
                            maxLines = 3,
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("memory_value_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = feedback.orEmpty(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = palette.foreground,
                                modifier = Modifier.weight(1f)
                            )
                            if (editingId != null) {
                                PlainTextAction(
                                    label = "cancel",
                                    onClick = {
                                        editingId = null
                                        newKey = ""
                                        newValue = ""
                                        feedback = null
                                    },
                                    testTag = "memory_cancel_edit_button"
                                )
                            }
                            PlainTextAction(
                                label = if (editingId != null) "update" else "save memory",
                                onClick = {
                                    val targetId = editingId
                                    val ok = if (targetId != null) {
                                        onEditMemory(targetId, newCategory, newKey, newValue)
                                    } else {
                                        onAddMemory(newCategory, newKey, newValue)
                                    }
                                    if (ok) {
                                        editingId = null
                                        newKey = ""
                                        newValue = ""
                                        feedback = if (targetId != null) "updated" else "saved"
                                    } else {
                                        feedback = "enter valid non-sensitive info"
                                    }
                                },
                                testTag = "memory_save_button",
                                emphasized = true
                            )
                        }

                        HairlineDivider()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MemoryChip(
                                label = "all",
                                selected = filter == null,
                                testTag = "memory_filter_all",
                                onClick = { filter = null }
                            )
                            MemoryCategory.entries.forEach { cat ->
                                MemoryChip(
                                    label = cat.label,
                                    selected = filter == cat,
                                    testTag = "memory_filter_${cat.id}",
                                    onClick = { filter = cat }
                                )
                            }
                        }
                    }
                }

                if (visibleMemories.isEmpty()) {
                    item {
                        Text(
                            text = "no memories yet — talk with Jarvis or add one above.",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 14.sp,
                            color = palette.secondary,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                        )
                    }
                } else {
                    items(visibleMemories, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp)
                                .border(onePx, palette.hairline, RoundedCornerShape(8.dp))
                                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${item.category.label} · ${item.source}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = palette.secondary
                                )
                                Text(
                                    text = item.key,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp,
                                    color = palette.foreground
                                )
                                Text(
                                    text = item.value,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 13.sp,
                                    color = palette.secondary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("memory_edit_${item.id}")
                                    .clickable {
                                        editingId = item.id
                                        newCategory = item.category
                                        newKey = item.key
                                        newValue = item.value
                                        feedback = "editing"
                                    }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "edit",
                                    style = JarvisStatusStyle,
                                    color = palette.foreground
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("memory_delete_${item.id}")
                                    .semantics { contentDescription = "Delete memory ${item.key}" }
                                    .clickable { onDeleteMemory(item.id) }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "del",
                                    style = JarvisStatusStyle,
                                    color = palette.secondary
                                )
                            }
                        }
                    }
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HairlineDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            PlainTextAction(
                                label = if (showHistory) "hide recent chats" else "show recent chats",
                                onClick = { showHistory = !showHistory },
                                testTag = "memory_toggle_history_button",
                                emphasized = true
                            )
                            PlainTextAction(
                                label = "clear memories",
                                onClick = onClearMemories,
                                testTag = "memory_clear_all_button"
                            )
                        }

                        if (showHistory) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "past conversation context",
                                    style = JarvisStatusStyle,
                                    color = palette.secondary
                                )
                                PlainTextAction(
                                    label = "clear history",
                                    onClick = onClearHistory,
                                    testTag = "memory_clear_history_button"
                                )
                            }
                            if (recentTurns.isEmpty()) {
                                Text(
                                    text = "no recent chat context saved.",
                                    fontFamily = FontFamily.SansSerif,
                                    fontSize = 13.sp,
                                    color = palette.secondary
                                )
                            } else {
                                recentTurns.asReversed().take(12).forEach { turn ->
                                    Text(
                                        text = "${turn.role}: ${turn.text}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = if (turn.role == "user") palette.foreground else palette.secondary
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .border(
                onePx,
                if (selected) palette.foreground else palette.hairline,
                RoundedCornerShape(24.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = JarvisStatusStyle,
            color = if (selected) palette.foreground else palette.secondary
        )
    }
}
