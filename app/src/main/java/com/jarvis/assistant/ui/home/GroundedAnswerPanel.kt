package com.jarvis.assistant.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.search.GroundedAnswer
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalCrystalGlass
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.crystalGlassCard
import com.jarvis.assistant.ui.theme.jellyPress

/** In-app grounded answer card with tappable source links and suggestion chips. Never opens links automatically. */
@Composable
fun GroundedAnswerPanel(
    answer: GroundedAnswer,
    onTapSource: (String) -> Unit,
    onTapSuggestion: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    val glassBlur = LocalCrystalGlass.current.clarityBlurDp.dp

    Box(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.matchParentSize().crystalGlassCard(cornerRadius = 18.dp, blurDp = glassBlur))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = answer.query,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dismiss_answer_button")
                        .semantics { contentDescription = "Dismiss answer" }
                        .jellyPress {
                            haptics.tap()
                            onDismiss()
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "close",
                        style = JarvisStatusStyle,
                        color = palette.secondary
                    )
                }
            }

            if (!answer.notice.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(onePx, palette.hairline, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = answer.notice,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = palette.secondary,
                        lineHeight = 14.sp
                    )
                }
            }

            Text(
                text = answer.answerText,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = palette.foreground
            )

            if (answer.sources.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "sources (tap to open)",
                    style = JarvisStatusStyle,
                    color = palette.secondary
                )
                answer.sources.forEachIndexed { idx, source ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("answer_source_$idx")
                            .semantics { contentDescription = "Open source ${source.title}" }
                            .jellyPress {
                                haptics.tap()
                                onTapSource(source.url)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = source.title,
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 13.sp,
                            color = palette.foreground,
                            textDecoration = TextDecoration.Underline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (answer.suggestions.isNotEmpty()) {
                Text(
                    text = "suggestions",
                    style = JarvisStatusStyle,
                    color = palette.secondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    answer.suggestions.forEachIndexed { idx, suggestion ->
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("answer_suggestion_$idx")
                                .jellyPress {
                                    haptics.tap()
                                    onTapSuggestion(suggestion)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(modifier = Modifier.matchParentSize().crystalGlassCard(cornerRadius = 24.dp, blurDp = glassBlur))
                            Text(
                                text = suggestion,
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 12.sp,
                                color = palette.foreground,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
