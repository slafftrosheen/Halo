package com.halo.app.ui.toolkit

import android.app.Application
import androidx.room.withTransaction
import com.halo.app.data.ObjectProvenance
import com.halo.app.data.WorkspaceContextStore
import com.halo.app.data.toolkit.CalcUnit
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.data.workspace.ContinuityTestStorage
import com.halo.app.data.workspace.WorkspaceFileToolsFixture
import com.halo.app.data.workspace.WorkspaceMediaAiPolicy
import com.halo.app.di.tools.WorkspaceToolExecutor
import com.halo.app.notebook.NotebookUseCases
import com.halo.app.ui.workspace.ToolNoteOrigin
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.runtime.Storage
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CalcLibraryDraftTest {
    @Test fun resultAndTapeTitlesIdentifyTheNewestSelectionButKeepTheBodyOldestFirst() {
        val selected = mutableListOf(CalcHistoryLine("6 * 7", "42"), CalcHistoryLine("3 + 4", "7"))
        val result = calcHistoryDraft(selected.take(1), "History")
        val tape = calcHistoryDraft(selected, "History")
        selected.clear()
        assertEquals(CalcLibraryDraft("6 * 7 = 42", "6 * 7 = 42", 1), result)
        assertEquals(CalcLibraryDraft("History · 6 * 7 = 42", "3 + 4 = 7\n6 * 7 = 42", 2), tape)
        val longInput = "1+".repeat(70) + "1"
        val long = calcHistoryDraft(listOf(CalcHistoryLine(longInput, "71")), "History")
        assertTrue(validCalcTitle(long.title))
        assertTrue(long.title.endsWith("… = 71"))
        assertEquals("$longInput = 71", long.body)
        for (invalid in listOf(" ", "First\nSecond", "x".repeat(CALC_TITLE_LIMIT + 1))) {
            assertFalse(validCalcTitle(invalid))
        }
    }

    @Test fun reviewedConversionPreservesTheExpressionAndExactOperandAndRejectsMismatches() {
        val draft = calcConversionDraft("10 + 2", CalcUnit.M, CalcUnit.CM, "1200", "Length", null, null)
        assertEquals(CalcLibraryDraft("Length · 12 m → 1200 cm", "12 m = 1200 cm\n10 + 2 = 12"), draft)
        val feet = HaloCalcEngine.convert("1", CalcUnit.M, CalcUnit.FT)
        val exact = calcOperand(feet)
        val saved = calcConversionDraft("1", CalcUnit.M, CalcUnit.FT, exact, "Length", null, null)
        assertEquals("1 m = $exact ft", saved?.body)
        assertNull(calcConversionDraft("1", CalcUnit.M, CalcUnit.FT, HaloCalcEngine.display(feet), "Length", null, null))
        assertNull(calcConversionDraft("1", CalcUnit.M, CalcUnit.KG, "1", "Length", null, null))
        assertNull(calcConversionDraft("1/0", CalcUnit.M, CalcUnit.CM, "100", "Length", null, null))
        assertNull(calcConversionDraft("1", CalcUnit.M, CalcUnit.CM, "100", "Length", "1.25", "Manual"))
    }

    @Test fun savedCurrencyUsesOnlyTheRateAndSourceThatProducedTheResult() {
        fun quote(rate: String?, source: String?) =
            calcConversionDraft("10", CalcUnit.EUR, CalcUnit.USD, "12.5", "Currency", rate, source)
        for (label in listOf("Manual rate", "ECB reference · 2025-03-03")) {
            val saved = quote("1.25", label)
            assertEquals("Currency · 10 EUR → 12.5 USD", saved?.title)
            assertEquals("10 EUR = 12.5 USD\n$label · 1 EUR = 1.25 USD", saved?.body)
        }
        assertNull(quote(null, "Manual rate"))
        assertNull(quote("1.25", null))
        assertNull(quote("1.30", "Manual rate"))
    }

    @Test fun renamedNotesAreFoundByCalculatorOriginAndExcludedNotesStayOutOfAiReads() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val storage = ContinuityTestStorage()
            val policy = WorkspaceMediaAiPolicy(f.database, storage)
            val tools = WorkspaceToolExecutor(f.notes, f.workspace, WorkspaceContextStore(f.database, f.notes, storage))
            val draft = checkNotNull(calcConversionDraft("1", CalcUnit.M, CalcUnit.CM, "100", "Length", null, null))
            suspend fun keep(title: String, exclude: Boolean) = f.database.withTransaction {
                draft.keepNote(title, exclude, policy) { body, name ->
                    NotebookUseCases(f.notes).createNote(body, name).also { note ->
                        f.database.workspaceContextDao().provenance(
                            ObjectProvenance(note.id, ToolNoteOrigin.CALC.sourceId(false), note.revision.toString(), "{}"))
                    }
                }
            }
            val visible = keep("  Kitchen shelf  ", false)
            val excluded = keep("Kitchen cabinet", true)
            assertEquals("Kitchen shelf", visible.title)
            assertEquals(draft.body, f.notes.getNote(excluded.id)?.body)
            val result = tools.execute(ToolCall("find", "halo_search_notebook",
                mapOf("query" to "Kitchen", "origin" to "CALCULATOR", "compact" to true)))
            val items = JSONObject((result as ToolExecutionResult.Success).output).getJSONArray("items")
            assertEquals(1, items.length())
            val item = items.getJSONObject(0)
            assertEquals(visible.id, item.getString("id"))
            assertEquals("CALCULATOR", item.getString("origin"))
            assertEquals(visible.revision.toString(), item.getString("version"))
            suspend fun read(id: String, version: String) = tools.execute(ToolCall("read", "halo_get_workspace_object",
                mapOf("objectId" to id, "sourceVersion" to version, "compact" to true)))
            val text = read(visible.id, visible.revision.toString()) as ToolExecutionResult.Success
            assertEquals(draft.body, JSONObject(text.output).getString("text"))
            assertTrue(read(visible.id, "old") is ToolExecutionResult.Rejected)
            assertTrue(read(excluded.id, excluded.revision.toString()) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun exclusionWriteFailureRollsBackTheNote() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val rejecting = object : Storage by ContinuityTestStorage() {
                override fun putString(key: String, value: String?) = Unit
            }
            val policy = WorkspaceMediaAiPolicy(f.database, rejecting)
            val draft = calcHistoryDraft(listOf(CalcHistoryLine("6 * 7", "42")), "History")
            val failure = runCatching {
                f.database.withTransaction {
                    draft.keepNote("Private result", true, policy) { body, name ->
                        f.notes.createNote(body, title = name)
                    }
                }
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertTrue(f.database.notebookDao().recentNoteObjects(10).isEmpty())
        }
    }
}
