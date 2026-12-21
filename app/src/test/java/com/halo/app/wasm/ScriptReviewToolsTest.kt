package com.halo.app.wasm

import androidx.test.core.app.ApplicationProvider
import com.halo.app.di.tools.HaloToolDescriptors
import com.halo.cognition.language.ConversationSemantics
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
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
class ScriptReviewToolsTest {
    private val turn = ConversationTurn("turn", "question", "Before\r\n```js\r\n  private_value  \r\n```\r\nAfter", 1, "chat", mapOf("commitId" to "commit", "providerId" to "provider"))

    @Test fun onlyOneExplicitCompleteFenceAndExactCommittedBytes() {
        val script = requireNotNull(TurnScript.from(turn))
        assertEquals("  private_value  \r\n", script.source)
        assertNotEquals(script.version, TurnScript.from(turn.copy(id = "other"))?.version)
        assertNotEquals(script.version, TurnScript.from(turn.copy(assistantText = turn.assistantText + "!"))?.version)
        for (invalid in listOf(turn.assistantText + "\n```", "```js\nunfinished", "```shell\nx\n```", "    ```js\nx\n```"))
            assertNull(TurnScript.from(turn.copy(assistantText = invalid)))
        assertNull(TurnScript.from(turn.copy(metadata = emptyMap())))
    }

    @Test fun compilerFencesAreExplicitAndNeverUseTheBundledJsInterpreter() {
        for ((label, ext) in mapOf("C" to "c", "cpp" to "cpp", "c++" to "cpp", "rust" to "rs", "rs" to "rs", "Go" to "go", "golang" to "go")) {
            val program = requireNotNull(TurnScript.from(turn.copy(assistantText = turn.assistantText.replace("```js", "```$label"))))
            assertEquals(ext, program.language.extension)
            assertFalse(program.language.bundled)
            assertEquals("  private_value  \r\n", program.source)
        }
        assertNull(CommandLanguage.fromFence("c --flags"))
        assertNull(CommandLanguage.fromFence("cargo"))
    }

    @Test fun exportWritesTheAppliedUtf8RevisionNotTheTurnOrInput() = runTest {
        com.halo.app.data.workspace.WorkspaceFileToolsFixture().use { f ->
            var allowed = true
            val owner = ScriptReviewOwner(f.context, { _, _ -> turn }, { true }, { { allowed } },
                exportSource = { review, guard -> f.files.saveScriptSource(review, guard) {} })
            val source = owner.source("chat", "turn")
            val review = owner.open(source, source.version)
            val edited = owner.edit(review, "// café\r\n1 + 2\r\n")
            val file = owner.export(edited)
            assertEquals("script.js", file.displayName)
            assertArrayEquals(edited.text.encodeToByteArray(), f.bytes(file))
            val origin = requireNotNull(f.database.workspaceContextDao().provenanceFor(file.objectId.value))
            assertEquals(source.turn, origin.sourceId); assertEquals(source.version, origin.revision)
            assertEquals(edited.editVersion, JSONObject(origin.metadata).getString("editVersion"))
            allowed = false
            assertTrue(runCatching { owner.export(edited) }.isFailure)
        }
    }

    @Test fun metadataOnlyOperationsNeedTheInteractiveRequestAndExactLease() = runTest {
        var permitted = true
        var request = "write a script"
        val owner = ScriptReviewOwner(ApplicationProvider.getApplicationContext(), { chat, id -> require(chat == turn.conversationId && id == turn.id); turn }, { true }, { { permitted } })
        val tools = ScriptReviewTools(owner, { _, _ -> ConversationSemantics.requestedScriptOperation(request) }) { null }
        val descriptors = tools.definitions().map { requireNotNull(HaloToolDescriptors.assistant(it)) }
        assertEquals(ScriptReviewTools.names, descriptors.map { it.name }.toSet())
        assertTrue(descriptors.all { it.security.replaySafety == ReplaySafety.NEVER_REPLAY && it.security.confirmation == ConfirmationPolicy.ALWAYS })
        assertTrue(ToolRegistry(listOf(tools), descriptors).operabilityReport(listOf(ToolFeatureOperability("script-review", ScriptReviewTools.names))).isEmpty())
        val ctx = ToolExecutionContext(conversationId = "chat", exactApproval = true)
        val ids = mapOf("conversationId" to "chat", "turnId" to "turn")
        val status = ToolCall("1", ScriptReviewTools.STATUS, ids)
        withContext(RunToolScope(AgentRunId("run"))) {
            assertTrue(tools.execute(status, ctx) is ToolExecutionResult.Rejected)
            request = "review this script"
            assertTrue(tools.execute(status, ctx.copy(exactApproval = false)) is ToolExecutionResult.Rejected)
            assertTrue(tools.execute(status, ctx.copy(conversationId = "other")) is ToolExecutionResult.Rejected)
            val read = JSONObject((tools.execute(status, ctx) as ToolExecutionResult.Success).output)
            assertEquals("NO_REVIEW", read.getString("state")); assertFalse(read.toString().contains("private_value"))
            val exact = ids + ("sourceVersion" to read.getString("sourceVersion"))
            val open = ToolCall("2", ScriptReviewTools.REVIEW, exact)
            assertTrue(tools.execute(open.copy(arguments = exact + ("stdin" to "unexpected")), ctx) is ToolExecutionResult.Rejected)
            val opened = JSONObject((tools.execute(open, ctx) as ToolExecutionResult.Success).output)
            assertEquals("AWAITING_LOCAL_CONSENT", opened.getString("state")); assertFalse(opened.has("output"))
            val reviewed = exact + mapOf("reviewId" to opened.getString("reviewId"), "editVersion" to opened.getString("editVersion"))
            request = "edit this script source"
            val edit = ToolCall("edit", ScriptReviewTools.EDIT, reviewed + ("text" to "1 + 2\n"))
            val edited = JSONObject((tools.execute(edit, ctx) as ToolExecutionResult.Success).output)
            assertNotEquals(reviewed["editVersion"], edited.getString("editVersion"))
            assertEquals("1 + 2\n", owner.state.value!!.text)
            assertEquals("  private_value  \r\n", owner.state.value!!.script.source)
            request = "copy this script source"
            assertTrue(tools.execute(ToolCall("stale", ScriptReviewTools.COPY, reviewed), ctx) is ToolExecutionResult.Rejected)
            assertTrue(tools.execute(ToolCall("copy", ScriptReviewTools.COPY, reviewed + ("editVersion" to edited.getString("editVersion"))), ctx) is ToolExecutionResult.Success)
            val cancel = ToolCall("3", ScriptReviewTools.CANCEL, exact + ("reviewId" to opened.getString("reviewId")))
            assertTrue(tools.execute(cancel, ctx) is ToolExecutionResult.Rejected)
            request = "cancel the script review"
            assertTrue(tools.execute(cancel, ctx) is ToolExecutionResult.Success); assertNull(owner.state.value)
            assertTrue(tools.execute(cancel, ctx) is ToolExecutionResult.Rejected)
            permitted = false
            assertTrue(tools.execute(status, ctx) is ToolExecutionResult.Rejected)
        }
    }
}
