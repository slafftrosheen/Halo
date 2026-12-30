package com.halo.app.ui.screens.home

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.halo.app.wasm.ProjectStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectDraftsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun reviewedBatchRejectsStaleWorkingTreeAndLapsedPermissionBeforeSavingBothSources() {
        val store = ProjectStore(temp.newFolder("work"))
        val folder = store.create("Local only", { true }) {}
        val first = store.save(folder, "main.py", null, "pass", { true })
        val second = store.save(folder, "helpers/price.py", null, "price = 2", { true })
        val changes = listOf(ProjectStore.Edit(first, "from helpers.price import price"), ProjectStore.Edit(second, "price = 5"))
        val review = store.reviewChanges(folder, changes) { true }
        assertTrue(runCatching { store.saveChanges(review) { false } }.isFailure)
        store.save(folder, "helpers/price.py", second.text, "price = 3") { true }
        assertTrue(runCatching { store.saveChanges(review) { true } }.isFailure)
        assertEquals(first.text, store.open(folder, first.path).text)
        assertEquals("price = 3", store.open(folder, second.path).text)
        store.save(folder, second.path, "price = 3", second.text) { true }
        val files = store.saveChanges(store.reviewChanges(folder, changes) { true }) { true }
        assertEquals(changes.map { it.replacement }, files.map { store.open(folder, it.path).text })
    }

    @Test fun movingBetweenFilesKeepsDirtyTextAndOffsetsAndDoesNotSaveSources() {
        val store = ProjectStore(temp.newFolder("work"))
        val project = store.create("Desk", { true }) {}
        val first = store.save(project, "main.go", null, "package main") { true }
        val original = store.save(project, "price.go", null, "var price = 3") { true }
        val buffers = ProjectBuffers()
        val tab = buffers.open(first)
        tab.set(tab.edit.copy(selection = TextRange(8, 12)))
        tab.set(tab.edit.insertSymbol("("))
        buffers.open(original)
        assertSame(tab, buffers.open(first))
        assertEquals("package (main)", tab.edit.text)
        assertEquals(TextRange(9, 13), tab.edit.selection)
        assertEquals(first.text, store.open(project, first.path).text)
        tab.undo()
        assertTrue(buffers.changed.isEmpty())
        tab.redo()
        assertEquals(listOf(tab), buffers.changed)
    }

    @Test fun sourceEditingKeepsCrLfAndUsesLogicalLines() {
        val input = TextFieldValue("// note\r\nfun f() {}", TextRange(18))
        val next = input.withProjectIndent(input.insertCode("\n"), "kt")
        assertEquals("// note\r\nfun f() {\r\n    \r\n}", next.text)
        assertEquals(TextRange(0, 7), projectLineAt(next.text, 1))
        assertEquals(2, projectDeclarations(next.text).single().line)
        assertEquals(4, projectStarts(next.text).size)
    }
}
