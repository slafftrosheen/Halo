package com.halo.app.ui.zone6

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.presence.HaloOrbContextAction
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class Zone6DockLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val clicks = mutableListOf<String>()

    private fun render(width: Dp, compact: Boolean, fontScale: Float = 1f) {
        val actions = listOf(
            HaloOrbContextAction("page:page.note.format", "Format", HaloGlyph.TOOL),
            HaloOrbContextAction("page:page.note.insert", "Insert", HaloGlyph.NOTE),
            HaloOrbContextAction("page:page.note.listen", "Listen", HaloGlyph.TOOL),
        )
        compose.setContent {
            HostlessHaloTheme(fontScale = fontScale) {
                Box(Modifier.width(width)) {
                    Zone6ActionRow(actions, "note", compact, kids = false, moreOpen = false,
                        onMore = { clicks += "more" }, onAction = { clicks += it.title }, reducedMotion = true)
                }
            }
        }
    }

    @Test fun keyboardDockShowsCompleteLabelsInTheRemainingWidth() {
        render(180.dp, compact = true)
        for (title in listOf("Format", "Insert", "More")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(title).assertIsDisplayed().assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp).performClick()
            compose.onNodeWithText(title, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val result = layouts.single()
            assertFalse("$title overflowed ${result.size} at ${result.layoutInput.constraints}", result.hasVisualOverflow)
            assertEquals(1, result.lineCount)
            assertEquals(title.length, result.getLineEnd(0, visibleEnd = true))
        }
        assertEquals(listOf("Format", "Insert", "more"), clicks)
    }

    @Test fun narrowDockRetainsAccessibleButtonsAtDoubleFontScale() {
        render(160.dp, compact = true, fontScale = 2f)
        for (label in listOf("Format", "More")) {
            compose.onNode(hasClickAction() and (hasText(label) or hasContentDescription(label)))
                .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        }
        assertEquals(listOf("Format", "more"), clicks)
    }

    @Test fun fullWidthDockPreservesVisibleDirectActions() {
        render(336.dp, compact = false)
        for (label in listOf("Format", "Insert", "More")) {
            compose.onNodeWithText(label).assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        }
    }
}
