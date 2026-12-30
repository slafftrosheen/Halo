package com.halo.app.data.workspace

import com.halo.app.di.tools.*
import com.halo.app.di.tools.host.HaloRecordControls
import com.halo.app.ui.toolkit.HaloRecordWindow
import com.halo.app.ui.toolkit.HaloRecordWindows
import com.halo.runtime.cognition.agent.AgentRunId
import kotlinx.coroutines.withContext
import com.halo.app.data.study.StudyRepository
import com.halo.app.study.*
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class WorkspaceOperabilityTest {
    @Test fun recordTrimProposalUsesOneLocalLeaseAndNeverPlaysOrWrites() = runBlocking {
        var access = true
        val owner = HaloRecordControls { access }
        val definitions = owner.definitions().map { requireNotNull(HaloToolDescriptors.assistant(it)) }
        val registry = ToolRegistry(listOf(owner), definitions)
        assertTrue(registry.operabilityReport(
            listOf(ToolFeatureOperability("record-edit", HaloRecordControls.NAMES))).isEmpty())
        val policy = requireNotNull(registry.descriptor(HaloRecordControls.REVIEW)).security
        assertEquals(ReplaySafety.NEVER_REPLAY, policy.replaySafety)
        val windows = mutableListOf<HaloRecordWindow>()
        val release = HaloRecordWindows.bind(4000, HaloRecordWindow(0, 4000), { access }) { windows += it }
        try {
            val query = ToolCall("window", HaloRecordControls.WINDOW, emptyMap())
            withContext(RunToolScope(AgentRunId("remote"), targetIsLocal = false)) {
                assertTrue(owner.execute(query) is ToolExecutionResult.Rejected)
            }
            withContext(RunToolScope(AgentRunId("local"))) {
                val result = JSONObject((owner.execute(query) as ToolExecutionResult.Success).output)
                assertEquals(setOf("reviewToken", "sourceVersion", "durationMs", "startMs", "endMs", "reviewRequested"),
                    result.keys().asSequence().toSet())
                fun propose(end: Int = 2550) = ToolCall("preview", HaloRecordControls.REVIEW, mapOf(
                    "startMs" to 1250, "endMs" to end, "sourceVersion" to result.getLong("sourceVersion"),
                    "reviewToken" to result.getString("reviewToken")))
                assertTrue(owner.execute(propose(4001)) is ToolExecutionResult.Rejected)
                assertTrue(owner.execute(propose(1260)) is ToolExecutionResult.Rejected)
                access = false
                assertTrue(owner.execute(propose()) is ToolExecutionResult.Rejected)
                access = true
                assertTrue(owner.execute(propose()) is ToolExecutionResult.Success)
                assertTrue(owner.execute(propose()) is ToolExecutionResult.Rejected)
                assertEquals(listOf(HaloRecordWindow(1250, 2550)), windows)
            }
        } finally { release() }
    }

    @Test fun assistantCanLinkOnlyAnObservedSketchOnTheExactBoard() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val context = f.contextOwner()
            val drawings = com.halo.app.data.notebook.NotebookDrawingLinks(f.database, f.documents, f.canvases)
            val notes = WorkspaceNoteActions(f.database, f.documents, com.halo.app.notebook.NotebookUseCases(f.notes), context,
                drawings = drawings)
            val note = f.notes.createNote("Meeting notes").id
            val board = f.canvases.create("Meeting drawing")
            val ink = "sketch:v1|10,20;20,30"
            val sketch = f.canvases.addSketchNode(board, 10f, 10f, ink)
            val text = f.canvases.addTextNode(board, 30f, 30f, "Text card")
            suspend fun call(name: String, args: Map<String, Any>) = notes.execute(ToolCall("drawing-test", name, args))
            fun json(result: ToolExecutionResult) = JSONObject((result as ToolExecutionResult.Success).output)
            val version = json(call("halo_note_get", mapOf("noteId" to note))).getString("version")
            val sourceVersion = requireNotNull(context.versionFor(board))
            val args = mapOf("noteId" to note, "version" to version, "targetId" to board, "targetVersion" to sourceVersion)
            val definition = notes.definitions().single { it.name == "halo_note_insert_reference" }
            assertTrue((definition.parameters["properties"] as Map<*, *>).containsKey("canvasNodeId"))
            assertTrue(call(definition.name, args + ("canvasNodeId" to text)) is ToolExecutionResult.Rejected)
            val inserted = json(call(definition.name, args + ("canvasNodeId" to sketch)))
            val block = inserted.getJSONArray("blockIds").getString(0)
            val observed = json(call("halo_note_read_block", mapOf("noteId" to note,
                "version" to inserted.getString("version"), "blockId" to block))).getJSONObject("block")
            assertEquals(board, observed.getString("targetId"))
            assertEquals(sketch, observed.getString("canvasNodeId"))
            assertEquals(sourceVersion, context.versionFor(board))
            assertEquals(listOf(ink), drawings.observe(board, sketch).first())
        }
    }

    @Test fun canvasEditingDescriptorsKeepDestructiveApprovalAndExactContractsWithoutRestrictingOrdinaryAllowedEdits() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val actions = WorkspaceCanvasActions(f.database, f.canvases)
            val destructive = setOf("halo_canvas_delete", "halo_canvas_ungroup", "halo_canvas_disconnect")
            val names = destructive + setOf("halo_canvas_rename", "halo_canvas_add_group", "halo_canvas_tag",
                "halo_canvas_duplicate", "halo_canvas_arrange", "halo_canvas_group_lock", "halo_canvas_add_comment", "halo_canvas_update_comment")
            for (name in names) {
                val descriptor = requireNotNull(HaloToolDescriptors.workspace(actions.definitions().single { it.name == name }))
                val contract = requireNotNull(descriptor.operability)
                assertEquals(CapabilityId("workspace.write"), contract.capabilityId)
                assertEquals(setOf("version") + if (name in setOf("halo_canvas_tag", "halo_canvas_duplicate", "halo_canvas_arrange",
                    "halo_canvas_delete", "halo_canvas_ungroup", "halo_canvas_group_lock", "halo_canvas_update_comment"))
                    setOf("selectionToken") else emptySet(), contract.sourceVersionArguments)
                assertTrue((contract.resultSchema["required"] as List<*>).contains("version"))
                assertEquals(ReplaySafety.NEVER_REPLAY, descriptor.security.replaySafety)
                assertNull(descriptor.presentation!!.targetArgument)
                val policy = PolicyToolAuthorizer(defaultPolicyProvider = { ToolApprovalPolicy.ALWAYS_ALLOW }, descriptorProvider = { descriptor })
                val authorization = policy.authorize(ToolCall("fixture", name, emptyMap()))
                if (name in destructive) {
                    assertEquals(ToolRiskClass.DESTRUCTIVE, descriptor.security.risk)
                    assertEquals(ConfirmationPolicy.ALWAYS, descriptor.security.confirmation)
                    assertTrue(authorization is ToolAuthorization.Rejected)
                } else {
                    assertEquals(ToolRiskClass.REVERSIBLE, descriptor.security.risk)
                    assertEquals(ConfirmationPolicy.USER_POLICY, descriptor.security.confirmation)
                    assertTrue(authorization is ToolAuthorization.Authorized)
                }
            }
        }
    }
    @Test fun actualHighValueOperationsHaveVersionedContractsAndSafeReplayMetadata() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val context = f.contextOwner()
            val studyRepository = StudyRepository(f.database, f.database.studyDao())
            val executors = listOf(WorkspaceCanvasActions(f.database, f.canvases), WorkspaceContinuityActions(f.continuity(context)),
                WorkspaceFileEditingActions(f.tools), StudioToolExecutor(f.studio()), WorkspaceToolExecutor(f.notes, f.workspace, context),
                WorkspaceStudyActions(f.database, studyRepository, StudyUseCases(studyRepository)),
                WorkspaceNoteActions(f.database, f.documents, com.halo.app.notebook.NotebookUseCases(f.notes), context),
                WorkspaceNotePurgeActions(com.halo.app.notebook.NotebookUseCases(f.notes)),
                WorkspaceNoteAttachmentActions(NotebookAssetRepository(f.context, f.database)))
            val descriptors = executors.flatMap { it.definitions() }.map { requireNotNull(HaloToolDescriptors.workspace(it) ?: HaloToolDescriptors.file(it)) }
            val registry = ToolRegistry(executors, descriptors)
            val feature = ToolFeatureOperability("workspace", descriptors.map { it.name }.toSet())
            assertEquals(emptyList<ToolOperabilityProblem>(), registry.operabilityReport(listOf(feature)))
            listOf("halo_create_note", "halo_create_empty_note", "halo_save_screen_to_notebook", "halo_study_with_halo", "halo_canvas_add_text").forEach {
                assertEquals(ReplaySafety.NEVER_REPLAY, registry.descriptor(it)!!.security.replaySafety)
            }
            val discovery = ToolDiscoveryService(registry)
            assertTrue(discovery.expand(listOf("halo_canvas_add_text")).single { it.name == "halo_canvas_add_text" }.description.contains("Operation contract v1"))
            assertTrue(registry.descriptors().any { it.name == "halo_canvas_add_text" && "canvas" in it.keywords })
            val studioGet = requireNotNull(registry.descriptor("halo_studio_get"))
            val studioEdit = requireNotNull(registry.descriptor("halo_studio_edit"))
            val posterTools = setOf("halo_studio_insert", "halo_studio_open", "halo_studio_create", "halo_studio_list", "halo_studio_get", "halo_studio_edit", "halo_studio_save", "halo_studio_export")
            assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("canvas.poster", posterTools))).isEmpty())
            posterTools.forEach { name ->
                val registered = requireNotNull(registry.descriptor(name))
                assertEquals(false, registered.definition.parameters["additionalProperties"])
                assertEquals(false, registered.operability!!.resultSchema["additionalProperties"])
                if (name !in setOf("halo_studio_list", "halo_studio_get"))
                    assertEquals(ReplaySafety.NEVER_REPLAY, registered.security.replaySafety)
            }
            assertTrue("previewRevision" in studioGet.operability!!.sourceVersionArguments)
            val queryFields = studioGet.definition.parameters["properties"] as Map<*, *>
            assertTrue(queryFields.keys.containsAll(setOf("vectorLayerId", "includeBrushes")))
            val editProperties = studioEdit.definition.parameters["properties"] as Map<*, *>
            val commandFields = (editProperties["fields"] as Map<*, *>)["properties"] as Map<*, *>
            val vectorFields = (commandFields["vector"] as Map<*, *>)["properties"] as Map<*, *>
            assertTrue(vectorFields.keys.containsAll(setOf("corners", "sides", "innerRadius", "sweep", "stroke", "dash")))
            assertEquals(setOf("revision"), studioEdit.operability!!.sourceVersionArguments)
            assertEquals(ReplaySafety.NEVER_REPLAY, studioEdit.security.replaySafety)
            assertTrue(studioEdit.definition.description.contains("combine_shapes"))
            val clear = requireNotNull(registry.descriptor("halo_canvas_clear_sketch"))
            assertEquals(ToolRiskClass.DESTRUCTIVE, clear.security.risk)
            assertEquals(ConfirmationPolicy.ALWAYS, clear.security.confirmation)
            assertEquals(ReplaySafety.NEVER_REPLAY, clear.security.replaySafety)
            assertEquals(CapabilityId("workspace.write"), clear.operability!!.capabilityId)
            assertEquals(setOf("version", "selectionToken"), clear.operability!!.sourceVersionArguments)
            assertEquals(setOf("canvasId", "nodeId"), clear.operability!!.resultIdFields)
            assertTrue(discovery.expand(listOf(clear.name)).single { it.name == clear.name }.description.contains("Operation contract v1"))
        }
    }
    @Test fun canvasClearCannotUseAlwaysAllowOrReuseAnEarlierScopeApproval() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val actions = WorkspaceCanvasActions(f.database, f.canvases)
            val descriptor = requireNotNull(HaloToolDescriptors.workspace(actions.definitions().single { it.name == "halo_canvas_clear_sketch" }))
            val call = ToolCall("clear", descriptor.name, mapOf("canvasId" to "board", "version" to "canvas:1", "nodeId" to "sketch"))
            val unattended = PolicyToolAuthorizer(defaultPolicyProvider = { ToolApprovalPolicy.ALWAYS_ALLOW }, descriptorProvider = { descriptor })
            assertTrue(unattended.authorize(call) is ToolAuthorization.Rejected)
            var approvals = 0
            val interactive = PolicyToolAuthorizer(defaultPolicyProvider = { ToolApprovalPolicy.ALWAYS_ALLOW }, descriptorProvider = { descriptor },
                coordinator = object : ToolAuthorizationCoordinator {
                    override suspend fun authorizeRequest(toolCall: ToolCall, preview: ToolActionPreview): ToolAuthorization {
                        approvals++
                        assertEquals(com.halo.sdk.runtime.skills.SkillRisk.DESTRUCTIVE, preview.risk)
                        assertNull(preview.target)
                        return ToolAuthorization.Authorized(toolCall)
                    }
                })
            interactive.authorize(call, "scope")
            interactive.authorize(call.copy(id = "second"), "scope")
            assertEquals(2, approvals)
        }
    }
    @Test fun assistantStudyRequiresExactObservedVersionAndPersistsThroughTheSameStudyOwner() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val context = f.contextOwner()
            val study = StudyUseCases(StudyRepository(f.database, f.database.studyDao()), sourceResolver = WorkspaceStudySourceResolver(f.context, f.documents, f.workspace, f.files, noPdf()))
            val actions = WorkspaceToolExecutor(f.notes, f.workspace, context, exactStudyStarter = { id, version ->
                study.startExactMaterial(id, version, f.contextOwner()::versionFor)
            })
            val source = f.text.create("Study this", WorkspaceTextFormat.TXT, "Source content")
            suspend fun call(args: Map<String, Any>) = actions.execute(ToolCall("fixture", "halo_study_with_halo", args))
            assertTrue(call(mapOf("noteId" to source.id)) is ToolExecutionResult.Rejected)
            assertTrue(call(mapOf("noteId" to source.id, "sourceVersion" to "stale")) is ToolExecutionResult.Rejected)
            assertTrue(study.observeActiveSessions().first().isEmpty())
            assertTrue(call(mapOf("noteId" to source.id, "sourceVersion" to source.revision.toString())) is ToolExecutionResult.Success)
            val session = study.observeActiveSessions().first().single()
            assertEquals(source.id, session.sources.single().objectId)
            assertEquals(source.revision.toString(), session.sources.single().revision)
        }
    }
    @Test fun fileInsertionChecksTargetRevisionWithoutOverwritingEitherSource() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val source = f.text.create("Source", WorkspaceTextFormat.TXT, "Retain")
            val canvas = f.canvases.create("Board")
            val actions = WorkspaceFileEditingActions(f.tools)
            val args = mapOf("canvasId" to canvas, "canvasVersion" to "canvas:1", "objectId" to source.id, "version" to source.revision.toString())
            assertTrue(actions.execute(ToolCall("fixture", "halo_file_attach_canvas", args)) is ToolExecutionResult.Success)
            assertTrue(actions.execute(ToolCall("fixture", "halo_file_attach_canvas", args)) is ToolExecutionResult.Rejected)
            assertEquals(1, f.canvases.observe(canvas).first()!!.nodes.size)
            assertEquals("Retain", f.text.get(source.id)!!.text)
        }
    }
    @Test fun attachedPhotoUsesContextIdentityAndItsDistinctStudyCitationRevision() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val note = f.notes.createNote(title = "Photo note")
            f.database.workspaceAssetDao().insertAsset(WorkspaceAssetEntity("image-asset", note.id, "IMAGE", "image/png", "MANAGED_FILE", "synthetic-no-read", true, "Photo", 10, 16, 8, null, 1))
            f.database.workspaceAssetDao().insertAttachment(NoteAttachmentEntity("image-link", note.id, "image-asset", 0, null, 1))
            val context = f.contextOwner()
            val observed = context.versionFor(note.id)!!
            assertTrue(observed.contains(":"))
            val resolver = WorkspaceStudySourceResolver(f.context, f.documents, f.workspace, f.files, noPdf(), NotebookAssetRepository(f.context, f.database))
            val study = StudyUseCases(StudyRepository(f.database, f.database.studyDao()), sourceResolver = resolver)
            val actions = WorkspaceToolExecutor(f.notes, f.workspace, context, exactStudyStarter = { id, version -> study.startExactMaterial(id, version, context::versionFor) })
            assertTrue(actions.execute(ToolCall("fixture", "halo_study_with_halo", mapOf("noteId" to note.id, "sourceVersion" to observed))) is ToolExecutionResult.Success)
            assertEquals("image-asset", study.observeActiveSessions().first().single().sources.single().revision)
        }
    }
    @Test fun attachmentChangeBetweenResolutionAndPersistenceCannotCreateAStudySession() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val note = f.text.create("Source", WorkspaceTextFormat.TXT, "Exact text")
            val context = f.contextOwner()
            val observed = context.versionFor(note.id)!!
            val canonical = WorkspaceStudySourceResolver(f.context, f.documents, f.workspace, f.files, noPdf())
            var reads = 0
            val resolver = object : StudySourceResolver by canonical {
                override suspend fun resolve(objectId: String, query: String): ResolvedStudySource {
                    if (++reads == 2) {
                        f.database.workspaceAssetDao().insertAsset(WorkspaceAssetEntity("audio-asset", note.id, "AUDIO", "audio/wav", "MANAGED_FILE", "synthetic-no-read", true, "Audio", 10, null, null, 100, 1))
                        f.database.workspaceAssetDao().insertAttachment(NoteAttachmentEntity("audio-link", note.id, "audio-asset", 0, null, 1))
                    }
                    return canonical.resolve(objectId, query)
                }
            }
            val study = StudyUseCases(StudyRepository(f.database, f.database.studyDao()), sourceResolver = resolver)
            val result = study.startExactMaterial(note.id, observed, context::versionFor)
            assertEquals(StudyUnavailableReason.SOURCE_CHANGED, (result as StudyStartResult.Unavailable).reason)
            assertTrue(study.observeActiveSessions().first().isEmpty())
        }
    }

}
