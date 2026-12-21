package com.halo.app.ui.screens.notebook

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.halo.app.data.notebook.DocumentSelection
import com.halo.app.data.notebook.NoteBlock
import com.halo.app.data.notebook.NoteBlockType
import com.halo.app.ui.theme.HaloTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NoteWritingStartersTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowPageWithLargeTextKeepsAllChoicesActionable() {
        val choices = mutableListOf<NoteBlockType>()
        var templates = 0
        compose.setContent {
            HaloTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                    Column(Modifier.width(262.dp).verticalScroll(rememberScrollState())) {
                        NoteWritingStarters({ choices += it }, { templates++ })
                    }
                }
            }
        }
        for (label in listOf("Checklist", "Bullets", "Numbered list", "Templates")) {
            compose.onNodeWithText(label).performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        }
        assertEquals(listOf(NoteBlockType.CHECKLIST, NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST), choices)
        assertEquals(1, templates)
    }

    @Test fun onlyPlainBlankParagraphCanBeReplacedByTemplate() {
        val blank = NoteBlock("original", 0, NoteBlockType.PARAGRAPH, "")
        val state = NoteEditorUiState(status = SaveStatus.SAVED, blocks = listOf(blank))
        val heading = NoteBlock("heading", 0, NoteBlockType.HEADING, "Meeting")
        assertEquals(listOf(heading.copy(id = blank.id)), state.withTemplate(listOf(heading)))
        assertNull(state.copy(recoveryCandidate = "draft").blankStarterBlock())
        assertNull(state.copy(isGenerating = true).blankStarterBlock())
        assertNull(state.copy(mode = EditorMode.READ).blankStarterBlock())
        val formatted = blank.copy(presentation = blank.presentation.copy(spacing = 20))
        assertEquals(listOf(formatted, heading), state.copy(blocks = listOf(formatted)).withTemplate(listOf(heading)))
        val first = blank.copy(text = "Before")
        val second = blank.copy(id = "after", text = "After")
        val body = state.copy(blocks = listOf(first, second), selection = DocumentSelection(first.id, 0, 0))
        assertEquals(listOf(first, heading, second), body.withTemplate(listOf(heading)))
    }

    @Test fun listOrdinalsMatchMarkdownRunsAndIndentLevels() {
        val number = NoteBlock("first", 1, NoteBlockType.NUMBERED_LIST, "One")
        val blocks = listOf(
            NoteBlock("title", 0, NoteBlockType.HEADING, "Plan"),
            number,
            number.copy(id = "sub", position = 2, indent = 1),
            number.copy(id = "second", position = 3),
            NoteBlock("bullet", 4, NoteBlockType.BULLET_LIST, "Other"),
            number.copy(id = "restart", position = 5),
        )
        assertEquals(
            mapOf("first" to "1.", "sub" to "1.", "second" to "2.", "bullet" to "•", "restart" to "1."),
            noteListMarkers(blocks),
        )
    }
}
