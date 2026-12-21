package com.halo.app.ui.workspace

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.*
import com.halo.app.ui.saveToolPreview
import com.halo.app.ui.theme.HostlessHaloTheme
import java.util.Locale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class FileWorkspaceFlowTest {
    @get:Rule val compose = createComposeRule()

    private fun item(id: String, title: String, type: WorkspaceObjectType = WorkspaceObjectType.NOTE,
        modified: Long = 1780000000000L) = WorkspaceObject(WorkspaceObjectId(id), type, title, modified, modified,
        WorkspaceObjectSource.USER_CREATED, WorkspaceObjectLifecycle.ACTIVE, false, "private-ref-$id")

    private fun file(id: String, name: String, mime: String) = WorkspaceFile(WorkspaceObjectId(id),
        Uri.parse("content://private/$id"), name, mime, 42L, FilePermissionMode.OWNED_COPY,
        ContentOwnership.HALO_OWNED, WorkspaceFileAvailability.OWNED_LOCAL, "v1")

    @Test fun searchesAllActiveDocumentsButNeverIndexesUrisOrUnrelatedMetadata() {
        val objects = List(110) { item("n$it", if (it == 105) "Rīgas budžets" else "Memo $it") } +
            item("trash", "Rīgas budžets").copy(lifecycle = WorkspaceObjectLifecycle.TRASHED) +
            item("canvas", "Rīgas budžets", WorkspaceObjectType.CANVAS) +
            item("doc", "June", WorkspaceObjectType.FILE)
        val index = fileWorkspaceIndex(objects, listOf(file("doc", "invoice.pdf", "application/pdf"),
            file("orphan", "Rīgas budžets.pdf", "application/pdf")))
        fun matches(query: String) = fileWorkspaceMatches(index, query, FileWorkspaceFilter.ALL, false, Locale.ENGLISH)
        assertEquals(111, index.size)
        assertEquals("n105", matches("budzets RIGAS").single().id)
        assertEquals("doc", matches("invoice June").single().id)
        assertTrue(matches("private").isEmpty())
    }

    @Test fun spreadsheetsKeepTheirOriginAndAreDiscoverableBeyondTheFirstPage() {
        val objects = List(160) { item("n$it", "Note $it") } +
            item("doc", "Budget") + item("raw", "Imported", WorkspaceObjectType.FILE) +
            item("hidden", "Hidden").copy(lifecycle = WorkspaceObjectLifecycle.ARCHIVED)
        val index = fileWorkspaceIndex(objects, listOf(file("raw", "data.csv", "text/plain")),
            setOf("doc", "hidden", "missing"))
        fun rows(filter: FileWorkspaceFilter) = fileWorkspaceMatches(index, "csv", filter, false, Locale.ENGLISH)
        assertEquals(setOf("doc", "raw"), rows(FileWorkspaceFilter.TABLES).map { it.id }.toSet())
        assertEquals("doc", rows(FileWorkspaceFilter.NOTES).single().id)
        assertEquals("raw", rows(FileWorkspaceFilter.FILES).single().id)
    }

    @Test fun filtersRespectFileTypeAndSortByRecentOrLocalizedName() {
        val index = fileWorkspaceIndex(listOf(item("a", "Alpha"), item("z", "Zoo", WorkspaceObjectType.FILE, 5),
            item("i", "Island", WorkspaceObjectType.FILE, 1)), listOf(file("i", "view.png", "image/png"),
            file("z", "map.pdf", "application/pdf").copy(availability = WorkspaceFileAvailability.NEEDS_RELINK)))
        fun rows(filter: FileWorkspaceFilter, byName: Boolean = false) =
            fileWorkspaceMatches(index, "", filter, byName, Locale.ENGLISH)
        assertEquals(listOf("z", "i"), rows(FileWorkspaceFilter.FILES).map { it.id })
        assertEquals(listOf("a", "i", "z"), rows(FileWorkspaceFilter.ALL, true).map { it.id })
        assertTrue(rows(FileWorkspaceFilter.PDF).single().unavailable)
        assertEquals("i", rows(FileWorkspaceFilter.IMAGES).single().id)
        assertEquals("a", rows(FileWorkspaceFilter.NOTES).single().id)
    }

    @Test fun imageReviewPreservesSnapshotOrderAndSelectionAcrossSearches() {
        val photos = listOf(file("a", "Rīga night.jpg", "image/jpeg"), file("b", "Rīga bay.jpg", "image/jpeg"),
            file("c", "Shore.jpg", "image/jpeg"))
        val selected = setOf("c", "a")
        assertEquals(listOf(photos[1]), fileWorkspaceImageChoices(photos, "Bay riga", selected, false))
        assertEquals(listOf(photos[0], photos[2]), fileWorkspaceImageChoices(photos, "Bay riga", selected, true))
        assertEquals(photos, fileWorkspaceImageChoices(photos, "", selected, false))
    }

    @Test fun nextStepRequiresMatchingSourceAndDefersUnavailableFilesToTheirOwner() {
        val source = WorkspaceFileToolsObject("x", "Doc", "v1", WorkspaceFileToolsKind.FILE, "application/pdf")
        val pdf = file("x", "Doc.pdf", "application/pdf")
        val state = WorkspaceFileToolsState(selected = source, file = pdf)
        assertEquals(FileWorkspaceStep.PDF, fileWorkspaceStep(state))
        assertEquals(FileWorkspaceStep.OPEN, fileWorkspaceStep(state.copy(selected = source.copy(version = "v2"))))
        assertEquals(FileWorkspaceStep.OPEN,
            fileWorkspaceStep(state.copy(file = pdf.copy(availability = WorkspaceFileAvailability.NEEDS_RELINK))))
        assertNull(fileWorkspaceStep(state.copy(file = file("other", "Doc.pdf", "application/pdf"))))
        assertNull(fileWorkspaceStep(state.copy(selected = null)))
        assertEquals(FileWorkspaceStep.COPY, fileWorkspaceStep(state.copy(selected = source.copy(mimeType = "text/plain"),
            file = file("x", "Memo.txt", "text/plain"))))
        assertEquals(FileWorkspaceStep.IMAGE, fileWorkspaceStep(state.copy(selected = source.copy(mimeType = "image/png"),
            file = file("x", "Shot.png", "image/png"))))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun searchResetAndDocumentDetailsAreIndependentOfOpeningTheEditor() {
        val index = fileWorkspaceIndex(listOf(item("a", "Field notes"), item("b", "Station map", WorkspaceObjectType.FILE),
            item("c", "Harbour at dusk", WorkspaceObjectType.FILE), item("d", "Weekend itinerary")),
            listOf(file("b", "map.pdf", "application/pdf"), file("c", "harbour.jpg", "image/jpeg")))
        val opens = mutableListOf<String>()
        compose.setContent {
            var query by remember { mutableStateOf("") }
            var filter by remember { mutableStateOf(FileWorkspaceFilter.ALL) }
            var byName by remember { mutableStateOf(false) }
            val rows = fileWorkspaceMatches(index, query, filter, byName, Locale.ENGLISH)
            HostlessHaloTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        FileWorkspaceStart(true, {}, {}, {})
                        FileWorkspaceControls(query, filter, byName, rows.size, { query = it }, { filter = it },
                            { byName = it }, rows.isEmpty())
                        rows.forEach { row ->
                            FileWorkspaceEntry(row, true, { opens += row.id }, { opens += "details-" + row.id })
                        }
                    }
                }
            }
        }
        compose.saveToolPreview("files")
        compose.onNodeWithText("All types").performClick()
        compose.onNodeWithText("Images").performClick()
        compose.onNodeWithText("Field notes").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("zzzzz")
        compose.onNodeWithText("No matching items").assertExists()
        compose.onNodeWithText("Clear search and filters").performScrollTo().performClick()
        assertTrue(opens.isEmpty())
        compose.onNodeWithContentDescription("Actions for Field notes").performScrollTo().performClick()
        compose.onNodeWithText("Field notes").performScrollTo().performClick()
        assertEquals(listOf("details-a", "a"), opens)
    }

    @Test fun busyStateBlocksCreationImportAndImageToolsAtLargeFontSizes() {
        var busy by mutableStateOf(true)
        val calls = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                FileWorkspaceStart(!busy, { calls += "new" }, { calls += "import" }, { calls += "tools" })
            }
        }
        val actions = listOf("New document", "Import file", "Image tools")
        actions.forEach { compose.onNodeWithText(it).assertIsNotEnabled() }
        compose.runOnIdle { busy = false }
        actions.forEach { compose.onNodeWithText(it).assertIsDisplayed().assertIsEnabled().performClick() }
        assertEquals(listOf("new", "import", "tools"), calls)
    }
}
