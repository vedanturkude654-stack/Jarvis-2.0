package com.jarvis.assistant.ui.settings

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.LocalLiquidGlass
import com.jarvis.assistant.ui.theme.liquidGlassSurface

/** True 1px hairline divider matched to the current screen density (softened in Liquid Glass mode). */
@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    val dividerColor = if (glass.enabled) {
        palette.foreground.copy(alpha = if (palette.isDark) 0.12f else 0.10f)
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

/** Shared top bar with a Liquid Glass back pill and title plus haptic tap feedback. */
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
        Box(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .testTag("back_link")
                .semantics { contentDescription = backCd }
                .liquidGlassSurface(shape = RoundedCornerShape(22.dp))
                .clickable {
                    haptics.tap()
                    onBack()
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.back_link),
                style = JarvisStatusStyle,
                color = palette.foreground
            )
        }
    }
}

/** Smooth animated Liquid Glass switch with 48.dp touch target and tactile haptic toggle. */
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
    val haptics = LocalJarvisHaptics.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 4.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "switch_thumb"
    )
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .semantics { contentDescription = contentDescriptionText }
            .clickable(role = Role.Switch) {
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
                .then(
                    if (glass.enabled) {
                        Modifier.liquidGlassSurface(shape = CircleShape, emphasized = checked)
                    } else {
                        Modifier
                            .border(onePx, if (checked) palette.foreground else palette.secondary, CircleShape)
                            .background(if (checked) palette.foreground else palette.background, CircleShape)
                    }
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            glass.enabled && checked -> palette.foreground
                            glass.enabled -> palette.secondary.copy(alpha = 0.85f)
                            checked -> palette.background
                            else -> palette.secondary
                        },
                        CircleShape
                    )
            )
        }
    }
}

/** Pill text action button with 48.dp minimum height, optional Liquid Glass sheen, and haptic tap. */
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
    Box(
        modifier = modifier
            .heightIn(min = 46.dp)
            .testTag(testTag)
            .then(
                if (glass.enabled) {
                    Modifier.liquidGlassSurface(shape = RoundedCornerShape(23.dp), emphasized = emphasized)
                } else {
                    Modifier
                }
            )
            .clickable {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = JarvisStatusStyle,
            color = if (emphasized) palette.foreground else palette.secondary
        )
    }
}
