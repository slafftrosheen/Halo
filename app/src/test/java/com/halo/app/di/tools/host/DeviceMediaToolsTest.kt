package com.halo.app.di.tools.host

import com.halo.app.di.tools.HaloToolDescriptors
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.runtime.wearables.media.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class DeviceMediaToolsTest {
    @Test fun reviewConsumesOnlyTheSelectedOriginalDuringAnAuthorizedSession() = runBlocking {
        val photo = DeviceMediaEntry("id-photo", "photo.jpg", "PHOTO", 7)
        val audio = DeviceMediaEntry("id-audio", "audio.opus", "AUDIO", 10)
        var inventory = listOf(photo, audio)
        val receipt = DeviceMediaDownload("staged/photo.jpg", "a".repeat(64), 7)
        var downloads = 0
        val transport = object : DeviceMediaTransport {
            override suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean, block: suspend (DeviceMediaSession) -> T): T =
                block(object : DeviceMediaSession {
                    override val files = inventory
                    override suspend fun download(file: DeviceMediaEntry, progress: (Long, Long?) -> Unit): DeviceMediaDownload {
                        assertTrue(allowed())
                        assertEquals(photo, file)
                        downloads++
                        progress(7, 7)
                        return receipt
                    }
                })
        }
        val manager = DeviceMediaManager(transport, DeviceMediaImporter { _, _, _, _ -> error("Review must never save to Library") }, { true })
        val catalog = manager.refresh("glasses")
        val token = catalog.files.first().token
        suspend fun review(version: String, key: String, allowed: Boolean = true) =
            manager.reviewPhoto("glasses", version, key, { allowed }) { entry, file ->
                assertEquals(photo, entry)
                assertEquals(receipt, file)
            }
        assertTrue(runCatching { review(catalog.sourceVersion, catalog.files.last().token) }.isFailure)
        assertTrue(runCatching { review(catalog.sourceVersion, token, allowed = false) }.isFailure)
        assertTrue(runCatching { review("stale", token) }.isFailure)
        assertEquals("REVIEWED", review(catalog.sourceVersion, token).phase)
        val refreshed = manager.refresh("glasses")
        inventory = listOf(photo.copy(size = 11), audio)
        assertTrue(runCatching { review(refreshed.sourceVersion, refreshed.files.first().token) }.isFailure)
        assertEquals(1, downloads)
        assertTrue(manager.state.value.saved.isEmpty())
    }

    @Test fun registeredFeaturesHaveClosedContractsAndNoReplayForEffects() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val fixture = com.halo.app.data.workspace.WorkspaceFileToolsFixture()
        try {
            val media = DeviceMediaTools({ null }, { true }, { false }, scope)
            val review = CaptureReviewTools({ error("No review access during discovery") }, { true }, { false })
            val save = review.definitions().single { it.name == CaptureReviewTools.SAVE }
            assertEquals(listOf("captureId", "assetId"), save.parameters["required"])
            assertEquals(mapOf("type" to "boolean"), (save.parameters["properties"] as Map<*, *>)["openInScan"])
            val exporter = com.halo.app.data.workspace.WorkspaceExternalExportSession(
                com.halo.app.ai.IntentQualificationFixture.MemoryStorage(),
                com.halo.app.data.workspace.WorkspaceExternalExport({ error("No source read during discovery") }, { null }, { null }, { true }), scope) { true }
            val export = WorkspaceExportTools(exporter, fixture.versions) { true }
            val definitions = media.definitions() + review.definitions() + export.definitions()
            val descriptors = definitions.map { requireNotNull(HaloToolDescriptors.device(it)) }
            val registry = ToolRegistry(listOf(media, review, export), descriptors)
            assertEquals(9, registry.definitions().size)
            val problems = registry.operabilityReport(listOf(ToolFeatureOperability("device-files", DeviceMediaTools.NAMES),
                ToolFeatureOperability("capture-review", CaptureReviewTools.NAMES),
                ToolFeatureOperability("external-export", WorkspaceExportTools.NAMES)))
            assertTrue(problems.joinToString(), problems.isEmpty())
            descriptors.filter { !it.name.endsWith("_status") }.forEach {
                assertEquals(ReplaySafety.NEVER_REPLAY, it.security.replaySafety)
                assertNotEquals(ConfirmationPolicy.NONE, it.security.confirmation)
            }
        } finally { scope.cancel(); fixture.close() }
    }
    @Test fun statusSearchFiltersBeforePagingWithoutReopeningTheDevice() = runBlocking {
        val photos = (1..51).map { DeviceMediaEntry("photo-$it", "Trip-$it.jpg", "PHOTO", 1) }
        val items = photos + DeviceMediaEntry("video", "Trip.mp4", "VIDEO", 1) + DeviceMediaEntry("other", "Desk.jpg", "PHOTO", 1)
        var sessions = 0
        val transport = object : DeviceMediaTransport {
            override suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean, block: suspend (DeviceMediaSession) -> T): T {
                sessions++
                return block(object : DeviceMediaSession {
                    override val files = items
                    override suspend fun download(file: DeviceMediaEntry, progress: (Long, Long?) -> Unit): DeviceMediaDownload = error("Search must not download")
                })
            }
        }
        val manager = DeviceMediaManager(transport, DeviceMediaImporter { _, _, _, _ -> error("Search must not import") }, { true })
        manager.refresh("a2")
        val tools = DeviceMediaTools({ manager }, { true }, { false }, this)
        val filters = mapOf("deviceId" to "a2", "kind" to "PHOTO", "query" to " tRIP ")
        withContext(RunToolScope(AgentRunId("catalog-search"))) {
            suspend fun call(args: Map<String, Any>) = tools.execute(ToolCall("search", DeviceMediaTools.STATUS, args))
            val page = JSONObject((call(filters + ("offset" to 0)) as ToolExecutionResult.Success).output)
            assertEquals(53, page.getInt("catalogFileCount"))
            assertEquals(51, page.getInt("matchingFileCount"))
            assertEquals(50, page.getJSONArray("files").length())
            val next = filters + mapOf("offset" to page.getInt("nextOffset"), "sourceVersion" to page.getString("sourceVersion"))
            val last = JSONObject((call(next) as ToolExecutionResult.Success).output)
            assertEquals(1, last.getJSONArray("files").length())
            assertTrue(last.isNull("nextOffset"))
            assertEquals(page.getString("sourceVersion"), last.getString("sourceVersion"))
            assertTrue(call(next + ("sourceVersion" to "00000000-0000-4000-8000-000000000000")) is ToolExecutionResult.Rejected)
            assertTrue(call(filters + mapOf("offset" to 0, "kind" to "BAD")) is ToolExecutionResult.Rejected)
            assertTrue(call(filters + mapOf("offset" to 0, "query" to 3)) is ToolExecutionResult.Rejected)
        }
        assertEquals(1, sessions)
    }

    @Test fun hostDispatchReturnsPromptlyAndCancellationUsesExactOperation() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val transport = object : DeviceMediaTransport {
            override suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean, block: suspend (DeviceMediaSession) -> T): T {
                release.await()
                return block(object : DeviceMediaSession {
                    override val files = listOf(DeviceMediaEntry("file", "image.jpg", "PHOTO", 1))
                    override suspend fun download(file: DeviceMediaEntry, progress: (Long, Long?) -> Unit): DeviceMediaDownload = error("No download requested")
                })
            }
        }
        val manager = DeviceMediaManager(transport, DeviceMediaImporter { _,_,_,_ -> error("No save requested") }, { true })
        val tools = DeviceMediaTools({ manager }, { true }, { false }, scope)
        suspend fun call(name: String, args: Map<String, Any>) = tools.execute(ToolCall("request", name, args))
        try {
            assertTrue(call(DeviceMediaTools.REFRESH, mapOf("deviceId" to "a2")) is ToolExecutionResult.Rejected)
            withContext(RunToolScope(AgentRunId("typed"))) {
                val started = withTimeout(1000) { call(DeviceMediaTools.REFRESH, mapOf("deviceId" to "a2")) } as ToolExecutionResult.Success
                assertEquals(ActionTruth.DISPATCHED, started.actionTruth)
                val operation = JSONObject(started.output).getString("operationId")
                assertTrue(call(DeviceMediaTools.STATUS, mapOf("deviceId" to "a2", "offset" to 0, "url" to "injected")) is ToolExecutionResult.Rejected)
                assertTrue(call(DeviceMediaTools.CANCEL, mapOf("deviceId" to "other", "operationId" to operation)) is ToolExecutionResult.Rejected)
                assertTrue(call(DeviceMediaTools.CANCEL, mapOf("deviceId" to "a2", "operationId" to operation)) is ToolExecutionResult.Success)
                withTimeout(1000) { while (manager.state.value.busy) yield() }
                assertEquals("CANCELLED", manager.state.value.phase)
            }
            withContext(RunToolScope(AgentRunId("remote"), targetIsLocal = false)) {
                assertTrue(call(DeviceMediaTools.STATUS, mapOf("deviceId" to "a2", "offset" to 0)) is ToolExecutionResult.Rejected)
            }
        } finally { scope.cancel() }
    }
}
