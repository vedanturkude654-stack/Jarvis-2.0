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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.data.JarvisNote
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** View, add, edit, and delete persistent notes created by voice or manually in Jarvis. */
@Composable
fun NotesScreen(
    notes: List<JarvisNote>,
    onSaveNote: (title: String, content: String) -> Unit,
    onDeleteNote: (id: String) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    val fmt = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())

    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.foreground,
        unfocusedBorderColor = palette.hairline,
        focusedTextColor = palette.foreground,
        unfocusedTextColor = palette.foreground,
        focusedLabelColor = palette.foreground,
        unfocusedLabelColor = palette.secondary,
        cursorColor = palette.foreground
    )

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
            SettingsHeader(title = "notes", onBack = onBack)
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
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("new / edit note", style = JarvisStatusStyle, color = palette.secondary)
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it.take(80) },
                            label = { Text("title (e.g. Study plan / अभ्यासाची नोट)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("note_title_input")
                        )
                        OutlinedTextField(
                            value = content,
                            onValueChange = { content = it.take(2000) },
                            label = { Text("content") },
                            maxLines = 4,
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("note_content_input")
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
                                color = palette.foreground
                            )
                            PlainTextAction(
                                label = "save note",
                                onClick = {
                                    if (title.isBlank() && content.isBlank()) {
                                        feedback = "enter title or content"
                                    } else {
                                        onSaveNote(title.ifBlank { "Note" }, content.ifBlank { title })
                                        title = ""
                                        content = ""
                                        feedback = "saved"
                                    }
                                },
                                testTag = "note_save_button",
                                emphasized = true
                            )
                        }
                        HairlineDivider()
                        Text("saved (${notes.size})", style = JarvisStatusStyle, color = palette.secondary)
                    }
                }

                if (notes.isEmpty()) {
                    item {
                        Text(
                            text = "no notes yet. say \"उद्या सकाळी ७ चा अलार्म लाव आणि अभ्यासाची नोट बनव\" or add one above.",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 14.sp,
                            color = palette.secondary,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                        )
                    }
                } else {
                    items(notes, key = { it.id }) { note ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp)
                                .border(onePx, palette.hairline, RoundedCornerShape(10.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = note.title,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp,
                                    color = palette.foreground,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 32.dp)
                                        .clickable {
                                            title = note.title
                                            content = note.content
                                            feedback = "editing"
                                        }
                                        .padding(horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("edit", style = JarvisStatusStyle, color = palette.foreground)
                                }
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 32.dp)
                                        .testTag("note_delete_${note.id}")
                                        .clickable { onDeleteNote(note.id) }
                                        .padding(horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("del", style = JarvisStatusStyle, color = palette.secondary)
                                }
                            }
                            Text(
                                text = note.content,
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Light,
                                fontSize = 13.sp,
                                color = palette.foreground.copy(alpha = 0.85f)
                            )
                            Text(
                                text = fmt.format(Date(note.updatedAtMs)),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = palette.secondary
                            )
                        }
                    }
                    item { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }
        }
    }
}
