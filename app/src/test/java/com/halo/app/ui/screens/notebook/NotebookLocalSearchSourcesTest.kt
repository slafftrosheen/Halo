package com.halo.app.ui.screens.notebook

import android.net.Uri
import com.halo.app.data.notebook.WorkspaceObject
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.notebook.WorkspaceObjectLifecycle
import com.halo.app.data.notebook.WorkspaceObjectSource
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.notebook.CanvasImageSearchSource
import com.halo.app.data.workspace.NoteAttachment
import com.halo.app.data.workspace.ContentOwnership
import com.halo.app.data.workspace.FilePermissionMode
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.data.workspace.WorkspaceFileAvailability
import com.halo.providers.litert.models.LiteRtModelCatalog
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NotebookLocalSearchSourcesTest {
    private fun item(id: String,type: WorkspaceObjectType,
        lifecycle: WorkspaceObjectLifecycle = WorkspaceObjectLifecycle.ACTIVE) =
        NotebookWorkspaceItem(WorkspaceObject(WorkspaceObjectId(id), type, "Source $id",
            1L,2L,WorkspaceObjectSource.USER_CREATED,lifecycle,false,""))

    @Test fun localSearchOnlyOffersActiveTextBackedNotebookRecords() {
        val available = notebookSearchSources(listOf(
            item("n1",WorkspaceObjectType.NOTE),
            item("board1",WorkspaceObjectType.CANVAS),
            item("image1",WorkspaceObjectType.MEDIA),
            item("chat1",WorkspaceObjectType.CONVERSATION),
            item("trashed",WorkspaceObjectType.NOTE,WorkspaceObjectLifecycle.TRASHED),
        ), emptyList())
        assertEquals(listOf("note:n1","canvas:board1"),available.map { it.id })
    }

    @Test fun duplicateItemsDoNotExpandSourceAllowlist() {
        val one = item("n1",WorkspaceObjectType.NOTE)
        val ids = notebookSearchSources(listOf(one,one), emptyList()).map { it.id }
        assertEquals(listOf("note:n1"),ids)
    }

    @Test fun localizedFallbacksNeverUsePrivatePathsOrChangeTheSourceIdentity() {
        val note = item("n1", WorkspaceObjectType.NOTE)
        val unnamed = note.copy(objectRef = note.objectRef.copy(title = ""))
        val picture = NoteAttachment("a1", "n1", "asset1", 0, null, "IMAGE", "image/png",
            "MANAGED_FILE", "/private/scan.png", true, null, 24L, 10, 10, null)
        val choices = notebookSearchSources(listOf(unnamed), emptyList(), imageAttachments = listOf(picture),
            untitled = "Bez nosaukuma", canvasImageFallbackLabel = "Attēls")
        assertEquals(listOf(LocalSearchSourceChoice("note:n1", "Bez nosaukuma"),
            LocalSearchSourceChoice("attachment:n1:a1", "Bez nosaukuma · Attēls")), choices)
    }

    @Test fun pictureChoicesAreExactAttachmentsOwnedByVisibleActiveNotes() {
        val picture = NoteAttachment("a1","n1","asset1",0,"Diagram","IMAGE","image/png",
            "MANAGED_FILE","/private/image.png",true,"image.png",24L,10,10,null)
        val hidden = picture.copy(id="a2",noteId="trashed")
        val choices = notebookSearchSources(listOf(
            item("n1",WorkspaceObjectType.NOTE),
            item("trashed",WorkspaceObjectType.NOTE,WorkspaceObjectLifecycle.TRASHED),
        ), emptyList(), listOf(picture,hidden))
        assertEquals(listOf("note:n1","attachment:n1:a1"),choices.map { it.id })
        assertTrue(choices.last().title.contains("Diagram"))
    }

    @Test fun audioChoicesAreExactAttachmentsOwnedByVisibleActiveNotes() {
        val memo = NoteAttachment("audio1","n1","asset-audio",0,"Lecture","FILE","audio/mp4",
            "MANAGED_FILE","/private/memo.m4a",true,"memo.m4a",4_000_000L,null,null,30_000L)
        val hidden = memo.copy(id="audio2",noteId="trashed")
        val notAudio = memo.copy(id="video1",mimeType="video/mp4")
        val choices = notebookSearchSources(listOf(
            item("n1",WorkspaceObjectType.NOTE),
            item("trashed",WorkspaceObjectType.NOTE,WorkspaceObjectLifecycle.TRASHED),
        ), emptyList(), audioAttachments=listOf(memo,hidden,notAudio))
        assertEquals(listOf("note:n1","attachment:n1:audio1"),choices.map { it.id })
        assertTrue(choices.last().title.contains("Lecture"))
    }

    @Test fun inboxVoiceMemoChoiceRequiresActiveAudioOwnerAndOwnCaptureUri() {
        val inboxMemo = WorkspaceFile(WorkspaceObjectId("memo1"),
            Uri.parse("content://halo.captures/workspace-owned/voice-inbox/memo_demo.m4a"),
            "memo_demo.m4a", "audio/mp4", 4_000_000L, FilePermissionMode.READ_ONLY,
            ContentOwnership.EXTERNAL_REFERENCE, WorkspaceFileAvailability.AVAILABLE, null)
        val ungrantedExternal = inboxMemo.copy(objectId = WorkspaceObjectId("external"),
            uri = Uri.parse("content://other.provider/recording.m4a"))
        val archivedMemo = inboxMemo.copy(objectId = WorkspaceObjectId("archived"))
        val choices = notebookSearchSources(listOf(
            item("memo1", WorkspaceObjectType.FILE),
            item("external", WorkspaceObjectType.FILE),
            item("archived", WorkspaceObjectType.FILE, WorkspaceObjectLifecycle.ARCHIVED),
        ), emptyList(), workspaceAudioFiles = listOf(inboxMemo, ungrantedExternal, archivedMemo),
            captureAuthority = "halo.captures")

        val memoChoice = choices.single { it.id == "workspace-audio:memo1" }
        assertEquals("Inbox · Voice memo", memoChoice.title)
        assertFalse(memoChoice.title.contains("memo_demo.m4a"))
        assertFalse(choices.any { it.id == "workspace-audio:external" })
        assertFalse(choices.any { it.id == "workspace-audio:archived" })
    }

    @Test fun videoChoicesAreExactAttachmentsOwnedByVisibleActiveNotes() {
        val video = NoteAttachment("video1","n1","asset-video",0,"Lecture clip","FILE","video/mp4",
            "MANAGED_FILE","/private/clip.mp4",true,"clip.mp4",8_000_000L,null,null,null)
        val hidden = video.copy(id="video2",noteId="trashed")
        val notVideo = video.copy(id="other",mimeType="application/octet-stream")
        val choices = notebookSearchSources(listOf(
            item("n1",WorkspaceObjectType.NOTE),
            item("trashed",WorkspaceObjectType.NOTE,WorkspaceObjectLifecycle.TRASHED),
        ), emptyList(), videoAttachments=listOf(video,hidden,notVideo))
        assertEquals(listOf("note:n1","attachment:n1:video1"),choices.map { it.id })
        assertTrue(choices.last().title.contains("Lecture clip"))
    }

    @Test fun canvasPictureChoicesAreExactImagesOnVisibleActiveBoards() {
        val image = CanvasImageSearchSource("board1", "node1", "file1", "Ignored title", "diagram.png", "image/png")
        val hiddenBoard = image.copy(canvasId = "trashed")
        val unsupported = image.copy(nodeId = "node2", mimeType = "image/gif")
        val uppercaseMime = image.copy(nodeId = "node3", mimeType = "IMAGE/PNG")
        val choices = notebookSearchSources(listOf(
            item("board1", WorkspaceObjectType.CANVAS),
            item("trashed", WorkspaceObjectType.CANVAS, WorkspaceObjectLifecycle.TRASHED),
        ), emptyList(), canvasImages = listOf(image, hiddenBoard, unsupported, uppercaseMime))

        assertEquals(listOf("canvas:board1", "canvas-image:board1:node1", "canvas-image:board1:node3"), choices.map { it.id })
        assertTrue(choices.last().title.contains("diagram.png"))
    }

    @Test fun canvasImagesRemainAvailableWhenNotebookExceedsSourceLimit() {
        val manyNotes = (1..80).map { item("note$it", WorkspaceObjectType.NOTE) }
        val image = CanvasImageSearchSource("board1", "node1", "file1", "Board", "diagram.png", "image/png")
        val choices = notebookSearchSources(manyNotes + item("board1", WorkspaceObjectType.CANVAS), emptyList(),
            canvasImages = listOf(image))

        assertEquals(64, choices.size)
        assertTrue(choices.any { it.id == "canvas-image:board1:node1" })
    }

    @Test fun pickerFindsTitlesBeyondTheDefaultPageWithoutChangingApprovals() {
        val notes = (1..85).map { item("note$it", WorkspaceObjectType.NOTE) }
        val board = item("board", WorkspaceObjectType.CANVAS)
        val choices = notebookSearchSources(notes + board + item("trashed", WorkspaceObjectType.NOTE,
            WorkspaceObjectLifecycle.TRASHED), emptyList(), limit = null)
        val selected = setOf("note:note85", "canvas:board", "note:missing")
        val filters = RelatedSourceFilters(selectedOnly = true)
        assertEquals(86, choices.size)
        // The selection narrows the existing order. It must not group Canvas ahead of Notes.
        assertEquals(listOf("note:note85", "canvas:board"), filters.applyTo(choices, selected).map { it.id })
        assertEquals(listOf("note:note85"), filters.copy(title = " NOTE85 ", kind = RelatedSourceKind.NOTE)
            .applyTo(choices, selected).map { it.id })
        assertTrue(filters.copy(title = "note1").applyTo(choices, selected).isEmpty())
        assertEquals(3, selected.size)
    }

    @Test fun mediaFiltersDoNotGuessFromSourceTitles() {
        val sources = listOf(LocalSearchSourceChoice("note:one", "holiday.jpg"),
            LocalSearchSourceChoice("attachment:one:pic", "Holiday"),
            LocalSearchSourceChoice("workspace-audio:memo", "Inbox"),
            LocalSearchSourceChoice("canvas-image:board:node", "Trip"))
        assertEquals(sources.drop(1), RelatedSourceFilters(kind = RelatedSourceKind.MEDIA).applyTo(sources, emptySet()))
        assertEquals(listOf(sources.first()), RelatedSourceFilters(kind = RelatedSourceKind.NOTE).applyTo(sources, emptySet()))
    }

    @Test fun lowMemoryAndUnknownFailuresUseBoundedUserLanguage() {
        val unavailable = localSearchUserErrorMessage(IllegalStateException("ARTIFACT_LEASE_UNAVAILABLE"))
        assertTrue(unavailable.contains("model is not ready"))
        assertFalse(unavailable.contains("LEASE"))
        assertTrue(localSearchUserErrorMessage(IllegalStateException("MEMORY_NOT_ADMITTED")).contains("memory"))
        assertTrue(localSearchUserErrorMessage(IllegalStateException("AUDIO_SOURCE_COUNT_LIMIT")).contains("eight"))
        val raw = IllegalArgumentException("private/source/path/export.json")
        val message = localSearchUserErrorMessage(raw)
        assertFalse(message.contains("private/source"))
        assertFalse(message.contains("export.json"))
    }

    @Test fun onlyThe740MModelCanKeepMediaWhenSwitchingSearchModels() {
        val text = setOf("note:a", "canvas:b", "study:c")
        val media = setOf("attachment:a:image", "canvas-image:b:picture", "workspace-audio:voice")
        val selected = text + media
        assertEquals(media, incompatibleSearchSources(LiteRtModelCatalog.EMBEDDINGGEMMA2_TEXT_270M.id, selected))
        assertEquals(media, incompatibleSearchSources("other", selected))
        assertTrue(incompatibleSearchSources(LiteRtModelCatalog.EMBEDDINGGEMMA2_740M.id, selected).isEmpty())
        assertEquals(6, selected.size)
        listOf("IMAGE", "AUDIO", "VIDEO").forEach { kind ->
            val copy = localSearchUserErrorMessage(IllegalStateException("SEARCH_${kind}_MODEL_UNSUPPORTED"))
            assertTrue(copy.contains("740M"))
            assertTrue(copy.contains("deselect"))
        }
    }
}
