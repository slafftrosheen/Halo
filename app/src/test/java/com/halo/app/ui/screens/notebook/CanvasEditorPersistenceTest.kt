package com.halo.app.ui.screens.notebook

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.halo.app.data.AppDatabase
import com.halo.app.data.notebook.NotebookCanvasRepository
import com.halo.app.data.notebook.CanvasLayout
import com.halo.app.data.notebook.CanvasLayerMove
import com.halo.app.data.notebook.CanvasLayerPlan
import com.halo.app.data.notebook.canvasTidyPlan
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CanvasEditorPersistenceTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: NotebookCanvasRepository
    private val store = ViewModelStore()
    private lateinit var editorMain: ExecutorCoroutineDispatcher
    private val viewModelJobs = mutableListOf<Job>()
    @Before fun setup() {
        // Room resumes on worker threads. A serial Main preserves the UI owner's
        // atomic non-suspending state copies, unlike Dispatchers.Unconfined.
        editorMain = Executors.newSingleThreadExecutor { task ->
            Thread(task, "canvas-persistence-main").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        Dispatchers.setMain(editorMain)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).allowMainThreadQueries().build()
        repository = NotebookCanvasRepository(db, db.notebookCanvasDao(), db.notebookDao())
    }
    @After fun close() {
        try {
            runBlocking(editorMain) { store.clear(); viewModelJobs.joinAll() }
        } finally {
            try { if (::db.isInitialized) db.close() }
            finally { Dispatchers.resetMain(); editorMain.close() }
        }
    }
    private fun <T> onEditorMain(block: suspend CoroutineScope.() -> T): T = runBlocking(editorMain, block)
    private suspend fun editor(board: String): CanvasEditorViewModel {
        val vm = CanvasEditorViewModel(board, repository)
        viewModelJobs += requireNotNull(vm.viewModelScope.coroutineContext[Job])
        store.put("canvas", vm)
        withTimeout(5_000) { vm.uiState.first { !it.loading } }
        return vm
    }

    @Test fun orderIsStableUndoableAndCannotCrossOrIgnoreNewLocks() = onEditorMain {
        val board = repository.create()
        val ids = (1..5).map { repository.addTextNode(board, 2f, 3f, "Card $it") }
        val original = requireNotNull(repository.observe(board).first())
        val plan = requireNotNull(CanvasLayerPlan.start(original.nodes, original.edges, setOf(ids[0], ids[2])))
        val raised = requireNotNull(plan.move(CanvasLayerMove.FORWARD_ONE))
        assertEquals(listOf(ids[1], ids[0], ids[3], ids[2], ids[4]), raised.after.map { it.id })
        assertFalse(requireNotNull(raised.move(CanvasLayerMove.BACKWARD_ONE)).changed)
        val top = requireNotNull(raised.move(CanvasLayerMove.TO_FRONT))
        assertNull(top.move(CanvasLayerMove.TO_FRONT))
        val undo = repository.applyLayerOrder(board, top)
        assertEquals(listOf(ids[1], ids[3], ids[4], ids[0], ids[2]), repository.observe(board).first()!!.nodes.map { it.id })
        repository.undo(board, undo)
        assertEquals(ids, repository.observe(board).first()!!.nodes.map { it.id })
        repository.manualEdit(board, setOf(ids[2]), "Lock")
        assertTrue(runCatching { repository.applyLayerOrder(board, top) }.isFailure)
        val fixed = requireNotNull(repository.observe(board).first())
        assertNull(CanvasLayerPlan.start(fixed.nodes, fixed.edges, setOf(ids[2])))
        val limited = requireNotNull(CanvasLayerPlan.start(fixed.nodes, fixed.edges, setOf(ids[0], ids[3])))
        val moved = requireNotNull(limited.move(CanvasLayerMove.TO_FRONT))
        repository.applyLayerOrder(board, moved)
        assertEquals(listOf(ids[1], ids[0], ids[2], ids[4], ids[3]), repository.observe(board).first()!!.nodes.map { it.id })
    }

    @Test fun reviewedRewriteIsAtomicUndoableAndLimitedToTheShownCards() = onEditorMain {
        val board = repository.create()
        val a = repository.addTextNode(board, 4f, 4f, "Original")
        val b = repository.addTextNode(board, 250f, 4f, "Private neighbor")
        repository.connectNodes(board, setOf(a), b, "related")
        val original = checkNotNull(repository.observe(board).first())
        val state = CanvasEditorUiState(nodes = original.nodes, edges = original.edges, loading = false)
        val limited = requireNotNull(CanvasDraftInput.create(state, "Review", setOf(a)))
        assertFalse(limited.text.contains("Private neighbor"))
        assertFalse(limited.text.contains(a))
        assertFalse(limited.text.contains("related"))
        assertTrue(requireNotNull(CanvasDraftInput.create(state, "Expand", setOf(a,b))).text.contains("related"))
        assertNull(CanvasDraftInput.create(state, "Rewrite", setOf(a, b)))
        val rewrite = requireNotNull(CanvasDraftInput.create(state, "Rewrite", setOf(a)))
        assertEquals("Original", rewrite.text)
        val tooLong = state.copy(nodes = state.nodes.map { it.copy(text = "x".repeat(12_001)) })
        assertNull(CanvasDraftInput.create(tooLong, "Rewrite", setOf(a)))
        val undo = repository.keepReviewedRewrite(board, a, "Original", "A new line")
        assertTrue(runCatching { repository.keepReviewedRewrite(board, a, "Original", "Another line") }.isFailure)
        assertEquals("A new line", repository.observe(board).first()!!.nodes.first { it.id == a }.text)
        repository.undo(board, undo)
        repository.manualEdit(board, setOf(a), "Lock")
        assertTrue(runCatching { repository.keepReviewedRewrite(board, a, "Original", "Changed") }.isFailure)
        assertEquals("Original", repository.observe(board).first()!!.nodes.first { it.id == a }.text)
        assertEquals(DraftRoute.LOCAL, draftRoute(listOf(a, b), { id, local -> local || id == a }, { true }))
        assertEquals(DraftRoute.BLOCKED, draftRoute(listOf(a, b), { id, _ -> id == a }, { true }))
    }

    @Test fun tidyLayoutPreservesConnectionsAndUndoRestoresPositionsTogether() = onEditorMain {
        val board = repository.create()
        val a = repository.addTextNode(board, 2f, 3f, "Original")
        val b = repository.addTextNode(board, 4f, 9f, "Related")
        repository.connectNodes(board, setOf(a), b, "example")
        val vm = editor(board)
        vm.selectAll()
        val initial = vm.uiState.value
        assertEquals(a, initial.selectedNodeId)
        val plan = canvasTidyPlan(initial.nodes, initial.edges, initial.selectedNodeIds, CanvasLayout.ROW)
        vm.applyTidyLayout(plan).join()
        val saved = repository.observe(board).first()!!
        assertEquals(initial.edges, saved.edges)
        assertEquals(plan.targets.getValue(b).x, saved.nodes.single { it.id == b }.x, 0f)
        assertTrue(vm.uiState.value.undoAvailable)
        assertTrue(vm.uiState.value.selectionMode)
        assertEquals(setOf(a, b), vm.uiState.value.selectedNodeIds)
        vm.undo().join()
        assertEquals(setOf(a, b), vm.uiState.value.selectedNodeIds)
        assertEquals(initial.nodes, repository.observe(board).first()!!.nodes)
    }

    @Test fun draggingMultipleCardsAcrossWritesMakesOnePositionOnlyUndo() = onEditorMain {
        val board = repository.create()
        val a = repository.addTextNode(board, 2f, 3f, "Original")
        val b = repository.addTextNode(board, 90f, 180f, "Also selected")
        val vm = editor(board)
        vm.selectAll()
        vm.beginDrag(a)
        vm.moveNode(a, 20f, 30f)
        vm.persistPending().join()
        vm.moveNode(a, 2f, 3f)
        vm.finishDrag()
        vm.persistPending().join()
        val moved = repository.observe(board).first()!!
        assertEquals(24f, moved.nodes.single { it.id == a }.x, 0f)
        assertEquals(213f, moved.nodes.single { it.id == b }.y, 0f)
        repository.updateText(board, b, "Newer text")
        vm.undo().join()
        val restored = repository.observe(board).first()!!
        assertEquals(2f, restored.nodes.single { it.id == a }.x, 0f)
        assertEquals(180f, restored.nodes.single { it.id == b }.y, 0f)
        assertEquals("Newer text", restored.nodes.single { it.id == b }.text)
        assertFalse(vm.uiState.value.undoAvailable)
        vm.measureViewport(1200f, 600f, 1f)
        val center = 600f - vm.uiState.value.viewportX
        vm.measureViewport(900f, 600f, 1f, docked = true)
        assertEquals(center, 450f - vm.uiState.value.viewportX, .01f)
        vm.measureViewport(1200f, 600f, 1f)
        assertEquals(center, 600f - vm.uiState.value.viewportX, .01f)
        vm.moveNode(a, 10f, 10f)
        vm.persistPending().join()
        repository.moveNode(board, a, 300f, 400f)
        vm.undo().join()
        assertEquals(300f, repository.observe(board).first()!!.nodes.single { it.id == a }.x, 0f)
    }

    @Test fun boardHistoryTraversesLayoutDragTextAndBackWithoutOverwritingAnotherWriter() = onEditorMain {
        val board = repository.create()
        val a = repository.addTextNode(board, 2f, 3f, "Original")
        repository.addTextNode(board, 7f, 8f, "Related")
        val vm = editor(board)
        vm.selectAll()
        val initial = vm.uiState.value
        vm.applyTidyLayout(canvasTidyPlan(initial.nodes, initial.edges, initial.selectedNodeIds, CanvasLayout.ROW)).join()
        val arranged = repository.observe(board).first()!!
        vm.beginDrag(a)
        vm.moveNode(a, 30f, 40f)
        vm.finishDrag()
        vm.persistPending().join()
        vm.updateNodeText(a, "New")
        vm.updateNodeText(a, "New title")
        vm.persistPending().join()
        vm.undo().join()
        assertTrue(vm.uiState.value.redoAvailable)
        assertEquals("Original", repository.observe(board).first()!!.nodes.first { it.id == a }.text)
        vm.undo().join()
        assertEquals(arranged.nodes.map { it.x to it.y }, repository.observe(board).first()!!.nodes.map { it.x to it.y })
        vm.undo().join()
        assertEquals(initial.nodes, repository.observe(board).first()!!.nodes)
        assertFalse(vm.uiState.value.undoAvailable)
        repeat(3) { vm.redo().join() }
        val replay = repository.observe(board).first()!!.nodes.first { it.id == a }
        assertEquals("New title", replay.text)
        assertEquals(arranged.nodes.first { it.id == a }.x + 30f, replay.x, .01f)
        assertFalse(vm.uiState.value.redoAvailable)
        repository.updateText(board, a, "Other editor")
        vm.undo().join()
        assertEquals("Other editor", repository.observe(board).first()!!.nodes.first { it.id == a }.text)
        assertFalse(vm.uiState.value.undoAvailable)
    }

    @Test fun conflictCanKeepBothAndRechecksTheSavedVersionBeforeReplacing() = onEditorMain {
        val board = repository.create()
        val a = repository.addTextNode(board, 3f, 5f, "First")
        val vm = editor(board)
        vm.updateNodeText(a, "My new draft")
        repository.updateText(board, a, "Other writer")
        vm.persistPending().join()
        val conflict = requireNotNull(vm.textConflict.value)
        assertEquals("Other writer", conflict.stored?.text)
        assertTrue(vm.uiState.value.hasTextConflict)
        repository.updateText(board, a, "Third writer")
        vm.resolveInline(conflict, com.halo.app.data.notebook.CanvasCardDecision.LOCAL).join()
        val refreshed = requireNotNull(vm.textConflict.value)
        assertEquals("Third writer", refreshed.stored?.text)
        vm.resolveInline(refreshed, com.halo.app.data.notebook.CanvasCardDecision.SEPARATE).join()
        assertNull(vm.textConflict.value)
        assertEquals(setOf("Third writer", "My new draft"), repository.observe(board).first()!!.nodes.map { it.text }.toSet())
        vm.undo().join()
        assertEquals("Third writer", repository.observe(board).first()!!.nodes.single().text)
    }

    @Test fun staleGroupDragCannotPartiallyMoveASiblingOrSilentlyOverrideAnotherWriter() = onEditorMain {
        val board = repository.create()
        val a = repository.addTextNode(board, 8f, 4f, "Original")
        val b = repository.addTextNode(board, 12f, 10f, "Sibling")
        val before = repository.moveOrigins(board, setOf(a, b))
        val gesture = mapOf(a to (32f to 24f), b to (36f to 30f))
        repository.moveNode(board, a, 300f, 400f)
        assertFalse(repository.moveIfCurrent(board, before, gesture))
        val latest = repository.moveOrigins(board, setOf(a, b))
        assertEquals(300f, latest.getValue(a).box.x, 0f)
        assertEquals(12f, latest.getValue(b).box.x, 0f)
        val conflict = com.halo.app.data.notebook.CanvasMoveConflict(before, latest, gesture)
        assertTrue(conflict.canPlace)
        repository.manualEdit(board, setOf(b), "Lock")
        assertFalse(repository.moveIfCurrent(board, latest, gesture))
        assertFalse(conflict.copy(stored = repository.moveOrigins(board, gesture.keys)).canPlace)
        assertEquals(300f, repository.moveOrigins(board, setOf(a)).getValue(a).box.x, 0f)
    }

    @Test fun newlyLockedCardInvalidatesLayoutInsideTheWriteTransaction() = onEditorMain {
        val board = repository.create()
        repository.addTextNode(board, 0f, 0f, "Original")
        val id = repository.addTextNode(board, 20f, 10f, "Locked later")
        val initial = repository.observe(board).first()!!
        val plan = canvasTidyPlan(initial.nodes, initial.edges, null, CanvasLayout.COLUMN)
        repository.manualEdit(board, setOf(id), "Lock")
        val locked = repository.observe(board).first()!!
        val result = runCatching { repository.applyTidyLayout(board, plan) }
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(locked.nodes, repository.observe(board).first()!!.nodes)
    }

    @Test fun newTextCardOnlyWritesOnceOnSaveAndCancelLeavesTheBoardAlone() = onEditorMain {
        val board = repository.create()
        val vm = editor(board)
        vm.openTextCard()
        vm.editTextCard("Draft only")
        assertNull(vm.currentContextProjection())
        vm.cancelTextCard()
        assertNull(vm.cardDraft.value)
        assertTrue(repository.observe(board).first()!!.nodes.isEmpty())
        vm.openTextCard()
        vm.editTextCard("   ")
        vm.saveTextCard().join()
        assertTrue(repository.observe(board).first()!!.nodes.isEmpty())
        vm.editTextCard("First idea")
        joinAll(vm.saveTextCard(), vm.saveTextCard())
        val saved = repository.observe(board).first()!!.nodes.single()
        assertEquals("First idea", saved.text)
        assertEquals(saved.id, vm.uiState.value.selectedNodeId)
        assertNull(vm.cardDraft.value)
    }

    @Test fun changedCardKeepsTheDraftAndDoesNotOverwriteANewerEdit() = onEditorMain {
        val board = repository.create()
        val id = repository.addTextNode(board, 0f, 0f, "Original")
        val vm = editor(board)
        vm.openTextCard(vm.uiState.value.nodes.single())
        vm.editTextCard("Draft")
        assertTrue(repository.updateText(board, id, "Newer"))
        withTimeout(5_000) { vm.uiState.first { it.nodes.single().text == "Newer" } }
        vm.saveTextCard().join()
        assertEquals("Draft", vm.cardDraft.value?.text)
        assertEquals("Newer", repository.observe(board).first()!!.nodes.single().text)
        vm.cancelTextCard()
    }

    @Test fun savedDrawingSheetsShareOneGroupAndUndoTheAppendTogether() = onEditorMain {
        val board = repository.create()
        val firstInk = "sketch:v1|10,20;20,30"
        val secondInk = "sketch:v1|20,30;30,40"
        val thirdInk = "sketch:v1|30,40;40,50"
        val (first, _) = repository.saveDrawingSheets(board, null, null, 18f, 28f, listOf(firstInk, secondInk))
        val before = requireNotNull(repository.observe(board).first())
        val second = before.edges.single { it.label == "continues" && it.fromNodeId == first }.toNodeId
        val group = before.nodes.single { it.type.name == "GROUP" }.id
        val (_, undo) = repository.saveDrawingSheets(board, second, secondInk, 0f, 0f, listOf(secondInk, thirdInk))
        val after = requireNotNull(repository.observe(board).first())
        val third = after.edges.single { it.label == "continues" && it.fromNodeId == second }.toNodeId
        assertEquals(group, after.nodes.single { it.type.name == "GROUP" }.id)
        assertEquals(setOf(first, second, third), after.edges.filter { it.fromNodeId == group && it.label == "group" }.map { it.toNodeId }.toSet())
        assertEquals(thirdInk, after.nodes.single { it.id == third }.text)
        repository.undo(board, undo)
        val restored = requireNotNull(repository.observe(board).first())
        assertEquals(before.nodes.map { it.id to it.text }.toSet(), restored.nodes.map { it.id to it.text }.toSet())
        assertEquals(before.edges.toSet(), restored.edges.toSet())
    }
    @Test fun directTextAndDragCannotWriteWhileAddOperationOwnsTheBoard() = onEditorMain {
        val board = repository.create(); val card = repository.addTextNode(board, 2f, 3f, "keep original")
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val real = db.notebookCanvasDao()
        val delayed = object : com.halo.app.data.notebook.NotebookCanvasDao by real {
            override suspend fun insertNode(entity: com.halo.app.data.notebook.CanvasNodeEntity) {
                started.complete(Unit); release.await(); real.insertNode(entity)
            }
        }
        repository = NotebookCanvasRepository(db, delayed, db.notebookDao())
        val vm = editor(board); vm.beginDrag(card)
        val adding = vm.addTextNode()
        withTimeout(5_000) { started.await() }
        assertTrue(vm.uiState.value.addingNode)
        vm.updateNodeText(card, "must not write")
        vm.moveNode(card, 100f, 100f)
        assertEquals("keep original", vm.uiState.value.nodes.single().text)
        assertEquals(2f, vm.uiState.value.nodes.single().x)
        release.complete(Unit); adding.join(); vm.persistPending().join()
        val stored = repository.observe(board).first()!!.nodes.single { it.id == card }
        assertEquals("keep original", stored.text); assertEquals(2f, stored.x); assertEquals(3f, stored.y)
    }
    @Test fun pendingSaveFailureRetainsVisibleEditsAndRetrySurvivesReopen() = onEditorMain {
        val board = repository.create()
        val card = repository.addTextNode(board, 0f, 0f, "saved text")
        var reject = true
        val real = db.notebookCanvasDao()
        val unreliable = object : com.halo.app.data.notebook.NotebookCanvasDao by real {
            override suspend fun updateNodeText(canvasId: String, nodeId: String, text: String, updatedAt: Long): Int {
                if (reject) throw java.io.IOException("Synthetic unavailable storage")
                return real.updateNodeText(canvasId, nodeId, text, updatedAt)
            }
        }
        repository = NotebookCanvasRepository(db, unreliable, db.notebookDao())
        val vm = editor(board)
        vm.updateNodeText(card, "latest retained edit")
        assertEquals(CanvasSaveState.EDITING, vm.uiState.value.saveState)
        withTimeout(5_000) { vm.uiState.first { it.saveState == CanvasSaveState.FAILED } }
        assertEquals("latest retained edit", vm.uiState.value.nodes.single().text)
        assertEquals("saved text", repository.observe(board).first()!!.nodes.single().text)
        vm.clearNotice()
        assertEquals(CanvasSaveState.FAILED, vm.uiState.value.saveState)
        var left = false
        vm.leave { left = true }
        withTimeout(5_000) { vm.uiState.first { it.notice != null } }
        assertFalse(left)
        reject = false
        vm.persistPending().join()
        assertEquals(CanvasSaveState.SAVED, vm.uiState.value.saveState)
        val reopened = editor(board)
        assertEquals("latest retained edit", reopened.uiState.value.nodes.single().text)
        assertEquals(CanvasSaveState.SAVED, reopened.uiState.value.saveState)
    }
    @Test fun textTypedDuringViewportFlushIsSavedBeforeLeaving() = onEditorMain {
        val board = repository.create()
        val card = repository.addTextNode(board, 0f, 0f, "original")
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val real = db.notebookCanvasDao()
        val slow = object : com.halo.app.data.notebook.NotebookCanvasDao by real {
            override suspend fun updateViewport(canvasId: String, x: Float, y: Float, scale: Float): Int {
                started.complete(Unit); release.await()
                return real.updateViewport(canvasId, x, y, scale)
            }
        }
        repository = NotebookCanvasRepository(db, slow, db.notebookDao())
        val vm = editor(board)
        vm.transform(5f, 8f, 1.25f)
        val left = CompletableDeferred<Unit>()
        vm.leave { left.complete(Unit) }
        withTimeout(5_000) { started.await() }
        assertEquals(CanvasSaveState.SAVING, vm.uiState.value.saveState)
        vm.updateNodeText(card, "typed during viewport write")
        assertNotEquals(CanvasSaveState.SAVED, vm.uiState.value.saveState)
        release.complete(Unit)
        withTimeout(5_000) { left.await() }
        assertEquals(CanvasSaveState.SAVED, vm.uiState.value.saveState)
        val stored = repository.observe(board).first()!!
        assertEquals("typed during viewport write", stored.nodes.single().text)
        assertEquals(1.25f, stored.viewportScale)
    }
    @Test fun olderTextWriteCannotAcknowledgeNewerEdit() = onEditorMain {
        val board = repository.create(); val card = repository.addTextNode(board, 0f, 0f, "original")
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val real = db.notebookCanvasDao()
        val slow = object : com.halo.app.data.notebook.NotebookCanvasDao by real {
            override suspend fun updateNodeText(canvasId: String, nodeId: String, text: String, updatedAt: Long): Int {
                if (text == "first") { started.complete(Unit); release.await() }
                return real.updateNodeText(canvasId, nodeId, text, updatedAt)
            }
        }
        repository = NotebookCanvasRepository(db, slow, db.notebookDao())
        val vm = editor(board); vm.updateNodeText(card, "first")
        withTimeout(5_000) { started.await() }
        assertEquals(CanvasSaveState.SAVING, vm.uiState.value.saveState)
        vm.updateNodeText(card, "newest"); release.complete(Unit)
        withTimeout(5_000) { vm.uiState.first { it.saveState == CanvasSaveState.SAVED } }
        assertEquals("newest", repository.observe(board).first()!!.nodes.single().text)
    }
    @Test fun editorAndAssistantGroupMovesPersistTheSameMemberPositions() = onEditorMain {
        for (explicit in listOf(false, true)) {
            val results = mutableListOf<List<Triple<String, Float, Float>>>()
            for (assistant in listOf(false, true)) {
                val board = repository.create()
                val group = repository.addGroupNode(board, 0f, 0f, "Group")
                repository.addTextNode(board, 10f, 20f, "Inside")
                val outside = repository.addTextNode(board, 900f, 900f, "Outside")
                repository.addGroupNode(board, 20f, 20f, "Nested")
                if (explicit) repository.connect(board, group, outside, "group")
                if (assistant) {
                    val action = com.halo.app.di.tools.WorkspaceCanvasActions(db, repository)
                    val version = "canvas:${db.notebookCanvasDao().getDocument(board)!!.revision}"
                    assertTrue(action.execute(com.halo.sdk.provider.ToolCall("move", "halo_canvas_move", mapOf("canvasId" to board, "version" to version, "nodeId" to group, "x" to 100, "y" to 200))) is com.halo.runtime.cognition.tools.ToolExecutionResult.Success)
                } else {
                    val vm = editor(board)
                    vm.beginDrag(group)
                    vm.moveNode(group, 100f, 200f)
                    vm.persistPending().join()
                }
                results += repository.observe(board).first()!!.nodes.map { Triple(it.text, it.x, it.y) }.sortedBy { it.first }
            }
            assertEquals(results[0], results[1])
        }
    }
    @Test fun assistantClearCannotBeReversedByAnAlreadyOpenEditorOrItsRecoveryDraft() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val edited = "sketch:v1|300,300;400,400"
        val card = repository.addSketchNode(board, 0f, 0f, original)
        val draft = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = edited)
        repository.saveDrawingDraft(board, draft)
        val vm = editor(board)
        val version = "canvas:${db.notebookCanvasDao().getDocument(board)!!.revision}"
        val action = com.halo.app.di.tools.WorkspaceCanvasActions(db, repository)
        assertTrue(action.execute(com.halo.sdk.provider.ToolCall("clear", "halo_canvas_clear_sketch", mapOf("canvasId" to board, "version" to version, "nodeId" to card))) is com.halo.runtime.cognition.tools.ToolExecutionResult.Success)
        vm.addSketch(edited, card, original, draft).join()
        val cleared = repository.observe(board).first()!!.nodes.single().text
        assertTrue(requireNotNull(com.halo.sdk.runtime.ink.InkCodec.decode(cleared)).strokes.isEmpty())
        assertFalse(draft.matchesSource(card, "sketch", cleared))
        assertEquals(draft, repository.drawingDraft(board))
        val reopened = editor(board)
        assertEquals(cleared, reopened.uiState.value.nodes.single().text)
    }
    @Test fun savingOrCancellingAnotherSketchRetainsTheUnrelatedRecoveryDraft() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val edited = "sketch:v1|300,300;400,400"
        val first = repository.addSketchNode(board, 0f, 0f, original)
        val other = repository.addSketchNode(board, 0f, 0f, original)
        val draft = com.halo.app.data.notebook.CanvasDrawingDraft(other, "sketch", original, sketch = edited)
        repository.saveDrawingDraft(board, draft)
        val vm = editor(board)
        vm.discardDrawingDraft(null).join()
        assertEquals(draft, repository.drawingDraft(board))
        vm.addSketch(edited, first, original).join()
        assertEquals(edited, repository.observe(board).first()!!.nodes.single { it.id == first }.text)
        assertEquals(draft, repository.drawingDraft(board))
        vm.addSketch(edited).join()
        assertEquals(3, repository.observe(board).first()!!.nodes.size)
        assertEquals(draft, repository.drawingDraft(board))
        vm.discardDrawingDraft(draft).join()
        assertNull(repository.drawingDraft(board))
    }

    @Test fun reopeningChangedSketchCannotConsumeItsOlderRecoveryDraft() = onEditorMain {
        val board = repository.create()
        val old = "sketch:v1|100,100;200,200"
        val current = "sketch:v1|300,300;400,400"
        val edited = "sketch:v1|500,500;600,600"
        val card = repository.addSketchNode(board, 0f, 0f, current)
        val draft = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", old, sketch = edited)
        repository.saveDrawingDraft(board, draft)
        val vm = editor(board)
        vm.discardDrawingDraft(null).join()
        assertEquals(draft, repository.drawingDraft(board))
        vm.addSketch(edited, card, current).join()
        assertEquals(edited, repository.observe(board).first()!!.nodes.single().text)
        assertEquals(draft, repository.drawingDraft(board))
        assertEquals(draft, vm.uiState.value.drawingDraft)
    }

    @Test fun annotationSaveClearsOnlyARecoveryDraftForTheExactFileVersion() = onEditorMain {
        val ink = "sketch:v1|100,100;200,200"
        val changedInk = "sketch:v1|300,300;400,400"
        for ((index, fixture) in listOf("file-v1" to ink, "file-v2" to ink, "file-v2" to changedInk).withIndex()) {
            val (draftVersion, draftInk) = fixture
            val board = repository.create()
            val fileId = "annotation-source-$index"
            db.notebookDao().insertWorkspaceObject(com.halo.app.data.notebook.WorkspaceObjectEntity(
                fileId, "FILE", "Worksheet", 1, 1, "IMPORT", "ACTIVE", true, "READY", "file:$fileId"))
            db.workspaceFileDao().insertFile(com.halo.app.data.workspace.WorkspaceFileEntity(
                objectId = fileId, uri = "content://fixture/$fileId", displayName = "Worksheet", mimeType = "application/pdf",
                sizeBytes = 4, modifiedAt = 1, ownedCopyPath = null, permissionPersisted = true, sha256 = "file-v2"))
            val card = repository.addReference(board, fileId, 0f, 0f)
            val original = repository.observe(board).first()!!.nodes.single().text
            val draft = com.halo.app.data.notebook.CanvasDrawingDraft(card, "annotation", original,
                pages = mapOf(1 to draftInk), fileVersion = draftVersion)
            repository.saveDrawingDraft(board, draft)
            val vm = editor(board)
            vm.saveFileMarkup(card, mapOf(1 to ink), original, "file-v2", expectedDraft = draft).join()
            assertEquals(setOf(1), com.halo.app.data.notebook.CanvasFileMarkupCodec.decode(
                repository.observe(board).first()!!.nodes.single().text).pages.keys)
            assertEquals(if (draftVersion == "file-v2" && draftInk == ink) null else draft, repository.drawingDraft(board))
        }
    }

    @Test fun recoveryCopiesOnlyReviewedInkAndCannotConsumeADifferentDraft() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val other = "sketch:v1|200,300;400,400"
        val card = repository.addSketchNode(board, 4f, 4f, original)
        val draft = com.halo.app.data.notebook.CanvasDrawingDraft("source", "annotation", "Paper",
            pages = mapOf(3 to other, 2 to ""), fileVersion = "rev3", sourceId = "file-a")
        val unrelated = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = other)
        assertTrue(repository.keepDrawingIfCurrent(board, null, draft))
        assertFalse(repository.keepDrawingIfCurrent(board, null, unrelated))
        assertFalse(repository.keepDrawingIfCurrent(board, draft, unrelated))
        assertFalse(CanvasInkSource("source", "Paper", "file-b", "rev3").accepts(draft))
        assertTrue(runCatching { repository.recoverDrawing(board, unrelated, 40f, 60f) }.isFailure)
        assertEquals(draft, repository.drawingDraft(board))
        val (id, history) = repository.recoverDrawing(board, draft, 40f, 60f)
        assertNull(repository.drawingDraft(board))
        val copied = requireNotNull(repository.observe(board).first()).nodes
        assertEquals(other, copied.single { it.id == id }.text)
        assertEquals(original, copied.single { it.id == card }.text)
        assertEquals(2, copied.size)
        repository.undo(board, requireNotNull(history))
        assertEquals(card, requireNotNull(repository.observe(board).first()).nodes.single().id)
    }

    @Test fun olderSaveAndCancelCannotConsumeANewerDraftForTheSameSource() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val olderInk = "sketch:v1|300,300;400,400"
        val newerInk = "sketch:v1|500,500;600,600"
        val card = repository.addSketchNode(board, 0f, 0f, original)
        val older = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = olderInk)
        val newer = older.copy(sketch = newerInk)
        repository.saveDrawingDraft(board, newer)
        val vm = editor(board)
        vm.discardDrawingDraft(older).join()
        assertEquals(newer, repository.drawingDraft(board))
        vm.addSketch(olderInk, card, original, expectedDraft = older).join()
        assertEquals(olderInk, repository.observe(board).first()!!.nodes.single().text)
        assertEquals(newer, repository.drawingDraft(board))
        assertEquals(newer, vm.uiState.value.drawingDraft)
    }

    @Test fun olderSaveAndCancelCannotConsumeAnIdenticalDraftFromANewEditor() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val edited = "sketch:v1|300,300;400,400"
        val card = repository.addSketchNode(board, 0f, 0f, original)
        val older = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = edited)
        val newer = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = edited)
        repository.saveDrawingDraft(board, newer)
        val vm = editor(board)
        vm.discardDrawingDraft(older).join()
        assertEquals(newer, repository.drawingDraft(board))
        vm.addSketch(edited, card, original, expectedDraft = older).join()
        assertEquals(edited, repository.observe(board).first()!!.nodes.single().text)
        assertEquals(newer, repository.drawingDraft(board))
        assertEquals(newer, vm.uiState.value.drawingDraft)
        vm.discardDrawingDraft(newer).join()
        assertNull(repository.drawingDraft(board))
    }

    @Test fun observedDraftCannotBeConsumedBySavingADifferentSketchPayload() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val savedInk = "sketch:v1|300,300;400,400"
        val draftInk = "sketch:v1|500,500;600,600"
        val card = repository.addSketchNode(board, 0f, 0f, original)
        val observed = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = draftInk)
        repository.saveDrawingDraft(board, observed)
        val vm = editor(board)
        vm.addSketch(savedInk, card, original, expectedDraft = observed).join()
        assertEquals(savedInk, repository.observe(board).first()!!.nodes.single().text)
        assertEquals(observed, repository.drawingDraft(board))
    }
    @Test fun erasedFinalStrokePersistsOnExistingCardAndClearsRecoveryDraft() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val card = repository.addSketchNode(board, 0f, 0f, original)
        val ink = com.halo.sdk.runtime.ink.InkEditor(requireNotNull(com.halo.sdk.runtime.ink.InkCodec.decode(original)))
        assertTrue(ink.begin(com.halo.sdk.runtime.ink.InkTool.STYLUS, erasing = true))
        assertTrue(ink.sample(com.halo.sdk.runtime.ink.InkPoint(150, 150)))
        assertTrue(ink.finish())
        val erased = com.halo.sdk.runtime.ink.InkCodec.encode(ink.document)
        assertTrue(ink.document.strokes.isEmpty())
        val vm = editor(board)
        val draft = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = erased)
        vm.keepDrawingDraft(draft).join()
        vm.addSketch(erased, card, original, expectedDraft = draft).join()
        val reopened = NotebookCanvasRepository(db, db.notebookCanvasDao(), db.notebookDao())
        val node = reopened.observe(board).first()!!.nodes.single()
        assertEquals(card, node.id)
        assertEquals(erased, node.text)
        assertNull(reopened.drawingDraft(board))
        assertNull(vm.uiState.value.drawingDraft)
    }

    @Test fun erasedEditRejectsChangedSourceAndRetainsRecoveryDraft() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val changed = "sketch:v1|300,300;400,400"
        val card = repository.addSketchNode(board, 0f, 0f, original)
        val vm = editor(board)
        val erased = com.halo.sdk.runtime.ink.InkCodec.encode(com.halo.sdk.runtime.ink.InkDocument())
        val draft = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = erased)
        vm.keepDrawingDraft(draft).join()
        assertTrue(repository.updateText(board, card, changed, original))
        vm.addSketch(erased, card, original).join()
        assertEquals(changed, repository.observe(board).first()!!.nodes.single().text)
        assertEquals(draft, repository.drawingDraft(board))
        assertNotNull(vm.uiState.value.notice)
    }

    @Test fun corruptSketchAndEmptyNewSketchCannotPublishOrDiscardDraft() = onEditorMain {
        val board = repository.create()
        val original = "sketch:v1|100,100;200,200"
        val card = repository.addSketchNode(board, 0f, 0f, original)
        val vm = editor(board)
        val draft = com.halo.app.data.notebook.CanvasDrawingDraft(card, "sketch", original, sketch = original)
        vm.keepDrawingDraft(draft).join()
        vm.addSketch("sketch:v3|broken", card, original).join()
        vm.addSketch(com.halo.sdk.runtime.ink.InkCodec.encode(com.halo.sdk.runtime.ink.InkDocument())).join()
        assertTrue(runCatching { repository.updateText(board, card, "sketch:v3|broken", original) }.isFailure)
        assertTrue(runCatching { repository.addSketchNode(board, 0f, 0f, "sketch:v3|1400") }.isFailure)
        assertEquals(original, repository.observe(board).first()!!.nodes.single().text)
        assertEquals(draft, repository.drawingDraft(board))
    }
    @Test fun leavingImmediatelyFlushesLatestTextPositionAndViewport() = onEditorMain {
        val board = repository.create()
        val card = repository.addTextNode(board, 0f, 0f, "original")
        val vm = editor(board)
        vm.updateNodeText(card, "first edit")
        vm.updateNodeText(card, "latest edit")
        vm.moveNode(card, 12f, 16f)
        vm.transform(3f, 4f, 1.5f)
        val saved = CompletableDeferred<Unit>()
        vm.leave { saved.complete(Unit) }
        withTimeout(5_000) { saved.await() }
        val persisted = repository.observe(board).first()!!
        assertEquals("latest edit", persisted.nodes.single().text)
        assertEquals(12f, persisted.nodes.single().x)
        assertEquals(16f, persisted.nodes.single().y)
        assertEquals(1.5f, persisted.viewportScale)
    }
    @Test fun selectingGroupAndMemberMovesEachOnlyOnce() = onEditorMain {
        val board = repository.create()
        val group = repository.addGroupNode(board, 0f, 0f, "Group")
        val member = repository.addTextNode(board, 30f, 70f, "member")
        repository.connect(board, group, member, "group")
        val vm = editor(board)
        vm.toggleSelectionMode(); vm.selectNode(group); vm.selectNode(member)
        vm.moveNode(group, 10f, 20f)
        val saved = CompletableDeferred<Unit>()
        vm.leave { saved.complete(Unit) }
        withTimeout(5_000) { saved.await() }
        val nodes = repository.observe(board).first()!!.nodes.associateBy { it.id }
        assertEquals(10f, nodes.getValue(group).x)
        assertEquals(40f, nodes.getValue(member).x)
        assertEquals(90f, nodes.getValue(member).y)
    }
    @Test fun manualOrganizationWorksWithoutProviderAndCancelDoesNotMutate() = onEditorMain {
        val board = repository.create()
        val card = repository.addTextNode(board, 0f, 0f, "idea")
        val vm = editor(board)
        assertEquals("Missing", vm.memoReadiness.value.phase)
        vm.selectNode(card)
        vm.organize()
        withTimeout(5_000) { vm.uiState.first { it.organization != null } }
        vm.cancelOrganization()
        assertNull(vm.uiState.value.organization)
        assertEquals(1, repository.observe(board).first()!!.nodes.size)
        vm.organize()
        withTimeout(5_000) { vm.uiState.first { it.organization != null } }
        vm.approveOrganization()
        withTimeout(5_000) { vm.uiState.first { it.undoAvailable } }
        assertTrue(repository.observe(board).first()!!.nodes.any { it.text == "Canvas" || it.type.name == "GROUP" })
    }
}
