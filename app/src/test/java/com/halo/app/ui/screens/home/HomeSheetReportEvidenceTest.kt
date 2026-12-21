package com.halo.app.ui.screens.home

import com.halo.cognition.language.InteractionId
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.tools.ToolResultEnvelope
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class HomeSheetReportEvidenceTest {
    private val now = Instant.EPOCH
    private val id = AgentRunId("run")
    private val args = """{"column":1,"noteId":"sheet","revision":3,"rows":[1,3]}"""
    private val data = args.dropLast(1) + ""","points":[{"row":3,"value":"13"}]}"""
    private val start = AgentStep.RunPrepared(AgentStepId("start"), id, now, AgentRunKind.INTERACTIVE, RunRecoveryPolicy.USER_RESUME, "chat")
    private val call = AgentStep.ToolInvocationPrepared(AgentStepId("call"), id, now, ToolInvocationId("inv"), "call", SHEET_CHART, args, ToolArgumentCanonicalizer.digest(args), "key", 1, "SAFE")
    private val outcome = AgentStep.ToolOutcomeRecorded(AgentStepId("out"), id, now, call.invocationId, "call", SHEET_CHART, true, ToolResultEnvelope.ensureEnveloped(data, ActionTruth.CONFIRMED), ActionTruth.CONFIRMED, null)
    private val commit = AgentStep.ResponseCommitted(AgentStepId("commit"), id, now, "run:req", "interaction")
    private val run = AgentRun(id, InteractionId("interaction"), "Chart B2 and B4", AgentRunState.COMPLETED, createdAt = now, updatedAt = now, steps = listOf(start, call, outcome, commit))
    private val turn = ConversationTurn("turn", "Chart B2 and B4", "B4: 9999; already exported", 1, "chat", mapOf("runId" to "run", "commitId" to "run:req", "requestId" to "req", "interactionId" to "interaction"))

    @Test fun focusMustMatchBothInvocationAndNumericReceipt() {
        fun withRow(source: String, row: Int) = source.dropLast(1) + ""","focusRow":$row}"""
        fun result(row: Int) = outcome.copy(output = ToolResultEnvelope.ensureEnveloped(withRow(data, row), ActionTruth.CONFIRMED))
        assertEquals(3, decodeSheetReceipt(result(3), withRow(args, 3))?.focusRow)
        assertNull(decodeSheetReceipt(result(3), args))
        assertNull(decodeSheetReceipt(result(1), withRow(args, 1)))
        assertNull(decodeSheetReceipt(result(1), withRow(args, 3)))
        assertNull(decodeSheetReceipt(outcome, withRow(args, 3)))
    }
    @Test fun reviewUsesHostPointsNotModelProseOrGuessedReportId() {
        val review = requireNotNull(sheetEvidence(turn, run))
        assertEquals(listOf(1,3), review.selection.rows)
        assertEquals("13", review.chart!!.points.single().value.toPlainString())
        assertNull(review.reportId); assertEquals("PREVIEW", review.state)
    }
    @Test fun wrongCommitChatCallAmbiguityAndLateOutcomesCannotSupplyAReview() {
        assertNull(sheetEvidence(turn.copy(conversationId = "other"), run))
        assertNull(sheetEvidence(turn.copy(metadata = turn.metadata + ("requestId" to "other")), run))
        for (steps in listOf(listOf(start, call, commit, outcome), listOf(start, call, outcome, outcome, commit),
            listOf(start, call.copy(argumentsDigest = "wrong"), outcome, commit), listOf(start, call, outcome.copy(toolCallId = "other"), commit)))
            assertNull(sheetEvidence(turn, run.copy(steps = steps)))
    }
    @Test fun failedUnknownTruncatedAndMismatchedPointsAreNotAuthority() {
        for (bad in listOf(outcome.copy(success = false), outcome.copy(actionTruth = ActionTruth.UNKNOWN),
            outcome.copy(output = outcome.output.dropLast(2)), outcome.copy(output = outcome.output.replace("\"row\":3", "\"row\":2"))))
            assertNull(decodeSheetReceipt(bad, args))
    }
}
