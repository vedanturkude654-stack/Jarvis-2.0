package com.jarvis.assistant.ui.settings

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** True 1px hairline divider matched to the current screen density. */
@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(onePx)
            .background(palette.hairline)
    )
}

/** Shared flat top bar with a plain monospace back link and title. */
@Composable
fun SettingsHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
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
                .heightIn(min = 48.dp)
                .testTag("back_link")
                .semantics { contentDescription = backCd }
                .clickable(onClick = onBack)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.back_link),
                style = JarvisStatusStyle,
                color = palette.secondary
            )
        }
    }
}

/** Monochrome flat binary switch with full 48.dp touch target and no shadows or bounce. */
@Composable
fun MonochromeSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    contentDescriptionText: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .semantics { contentDescription = contentDescriptionText }
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(22.dp)
                .border(onePx, if (checked) palette.foreground else palette.secondary, CircleShape)
                .background(if (checked) palette.foreground else palette.background, CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = if (checked) 23.dp else 4.dp)
                    .size(14.dp)
                    .background(if (checked) palette.background else palette.secondary, CircleShape)
            )
        }
    }
}

/** Plain text action button with 48.dp minimum height and zero elevation. */
@Composable
fun PlainTextAction(
    label: String,
    onClick: () -> Unit,
    testTag: String,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = JarvisStatusStyle,
            color = if (emphasized) palette.foreground else palette.secondary
        )
    }
}
