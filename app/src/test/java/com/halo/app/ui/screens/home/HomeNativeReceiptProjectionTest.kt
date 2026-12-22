package com.halo.app.ui.screens.home

import com.halo.cognition.language.InteractionId
import com.halo.cognition.language.NativePhotoStatus
import com.halo.app.nativeactions.NativeActivityRequests.PhotoResult
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.tools.ToolResultEnvelope
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class HomeNativeReceiptProjectionTest {
    private val now = Instant.ofEpochMilli(1)
    private val runId = AgentRunId("run")
    private val prepared = AgentStep.RunPrepared(AgentStepId("prepared"), runId, now,
        AgentRunKind.NATIVE, RunRecoveryPolicy.USER_RESUME, "conversation")
    private val invocation = AgentStep.ToolInvocationPrepared(AgentStepId("invocation"), runId, now,
        ToolInvocationId("invocation"), "call", "halo_open_app", "{}", "digest", "key", 1, "NEVER_REPLAY")
    private val receipt = AgentStep.ToolOutcomeRecorded(AgentStepId("receipt"), runId, now,
        invocation.invocationId, "call", invocation.toolId, true, "Literal tool detail", ActionTruth.DISPATCHED, null)
    private val run = AgentRun(runId, InteractionId("interaction"), "Literal user request", AgentRunState.COMPLETED,
        createdAt = now, updatedAt = now, steps = listOf(prepared, invocation, receipt))
    private val turn = ConversationTurn("turn", "Literal user request",
        "Action dispatched; completion is unconfirmed.", 1, "conversation",
        mapOf("providerId" to "native", "interactionId" to "interaction", "requestId" to "request", "runId" to "run"))
    private val response = PresentedAssistantResponse("conversation", "turn", "interaction", "request", turn.assistantText,
        ResponsePresentationSource.COMMITTED_CONVERSATION, providerId = "native")

    @Test fun exactCommittedNativeDispatchProjectsHostCopyWithoutChangingStoredTextOrDetails() {
        assertEquals(HomeNativeReceiptCopy.DISPATCHED_UNCONFIRMED, project())
        assertEquals("Action dispatched; completion is unconfirmed.", turn.assistantText)
        assertEquals("Literal tool detail", receipt.output)
        assertEquals(HomeNativeReceiptCopy.DISPATCHED_UNCONFIRMED,
            project(run = run.copy(steps = listOf(prepared, invocation, receipt.copy(actionTruth = ActionTruth.ACKNOWLEDGED)))))
    }

    @Test fun modelSameTextUserCopyAndTransientResponsesStayLiteral() {
        assertNull(project(response = response.copy(providerId = "openrouter")))
        assertNull(project(turn = turn.copy(metadata = turn.metadata + ("providerId" to "openrouter"))))
        assertNull(project(response = response.copy(source = ResponsePresentationSource.SESSION_COMPLETED)))
        assertNull(project(run = run.copy(steps = listOf(prepared.copy(kind = AgentRunKind.INTERACTIVE), invocation, receipt))))
    }

    @Test fun everyCommittedIdentityMustMatchAndMissingJournalNeverGuesses() {
        assertNull(project(response = response.copy(text = "Changed literal source")))
        assertNull(project(response = response.copy(interactionId = "other")))
        assertNull(project(response = response.copy(requestId = "other")))
        assertNull(project(response = response.copy(turnId = "other")))
        assertNull(project(response = response.copy(conversationId = "other")))
        assertNull(project(turn = turn.copy(metadata = turn.metadata - "runId")))
        assertNull(project(run = run.copy(id = AgentRunId("other"))))
        assertNull(project(run = run.copy(interactionId = InteractionId("other"))))
        assertNull(project(run = run.copy(steps = listOf(prepared.copy(conversationId = "other"), invocation, receipt))))
        assertNull(projectHomeNativeReceipt(response, listOf(turn), emptyList()))
        assertNull(project(run = run.copy(steps = listOf(prepared, invocation, receipt, receipt))))
        assertNull(project(run = run.copy(steps = listOf(prepared, invocation, receipt.copy(toolCallId = "other")))))
    }

    @Test fun clockAndPlannerKeepTheirPreciseReceipts() {
        for (tool in listOf("halo_set_alarm", "halo_organizer_create", "halo_source_query")) {
            assertNull(project(run = run.copy(steps = listOf(prepared, invocation.copy(toolId = tool),
                receipt.copy(toolId = tool)))))
        }
    }

    @Test fun photoReferenceComesFromTheExactSingleActionAndItsOwnReceipt() {
        val requestId = "42fda246-7db8-4efb-871f-bf9fed3d7c37"
        val camera = invocation.copy(toolId = "halo_native_destination", argumentsJson = """{"destination":"photo_capture"}""")
        val planId = "native-operation:${runId.value}"
        val plan = AgentStep.PlanCreated(AgentStepId(planId), runId, now, planId, "Native action", listOf(camera.toolId))
        val dispatch = receipt.copy(toolId = camera.toolId, output = ToolResultEnvelope.ensureEnveloped(
            """{"requestId":"$requestId"}""", ActionTruth.DISPATCHED))
        val planned = run.copy(steps = listOf(prepared, plan, camera, dispatch))
        val picker = camera.copy(argumentsJson = """{"destination":"document_picker"}""")
        val selection = planned.copy(steps = listOf(prepared, plan, picker, dispatch))
        val target = HomeImportTarget(requestId, "conversation", "interaction",
            com.halo.cognition.language.NativeDestination.DOCUMENT_PICKER)
        assertEquals(target, projectHomeNativeReceipt(response, listOf(turn), listOf(selection))?.picker)
        assertEquals(target, projectNativeHistory("conversation", listOf(turn), listOf(selection))[turn.id]?.picker)
        assertTrue(projectNativeHistory("other", listOf(turn), listOf(selection)).isEmpty())
        val wrongId = selection.copy(steps = listOf(prepared, plan, picker, dispatch.copy(toolCallId = "other")))
        assertNull(projectHomeNativeReceipt(response, listOf(turn), listOf(wrongId)))
        assertEquals(HomePhotoTarget(requestId, "conversation", "interaction"),
            projectHomeNativeReceipt(response, listOf(turn), listOf(planned))?.photo)
        val wrongPlan = planned.copy(steps = listOf(prepared, plan.copy(steps = listOf("halo_other")), camera, dispatch))
        assertNull(projectHomeNativeReceipt(response, listOf(turn), listOf(wrongPlan)))

        val lookup = invocation.copy(toolId = "halo_native_result", argumentsJson = """{"latestPhoto":true}""")
        val lookedUp = receipt.copy(toolId = lookup.toolId, actionTruth = ActionTruth.CONFIRMED, output = ToolResultEnvelope.ensureEnveloped(
            """{"photoStatus":"SAVED","requestId":"$requestId"}""", ActionTruth.CONFIRMED))
        val lookupRun = run.copy(steps = listOf(prepared, plan.copy(steps = listOf(lookup.toolId)), lookup, lookedUp))
        assertEquals(HomePhotoTarget(requestId, "conversation", null),
            projectHomeNativeReceipt(response, listOf(turn), listOf(lookupRun))?.photo)
        val guessed = lookupRun.copy(steps = listOf(prepared, lookup, lookedUp.copy(output = "A photo was saved")))
        assertNull(projectHomeNativeReceipt(response, listOf(turn), listOf(guessed)))
    }

    @Test fun historyKeepsTheOriginalPhotoAfterAnotherReplyAndAcrossReopen() {
        val requestId = "42fda246-7db8-4efb-871f-bf9fed3d7c37"
        val camera = invocation.copy(toolId = "halo_native_destination", argumentsJson = """{"destination":"photo_capture"}""")
        val dispatch = receipt.copy(toolId = camera.toolId, output = """{"requestId":"$requestId"}""")
        val photoRun = run.copy(steps = listOf(prepared, camera, dispatch))
        val later = turn.copy(id = "later", metadata = turn.metadata + ("interactionId" to "later"))
        val differentChat = turn.copy(id = "other", conversationId = "different")
        val history = projectHomePhotoHistory("conversation", listOf(turn, later, differentChat), listOf(photoRun))
        assertEquals(setOf(turn.id), history.keys)
        val target = requireNotNull(history[turn.id])
        val noMemory = PhotoResult(NativePhotoStatus.UNKNOWN)
        assertEquals(PhotoResult(NativePhotoStatus.SAVED, requestId, "inbox:photo"),
            availableHomePhoto(target, noMemory, "inbox:photo"))
        assertNull(availableHomePhoto(target, noMemory, null).objectId)
        val saved = PhotoResult(NativePhotoStatus.SAVED, requestId, "inbox:photo")
        assertNull(availableHomePhoto(target, saved, null).objectId)
        assertNull(availableHomePhoto(target, saved, "inbox:different").objectId)
        assertNull(availableHomePhoto(target, saved.copy(requestId = "other"), "inbox:photo").objectId)
        assertTrue(projectHomePhotoHistory("different", listOf(differentChat), listOf(photoRun)).isEmpty())
    }

    @Test fun confirmedDetailsAndScreenSettingsWorkflowBranchesKeepOriginalPresentation() {
        for (truth in ActionTruth.entries.filter { it !in setOf(ActionTruth.DISPATCHED, ActionTruth.ACKNOWLEDGED) }) {
            assertNull(project(run = run.copy(steps = listOf(prepared, invocation, receipt.copy(actionTruth = truth)))))
        }
        for (tool in listOf("halo_ui_click", "halo_ui_set_text", "halo_find_on_screen", "halo_open_settings")) {
            assertNull(project(run = run.copy(steps = listOf(prepared, invocation.copy(toolId = tool), receipt.copy(toolId = tool)))))
        }
        assertNull(project(run = run.copy(parentRunId = AgentRunId("parent"))))
        assertNull(project(run = run.copy(steps = run.steps + AgentStep.PlanCreated(AgentStepId("workflow"), runId, now,
            "halo.phone.workflow.v1:workflow", "step=1/2;kind=OPEN_APP"))))
        assertNull(project(run = run.copy(state = AgentRunState.WAITING_FOR_APPROVAL)))
        assertNull(project(run = run.copy(steps = listOf(prepared, invocation, receipt.copy(success = false)))))
    }

    @Test fun replyDetailsUseExactRunAndPreferTheRecordedOutcomeOverLegacyCompletion() {
        val legacy = AgentStep.ToolCompleted(AgentStepId("legacy"), runId, now, "call", invocation.toolId,
            "Untrusted detail", success = true)
        val runWithLegacy = run.copy(steps = run.steps + legacy)
        val other = turn.copy(id = "other", conversationId = "another")
        val stale = turn.copy(id = "stale", metadata = turn.metadata + ("interactionId" to "older"))
        val projected = homeReplyActions(listOf(other, stale, turn), listOf(runWithLegacy), "conversation")
        assertEquals(mapOf(turn.id to listOf(HomeReplyAction(invocation.toolId, HomeReplyActionStatus.UNVERIFIED))), projected)
    }

    private fun project(response: PresentedAssistantResponse = this.response,
        turn: ConversationTurn = this.turn, run: AgentRun = this.run) =
        projectHomeNativeReceipt(response, listOf(turn), listOf(run))?.copy
}
