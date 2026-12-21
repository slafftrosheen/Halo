package com.halo.app.data.agent

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.halo.app.data.AppDatabase
import com.halo.cognition.language.InteractionId
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.blackboard.InteractionOrigin
import com.halo.sdk.runtime.Source
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class AgentRunRepositoryTest {
    @Test fun concurrentHistoryReadersSeeNewStepsAndSameTimeChanges() = kotlinx.coroutines.runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            kotlinx.coroutines.withTimeout(15000) {
                val store = RoomAgentRunRepository(db)
                val now = Instant.ofEpochMilli(1000)
                val run = AgentRun(AgentRunId("parallel"), InteractionId("run"), "synthetic",
                    AgentRunState.EXECUTING, createdAt = now, updatedAt = now)
                store.create(run)
                val readers = List(3) {
                    async(kotlinx.coroutines.Dispatchers.Default) {
                        store.observeRuns().first { it.singleOrNull()?.steps?.size == 1 }.single()
                    }
                }
                val finalState = async(kotlinx.coroutines.Dispatchers.Default) {
                    store.observeRuns().first { it.singleOrNull()?.state == AgentRunState.FAILED }
                }
                assertTrue(store.observeRuns().first().single().steps.isEmpty())
                val failed = AgentStep.ToolFailed(AgentStepId("failure"), run.id, now, "call", "alarm", "denied")
                assertTrue(store.appendStep(failed))
                for (reader in readers) assertEquals(failed, reader.await().steps.single())
                store.update(run.copy(state = AgentRunState.FAILED))
                assertEquals(AgentRunState.FAILED, store.observeRuns().first().single().state)
                assertEquals(failed, finalState.await().single().steps.single())
                assertEquals(store.get(run.id), store.observeRuns().first().single())
            }
        } finally { db.close() }
    }

    @Test fun providerContinuationMetadataSurvivesRoomReopenWithoutBecomingArguments() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "provider-continuation-fixture.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        var db = open()
        try {
            val at = Instant.now(); val id = AgentRunId("signed-fixture")
            val store = RoomAgentRunRepository(db)
            store.create(AgentRun(id, InteractionId("fixture"), "synthetic", AgentRunState.WAITING_FOR_APPROVAL, createdAt = at, updatedAt = at))
            val metadata = mapOf("gemini.thoughtSignature" to "opaque-fixture", "gemini.idAbsent" to "true")
            store.appendStep(AgentStep.PlanCreated(AgentStepId("plan"), id, at, "plan", "Create and check the note", listOf("Create the note", "Read it back")))
            store.appendStep(AgentStep.ProviderTurnCompleted(AgentStepId("response"), id, at, ProviderTurnId("turn"), "",
                listOf(ProviderToolCallRecord("call", "halo_note", "{\"title\":\"QA\"}", metadata)), "tool_calls"))
            db.close(); db = open()
            val run = RoomAgentRunRepository(db).get(id)!!
            assertEquals(listOf("Create the note", "Read it back"), run.steps.filterIsInstance<AgentStep.PlanCreated>().single().steps)
            val call = run.steps.filterIsInstance<AgentStep.ProviderTurnCompleted>().single().toolCalls.single()
            assertEquals(metadata, call.providerMetadata)
            assertFalse(call.argumentsJson.contains("opaque-fixture"))
            val restored = com.halo.runtime.cognition.agent.recovery.AgentContinuationAssembler.fromJournal(run).messages.last()
            assertEquals(metadata, restored.toolCalls.single().providerMetadata)
        } finally { db.close(); context.deleteDatabase(name) }
    }
    @Test fun requiredReadScopeAndReceiptSurviveRoomReopen() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "grounded-read-receipt.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        var db = open()
        try {
            val at = Instant.EPOCH
            val id = AgentRunId("grounded-read")
            val store = RoomAgentRunRepository(db)
            store.create(AgentRun(id, InteractionId("reading"), "Read the requested source", AgentRunState.EXECUTING,
                createdAt = at, updatedAt = at))
            val start = AgentStep.ProviderTurnStarted(AgentStepId("started"), id, at, ProviderTurnId("turn"),
                "fake", "test", "digest", setOf("halo_query"), setOf("TOOLS"), toolUseMode = "REQUIRED",
                requiredToolIds = setOf("halo_query"), scopedReadToolIds = setOf("halo_query", "halo_read_payload"))
            val receipt = AgentStep.ToolOutcomeRecorded(AgentStepId("result"), id, at,
                ToolInvocationId("invoke"), "call", "halo_query", true, "Source result",
                ActionTruth.ACKNOWLEDGED, null, returnedReadData = true)
            assertTrue(store.appendStep(start))
            assertTrue(store.appendStep(receipt))
            db.close()
            db = open()
            val restored = requireNotNull(RoomAgentRunRepository(db).get(id))
            assertEquals(start, restored.steps.filterIsInstance<AgentStep.ProviderTurnStarted>().single())
            val restoredReceipt = restored.steps.filterIsInstance<AgentStep.ToolOutcomeRecorded>().single()
            assertEquals(receipt, restoredReceipt)
            assertTrue(restoredReceipt.recordedToolReceipt()?.confirmsResult == true)
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun modelToolProvenanceSurvivesRoomReopenAndHistoricalMissingStaysUnknown() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "mode47-provenance-fixture.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        var db = open()
        try {
            val at = Instant.now(); val id = AgentRunId("fixture")
            val store = RoomAgentRunRepository(db)
            store.create(AgentRun(id, InteractionId("fixture"), "synthetic", AgentRunState.WAITING_FOR_APPROVAL,
                createdAt = at, updatedAt = at))
            val prepared = AgentStep.ToolInvocationPrepared(AgentStepId("prepared"), id, at,
                ToolInvocationId("invocation"), "call", "halo_fetch_url", "{}", "digest", "key", 1, "SAFE",
                remoteDataCategories = setOf("WORKSPACE", "SCREEN"), remoteDispatchRevision = 71)
            assertTrue(store.appendStep(prepared))
            assertTrue(store.appendStep(prepared.copy(id = AgentStepId("historical"), toolCallId = "old-call",
                idempotencyKey = "old-key", remoteDataCategories = null, remoteDispatchRevision = null)))
            db.close(); db = open()
            val rows = RoomAgentRunRepository(db).get(id)!!.steps.filterIsInstance<AgentStep.ToolInvocationPrepared>()
            assertEquals(setOf("WORKSPACE", "SCREEN"), rows.first { it.toolCallId == "call" }.remoteDataCategories)
            assertEquals(71L, rows.first { it.toolCallId == "call" }.remoteDispatchRevision)
            assertNull(rows.first { it.toolCallId == "old-call" }.remoteDataCategories)
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun `phone workflow parent and child survive Room reopen with no executable payload`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "native-phone-parent.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .allowMainThreadQueries().build()
        var db = open()
        try {
            val now = Instant.now()
            val store = RoomAgentRunRepository(db)
            val parentId = AgentRunId("parent-workflow")
            val childId = AgentRunId("child-step")
            store.create(AgentRun(parentId, InteractionId("request"), "Phone workflow",
                AgentRunState.SUSPENDED, createdAt = now, updatedAt = now))
            store.create(AgentRun(childId, InteractionId("request"), "Native phone script step",
                AgentRunState.EXECUTING, createdAt = now, updatedAt = now))
            assertTrue(store.appendStep(com.halo.runtime.cognition.native.NativeWorkflowJournal
                .parentCheckpoint(parentId, "durable-flow", 3, now)))
            assertTrue(store.appendStep(com.halo.runtime.cognition.native.NativeWorkflowJournal
                .checkpoint(childId, "durable-flow", 1, 3, "OPEN_APP", now)))
            assertTrue(store.appendStep(AgentStep.ToolOutcomeRecorded(
                AgentStepId("child:launch"), childId, now,
                ToolInvocationId("launch-invocation"), "launch-call",
                "halo_open_app", true, "DISPATCHED", ActionTruth.DISPATCHED, null
            )))
            assertTrue(store.appendStep(com.halo.runtime.cognition.native.NativeWorkflowJournal
                .foregroundCheckpoint(parentId, "durable-flow", 1, childId, "com.example.mail",
                    now.toEpochMilli() + 500)))
            db.close()
            db = open()
            val reopened = RoomAgentRunRepository(db)
            val records = listOfNotNull(reopened.get(parentId), reopened.get(childId))
            val projection = com.halo.runtime.cognition.native.NativeWorkflowJournal.progress(records).single()
            assertEquals(parentId, projection.parentRunId)
            assertEquals(AgentRunState.SUSPENDED, projection.parentState)
            assertEquals(3, projection.total)
            assertEquals(1, projection.steps.size)
            assertEquals(1, projection.confirmed)
            assertTrue(projection.steps.single().foregroundVerified)
            assertEquals(ActionTruth.DISPATCHED, records.last().steps
                .filterIsInstance<AgentStep.ToolOutcomeRecorded>().single().actionTruth)
            assertFalse(records.toString().contains("com.example.mail"))
            assertFalse(projection.autoResumeAllowed)
            assertFalse(records.toString().contains("secret entered text"))
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun `redacted phone workflow checkpoint survives database reopen`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "phone-workflow-journal.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .allowMainThreadQueries().build()
        var db = open()
        try {
            val at = Instant.now()
            val id = AgentRunId("script-step-2")
            var store = RoomAgentRunRepository(db)
            store.create(AgentRun(id, InteractionId("spoken-script"), "Native phone script step",
                AgentRunState.EXECUTING, createdAt = at, updatedAt = at))
            val marker = com.halo.runtime.cognition.native.NativeWorkflowJournal.checkpoint(
                id, "test-script-1", 2, 3, "ENTER_TEXT", at)
            assertTrue(store.appendStep(marker))
            db.close()
            db = open()
            store = RoomAgentRunRepository(db)
            val restored = store.get(id)!!
            val recovered = com.halo.runtime.cognition.native.NativeWorkflowJournal.marker(restored)
            assertEquals("test-script-1", recovered?.workflowId)
            assertEquals(2, recovered?.ordinal)
            assertEquals(3, recovered?.total)
            assertEquals("ENTER_TEXT", recovered?.kind)
            assertFalse(restored.steps.toString().contains("private typed message"))
            assertFalse(com.halo.runtime.cognition.native.NativeWorkflowJournal
                .progress(listOf(restored)).single().autoResumeAllowed)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun `legacy wearable endpoint and new accessories decode without schema migration`() {
        val legacy = decodeEndpoint(org.json.JSONObject().put("kind", "WEARABLE").put("deviceId", "managed"))
        assertEquals(com.halo.runtime.cognition.continuity.InteractionEndpoint.ManagedDevice("managed"), legacy)
        val accessory = com.halo.runtime.cognition.continuity.InteractionEndpoint.AudioAccessory("opaque", "USB", com.halo.sdk.runtime.AudioDeviceKind.USB_AUDIO)
        assertEquals(accessory, decodeEndpoint(encodeEndpoint(accessory)))
        val watch = com.halo.runtime.cognition.continuity.InteractionEndpoint.WearOs("nearby", "Watch")
        assertEquals(watch, decodeEndpoint(encodeEndpoint(watch)))
    }
    @Test fun `two endpoint responses resolve exactly once and resume only the winning run`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val store = RoomAgentRunRepository(db); val now = Instant.now(); val id = AgentRunId("input-run")
            val run = AgentRun(id, InteractionId("original"), "q", AgentRunState.WAITING_FOR_CLARIFICATION, createdAt = now, updatedAt = now)
            store.create(run)
            val input = AgentInputRequest.Clarification(AgentInputRequestId("input"), id, now, question = "Continue?", field = "confirmation", expected = ExpectedInput.Confirmation)
            store.appendStep(AgentStep.InputRequested(AgentStepId("request"), id, now, input.id, input))
            val surface = com.halo.runtime.cognition.interaction.DefaultInteractionSurfaceFactory().forInput(input, run)
            val surfaces = com.halo.runtime.cognition.interaction.InMemoryInteractionSurfaceStore(); surfaces.publish(surface)
            var resumed = 0; var moved = 0
            val handler = com.halo.runtime.cognition.interaction.DefaultInteractionResponseHandler(surfaces, store,
                resumeRun = { assertEquals(id, it); resumed++; com.halo.runtime.cognition.interaction.ResumeRequestResult.Requested },
                recordInputEndpoint = { _, _ -> moved++ })
            val response = com.halo.runtime.cognition.interaction.InteractionResponse.Confirmed(surface.id)
            val phone = async { handler.respond(com.halo.runtime.cognition.interaction.InteractionResponseSubmission(response, com.halo.runtime.cognition.continuity.InteractionEndpoint.Phone)) }
            val wearable = async { handler.respond(com.halo.runtime.cognition.interaction.InteractionResponseSubmission(response, com.halo.runtime.cognition.continuity.InteractionEndpoint.WearOs("nearby"))) }
            val results = listOf(phone.await(), wearable.await())
            assertEquals(1, results.count { it == com.halo.runtime.cognition.interaction.InteractionResponseResult.Accepted })
            assertEquals(1, results.count { it == com.halo.runtime.cognition.interaction.InteractionResponseResult.NoLongerPending })
            assertEquals(1, resumed); assertEquals(1, moved)
            assertEquals(1, store.get(id)!!.steps.filterIsInstance<AgentStep.InputResolved>().size)
        } finally { db.close() }
    }

    @Test fun `input and exact source provenance survive reopen independently of output route`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "input-provenance.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        var db = open()
        val now = Instant.now()
        val inputs = listOf(
            com.halo.runtime.cognition.turn.InteractionInputModality.TEXT to null,
            com.halo.runtime.cognition.turn.InteractionInputModality.VOICE to com.halo.sdk.runtime.SpeechInputRoute.Phone,
            com.halo.runtime.cognition.turn.InteractionInputModality.VOICE to com.halo.sdk.runtime.SpeechInputRoute.Device(
                "input-device", 42, "Input headset", com.halo.sdk.runtime.AudioDeviceKind.WEARABLE),
        )
        val references = listOf(
            com.halo.runtime.cognition.context.ContextReference.WorkspaceObject("note-id", "7"),
            com.halo.runtime.cognition.context.ContextReference.WorkspaceObject("legacy-file", null))
        try {
            var store = RoomAgentRunRepository(db)
            inputs.forEachIndexed { index, (modality, route) ->
                val id = AgentRunId("input-$index")
                store.create(AgentRun(id, InteractionId("capture-$index"), "q", AgentRunState.EXECUTING,
                    origin = com.halo.sdk.runtime.ObservationOrigin(com.halo.sdk.host.ObservationSource.AndroidPhoneMic),
                    createdAt = now, updatedAt = now,
                    speechOutputTarget = com.halo.sdk.runtime.SpeechOutputTarget.Device(
                        "different-output", null, "Output headset", com.halo.sdk.runtime.AudioDeviceKind.WEARABLE)))
                store.appendStep(AgentStep.RunPrepared(AgentStepId("prepared-$index"), id, now,
                    AgentRunKind.INTERACTIVE, RunRecoveryPolicy.USER_RESUME, inputModality = modality, inputRoute = route))
                store.appendStep(AgentStep.ContextUsed(AgentStepId("context-$index"), id, now,
                    references.map { it.objectId }, emptyList(), references))
            }
            db.close(); db = open(); store = RoomAgentRunRepository(db)
            inputs.forEachIndexed { index, (modality, route) ->
                val restored = requireNotNull(store.get(AgentRunId("input-$index")))
                val prepared = restored.steps.filterIsInstance<AgentStep.RunPrepared>().single()
                assertEquals(modality, prepared.inputModality)
                assertEquals(route, prepared.inputRoute)
                assertEquals(references, restored.steps.filterIsInstance<AgentStep.ContextUsed>().single().workspaceReferences)
                assertEquals(modality, com.halo.runtime.cognition.continuity.RunContinuityResolver.inputModality(restored))
                assertEquals(route, com.halo.runtime.cognition.continuity.RunContinuityResolver.inputRoute(restored))
                assertEquals("different-output", (restored.speechOutputTarget as com.halo.sdk.runtime.SpeechOutputTarget.Device).deviceId)
            }
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun `continuity journal and original route survive reopen without schema migration`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>(); val name = "continuity-journal.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        var db = open()
        val now = Instant.now(); val id = AgentRunId("bound-run")
        try {
            var store = RoomAgentRunRepository(db)
            store.create(AgentRun(id, InteractionId("capture"), "q", AgentRunState.EXECUTING,
                origin = com.halo.sdk.runtime.ObservationOrigin(com.halo.sdk.host.ObservationSource.HeyCyanGlasses, "exact-device"),
                createdAt = now, updatedAt = now, sourceCaptureId = "capture",
                speechOutputTarget = com.halo.sdk.runtime.SpeechOutputTarget.Device("exact-device", null, "Glasses", com.halo.sdk.runtime.AudioDeviceKind.WEARABLE)))
            store.appendStep(AgentStep.RunPrepared(AgentStepId("prepared"), id, now, AgentRunKind.INTERACTIVE, RunRecoveryPolicy.USER_RESUME,
                "conversation-a", com.halo.sdk.runtime.ResponseDelivery.SPEECH_AND_VISUAL))
            store.appendStep(AgentStep.ContinuityBound(AgentStepId("bound"), id, now, "conversation-b"))
            store.appendStep(AgentStep.InteractionHandoffRecorded(AgentStepId("handoff"), id, now,
                com.halo.runtime.cognition.continuity.InteractionEndpoint.ManagedDevice("exact-device"),
                com.halo.runtime.cognition.continuity.InteractionEndpoint.Phone,
                com.halo.runtime.cognition.continuity.InteractionHandoffReason.USER_REQUESTED))
            db.close(); db = open(); store = RoomAgentRunRepository(db)
            val restored = store.get(id)!!
            assertEquals("conversation-b", com.halo.runtime.cognition.continuity.RunContinuityResolver.conversationId(restored))
            assertEquals("exact-device", (restored.speechOutputTarget as com.halo.sdk.runtime.SpeechOutputTarget.Device).deviceId)
            assertEquals("capture", restored.sourceCaptureId)
            assertEquals(com.halo.runtime.cognition.continuity.InteractionEndpoint.Phone, com.halo.runtime.cognition.continuity.RunContinuityResolver.endpoint(restored))
            assertEquals(com.halo.sdk.runtime.SpeechOutputFallback.ALLOW_PHONE, com.halo.runtime.cognition.continuity.RunContinuityResolver.delivery(restored).fallback)
            assertEquals(AppDatabase.VERSION, db.openHelper.readableDatabase.version)
        } finally { db.close(); context.deleteDatabase(name) }
    }
    @Test fun `legacy prepared step has no invented conversation ownership`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val store = RoomAgentRunRepository(db); val now = Instant.now(); val id = AgentRunId("legacy")
            store.create(AgentRun(id, InteractionId("i"), "q", AgentRunState.SUSPENDED, createdAt = now, updatedAt = now))
            store.appendStep(AgentStep.RunPrepared(AgentStepId("p"), id, now, AgentRunKind.INTERACTIVE, RunRecoveryPolicy.USER_RESUME))
            assertNull(com.halo.runtime.cognition.continuity.RunContinuityResolver.conversationId(store.get(id)!!))
        } finally { db.close() }
    }

    @Test fun `ordered history identity and failure survive database reopen`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "agent-restart.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        val now = Instant.ofEpochMilli(1000)
        val run = AgentRun(AgentRunId("run"), InteractionId("interaction"), "Alarm", AgentRunState.EXECUTING,
            createdAt = now, updatedAt = now, startedAt = now)
        val dispatch = AgentStep.ToolDispatched(AgentStepId("dispatch"), run.id, now, "call", "alarm", "logical-action")
        var db = open()
        try {
            var store = RoomAgentRunRepository(db)
            store.create(run)
            assertTrue(store.appendStep(dispatch))
            assertFalse(store.appendStep(dispatch.copy(id = AgentStepId("duplicate"))))
            store.appendStep(AgentStep.ToolFailed(AgentStepId("failure"), run.id, now, "call", "alarm", "denied"))
            store.update(requireNotNull(store.get(run.id)).copy(state = AgentRunState.FAILED, completedAt = now, failureReason = "denied"))
            db.close()
            db = open()
            store = RoomAgentRunRepository(db)
            val restored = store.observeRuns().first().single()
            assertEquals(run.interactionId, restored.interactionId)
            assertEquals(listOf("dispatch", "failure"), restored.steps.map { it.id.value })
            assertEquals("denied", restored.failureReason)
            assertEquals(AgentRunState.FAILED, restored.state)
            assertFalse(restored.hasUnknownAction)
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun `dogfood005 journal steps survive reopen without interrupting the run`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "agent-dogfood005.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        val now = Instant.ofEpochMilli(2000)
        val run = AgentRun(
            AgentRunId("dogfood-run"), InteractionId("dogfood-interaction"), "Native volume",
            AgentRunState.EXECUTING, createdAt = now, updatedAt = now, startedAt = now,
        )
        var db = open()
        try {
            var store = RoomAgentRunRepository(db)
            store.create(run)
            val authority = DirectUserCommandAuthority(
                interactionId = run.interactionId,
                toolId = "halo_volume",
                argumentsDigest = "digest",
                origin = InteractionOrigin(Source.USER, sourceDeviceId = "phone"),
                issuedAt = now,
            )
            assertTrue(store.appendStep(AgentStep.DirectCommandAuthorityRecorded(
                AgentStepId("authority"), run.id, now, authority,
            )))
            assertTrue(store.appendStep(AgentStep.ExternalConditionRegistered(
                AgentStepId("watch-registered"), run.id, now, "watch", "NetworkAvailable",
                targetId = "network", presentationText = "Internet is back",
            )))
            assertTrue(store.appendStep(AgentStep.ExternalConditionSatisfied(
                AgentStepId("watch-satisfied"), run.id, now, "watch", "NetworkAvailable", "network",
            )))
            assertTrue(store.appendStep(AgentStep.ExternalConditionExpired(
                AgentStepId("watch-expired"), run.id, now, "expired-watch", "ProviderAvailable",
            )))
            assertTrue(store.appendStep(AgentStep.ExternalConditionCancelled(
                AgentStepId("watch-cancelled"), run.id, now, "cancelled-watch", "user",
            )))

            db.close()
            db = open()
            store = RoomAgentRunRepository(db)
            val restored = requireNotNull(store.get(run.id))
            assertEquals(AgentRunState.EXECUTING, restored.state)
            assertEquals(
                listOf(
                    AgentStep.DirectCommandAuthorityRecorded::class,
                    AgentStep.ExternalConditionRegistered::class,
                    AgentStep.ExternalConditionSatisfied::class,
                    AgentStep.ExternalConditionExpired::class,
                    AgentStep.ExternalConditionCancelled::class,
                ),
                restored.steps.map { it::class },
            )
            assertFalse(restored.steps.filterIsInstance<AgentStep.ToolFailed>().any { it.toolId == "legacy" })
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
