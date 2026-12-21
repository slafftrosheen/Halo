package com.halo.app.ui.icons

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HaloIconStyle
import com.halo.app.ui.theme.rememberVisualPreferences

/** A non-interactive mark shared by tool cards, search results and library shortcuts. */
@Composable
internal fun HaloIconBadge(
    @DrawableRes resource: Int,
    size: Dp = 40.dp,
    accent: Color = Color.Unspecified,
) {
    val colors = MaterialTheme.colorScheme
    val visual = rememberVisualPreferences()
    val color = if (accent == Color.Unspecified) colors.primary else accent
    val background = when {
        visual.higherContrast -> colors.surface
        visual.iconStyle == HaloIconStyle.TILE -> Color.Transparent
        else -> lerp(colors.surface, color, .18f)
    }
    val ink = if (accent == Color.Unspecified) colors.primary else lerp(colors.onSurface, color, .20f)
    Box(Modifier.size(size).background(background, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
        HaloIcon(resource, null, Modifier.size(if (visual.iconStyle == HaloIconStyle.TILE) size else size * .62f), ink)
    }
}
