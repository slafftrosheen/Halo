package com.halo.app.data.workspace

import com.halo.app.di.tools.WorkspaceFileEditingActions
import com.halo.app.di.tools.HaloToolDescriptors
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.runtime.cognition.tools.WorkspaceToolAccess
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class WorkspaceFileEditingActionsTest {
    @Test fun averageUsesFilteredLiteralNumbersAndRejectsStaleRevisions() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val sheet = f.text.create("Prices", WorkspaceTextFormat.CSV,
                "Name,Cost\r\nPaint,12\r\nBrush,6\r\nPaint,5\r\nPaint,=SUM(B2:B3)\r\nPaint,unknown")
            val actions = WorkspaceFileEditingActions(f.tools) { _, local -> local }
            suspend fun average(filter: String) = actions.execute(ToolCall("average", "halo_sheets_analyze",
                mapOf("noteId" to sheet.id, "revision" to sheet.revision, "column" to 1,
                    "header" to true, "calculation" to "AVERAGE", "rowText" to filter)))
            val result = JSONObject((average("paint") as ToolExecutionResult.Success).output)
            assertEquals("8.5", result.getString("value"))
            assertEquals(2, result.getInt("numbersCount"))
            assertEquals(0, result.getJSONArray("matchingRows").length())
            assertTrue(JSONObject((average("missing") as ToolExecutionResult.Success).output).isNull("value"))
            f.text.editCsv(sheet.id, sheet.revision, WorkspaceCsvCommand.AddRow)
            assertTrue(average("paint") is ToolExecutionResult.Rejected)
        }
    }

    @Test fun everyOperationHasCanonicalPolicyAndWorkspaceContentBoundary() {
        WorkspaceFileToolsFixture().use { f ->
            val definitions = WorkspaceFileEditingActions(f.tools).definitions()
            assertTrue(definitions.isNotEmpty())
            assertEquals(definitions.size, definitions.map { it.name }.toSet().size)
            definitions.forEach { definition ->
                assertNotNull(definition.name, HaloToolDescriptors.file(definition))
                assertTrue(definition.name, definition.name in WorkspaceToolAccess.readTools)
            }
        }
    }
    @Test fun preciseMasksRejectInvalidBoundsAndNeedReviewAfterUndoOrRedo() {
        fun mask(vararg fields: String) = com.halo.app.cross.maskBounds(fields.toList(), 640, 480)
        val corner = requireNotNull(mask("639", "479", "1", "1"))
        assertEquals(android.graphics.Rect(639, 479, 640, 480), corner)
        assertNull(mask("1", "1", "640", "480"))
        assertNull(mask("-1", "1", "10", "20"))
        assertNull(mask("630", "0", "2147483647", "40"))
        val page = com.halo.app.cross.PageMasks(reviewed = true)
        val changed = page.edit(listOf(corner))
        assertFalse(changed.reviewed)
        val undone = changed.copy(reviewed = true).undo()
        assertTrue(undone.areas.isEmpty())
        assertFalse(undone.reviewed)
        val restored = undone.copy(reviewed = true).redo()
        assertEquals(listOf(corner), restored.areas)
        assertFalse(restored.reviewed)
        assertTrue(undone.edit(listOf(android.graphics.Rect(1, 2, 8, 8))).future.isEmpty())
    }

    @Test fun orderedPdfCopiesRetainRotationsAndRejectAmbiguousInput() {
        WorkspaceFileToolsFixture().use { f ->
            val editor = WorkspaceFileEditingActions(f.tools)
            fun page(n: Number, turns: Number = 0) = mapOf("page" to n, "quarterTurns" to turns)
            val plan = editor.pdfCopyOrder(listOf(page(5, 1), page(1), page(3)))
            assertEquals(plan, PdfCopyOrder().arrange(listOf(5, 1, 3)).rotate(5))
            val arranged = plan.move(5, 1).rotate(5)
            assertEquals(listOf(1, 5, 3), arranged.numbers)
            assertEquals(2, arranged.pages[1].quarterTurns)
            assertEquals(listOf(PdfCopyPage(5, 2), PdfCopyPage(3)), arranged.included(listOf(5, 3)))
            assertThrows(IllegalArgumentException::class.java) { arranged.included(listOf(3, 5)) }
            for (bad in listOf(emptyList(), listOf(page(1), page(1, 1)), listOf(page(2, 4)),
                listOf(page(1.5)), listOf(page(0)), listOf(page(1) + ("mask" to 1)), (1..7).map { page(it) })) {
                assertThrows(IllegalArgumentException::class.java) { editor.pdfCopyOrder(bad) }
            }
        }
    }

    @Test fun sheetIndexAndHandoffFollowRealEditsAndLifecycle() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val sheet = f.text.create("Budget", WorkspaceTextFormat.CSV, "Name,Amount\r\nTrip,42")
            val text = f.text.create("Fake.csv", WorkspaceTextFormat.TXT, "Item,Price")
            val navigation = f.continuity()
            assertEquals(listOf(sheet.id), f.text.observeSheetIds().first())
            assertTrue(runCatching { navigation.sheetRoute(text.id, text.revision) }.isFailure)
            assertEquals("sheets?objectId=${sheet.id}&sourceVersion=${sheet.revision}",
                navigation.sheetRoute(sheet.id, sheet.revision))
            val wider = f.text.editCsv(sheet.id, sheet.revision, WorkspaceCsvCommand.InsertColumn(2))
            assertTrue(runCatching { navigation.sheetRoute(sheet.id, sheet.revision) }.isFailure)
            val longer = f.text.editCsv(wider.id, wider.revision, WorkspaceCsvCommand.AddRow)
            val undone = f.text.undo(sheet.id, longer.revision)
            assertEquals(wider.text, undone.text)
            assertEquals(longer.text, f.text.redo(sheet.id, undone.revision).text)
            val id = com.halo.app.data.notebook.WorkspaceObjectId(sheet.id)
            f.workspace.archive(id)
            assertTrue(f.text.observeSheetIds().first().isEmpty())
            f.workspace.restore(id)
            assertEquals(listOf(sheet.id), f.text.observeSheetIds().first())
        }
    }

    @Test fun sharedActionsUseExactRevisionBoundedReadsAndDispatchTruth() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val actions = WorkspaceFileEditingActions(f.tools) { _, local -> local }
            suspend fun call(name: String, args: Map<String, Any> = emptyMap()) = actions.execute(ToolCall("fixture", name, args))
            val created = call("halo_text_create", mapOf("title" to "Action draft", "format" to "TXT", "text" to "x".repeat(5000)))
            assertTrue(created is ToolExecutionResult.Success)
            val note = f.tools.workspace.observe().first().single()
            val current = f.text.get(note.id.value)!!
            val read = call("halo_text_get", mapOf("noteId" to current.id, "length" to 20)) as ToolExecutionResult.Success
            val payload = JSONObject(read.output)
            assertEquals(20, payload.getString("text").length)
            assertEquals(5000, payload.getInt("totalChars"))
            assertTrue(payload.getBoolean("hasMore"))
            val edited = call("halo_text_edit", mapOf("noteId" to current.id, "revision" to current.revision,
                "operation" to "replace", "fields" to mapOf("text" to "new")))
            assertTrue(edited is ToolExecutionResult.Success)
            assertTrue(call("halo_text_edit", mapOf("noteId" to current.id, "revision" to current.revision,
                "operation" to "replace", "fields" to mapOf("text" to "stale"))) is ToolExecutionResult.Rejected)
            assertTrue(call("halo_file_tools_open", mapOf("objectId" to current.id, "url" to "https://invalid")) is ToolExecutionResult.Rejected)
            val opened = call("halo_file_tools_open", mapOf("objectId" to current.id)) as ToolExecutionResult.Success
            assertEquals(ActionTruth.DISPATCHED, opened.actionTruth)
            assertEquals("new", f.text.get(current.id)!!.text)
        }
    }
}
