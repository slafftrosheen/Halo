package com.halo.app.ui.icons

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.halo.app.R

/** Exhaustive by design. A new glyph needs matching artwork before it can ship. */
@DrawableRes
internal fun HaloGlyph.drawable(): Int = when (this) {
    HaloGlyph.HALO -> R.drawable.halo_ic_home
    HaloGlyph.HOME -> R.drawable.halo_ic_home
    HaloGlyph.LISTEN -> R.drawable.halo_ic_mic
    HaloGlyph.SPEAK -> R.drawable.halo_ic_speaker
    HaloGlyph.THINK -> R.drawable.halo_ic_intelligence
    HaloGlyph.SEE -> R.drawable.ic_halo_vision_see
    HaloGlyph.CAMERA -> R.drawable.halo_ic_camera
    HaloGlyph.RECORD -> R.drawable.ic_halo_capture_record
    HaloGlyph.ACTION -> R.drawable.halo_ic_action_mode
    HaloGlyph.TOOL -> R.drawable.halo_ic_tool
    HaloGlyph.APPROVAL -> R.drawable.halo_ic_approval
    HaloGlyph.QUESTION -> R.drawable.halo_ic_ask_mode
    HaloGlyph.SUCCESS -> R.drawable.halo_ic_check
    HaloGlyph.WARNING -> R.drawable.ic_halo_status_warning
    HaloGlyph.ERROR -> R.drawable.halo_ic_failure
    HaloGlyph.STOP -> R.drawable.halo_ic_stop
    HaloGlyph.MODEL -> R.drawable.halo_ic_model
    HaloGlyph.DOWNLOAD -> R.drawable.halo_ic_download
    HaloGlyph.LOCAL -> R.drawable.halo_ic_on_device
    HaloGlyph.CLOUD -> R.drawable.halo_ic_cloud
    HaloGlyph.PHONE -> R.drawable.halo_ic_phone
    HaloGlyph.GLASSES -> R.drawable.halo_ic_glasses
    HaloGlyph.ROBOT -> R.drawable.halo_ic_robot
    HaloGlyph.WATCH -> R.drawable.halo_ic_watch
    HaloGlyph.DEVICE -> R.drawable.halo_ic_devices
    HaloGlyph.NOTE -> R.drawable.halo_ic_notebook
    HaloGlyph.MEMORY -> R.drawable.halo_ic_memory
    HaloGlyph.FILE -> R.drawable.halo_ic_file_doc
    HaloGlyph.CONVERSATION -> R.drawable.halo_ic_conversations
    HaloGlyph.ACTIVITY -> R.drawable.halo_ic_activity
    HaloGlyph.APPEARANCE -> R.drawable.halo_ic_appearance
    HaloGlyph.SETTINGS -> R.drawable.halo_ic_settings
    HaloGlyph.LANGUAGE -> R.drawable.halo_ic_language
    HaloGlyph.SEARCH -> R.drawable.halo_ic_search
    HaloGlyph.AUTOMATION -> R.drawable.halo_ic_automation
    HaloGlyph.INTEGRATIONS -> R.drawable.halo_ic_integrations
    HaloGlyph.SKILLS -> R.drawable.halo_ic_skills
    HaloGlyph.DIAGNOSTICS -> R.drawable.halo_ic_diagnostics
    HaloGlyph.RUNTIME_STATUS -> R.drawable.halo_ic_runtime_status
    HaloGlyph.ADD_DEVICE -> R.drawable.halo_ic_add_device
    HaloGlyph.OPEN_APP -> R.drawable.halo_ic_open_app
    HaloGlyph.READ_MODE -> R.drawable.halo_ic_read_mode
    HaloGlyph.CALENDAR -> R.drawable.halo_ic_calendar
    HaloGlyph.NOTIFICATIONS -> R.drawable.halo_ic_notifications
    HaloGlyph.SECURITY -> R.drawable.halo_ic_privacy
    HaloGlyph.STORAGE -> R.drawable.halo_ic_storage
    HaloGlyph.TRASH -> R.drawable.halo_ic_trash
    HaloGlyph.BATTERY -> R.drawable.halo_ic_battery
    HaloGlyph.BLUETOOTH -> R.drawable.halo_ic_bluetooth
    HaloGlyph.WIFI -> R.drawable.ic_halo_device_wifi
    HaloGlyph.OFFLINE -> R.drawable.halo_ic_disconnected
    HaloGlyph.PLAY -> R.drawable.halo_ic_play
    HaloGlyph.PAUSE -> R.drawable.halo_ic_pause
    HaloGlyph.NEXT -> R.drawable.ic_halo_media_next
    HaloGlyph.PREVIOUS -> R.drawable.ic_halo_media_previous
}

/** Plain artwork for the presence indicator, which already supplies its own backdrop. */
@Composable
fun HaloGlyphRenderer(
    glyph: HaloGlyph,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
) {
    Icon(
        painterResource(glyph.drawable()), contentDescription = null, modifier = modifier,
        tint = if (tint == Color.Unspecified) LocalContentColor.current else tint,
    )
}
