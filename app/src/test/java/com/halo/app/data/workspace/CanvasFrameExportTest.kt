package com.halo.app.data.workspace

import android.graphics.BitmapFactory
import com.halo.app.data.notebook.NotebookCanvas
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.studio.StudioPreset
import com.halo.app.data.studio.StudioService
import com.halo.app.data.studio.StudioTemplates
import com.halo.app.di.tools.StudioToolExecutor
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CanvasFrameExportTest {
    private data class Review(val frame: StudioService.Frame, val project: String, val revision: Long) {
        suspend fun export(service: StudioService) = StudioToolExecutor(service).execute(ToolCall("export", "halo_studio_export", mapOf(
            "canvasId" to frame.canvasId, "canvasVersion" to frame.canvasVersion, "nodeId" to frame.nodeId,
            "projectId" to project, "revision" to revision, "format" to "PNG")))
    }

    private suspend fun WorkspaceFileToolsFixture.linkPoster(service: StudioService): Review {
        val board = canvases.create("Festival board")
        val project = service.projects.create("Festival", StudioTemplates.document(StudioPreset.CANVAS_POSTER, "Festival"))
        val node = service.linkFrame(board, service.boardVersion(board), project.id, project.revision)
        return Review(StudioService.Frame(board, service.boardVersion(board), node), project.id, project.revision)
    }

    private class Saved(val review: Review, val board: NotebookCanvas, val receipt: JSONObject, val bytes: ByteArray)

    @Test fun freshOwnersReopenLinkedPosterAndReadItsSavedPng() = runBlocking {
        WorkspaceFileToolsFixture.withPersistentStore { open ->
            val saved = open().use { f ->
                val service = f.studio()
                val review = f.linkPoster(service)
                val board = requireNotNull(f.canvases.observe(review.frame.canvasId).first())
                val receipt = JSONObject((review.export(service) as ToolExecutionResult.Success).output)
                val file = requireNotNull(f.files.getFile(WorkspaceObjectId(receipt.getString("outputId"))))
                Saved(review, board, receipt, f.bytes(file))
            }
            open().use { f ->
                val review = saved.review
                val receipt = saved.receipt
                val frame = review.frame
                val service = f.studio()
                val board = requireNotNull(f.canvases.observe(frame.canvasId).first())
                assertEquals(saved.board, board)
                assertEquals(frame.canvasVersion, service.boardVersion(frame.canvasId))
                assertEquals(review.project, board.nodes.single { it.id == frame.nodeId }.refObjectId)
                assertNull(service.uiRequests.pending.value)
                val request = service.openFrame(frame, review.project, review.revision)
                assertEquals(frame, request.frame)
                assertEquals(review.project, request.projectId)
                assertEquals(review.revision, request.revision)
                val id = receipt.getString("outputId")
                val file = f.files.observeFiles().first().single()
                assertEquals(id, file.objectId.value)
                assertEquals(receipt.getString("fileVersion"), file.version)
                assertEquals("image/png", file.mimeType)
                val readback = f.bytes(file)
                assertArrayEquals(saved.bytes, readback)
                assertEquals(receipt.getLong("bytes"), readback.size.toLong())
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(readback, 0, readback.size, bounds)
                assertEquals("image/png", bounds.outMimeType)
                assertEquals(1080, bounds.outWidth); assertEquals(1440, bounds.outHeight)
                val origin = requireNotNull(f.database.workspaceContextDao().provenanceFor(id))
                assertEquals(review.project, origin.sourceId)
                assertEquals(review.revision.toString(), origin.revision)
                val metadata = JSONObject(origin.metadata)
                assertEquals("studio-export", metadata.getString("operation"))
                assertEquals(frame.canvasId, metadata.getString("canvasId"))
                assertEquals(frame.canvasVersion, metadata.getString("canvasVersion"))
                assertEquals(frame.nodeId, metadata.getString("nodeId"))
            }
        }
    }

    @Test fun removalAfterEncodingRejectsPublicationWithoutLeavingManagedBytes() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val review = f.linkPoster(f.studio())
            val frame = review.frame
            var guardReached = false
            val removeBeforePublish = object : WorkspaceFileRepository by f.files {
                override suspend fun createManagedFile(displayName: String, mimeType: String, bytes: ByteArray,
                    sourceObjectId: String, sourceRevision: String, metadata: String,
                    published: suspend (WorkspaceFile) -> Unit, validateSource: suspend () -> Unit): WorkspaceFile {
                    assertTrue(bytes.isNotEmpty())
                    assertEquals(frame.canvasVersion, f.canvases.currentVersion(frame.canvasId))
                    // Commit removal outside the file transaction so a rejected publish cannot roll it back.
                    assertTrue(f.canvases.deleteNode(frame.canvasId, frame.nodeId))
                    return f.files.createManagedFile(displayName, mimeType, bytes, sourceObjectId, sourceRevision, metadata, published) {
                        guardReached = true
                        validateSource()
                    }
                }
            }
            assertTrue(review.export(f.studio(removeBeforePublish)) is ToolExecutionResult.Rejected)
            assertTrue("Managed-file owner must reach Studio's final source guard", guardReached)
            assertTrue(f.canvases.observe(frame.canvasId).first()!!.nodes.isEmpty())
            assertNotEquals(frame.canvasVersion, f.canvases.currentVersion(frame.canvasId))
            assertEquals(review.revision, f.studio().projects.get(review.project)?.revision)
            assertTrue(f.files.observeFiles().first().isEmpty())
            assertFalse(f.root.walkTopDown().any { it.isFile })
        }
    }

    @Test fun overlappingStickyIsAbsentFromFrameExportPixels() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val service = f.studio()
            val linked = f.linkPoster(service)
            val board = linked.frame.canvasId
            val frame = f.canvases.observe(board).first()!!.nodes.single()
            val card = f.canvases.addStickyNode(board, frame.x, frame.y)
            assertTrue(f.canvases.updateText(board, card, "Board only — not poster art"))
            val before = requireNotNull(f.canvases.observe(board).first())
            val sticky = before.nodes.single { it.id == card }
            assertTrue(sticky.zIndex > frame.zIndex && sticky.x == frame.x && sticky.y == frame.y)
            val review = linked.copy(frame = linked.frame.copy(canvasVersion = service.boardVersion(board)))
            val posterBytes = f.bytes(service.export(review.project, review.revision, CanvasImageFormat.PNG))
            val receipt = JSONObject((review.export(service) as ToolExecutionResult.Success).output)
            val frameBytes = f.bytes(requireNotNull(f.files.getFile(WorkspaceObjectId(receipt.getString("outputId")))))
            val posterPixels = requireNotNull(BitmapFactory.decodeByteArray(posterBytes, 0, posterBytes.size))
            try {
                val framePixels = requireNotNull(BitmapFactory.decodeByteArray(frameBytes, 0, frameBytes.size))
                try {
                    assertEquals(1080, framePixels.width); assertEquals(1440, framePixels.height)
                    assertTrue("Framed pixels must match the poster-only export", posterPixels.sameAs(framePixels))
                } finally { framePixels.recycle() }
            } finally { posterPixels.recycle() }
            assertEquals(before, f.canvases.observe(board).first())
            assertEquals(review.frame.canvasVersion, service.boardVersion(board))
        }
    }
}
