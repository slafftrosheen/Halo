package com.halo.app.ui.icons

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.theme.HaloIconStyle
import com.halo.app.ui.theme.rememberVisualPreferences

@Composable
fun HaloIcon(
    glyph: HaloGlyph,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) = HaloIcon(glyph.drawable(), contentDescription, modifier, tint, glyph)

/** Apply the same ink, optical size and direction to commands in menus, toolbars and the dock. */
@Composable
fun HaloIcon(
    @DrawableRes resource: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    meaning: HaloGlyph? = null,
) {
    val visual = rememberVisualPreferences()
    val asset = haloControlArtwork(resource)
    val semantic = when (meaning) {
        HaloGlyph.APPROVAL, HaloGlyph.ERROR, HaloGlyph.WARNING, HaloGlyph.HALO, HaloGlyph.SUCCESS -> true
        else -> asset == R.drawable.ic_halo_status_warning || asset == R.drawable.halo_ic_failure ||
            asset == R.drawable.halo_ic_approval || asset == R.drawable.halo_ic_home
    }
    val style = if (visual.higherContrast || semantic) HaloIconStyle.LINE else visual.iconStyle
    val current = LocalContentColor.current
    val color = if (tint == Color.Unspecified) current else tint
    val ink = if ((visual.higherContrast && !semantic) || style == HaloIconStyle.SPOT)
        current.copy(alpha = color.alpha) else color
    val mirror = LocalLayoutDirection.current == LayoutDirection.Rtl && haloDirectionalArtwork(asset)
    val bounds = modifier.size(24.dp)
    val painter = painterResource(asset)
    val flip = if (mirror) Modifier.scale(-1f, 1f) else Modifier
    if (style == HaloIconStyle.LINE) {
        Icon(painter, contentDescription, bounds.then(flip), tint = ink)
        return
    }
    val tile = style == HaloIconStyle.TILE
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = bounds
            .then(if (tile) Modifier.background(accent.copy(alpha = .15f * color.alpha), RoundedCornerShape(6.dp)) else Modifier)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (!tile) {
            Box(Modifier.align(Alignment.TopEnd).fillMaxSize(.32f)
                .background(accent.copy(alpha = .52f * color.alpha), CircleShape))
        }
        Icon(painter, null, Modifier.fillMaxSize(if (tile) .74f else .86f).then(flip), tint = ink)
    }
}

/** Companion packs reference the same commands by different IDs. Keep their source manifests intact. */
@DrawableRes
internal fun haloControlArtwork(@DrawableRes resource: Int): Int = when (resource) {
    R.drawable.ic_halo_nav_workspace -> R.drawable.halo_ic_notebook
    R.drawable.ic_halo_action_tools -> R.drawable.halo_ic_tool
    R.drawable.ic_halo_office_new_note -> R.drawable.halo_ic_new_note
    R.drawable.ic_halo_tool_studio -> R.drawable.ic_workspace_studio
    R.drawable.ic_halo_tool_study -> R.drawable.ic_workspace_study
    R.drawable.ic_halo_tool_memory -> R.drawable.ic_workspace_memory
    R.drawable.ic_halo_type_canvas -> R.drawable.ic_workspace_canvases
    R.drawable.ic_halo_office_table -> R.drawable.ic_workspace_sheets
    R.drawable.ic_halo_action_sort -> R.drawable.halo_ic_sort
    R.drawable.ic_halo_action_read_aloud -> R.drawable.halo_ic_speaker
    R.drawable.ic_halo_action_search -> R.drawable.halo_ic_search
    R.drawable.ic_halo_action_add -> R.drawable.halo_ic_add
    R.drawable.ic_halo_action_close -> R.drawable.halo_ic_close
    R.drawable.ic_halo_action_check -> R.drawable.halo_ic_check
    R.drawable.ic_halo_action_down -> R.drawable.halo_ic_chevron_down
    R.drawable.ic_halo_action_undo -> R.drawable.halo_ic_undo
    R.drawable.ic_halo_action_redo -> R.drawable.halo_ic_redo
    R.drawable.ic_halo_action_trash -> R.drawable.halo_ic_trash
    R.drawable.ic_halo_action_download -> R.drawable.halo_ic_download
    R.drawable.ic_halo_action_notifications -> R.drawable.halo_ic_notifications
    R.drawable.ic_halo_action_filter -> R.drawable.halo_ic_filter
    R.drawable.ic_halo_media_play -> R.drawable.halo_ic_play
    R.drawable.ic_halo_media_pause -> R.drawable.halo_ic_pause
    R.drawable.ic_halo_media_stop -> R.drawable.halo_ic_stop
    R.drawable.ic_halo_voice_listen -> R.drawable.halo_ic_mic
    R.drawable.ic_halo_voice_speak -> R.drawable.halo_ic_speaker
    R.drawable.ic_halo_capture_camera -> R.drawable.halo_ic_camera
    R.drawable.ic_halo_device_bluetooth -> R.drawable.halo_ic_bluetooth
    R.drawable.ic_halo_nav_devices -> R.drawable.halo_ic_devices
    R.drawable.ic_halo_nav_settings -> R.drawable.halo_ic_settings
    R.drawable.ic_halo_brand_halo -> R.drawable.halo_ic_home
    R.drawable.ic_halo_action_more -> R.drawable.halo_ic_more
    R.drawable.ic_halo_privacy_cloud -> R.drawable.halo_ic_cloud
    else -> resource
}

internal fun haloDirectionalArtwork(@DrawableRes resource: Int): Boolean = when (resource) {
    R.drawable.halo_ic_back, R.drawable.halo_control_chevron_right,
    R.drawable.ic_halo_action_back, R.drawable.ic_halo_action_forward,
    R.drawable.halo_ic_undo, R.drawable.halo_ic_redo, R.drawable.halo_ic_speaker,
    R.drawable.halo_control_indent_decrease, R.drawable.halo_control_indent_increase -> true
    else -> false
}
