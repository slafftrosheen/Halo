package com.halo.app.ui.toolkit

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.data.AppDatabase
import com.halo.app.data.WorkspaceContextStore
import com.halo.app.data.notebook.RoomNotebookRepository
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.RoomWall
import com.halo.app.data.workspace.RoomWorkspaceFileRepository
import com.halo.app.data.workspace.RoomWorkspaceRepository
import com.halo.app.di.tools.WorkspaceToolExecutor
import com.halo.app.storage.haloStorageLayout
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.runtime.Storage
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Real FileProvider and Room owners, isolated from the active account and its database. */
@RunWith(AndroidJUnit4::class)
class MeasureRecallDeviceTest {
    @Test fun batchedNotebookSearchMatchesIndividuallyReopenedResults() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val notes = RoomNotebookRepository(db.notebookDao())
            repeat(72) {
                notes.createNote(if (it % 18 == 0) "Sample needle $it" else "Ordinary plain $it", title = "Page $it")
            }
            val owner = WorkspaceContextStore(db, notes, Defaults)
            val tools = WorkspaceToolExecutor(notes, RoomWorkspaceRepository(db.notebookDao()), owner)
            val origin = com.halo.app.data.search.SavedLibraryOrigin.NOTE
            assertEquals(24, owner.plainNoteCandidates(owner.savedLibraryIds(origin).take(24), true).size)
            suspend fun serial() = owner.savedLibraryIds(origin).mapNotNull { owner.savedLibraryItem(it, true) }
                .filter { it.matches("needle") }.map {
                    val row = requireNotNull(owner.savedLibraryItem(it.id, true))
                    row.id to row.version
                }
            suspend fun batched(): List<Pair<String, String>> {
                val result = tools.execute(ToolCall("find", "halo_search_notebook",
                    mapOf("origin" to "NOTE", "query" to "needle", "limit" to 5, "compact" to true)))
                    as ToolExecutionResult.Success
                val rows = JSONObject(result.output).getJSONArray("items")
                return List(rows.length()) {
                    val row = rows.getJSONObject(it)
                    row.getString("id") to row.getString("version")
                }
            }
            val expected = serial()
            assertEquals(4, expected.size)
            assertEquals(expected, batched())
            val one = mutableListOf<Long>()
            val many = mutableListOf<Long>()
            repeat(3) {
                val start = System.nanoTime()
                assertEquals(expected, serial())
                val middle = System.nanoTime()
                assertEquals(expected, batched())
                one.add((middle - start) / 1_000_000)
                many.add((System.nanoTime() - middle) / 1_000_000)
            }
            android.util.Log.i("HALO_SEARCH_TEST", "rows=72 hits=4 serialMs=${one.sorted()[1]} batchedMs=${many.sorted()[1]}")
        } finally { db.close() }
    }

    private object Defaults : Storage {
        override fun getString(key: String, defaultValue: String?) = defaultValue
        override fun getInt(key: String, defaultValue: Int) = defaultValue
        override fun getBoolean(key: String, defaultValue: Boolean) = defaultValue
        override fun putString(key: String, value: String?) { error("Unexpected write") }
        override fun putInt(key: String, value: Int) { error("Unexpected write") }
        override fun putBoolean(key: String, value: Boolean) { error("Unexpected write") }
        override fun remove(key: String) { error("Unexpected write") }
        override fun clear() { error("Unexpected write") }
    }

    @Test fun keptRoomReadingSurvivesReopeningWithoutAskOrImageAccess() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "measure-fixture-${UUID.randomUUID()}"
        val root = haloStorageLayout(context).managedWorkspaceFiles
        val folder = File(root, id)
        check(!folder.exists())
        val name = "Kitchen.jpg"
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, "$id.db").build()
        var db = open()
        try {
            val files = RoomWorkspaceFileRepository(context, db, root, newId = { id })
            val walls = listOf(4.0, 3.0, 4.0, 3.0).map { RoomWall(it, false) }
            val outline = HaloMeasurement.roomPoints(walls)
            val text = measurementAskText("Floor area · 12.00 m²\nTotal wall length · 14.00 m",
                walls.mapIndexed { i, wall -> "Wall ${i + 1} · ${wall.metres} m · Right" }.joinToString("\n"))
            val review = MeasureReview("Room", "Room outline", text, null, emptyList(), outline) {}
            val preview = measurementReceipt(review.instrument, review.summary, null, review.points, review.outline)
            val saved = try { keepMeasurement(files, name, preview, review) } finally { preview.recycle() }
            assertEquals(id, saved.objectId.value)
            assertEquals("${context.packageName}.captures", saved.uri.authority)
            assertTrue(File(folder, name).length() > 0)
            db.close()
            db = open()
            val notes = RoomNotebookRepository(db.notebookDao())
            val owner = WorkspaceContextStore(db, notes, Defaults)
            val tools = WorkspaceToolExecutor(notes, RoomWorkspaceRepository(db.notebookDao()), owner)
            assertTrue(db.notebookDao().recentNoteObjects(10).isEmpty())
            assertTrue(db.workspaceContextDao().selectedIds().isEmpty())
            val search = tools.execute(ToolCall("find", "halo_search_notebook",
                mapOf("origin" to "MEASURE", "query" to "", "compact" to true))) as ToolExecutionResult.Success
            val items = JSONObject(search.output).getJSONArray("items")
            assertEquals(1, items.length())
            val row = items.getJSONObject(0)
            assertEquals(id, row.getString("id"))
            assertEquals(saved.sha256, row.getString("version"))
            assertTrue(row.getString("preview").contains("12.00 m²"))
            val read = tools.execute(ToolCall("read", "halo_get_workspace_object",
                mapOf("objectId" to row.getString("id"), "sourceVersion" to row.getString("version"),
                    "compact" to true))) as ToolExecutionResult.Success
            assertEquals(text, JSONObject(read.output).getString("text"))
            assertFalse(read.output.contains("content://"))
        } finally {
            db.close()
            context.deleteDatabase("$id.db")
            File(folder, name).delete()
            folder.delete()
        }
    }
}
