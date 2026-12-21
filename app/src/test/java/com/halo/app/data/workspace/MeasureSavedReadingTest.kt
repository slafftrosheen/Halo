package com.halo.app.data.workspace

import android.app.Application
import android.net.Uri
import com.halo.app.BuildConfig
import com.halo.app.data.WorkspaceContextStore
import com.halo.app.data.search.SavedLibraryOrigin
import com.halo.app.di.tools.WorkspaceToolExecutor
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MeasureSavedReadingTest {
    private val owned = "content://${BuildConfig.APPLICATION_ID}.captures/workspace-owned/"
    private val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())

    private fun WorkspaceFileToolsFixture.owner() = RoomWorkspaceFileRepository(context, database, root,
        ownedUri = { Uri.parse("$owned${it.parentFile!!.name}/${it.name}") })

    private suspend fun WorkspaceToolExecutor.search(query: String = ""): JSONObject {
        val result = execute(ToolCall("find", "halo_search_notebook",
            mapOf("query" to query, "origin" to "MEASURE", "compact" to true)))
        return JSONObject((result as ToolExecutionResult.Success).output)
    }

    private suspend fun WorkspaceToolExecutor.read(id: String, version: String) =
        execute(ToolCall("read", "halo_get_workspace_object",
            mapOf("objectId" to id, "sourceVersion" to version, "compact" to true)))

    @Test fun reviewedTextIsBoundToOneSavedFileAndItsCurrentAccess() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val text = "Grīdas platība · 12,00 m²\nKopējais sienu garums · 14,00 m\n\n1. siena · 4 m · Pa labi"
            val saved = f.owner().keepMeasurement("Kitchen.jpg", jpeg, text) {}
            val id = saved.objectId.value
            val version = requireNotNull(saved.version)
            val storage = ContinuityTestStorage()
            val owner = WorkspaceContextStore(f.database, f.notes, storage)
            val tools = WorkspaceToolExecutor(f.notes, f.workspace, owner)
            assertEquals(listOf(id), owner.savedLibraryIds())
            assertTrue(f.database.workspaceContextDao().selectedIds().isEmpty())
            assertEquals(0, f.database.notebookDao().recentNoteObjects(10).size)
            val row = tools.search("siena").getJSONArray("items").getJSONObject(0)
            assertEquals(id, row.getString("id"))
            assertEquals(version, row.getString("version"))
            assertEquals("MEASURE", row.getString("origin"))
            assertEquals("FILE", row.getString("kind"))
            assertTrue(row.getString("preview").contains("12,00 m²"))
            val read = JSONObject((tools.read(id, version) as ToolExecutionResult.Success).output)
            assertEquals(text, read.getString("text"))
            assertFalse(read.toString().contains("content://"))
            assertTrue(tools.read(id, "old") is ToolExecutionResult.Rejected)
            assertNull(owner.savedLibraryItem(id, local = false))
            WorkspaceMediaAiPolicy(f.database, storage).setAccess(id, WorkspaceAiAccess.EXCLUDE_FROM_AI)
            assertEquals(0, tools.search().getInt("total"))
            assertTrue(tools.read(id, version) is ToolExecutionResult.Rejected)
            WorkspaceMediaAiPolicy(f.database, storage).setAccess(id, WorkspaceAiAccess.LOCAL_ONLY)
            f.workspace.trash(saved.objectId)
            assertEquals(0, tools.search().getInt("total"))
            assertTrue(tools.read(id, version) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun legacyImageNamesAndInvalidOrStaleProvenanceNeverRevealAReading() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val saved = f.owner().keepMeasurement("measurement-123.jpg", jpeg, "Estimated length: 10 cm") {}
            val id = saved.objectId.value
            val context = f.contextOwner()
            val dao = f.database.workspaceContextDao()
            val fileDao = f.database.workspaceFileDao()
            val source = requireNotNull(dao.provenanceFor(id))
            val file = requireNotNull(fileDao.getFile(id))
            val tools = WorkspaceToolExecutor(f.notes, f.workspace, context)
            for (bad in listOf(
                source.copy(sourceId = "${owned}measure-staging/measurement-123.jpg"),
                source.copy(sourceId = MeasureReading.SOURCE_PREFIX + "another-id"),
                source.copy(revision = "b".repeat(64)),
                source.copy(metadata = """{"reviewedText":1}"""),
                source.copy(metadata = """{"reviewedText":"  "}"""),
                source.copy(metadata = "broken"),
            )) {
                dao.provenance(bad)
                assertEquals(0, tools.search().getInt("total"))
                assertNull(context.savedLibraryItem(id, local = true)?.body)
            }
            dao.provenance(source)
            for (bad in listOf(file.copy(sha256 = "c".repeat(64)), file.copy(sha256 = null),
                file.copy(uri = "content://other.captures/workspace-owned/$id/measurement-123.jpg"),
                file.copy(mimeType = "application/pdf"), file.copy(availability = "MISSING"),
                file.copy(ownership = "EXTERNAL_REFERENCE"))) {
                fileDao.insertFile(bad)
                assertEquals(0, tools.search().getInt("total"))
                assertTrue(tools.read(id, bad.contentVersion()) is ToolExecutionResult.Rejected)
            }
        }
    }

    @Test fun revokedApprovalRollsBackBothFileAndReading() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            var allowed = true
            val owner = RoomWorkspaceFileRepository(f.context, f.database, f.root,
                newId = { "revoked" }, ownedUri = { allowed = false; Uri.parse("${owned}revoked/Level.jpg") })
            val error = runCatching { owner.keepMeasurement("Level.jpg", jpeg, "Sideways 2°") { check(allowed) } }
            assertTrue(error.exceptionOrNull() is IllegalStateException)
            assertNull(f.database.workspaceFileDao().getFile("revoked"))
            assertNull(f.database.workspaceContextDao().provenanceFor("revoked"))
            assertTrue(f.contextOwner().savedLibraryIds(SavedLibraryOrigin.MEASURE).isEmpty())
            assertFalse(f.root.walkTopDown().any { it.isFile })
        }
    }
}
