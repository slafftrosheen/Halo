package com.halo.app.notebook

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.data.AppDatabase
import com.halo.app.data.WorkspaceContextStore
import com.halo.app.data.notebook.*
import com.halo.app.di.tools.*
import com.halo.host.android.AndroidStorage
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Physical-device regression for the same document, connection, layer and history owners as the UI.
 * Authorization below is confined to a new private fixture. No user database or provider is involved.
 */
@RunWith(AndroidJUnit4::class)
class LinkedEditorsDeviceTest {
    @Test fun reviewedExcerptAndLayerEditsSurviveReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "linked-editors-${UUID.randomUUID()}"
        val storage = AndroidStorage(context, name = name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, "$name.db").build()
        var db = open()
        try {
            val documents = NotebookDocumentRepository(db.notebookDocumentDao(), db)
            val notes = RoomNotebookRepository(db.notebookDao(), documents = documents)
            val boards = NotebookCanvasRepository(db, db.notebookCanvasDao(), db.notebookDao())
            val original = notes.createNote("First saved passage")
            val other = notes.createNote("Second saved passage")
            val permitted = mutableSetOf(original.id)
            val noteTools = WorkspaceNoteActions(db, documents, NotebookUseCases(notes), WorkspaceContextStore(db, notes, storage),
                canvases = boards, permitsComparison = { id, local -> local && id in permitted })
            val boardTools = WorkspaceCanvasActions(db, boards)
            val descriptors = (noteTools.definitions() + boardTools.definitions()).map { requireNotNull(HaloToolDescriptors.workspace(it)) }
            val registry = ToolRegistry(listOf(noteTools, boardTools), descriptors)
            val review = registry.operabilityReport(listOf(ToolFeatureOperability("linked-editors", descriptors.map { it.name }.toSet())))
            assertTrue(review.toString(), review.isEmpty())
            suspend fun execute(name: String, args: Map<String, Any>): ToolExecutionResult {
                val request = ToolCall(UUID.randomUUID().toString(), name, args)
                return registry.executeAuthorized(ToolAuthorization.Authorized(request))
            }
            suspend fun saved(name: String, args: Map<String, Any>): JSONObject {
                val result = execute(name, args)
                assertTrue("$name · $result", result is ToolExecutionResult.Success)
                return JSONObject((result as ToolExecutionResult.Success).output)
            }
            CreativeWorkspaceDeviceCheck(context, db, notes, documents, boards, noteTools).exercise()
            val source = saved("halo_note_get", mapOf("noteId" to original.id))
            val second = saved("halo_note_get", mapOf("noteId" to other.id))
            val exact = mapOf("noteId" to original.id, "version" to source.getString("version"))
            val compare = exact + mapOf("compareNoteId" to other.id, "compareVersion" to second.getString("version"))
            assertTrue(execute("halo_note_get", compare) is ToolExecutionResult.Rejected)
            permitted.add(other.id)
            assertTrue(saved("halo_note_get", compare).getJSONObject("comparison").getBoolean("changed"))

            val block = source.getJSONArray("blocks").getJSONObject(0).getString("blockId")
            val excerpt = exact + mapOf("blockId" to block, "start" to 6, "end" to 11)
            val receipt = saved("halo_note_to_canvas", excerpt + ("title" to "Editor check"))
            val board = receipt.getString("canvasId")
            val text = receipt.getString("nodeId")
            val sourceCard = receipt.getString("sourceNodeId")
            val version = receipt.getString("canvasVersion")
            suspend fun read() = requireNotNull(boards.observe(board).first())
            val before = read()
            assertEquals("saved", before.nodes.single { it.id == text }.text)
            assertEquals(original.id, before.nodes.single { it.id == sourceCard }.refObjectId)
            val edge = before.edges.single()
            fun target(state: NotebookCanvas) = CanvasConnectionTarget(edge,
                state.nodes.single { it.id == edge.fromNodeId }, state.nodes.single { it.id == edge.toNodeId })
            val old = target(before)
            val move = mapOf("canvasId" to board, "version" to version, "nodeIds" to listOf(text), "operation" to "BACKWARD_ONE")
            val placed = saved("halo_canvas_arrange", move)
            assertTrue(placed.getBoolean("changed"))
            assertEquals(listOf(text, sourceCard), read().nodes.map { it.id })
            assertTrue(execute("halo_canvas_arrange", move) is ToolExecutionResult.Rejected)
            assertTrue(execute("halo_note_to_canvas", excerpt + mapOf("canvasId" to board, "canvasVersion" to version)) is ToolExecutionResult.Rejected)
            val unchanged = saved("halo_canvas_arrange", move + ("version" to placed.getString("version")))
            assertFalse(unchanged.getBoolean("changed"))
            assertEquals(placed.getString("version"), unchanged.getString("version"))
            assertTrue(runCatching { boards.disconnect(board, edge.id, old) }.isFailure)
            boards.manualEdit(board, setOf(sourceCard), "Lock")
            val locked = mapOf("canvasId" to board, "version" to requireNotNull(boards.currentVersion(board)), "edgeId" to edge.id)
            assertTrue(execute("halo_canvas_disconnect", locked) is ToolExecutionResult.Rejected)
            assertEquals(edge, read().edges.single())
            boards.manualEdit(board, setOf(sourceCard), "Unlock")
            val fresh = target(read())
            val (removed, undo) = boards.recordBoardEdit(board) { boards.disconnect(board, edge.id, fresh) }
            assertTrue(removed)
            assertTrue(read().edges.isEmpty())
            boards.undo(board, requireNotNull(undo))
            db.close()
            db = open()
            val restored = requireNotNull(NotebookCanvasRepository(db, db.notebookCanvasDao(), db.notebookDao()).observe(board).first())
            assertEquals(listOf(text, sourceCard), restored.nodes.map { it.id })
            assertEquals(edge, restored.edges.single())
            val reopened = NotebookDocumentRepository(db.notebookDocumentDao(), db)
            assertEquals("First saved passage", reopened.load(original.id)!!.blocks.first().text)
            assertEquals("Second saved passage", reopened.load(other.id)!!.blocks.first().text)
        } finally {
            db.close()
            context.deleteDatabase("$name.db")
            storage.clear()
        }
    }
}
