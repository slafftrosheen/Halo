package com.halo.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.halo.app.R
import com.halo.app.ui.icons.*
import com.halo.app.ui.instruments.HaloInstrumentCatalogue
import com.halo.app.ui.instruments.HaloInstrumentIcons
import com.halo.app.ui.theme.*
import com.halo.app.ui.toolkit.HaloToolkit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HaloControlArtworkTest {
    @get:Rule val compose = createComposeRule()

    @Test fun matchingCommandsHaveOneMarkAndOnlyReadingDirectionFlips() {
        assertEquals(HaloGlyph.SEARCH.drawable(), haloControlArtwork(R.drawable.ic_halo_action_search))
        assertEquals(HaloGlyph.LISTEN.drawable(), haloControlArtwork(R.drawable.ic_halo_voice_listen))
        assertEquals(HaloGlyph.PLAY.drawable(), haloControlArtwork(R.drawable.ic_halo_media_play))
        assertNotEquals(HaloGlyph.SEE.drawable(), HaloGlyph.RUNTIME_STATUS.drawable())
        assertNotEquals(HaloGlyph.WIFI.drawable(), R.drawable.halo_ic_lan)
        assertTrue(haloDirectionalArtwork(R.drawable.halo_control_chevron_right))
        assertTrue(haloDirectionalArtwork(haloControlArtwork(R.drawable.ic_halo_action_undo)))
        assertFalse(haloDirectionalArtwork(HaloGlyph.PLAY.drawable()))
        assertFalse(haloDirectionalArtwork(R.drawable.halo_control_forward_10))
    }

    @Test fun iconStylesKeepOneAccessibleActionAndRespectTheRequestedBounds() {
        var taps = 0
        compose.setContent {
            HostlessHaloTheme {
                Column {
                    for (style in HaloIconStyle.entries) {
                        CompositionLocalProvider(LocalHaloVisualOverride provides HaloVisualOptions(iconStyle = style)) {
                            IconButton(onClick = { taps++ }, modifier = Modifier.size(48.dp)) {
                                HaloIcon(R.drawable.ic_halo_action_close, style.name, Modifier.size(22.dp))
                            }
                        }
                    }
                    CompositionLocalProvider(LocalHaloVisualOverride provides HaloVisualOptions(
                        higherContrast = true, iconStyle = HaloIconStyle.TILE,
                    )) {
                        HaloIcon(R.drawable.halo_ic_search, "High contrast")
                    }
                }
            }
        }
        for (style in HaloIconStyle.entries) {
            compose.onNodeWithContentDescription(style.name).assertHasClickAction()
                .assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp).performClick()
            compose.onNodeWithContentDescription(style.name, useUnmergedTree = true)
                .assertWidthIsEqualTo(22.dp).assertHeightIsEqualTo(22.dp)
        }
        compose.onNodeWithContentDescription("High contrast").assertWidthIsEqualTo(24.dp)
        assertEquals(HaloIconStyle.entries.size, taps)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun everyGlyphInstrumentToolAndNewControlHasVisibleInkAtSmallSizes() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val controls = listOf(
            R.drawable.halo_control_add_column,
            R.drawable.halo_control_add_row,
            R.drawable.halo_control_arrow_down,
            R.drawable.halo_control_arrow_up,
            R.drawable.halo_control_chart,
            R.drawable.halo_control_chevron_right,
            R.drawable.halo_control_edit,
            R.drawable.halo_control_expand,
            R.drawable.halo_control_eye_off,
            R.drawable.halo_control_favorite,
            R.drawable.halo_control_favorite_on,
            R.drawable.halo_control_formula,
            R.drawable.halo_control_forward_10,
            R.drawable.halo_control_indent_decrease,
            R.drawable.halo_control_indent_increase,
            R.drawable.halo_control_minus,
            R.drawable.halo_control_move,
            R.drawable.halo_control_replay_10,
            R.drawable.halo_control_strikethrough,
            R.drawable.halo_control_zoom_out,
        )
        val instruments = listOf("studio", "canvas", "notes", "sheets", "planner", "record", "scan", "album",
            "vault", "memory", "study", "maps", "coach", "calc", "measure", "translate", "focus")
            .flatMap { HaloInstrumentCatalogue.entries(context.resources, it) }
        assertEquals(299, instruments.size)
        val icons = instruments.map { it.icon } + HaloGlyph.entries.map { it.drawable() } + HaloInstrumentIcons.values +
            HaloToolkit.tools.map { it.symbol } + controls
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pixels = IntArray(24 * 24)
        for (id in icons.map(::haloControlArtwork).distinct()) {
            bitmap.eraseColor(0)
            val drawable = checkNotNull(context.getDrawable(id))
            drawable.setBounds(0, 0, 24, 24)
            drawable.draw(canvas)
            bitmap.getPixels(pixels, 0, 24, 0, 0, 24, 24)
            val ink = pixels.count { (it ushr 24) > 24 }
            assertTrue(context.resources.getResourceEntryName(id) + " visible pixels " + ink, ink in 8..500)
        }
    }
}
