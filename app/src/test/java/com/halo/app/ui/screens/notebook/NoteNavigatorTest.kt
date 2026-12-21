package com.halo.app.ui.screens.notebook

import android.app.Application
import com.halo.app.ui.saveToolPreview
import org.robolectric.annotation.GraphicsMode
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.notebook.NoteBlock
import com.halo.app.data.notebook.NoteBlockType
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class NoteNavigatorTest {
    @get:Rule val compose = createComposeRule()

    private val blocks = listOf(
        NoteBlock("heading", 0, NoteBlockType.HEADING, "Trip"),
        NoteBlock("bag", 1, NoteBlockType.CHECKLIST, "Pack bag", checked = true),
        NoteBlock("sub", 2, NoteBlockType.HEADING_2, "Train"),
        NoteBlock("ticket", 3, NoteBlockType.CHECKLIST, "Buy ticket"),
    )
    private val sample = NoteEditorUiState(blocks = blocks, status = SaveStatus.SAVED)

    @Test fun jumpAccountsForEditorControlsAndRejectsMissingTargets() {
        assertEquals(4, sample.noteListIndex("ticket", false))
        assertEquals(5, sample.noteListIndex("ticket", true))
        assertEquals(5, sample.copy(isGenerating = true).noteListIndex("ticket", false))
        assertNull(sample.noteListIndex("deleted", false))
        assertNull(sample.copy(mode = EditorMode.SOURCE).noteListIndex("ticket", false))
        assertEquals(listOf("bag", "ticket"), blocks.noteTasks().map { it.id })
    }

    @Test fun shortcutsWrapAndStayReachableAtLargeText() {
        val clicks = mutableListOf<Boolean>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                NoteNavigatorShortcuts(blocks) { clicks += it }
            }
        }
        compose.onNodeWithText("Headings").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("1 of 2 done").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(false, true), clicks)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun taskFilterOnlyChangesTheChosenItemOnExplicitTap() {
        val changes = mutableListOf<String>()
        compose.setContent {
            var state by remember { mutableStateOf(sample) }
            HostlessHaloTheme {
                androidx.compose.material3.Surface {
                    NoteNavigator(state, startWithTasks = true, editTasks = true, onCheck = { target, checked ->
                        changes += target.id
                        state = state.copy(blocks = state.blocks.map { if (it.id == target.id) it.copy(checked = checked) else it })
                    }, onJump = { error("Checking an item should keep the navigator open") }, onDismiss = {})
                }
            }
        }
        compose.saveToolPreview("notebook")
        compose.onNodeWithText("Unfinished only").performClick()
        compose.onNodeWithText("Pack bag").assertDoesNotExist()
        assertTrue(changes.isEmpty())
        compose.onNodeWithContentDescription("Buy ticket").assertIsOff().performClick()
        compose.onNodeWithText("2 of 2 done").assertIsDisplayed()
        compose.onNodeWithText("All tasks complete").assertIsDisplayed()
        assertEquals(listOf("ticket"), changes)
    }

    @Test fun readingAllowsDirectJumpsButCannotChangeTaskState() {
        val jumps = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                NoteNavigator(sample.copy(mode = EditorMode.READ), startWithTasks = false, editTasks = false,
                    onCheck = { _, _ -> error("Read only") }, onJump = { jumps += it }, onDismiss = {})
            }
        }
        compose.onNodeWithText("Train").performClick()
        compose.onNodeWithText("Checklist").performClick()
        compose.onNodeWithContentDescription("Buy ticket").assertHasNoClickAction()
        compose.onNodeWithText("Buy ticket").performClick()
        assertEquals(listOf("sub", "ticket"), jumps)
    }
}
