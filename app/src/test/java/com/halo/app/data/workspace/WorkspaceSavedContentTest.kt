package com.halo.app.data.workspace

import android.app.Application
import com.halo.app.BuildConfig
import com.halo.app.data.ObjectProvenance
import com.halo.app.data.WorkspaceContextStore
import com.halo.app.data.notebook.WorkspaceObjectEntity
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.search.*
import com.halo.app.data.studio.*
import com.halo.app.di.tools.WorkspaceToolExecutor
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.tools.RunToolScope
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.runtime.study.StudyTextAnchor
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class WorkspaceSavedContentTest {
    private fun WorkspaceFileToolsFixture.executor(
        owner: WorkspaceContextStore = contextOwner(),
        engine: WorkspaceSearchEngine = AppSearchWorkspaceSearchEngine(context, database.notebookDao()),
        allow: () -> Boolean = { true },
    ) = WorkspaceToolExecutor(notes, workspace, owner, savedSearch = engine, savedReadAllowed = allow)

    private suspend fun WorkspaceToolExecutor.find(query: String) =
        (execute(ToolCall("find", "halo_search_notebook", mapOf("query" to query))) as ToolExecutionResult.Success).output

    private suspend fun WorkspaceToolExecutor.read(id: String, vararg args: Pair<String, Any>) =
        execute(ToolCall("read", "halo_get_workspace_object", mapOf("objectId" to id, *args)))

    private fun ToolExecutionResult.text() = (this as ToolExecutionResult.Success).output

    private suspend fun WorkspaceToolExecutor.search(origin: String? = null, query: String = ""): JSONObject {
        val args = buildMap<String, Any> {
            put("query", query)
            put("compact", true)
            if (origin != null) put("origin", origin)
        }
        val output = execute(ToolCall("find", "halo_search_notebook", args)).text()
        assertTrue(output.length <= 3600)
        return JSONObject(output)
    }

    @Test fun searchAdvancesOnlyAcrossVisibleItemsWithinTheSelectedTool() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val visible = (0..11).map {
                val note = f.notes.createNote("Sample $it", title = "Recipe $it")
                f.database.workspaceContextDao().provenance(ObjectProvenance(note.id, "halo-translate", "1", "{}"))
                note.id
            }
            f.notes.createNote("Sample 99", title = "Recipe")
            val owner = f.executor()
            suspend fun query(start: Any) = owner.execute(ToolCall("page", "halo_search_notebook",
                mapOf("query" to "recipe", "origin" to "TRANSLATE", "offset" to start, "limit" to 5, "compact" to true)))
            val all = mutableListOf<String>()
            for (offset in listOf(0, 5, 10)) {
                val page = JSONObject(query(offset).text())
                assertEquals(12, page.getInt("total"))
                assertEquals(offset, page.getInt("offset"))
                val items = page.getJSONArray("items")
                repeat(items.length()) { all += items.getJSONObject(it).getString("id") }
                if (offset == 10) assertFalse(page.has("nextOffset"))
                else assertEquals(offset + 5, page.getInt("nextOffset"))
            }
            assertEquals(visible.size, all.size)
            assertEquals(visible.toSet(), all.toSet())
            for (bad in listOf(-1, 0.1, 12, 165, "0"))
                assertTrue(query(bad) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun roomPreviewSeparatesQuantitiesWithoutLosingWallSearchOrDetails() {
        val text = "Floor area · 20.00 m²\nTotal wall length · 18.00 m\n\nWall 1 · 5 m · Right"
        val item = SavedLibraryItem("room", "FILE", "Hall", "1", text, SavedLibraryOrigin.MEASURE)
        assertEquals("Floor area · 20.00 m² • Total wall length · 18.00 m", item.summary("").getString("preview"))
        assertEquals(text, item.summary("wall 1").getString("preview"))
        assertEquals(text, JSONObject(requireNotNull(item.compactRead(0))).getString("text"))
        assertEquals(text, item.copy(origin = null).summary("").getString("preview"))
    }

    @Test fun shortSearchPreviewKeepsLeadingQuantitiesAndLongPreviewsRemainBounded() {
        fun preview(text: String) = SavedLibraryItem("test", "NOTE", "Room", "1", text)
            .summary("wall").getString("preview")
        val text = "12.00 m² " + "x".repeat(146) + " wall"
        assertEquals(160, text.length)
        assertEquals(text, preview(text))
        val longer = preview("a".repeat(400) + " wall " + "b".repeat(300))
        assertTrue(longer.length <= 160 && longer.contains("wall"))
    }

    @Test fun toolOrigins() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val markers = mapOf("CALCULATOR" to "halo-ask-calc", "TRANSLATE" to "halo-translate",
                "RECORD" to "halo-record", "MEASURE" to "halo-ask-measure", "SCAN" to "halo-scan",
                "MAPS" to "halo-maps-place")
            val expected = markers.mapValues { (origin, marker) ->
                val note = f.notes.createNote("Saved for $origin", title = "Example")
                f.database.workspaceContextDao().provenance(ObjectProvenance(note.id, marker, "1",
                    """{"latitude":56.0001,"metadata":"never expose this"}"""))
                note.id
            }
            val note = f.notes.createNote("halo-ask-calc", title = "Calculator")
            val executor = f.executor()
            for ((origin, id) in expected + ("NOTE" to note.id)) {
                val result = executor.search(origin)
                assertEquals(origin, 1, result.getInt("total"))
                val item = result.getJSONArray("items").getJSONObject(0)
                assertEquals(id, item.getString("id"))
                assertEquals(origin, item.getString("origin"))
                assertEquals("NOTE", item.getString("kind"))
                assertEquals(f.contextOwner().versionFor(id), item.getString("version"))
                assertFalse(result.toString().contains("latitude") || result.toString().contains("never expose"))
            }
            assertEquals(1, executor.search("TRANSLATE", "Saved").getInt("total"))
            assertEquals(0, executor.search("MAPS", "56.0001").getInt("total"))
            assertEquals(0, executor.search("CALCULATOR", "halo-ask-calc").getInt("total"))
            val invalid = listOf("origin" to "CALC", "origin" to "calc%", "compact" to "true", "other" to true)
            for (arg in invalid) {
                assertTrue(executor.execute(ToolCall("request", "halo_search_notebook",
                    mapOf("query" to "", arg))) is ToolExecutionResult.Rejected)
            }
        }
    }

    @Test fun compactKindsAndPolicy() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val sheet = f.text.create("Prices", WorkspaceTextFormat.CSV, "Name,Price\nLiepāja,128")
            val canvas = f.canvases.create("Weekend")
            f.canvases.addTextNode(canvas, 0f, 0f, "Station")
            val studio = StudioProjectRepository(f.database).create("Festival", StudioDocument(layers = listOf(
                StudioLayer(name = "Caption", kind = StudioLayerKind.TEXT, text = "Visible"),
                StudioLayer(name = "Hidden", kind = StudioLayerKind.TEXT, text = "Hidden", visible = false))))
            val storage = ContinuityTestStorage()
            val executor = f.executor(WorkspaceContextStore(f.database, f.notes, storage))
            for ((origin, id) in mapOf("SHEETS" to sheet.id, "CANVAS" to canvas, "STUDIO" to studio.id)) {
                val result = executor.search(origin)
                assertEquals(1, result.getInt("total"))
                val row = result.getJSONArray("items").getJSONObject(0)
                assertEquals(id, row.getString("id"))
                assertEquals(origin, row.getString("origin"))
                assertFalse(row.getString("preview").contains("Hidden"))
            }
            WorkspaceMediaAiPolicy(f.database, storage).setAccess(sheet.id, WorkspaceAiAccess.EXCLUDE_FROM_AI)
            assertEquals(0, executor.search("SHEETS").getInt("total"))
            assertTrue(executor.read(sheet.id, "compact" to true) is ToolExecutionResult.Rejected)
            f.workspace.trash(WorkspaceObjectId(canvas))
            assertEquals(0, executor.search("CANVAS").getInt("total"))
            withContext(RunToolScope(AgentRunId("library-compact"), targetIsLocal = false)) {
                assertTrue(executor.execute(ToolCall("request", "halo_search_notebook",
                    mapOf("query" to "", "compact" to true))) is ToolExecutionResult.Rejected)
            }
        }
    }

    @Test fun compactFileMetadata() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val root = "content://${BuildConfig.APPLICATION_ID}.captures/workspace-owned/"
            suspend fun add(id: String, mime: String, from: String) {
                f.database.notebookDao().insertWorkspaceObject(WorkspaceObjectEntity(id, "FILE", id, 1, 1,
                    "IMPORT", "ACTIVE", true, "READY", "file:$id"))
                f.database.workspaceFileDao().insertFile(WorkspaceFileEntity(id, "content://hidden", id,
                    mime, 100, 1, "/private/file", false, "HALO_OWNED"))
                f.database.workspaceContextDao().provenance(ObjectProvenance(id, from, "1", "{}"))
            }
            add("paper", "application/pdf", root + "scan-staging/paper-42.pdf")
            add("voice", "audio/wav", root + "record-staging/voice-copy-42.wav")
            add("foreign", "audio/wav", "content://other.captures/workspace-owned/record-staging/voice-42.wav")
            val executor = f.executor()
            for ((origin, id) in mapOf("RECORD" to "voice", "SCAN" to "paper")) {
                val result = executor.search(origin)
                assertEquals(1, result.getInt("total"))
                val row = result.getJSONArray("items").getJSONObject(0)
                assertEquals(id, row.getString("id"))
                assertEquals("", row.getString("preview"))
                val read = JSONObject(executor.read(id, "sourceVersion" to row.getString("version"), "compact" to true).text())
                assertFalse(read.has("text") || read.has("nextOffset") || read.toString().contains("content://"))
            }
        }
    }

    @Test fun compactPaging() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val content = "📕\t\"\n".repeat(1500)
            val doc = f.text.create("Reading", WorkspaceTextFormat.TXT, content)
            val executor = f.executor()
            val row = executor.search().getJSONArray("items").getJSONObject(0)
            val version = row.getString("version")
            val reconstructed = StringBuilder()
            do {
                val raw = executor.read(doc.id, "compact" to true, "sourceVersion" to version,
                    "offset" to reconstructed.length).text()
                assertTrue(raw.length <= 3600)
                val page = JSONObject(raw)
                assertEquals(version, page.getString("version"))
                val chunk = page.getString("text")
                assertTrue(chunk.isNotEmpty() && !chunk.last().isHighSurrogate())
                reconstructed.append(chunk)
                if (!page.has("nextOffset")) break
                assertEquals(reconstructed.length, page.getInt("nextOffset"))
            } while (reconstructed.length <= content.length)
            assertEquals(content, reconstructed.toString())
            f.text.replace(doc.id, doc.revision, "Changed")
            assertTrue(executor.read(doc.id, "compact" to true, "sourceVersion" to version) is ToolExecutionResult.Rejected)
            repeat(10) { f.notes.createNote("sample $it", title = "Note $it") }
            val result = executor.search("NOTE")
            assertEquals(10, result.getInt("total"))
            assertEquals(8, result.getJSONArray("items").length())
            assertTrue(result.getBoolean("truncated"))
        }
    }

    @Test fun resolvesSavedSheetTextAndCanvasCardsThroughRealQueries() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val sheet = f.text.create("Expenses", WorkspaceTextFormat.CSV, "Name,Price\nLiepāja,128")
            val board = f.canvases.create("Weekend")
            f.canvases.addTextNode(board, 1f, 2f, "Liepāja station at noon")
            val note = f.notes.createNote("Liepāja receipts", title = "Scan")
            f.notes.saveDraft(note.id, "Uncommitted draft")
            val executor = f.executor()
            val hits = executor.find("LIEPĀJA")
            assertTrue(hits, hits.contains("[${sheet.id}] SHEET") && hits.contains("Liepāja,128"))
            assertTrue(hits, hits.contains("[$board] CANVAS") && hits.contains("station at noon"))
            assertTrue(hits, hits.contains("[${note.id}] NOTE") && hits.contains("Liepāja receipts"))
            assertFalse(executor.find("Uncommitted").contains(note.id))
            val csv = executor.read(sheet.id).text()
            assertTrue(csv, csv.endsWith("Name,Price\nLiepāja,128"))
            assertFalse(csv.contains("halo-file-csv"))
            assertTrue(executor.read(board).text().contains("station at noon"))
            assertTrue(f.database.workspaceContextDao().selectedIds().isEmpty())
        }
    }

    @Test fun recentResultsIncludeActiveToolsWithoutBodiesAndLimitItems() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val trashed = f.notes.createNote("sample", title = "Removed")
            f.workspace.trash(WorkspaceObjectId(trashed.id))
            val archived = f.notes.createNote("sample", title = "Archived")
            f.workspace.archive(WorkspaceObjectId(archived.id))
            val sheet = f.text.create("Budget", WorkspaceTextFormat.CSV, "Item,Quantity\nPencils,23")
            val board = f.canvases.create("Ideas")
            val executor = f.executor()
            val recent = executor.find("")
            assertTrue(recent, recent.contains(sheet.id) && recent.contains(board))
            assertFalse(recent.contains("Pencils") || recent.contains("Removed") || recent.contains("Archived"))
            assertTrue(executor.read(archived.id) is ToolExecutionResult.Rejected)
            repeat(12) { f.notes.createNote("sample $it", title = "Note $it") }
            assertEquals(8, executor.find("").lines().size)
        }
    }

    @Test fun onlySavedVisibleStudioTextIsDiscoverable() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val studio = StudioProjectRepository(f.database)
            fun layer(value: String, shown: Boolean = true) =
                StudioLayer(name = "Caption", kind = StudioLayerKind.TEXT, text = value, visible = shown)
            val project = studio.create("Poster", StudioDocument(layers = listOf(layer("Blue festival"), layer("Hidden plans", false))))
            val draft = studio.apply(project.id, project.revision, StudioCommand.Add(layer("Draft address")))
            val executor = f.executor()
            assertTrue(executor.find("festival").contains("[${project.id}] STUDIO"))
            val before = executor.read(project.id).text()
            assertTrue(before.contains("Blue festival"))
            assertFalse(before.contains("Hidden plans") || before.contains("Draft address"))
            assertFalse(executor.find("Draft address").contains(project.id))
            studio.save(project.id, draft.revision)
            assertTrue(executor.find("Draft address").contains(project.id))
        }
    }

    @Test fun rechecksSourceInsteadOfEchoingStaleOrLinkedIndexSnippets() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val note = f.notes.createNote("Revised content", title = "Current")
            val linked = f.notes.createNote("Original private phrase", title = "Not for AI")
            val board = f.canvases.create("Public board")
            f.canvases.addReference(board, linked.id, 0f, 0f)
            val storage = ContinuityTestStorage()
            WorkspaceMediaAiPolicy(f.database, storage).setAccess(linked.id, WorkspaceAiAccess.EXCLUDE_FROM_AI)
            val engine = object : WorkspaceSearchEngine by AppSearchWorkspaceSearchEngine(f.context, f.database.notebookDao()) {
                override suspend fun search(query: WorkspaceSearchQuery) = WorkspaceSearchResult(query.query,
                    listOf(note.id, linked.id, board).map { id ->
                        WorkspaceSearchHit(WorkspaceObjectId(id), WorkspaceObjectType.NOTE, "Old title", "Original private phrase", 1f)
                    })
            }
            val executor = f.executor(WorkspaceContextStore(f.database, f.notes, storage), engine)
            val hits = executor.find("Original private phrase")
            assertFalse(hits.contains("Old title") || hits.contains("private phrase") || hits.contains(linked.id) || hits.contains(board))
            assertFalse(executor.read(board).text().contains("Not for AI"))
            assertTrue(executor.read(linked.id) is ToolExecutionResult.Rejected)
            assertFalse(executor.find("").contains(linked.id))
        }
    }

    @Test fun laterNoteBatchesRespectSensitiveContentAndSubsequentEdits() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val target = f.notes.createNote("Needle in the first note", title = "Garden")
            repeat(32) { f.notes.createNote("Plain material $it", title = "Paper") }
            val secret = f.notes.createNote("password: super-secret-credential", title = "Needle")
            val tools = f.executor()
            val matches = tools.search("NOTE", "needle")
            assertEquals(1, matches.getInt("total"))
            assertEquals(target.id, matches.getJSONArray("items").getJSONObject(0).getString("id"))
            assertFalse(matches.toString().contains(secret.id))
            assertTrue(f.notes.saveNote(target.id, "Changed"))
            assertEquals(0, tools.search("NOTE", "needle").getInt("total"))
        }
    }

    @Test fun secretContentAndUnavailableAuthorityNeverReachSearchOrRead() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val secret = f.notes.createNote("password: super-secret-credential", title = "Locked")
            val note = f.notes.createNote("Ordinary text", title = "Local")
            val executor = f.executor()
            assertFalse(executor.find("").contains(secret.id))
            assertTrue(executor.read(secret.id) is ToolExecutionResult.Rejected)
            assertTrue(f.executor(allow = { false }).read(note.id) is ToolExecutionResult.Rejected)
            withContext(RunToolScope(AgentRunId("library-cloud"), targetIsLocal = false)) {
                assertTrue(executor.read(note.id) is ToolExecutionResult.Rejected)
            }
        }
    }

    @Test fun continuationRequiresExactVersionAndNeverSplitsEmoji() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val content = "x".repeat(3399) + "📕" + "tail"
            val doc = f.text.create("Reading", WorkspaceTextFormat.TXT, content)
            val owner = f.contextOwner()
            val executor = f.executor(owner)
            val version = requireNotNull(owner.versionFor(doc.id))
            val first = executor.read(doc.id).text()
            assertTrue(first.contains("nextOffset=3399"))
            assertTrue(first.length < 4000)
            assertTrue(executor.read(doc.id, "offset" to 3399) is ToolExecutionResult.Rejected)
            assertTrue(executor.read(doc.id, "offset" to 3400, "sourceVersion" to version) is ToolExecutionResult.Rejected)
            assertTrue(executor.read(doc.id, "offset" to 3399, "sourceVersion" to version).text().endsWith("📕tail"))
            f.text.replace(doc.id, doc.revision, "New content")
            assertTrue(executor.read(doc.id, "offset" to 3399, "sourceVersion" to version) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun selectedPassageCannotExpandThroughAnItemReadOrSearch() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val doc = f.text.create("Materials", WorkspaceTextFormat.TXT, "Public portion outside excerpt")
            val owner = f.contextOwner()
            owner.selectNoteText(doc.id, requireNotNull(owner.versionFor(doc.id)), StudyTextAnchor(doc.block.id, 0, 14))
            val executor = f.executor(owner)
            val output = executor.read(doc.id).text()
            assertTrue(output.contains("Public portion"))
            assertFalse(output.contains("outside excerpt"))
            assertFalse(executor.find("outside excerpt").contains(doc.id))
        }
    }
}
