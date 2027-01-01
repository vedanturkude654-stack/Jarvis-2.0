package com.jarvis.assistant.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.R
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalCrystalGlass
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.LocalLiquidGlass
import com.jarvis.assistant.ui.theme.crystalGlassCard
import com.jarvis.assistant.ui.theme.jellyPress
import com.jarvis.assistant.ui.theme.jellyPressScale

/** True 1px hairline divider matched to the current screen density (softened in crystal glass mode). */
@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    val dividerColor = if (glass.enabled) {
        palette.foreground.copy(alpha = if (palette.isDark) 0.08f else 0.10f)
    } else {
        palette.hairline
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(onePx)
            .background(dividerColor)
    )
}

/** Shared top bar with a Crystal Glass back pill, jellyPress bounce, and haptic tap feedback. */
@Composable
fun SettingsHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val backCd = stringResource(R.string.cd_back_link)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Light,
            fontSize = 24.sp,
            color = palette.foreground
        )
        com.jarvis.assistant.ui.theme.JarvisGlassSurface(
            isBottomDock = true,
            maxCornerDp = 22f,
            modifier = Modifier
                .heightIn(min = 42.dp)
                .testTag("back_link")
                .semantics { contentDescription = backCd }
                .jellyPress {
                    haptics.tap()
                    onBack()
                }
        ) {
            Text(
                text = stringResource(R.string.back_link),
                style = JarvisStatusStyle,
                color = palette.foreground,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

/** Smooth animated Crystal Glass switch with horizontal elastic thumb stretch (1.28f mid-slide). */
@Composable
fun MonochromeSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    contentDescriptionText: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    val crystal = LocalCrystalGlass.current
    val haptics = LocalJarvisHaptics.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    if (glass.enabled) {
        com.jarvis.assistant.ui.theme.GlassBouncyToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
            testTag = testTag,
            contentDescriptionText = contentDescriptionText,
            modifier = modifier
        )
        return
    }
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 4.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "switch_thumb"
    )
    val thumbStretch = remember { Animatable(1f) }
    LaunchedEffect(checked) {
        if (crystal.elasticBounceEnabled) {
            thumbStretch.snapTo(1f)
            thumbStretch.animateTo(1.28f, tween(90))
            thumbStretch.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow))
        } else {
            thumbStretch.snapTo(1f)
        }
    }

    val toggleInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .semantics { contentDescription = contentDescriptionText }
            .jellyPressScale(toggleInteraction)
            .clickable(
                interactionSource = toggleInteraction,
                indication = null,
                role = Role.Switch
            ) {
                haptics.toggle(!checked)
                onCheckedChange(!checked)
            }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(46.dp)
                .height(26.dp)
                .border(onePx, if (checked) palette.foreground else palette.secondary, CircleShape)
                .background(if (checked) palette.foreground else palette.background, CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(18.dp)
                    .graphicsLayer {
                        scaleX = thumbStretch.value
                        scaleY = 1f / (0.88f + 0.12f * thumbStretch.value)
                    }
                    .clip(CircleShape)
                    .background(if (checked) palette.background else palette.secondary, CircleShape)
            )
        }
    }
}

/** Pill text action button with elastic jellyPress bounce, crystal glass sheen, and haptic tap. */
@Composable
fun PlainTextAction(
    label: String,
    onClick: () -> Unit,
    testTag: String,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    val haptics = LocalJarvisHaptics.current
    if (glass.enabled) {
        com.jarvis.assistant.ui.theme.JarvisGlassSurface(
            isBottomDock = true,
            emphasized = emphasized,
            maxCornerDp = 22f,
            modifier = modifier
                .heightIn(min = 44.dp)
                .testTag(testTag)
                .jellyPress {
                    haptics.tap()
                    onClick()
                }
        ) {
            Text(
                text = label,
                style = JarvisStatusStyle,
                color = if (emphasized) palette.foreground else palette.secondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
        return
    }
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .testTag(testTag)
            .jellyPress {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = JarvisStatusStyle,
            color = if (emphasized) palette.foreground else palette.secondary
        )
    }
}
