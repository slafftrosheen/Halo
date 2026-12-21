package com.halo.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.halo.app.di.tools.host.SavedChatTools
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class SavedChatToolsTest {
    @Test fun powerHistoryAccessUsesCurrentAuthorityAndRechecksItInsideRoom() = runTest {
        val db = database()
        try {
            val store = RoomConversationStore(db, backgroundScope); store.awaitReady()
            val id = requireNotNull(store.activeConversationId()); store.append("QA question", "QA full answer")
            store.newConversation()
            var permitted = true
            val tools = SavedChatTools(store, { true }, remoteAuthority = { { permitted } })
            val call = ToolCall("read", SavedChatTools.GET, mapOf("conversationId" to id, "lifecycle" to "ACTIVE"))
            withContext(RunToolScope(AgentRunId("power-history"), false)) {
                val read = tools.execute(call) as ToolExecutionResult.Success
                assertTrue(read.output.contains("QA full answer"))
                permitted = false
                assertTrue(tools.execute(call) is ToolExecutionResult.Rejected)
                var checks = 0
                val revokedDuringRead = SavedChatTools(store, { true }, remoteAuthority = { { ++checks <= 2 } })
                assertTrue(revokedDuringRead.execute(call) is ToolExecutionResult.Rejected)
                assertTrue(checks > 2)
                assertTrue(store.isConversationAvailable(id))
            }
        } finally {
            withContext(NonCancellable) {
                try { backgroundScope.coroutineContext.job.cancelAndJoin() } finally { db.close() }
            }
        }
    }
    @Test fun checklistAndQuizUseTheCommittedTurnAndRejectStaleSelections() = runTest {
        val db = database()
        try {
            val store = RoomConversationStore(db, backgroundScope); store.awaitReady()
            val turn = store.append("Help me study", "## Checklist: Pack\n- [ ] Pen\n- [x] Paper\n## Quick check: Two plus two?\n- [ ] Five\n- [x] Four — Two pairs.", mapOf("providerId" to "local"))
            val tools = SavedChatTools(store, { true })
            val defs = tools.definitions().map { requireNotNull(com.halo.app.di.tools.HaloToolDescriptors.assistant(it)) }
            val registry = ToolRegistry(listOf(tools), defs)
            val ops = setOf(SavedChatTools.CARDS, SavedChatTools.SELECT)
            assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("answer-cards", ops))).isEmpty())
            val ids = mapOf("conversationId" to turn.conversationId, "turnId" to turn.id)
            val get = ToolCall("get", SavedChatTools.CARDS, ids)
            withContext(RunToolScope(AgentRunId("cards"))) {
                suspend fun read() = JSONObject((tools.execute(get) as ToolExecutionResult.Success).output).getJSONArray("cards")
                val before = read(); assertEquals(2, before.length())
                for (i in 0..1) {
                    val args = ids + mapOf("card" to i, "cardVersion" to before.getJSONObject(i).getString("cardVersion"), "row" to i) +
                        (if (i == 0) mapOf("checked" to true) else emptyMap())
                    val select = ToolCall("select", SavedChatTools.SELECT, args)
                    assertTrue(tools.execute(select) is ToolExecutionResult.Rejected)
                    assertTrue(tools.execute(select, ToolExecutionContext(directUserAuthority = true)) is ToolExecutionResult.Rejected)
                    val direct = ToolExecutionContext(exactApproval = true)
                    assertEquals(ActionTruth.CONFIRMED, (tools.execute(select, direct) as ToolExecutionResult.Success).actionTruth)
                    assertTrue(tools.execute(select, direct) is ToolExecutionResult.Rejected)
                }
                val after = read()
                assertTrue(after.getJSONObject(0).getJSONArray("rows").getJSONObject(0).getBoolean("checked"))
                assertTrue(after.getJSONObject(1).getJSONArray("rows").getJSONObject(1).getBoolean("correct"))
                assertEquals(turn.assistantText, store.turns.value.single().assistantText)
                store.trashSavedConversation(turn.conversationId)
                assertTrue(tools.execute(get) is ToolExecutionResult.Rejected)
            }
        } finally { withContext(NonCancellable) { backgroundScope.coroutineContext.job.cancelAndJoin(); db.close() } }
    }

    private fun database() = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java).allowMainThreadQueries().build()

    @Test fun renameReadsBackBothTitlesAndRejectsAnOlderEditorOrToolVersion() = runTest {
        val db = database()
        try {
            val store = RoomConversationStore(db, backgroundScope)
            store.awaitReady()
            val id = requireNotNull(store.activeConversationId())
            store.append("Original title", "Original reply")
            val before = store.savedChat(id, "ACTIVE")
            val originalTurn = db.conversationDao().turns(id).single()
            val tools = SavedChatTools(store, { true })
            val call = ToolCall("rename", SavedChatTools.RENAME,
                mapOf("conversationId" to id, "version" to before.version, "title" to "New conversation"))
            val direct = ToolExecutionContext(directUserAuthority = true)

            assertTrue(withContext(RunToolScope(AgentRunId("rename-power"), false)) {
                tools.execute(call, direct)
            } is ToolExecutionResult.Rejected)
            withContext(RunToolScope(AgentRunId("rename-local"))) {
                assertTrue(tools.execute(call) is ToolExecutionResult.Rejected)
                val receipt = tools.execute(call, direct) as ToolExecutionResult.Success
                assertEquals(ActionTruth.CONFIRMED, receipt.actionTruth)
                val output = JSONObject(receipt.output)
                assertEquals("New conversation", output.getString("title"))
                assertEquals(before.version, output.getString("sourceVersion"))
                assertFalse(output.has("turns"))
                val after = store.savedChat(id, "ACTIVE")
                assertNotEquals(before.version, after.version)
                assertEquals(after.version, output.getString("version"))
                assertEquals(after.version, store.renameConversation(id, after.title, expectedVersion = after.version).version)
                assertTrue(tools.execute(call, direct) is ToolExecutionResult.Rejected)
            }
            assertTrue(runCatching {
                store.renameConversation(id, "Stale editor", expectedTitle = before.title)
            }.exceptionOrNull() is SavedChatAdmissionException)
            assertEquals(id, store.activeConversationId())
            assertEquals(originalTurn, db.conversationDao().turns(id).single())
            assertEquals("New conversation", db.notebookDao().getWorkspaceObject(id)?.title)
            assertEquals("New conversation", store.observeSavedChatList().first().single().conversation.title)
            store.append("New message", "New reply")
            assertEquals("New conversation", store.observeSavedChatDetail(id).first()?.conversation?.title)
        } finally {
            withContext(NonCancellable) {
                try { backgroundScope.coroutineContext.job.cancelAndJoin() } finally { db.close() }
            }
        }
    }

    @Test fun savedScreensExcludeTrashAndRevokedWritesRollBackBothRoomAndTheActiveWriter() = runTest {
        val db = database()
        try {
            val store = RoomConversationStore(db, backgroundScope)
            store.awaitReady()
            val id = requireNotNull(store.activeConversationId())
            assertTrue(store.observeSavedChatList().first().isEmpty())
            store.append("First chat", "First answer")
            val before = store.savedChat(id, "ACTIVE")
            val originalDetail = checkNotNull(store.observeSavedChatDetail(id).first())

            var admissions = 0
            assertTrue(runCatching {
                store.renameConversation(id, "Revoked name", expectedVersion = before.version) {
                    check(++admissions < 3)
                }
            }.isFailure)
            assertEquals(before.title, db.notebookDao().getWorkspaceObject(id)?.title)
            assertEquals(originalDetail, store.observeSavedChatDetail(id).first())

            admissions = 0
            assertTrue(runCatching {
                store.trashSavedConversation(id) { check(++admissions < 3) }
            }.isFailure)
            assertEquals(id, store.activeConversationId())
            assertEquals(id, db.conversationDao().active()?.id)
            assertEquals(originalDetail, store.observeSavedChatDetail(id).first())

            assertTrue(store.trashSavedConversation(id))
            val nextId = requireNotNull(store.activeConversationId())
            assertNotEquals(id, nextId)
            store.append("Another chat", "Another answer")
            assertEquals(listOf(nextId), store.observeSavedChatList().first().map { it.conversation.id })
            assertNull(store.observeSavedChatDetail(id).first())
            assertTrue(runCatching { store.renameConversation(id, "Hidden chat") }.exceptionOrNull() is SavedChatAdmissionException)
            assertTrue(store.restoreSavedConversation(id))
            assertEquals(originalDetail.turns, store.observeSavedChatDetail(id).first()?.turns)
            assertEquals(nextId, store.activeConversationId())
        } finally {
            withContext(NonCancellable) {
                try { backgroundScope.coroutineContext.job.cancelAndJoin() } finally { db.close() }
            }
        }
    }

    @Test fun exactVersionDetectsSameTimestampContentChangeAndPreservesRecoverableTurns() = runTest {
        val db = database()
        try {
            val store = RoomConversationStore(db, backgroundScope); store.awaitReady()
            val id = requireNotNull(store.activeConversationId())
            store.append("literal %_ query", "original", mapOf("privateMetadata" to "never-return"))
            val before = store.savedChat(id, "ACTIVE")
            store.newConversation(); val active = store.activeConversationId()
            val original = db.conversationDao().turns(id).single()
            // Bypasses a timestamp-based revision shortcut: the same row/time has new bytes.
            db.conversationDao().insert(original.copy(assistantText = "changed"))
            val changed = store.savedChat(id, "ACTIVE")
            assertNotEquals(before.version, changed.version)
            assertTrue(runCatching { store.trashSavedConversation(id, before.version) }.exceptionOrNull() is SavedChatAdmissionException)
            assertTrue(store.isConversationAvailable(id))
            assertEquals(listOf(id), store.listSavedChats("ACTIVE", "%_", 0, 20).chats.map { it.id })
            assertTrue(store.trashSavedConversation(id, changed.version))
            assertEquals(active, store.activeConversationId())
            assertTrue(store.listSavedChats("ACTIVE", "", 0, 20).chats.none { it.id == id })
            val trashed = store.savedChat(id, "TRASHED")
            assertEquals("changed", trashed.turns.single().assistantText)
            assertNotEquals(changed.version, trashed.version)
            assertTrue(runCatching { store.restoreSavedConversation(id, changed.version) }.exceptionOrNull() is SavedChatAdmissionException)
            assertTrue(store.restoreSavedConversation(id, trashed.version))
            assertEquals(active, store.activeConversationId())
            assertEquals(original.copy(assistantText = "changed"), db.conversationDao().turns(id).single())
        } finally {
            // Eager Room stateIn collectors must stop before their database closes.
            withContext(NonCancellable) {
                try { backgroundScope.coroutineContext.job.cancelAndJoin() }
                finally { db.close() }
            }
        }
    }

    @Test fun activeWriterAndRevokedAdmissionNeverChangeLifecycle() = runTest {
        val db = database()
        try {
            val store = RoomConversationStore(db, backgroundScope); store.awaitReady()
            val id = requireNotNull(store.activeConversationId()); store.append("question", "answer")
            val saved = store.savedChat(id, "ACTIVE")
            assertTrue(runCatching { store.trashSavedConversation(id, saved.version) }.exceptionOrNull() is SavedChatAdmissionException)
            assertEquals(id, store.activeConversationId())
            store.newConversation()
            assertTrue(runCatching { store.trashSavedConversation(id, saved.version) { error("Access revoked") } }.isFailure)
            assertTrue(store.isConversationAvailable(id))
            assertEquals(saved.version, store.savedChat(id, "ACTIVE").version)
        } finally {
            // Eager Room stateIn collectors must stop before their database closes.
            withContext(NonCancellable) {
                try { backgroundScope.coroutineContext.job.cancelAndJoin() }
                finally { db.close() }
            }
        }
    }

    @Test fun boundedTranscriptPagesRequireVersionAndNeverReturnTurnMetadata() = runTest {
        val db = database()
        try {
            val store = RoomConversationStore(db, backgroundScope); store.awaitReady()
            val id = requireNotNull(store.activeConversationId())
            repeat(3) { store.append("question $it", "x".repeat(1400), mapOf("secret" to "PRIVATE_METADATA")) }
            val first = store.savedChat(id, "ACTIVE", limit = 1)
            assertTrue(first.turns.single().truncated); assertEquals(1000, first.turns.single().assistantText.length)
            assertTrue(runCatching { store.savedChat(id, "ACTIVE", offset = 1, limit = 1) }.isFailure)
            val second = store.savedChat(id, "ACTIVE", first.version, offset = 1, limit = 1)
            assertNotEquals(first.turns.single().id, second.turns.single().id)
            val tools = SavedChatTools(store, { true })
            val result = withContext(RunToolScope(AgentRunId("saved-read"))) {
                tools.execute(ToolCall("get", SavedChatTools.GET, mapOf("conversationId" to id, "lifecycle" to "ACTIVE")))
            } as ToolExecutionResult.Success
            assertFalse(result.output.contains("PRIVATE_METADATA"))
            assertFalse(result.output.contains("secret"))
            assertEquals(3, JSONObject(result.output).getJSONArray("turns").length())
        } finally {
            // Eager Room stateIn collectors must stop before their database closes.
            withContext(NonCancellable) {
                try { backgroundScope.coroutineContext.job.cancelAndJoin() }
                finally { db.close() }
            }
        }
    }

    @Test fun typedCommandsDenyRemoteAndMissingAuthorityThenReadBackExactLifecycle() = runTest {
        val db = database()
        try {
            val store = RoomConversationStore(db, backgroundScope); store.awaitReady()
            val id = requireNotNull(store.activeConversationId()); store.append("saved subject", "private body")
            val snapshot = store.savedChat(id, "ACTIVE"); store.newConversation()
            val writer = store.activeConversationId()
            var permitted = true
            var opened: Pair<String, String>? = null
            val tools = SavedChatTools(store, { permitted }, openDetail = { openedId, version -> opened = openedId to version; true })
            val get = ToolCall("get", SavedChatTools.GET, mapOf("conversationId" to id, "lifecycle" to "ACTIVE"))
            assertTrue(tools.execute(get) is ToolExecutionResult.Rejected)
            assertTrue(withContext(RunToolScope(AgentRunId("remote"), false)) { tools.execute(get) } is ToolExecutionResult.Rejected)
            withContext(RunToolScope(AgentRunId("local"))) {
                permitted = false; assertTrue(tools.execute(get) is ToolExecutionResult.Rejected); permitted = true
                val open = tools.execute(ToolCall("open", SavedChatTools.OPEN, mapOf("conversationId" to id, "version" to snapshot.version))) as ToolExecutionResult.Success
                assertEquals(ActionTruth.DISPATCHED, open.actionTruth); assertFalse(JSONObject(open.output).getBoolean("continued"))
                assertEquals(id to snapshot.version, opened); assertEquals(writer, store.activeConversationId())
                val trash = ToolCall("trash", SavedChatTools.TRASH, mapOf("conversationId" to id, "version" to snapshot.version))
                assertTrue(tools.execute(trash) is ToolExecutionResult.Rejected)
                val result = tools.execute(trash, ToolExecutionContext(directUserAuthority = true)) as ToolExecutionResult.Success
                assertEquals(ActionTruth.CONFIRMED, result.actionTruth)
                assertEquals("TRASHED", JSONObject(result.output).getString("lifecycle"))
                assertEquals(writer, store.activeConversationId())
                val stale = tools.execute(trash, ToolExecutionContext(directUserAuthority = true))
                assertTrue(stale is ToolExecutionResult.Rejected)
                assertEquals(1, db.conversationDao().turns(id).size)
            }
        } finally {
            // Eager Room stateIn collectors must stop before their database closes.
            withContext(NonCancellable) {
                try { backgroundScope.coroutineContext.job.cancelAndJoin() }
                finally { db.close() }
            }
        }
    }
}
