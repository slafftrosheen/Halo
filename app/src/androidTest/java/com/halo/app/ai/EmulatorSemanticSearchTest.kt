package com.halo.app.ai

import android.content.ContextWrapper
import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.data.AppDatabase
import com.halo.app.data.WorkspaceContextStore
import com.halo.app.data.notebook.RoomNotebookRepository
import com.halo.app.data.workspace.RoomWorkspaceRepository
import com.halo.app.data.workspace.WorkspaceAiAccess
import com.halo.app.data.workspace.WorkspaceMediaAiPolicy
import com.halo.app.di.tools.WorkspaceToolExecutor
import com.halo.host.android.AndroidStorage
import com.halo.providers.litert.LiteRtEmbeddingProvider
import com.halo.providers.litert.models.DownloadState
import com.halo.providers.litert.models.LiteRtModelCatalog
import com.halo.providers.litert.models.LiteRtModelManager
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.tools.RunToolScope
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import com.halo.app.di.ManualDependencyGraph
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real public catalogue download, native CPU embeddings and assistant reads, with no user inventory or index. */
@RunWith(AndroidJUnit4::class)
class EmulatorSemanticSearchTest {
    @Test fun downloadIndexRetrieveAndRevoke() = runBlocking<Unit> {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("publicSemanticCheck") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "semantic-check-${UUID.randomUUID()}")
        check(root.mkdir())
        val isolated = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir(): File = root
        }
        val storage = AndroidStorage(context, "emulator_semantic_checks")
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var engine: LiteRtEmbeddingProvider? = null
        try {
            storage.clear()
            val policy = PrivacyModeStore(storage).apply {
                remoteAllowed = { true }
                edit(PrivacyMode.CLOUD) { it.copy(onlineFeatures = setOf(OnlineFeature.CONNECTED_SERVICES)) }
                acknowledgeSharing()
                set(PrivacyMode.CLOUD)
            }
            val model = if (args.getString("embeddingId") == "740m") LiteRtModelCatalog.EMBEDDINGGEMMA2_740M
                else LiteRtModelCatalog.EMBEDDINGGEMMA2_TEXT_270M
            val models = LiteRtModelManager(isolated, modelRoot = File(root, "models"), dispatchPolicy = policy)
            models.downloadCatalogModel(model)
            val state = withTimeout(480_000L) {
                models.downloadStates.first { it[model.id] == DownloadState.Installed || it[model.id] is DownloadState.Failed }
            }[model.id]
            assertTrue("Download failure ${(state as? DownloadState.Failed)?.kind}", state == DownloadState.Installed)
            val artifact = requireNotNull(models.verifyPhysicalArtifact(model.id))
            assertTrue(artifact.valid && artifact.verified)
            assertEquals(model.sha256, artifact.sha256)
            assertEquals(model.expectedBytes, artifact.bytes)
            Log.i("HALO_SEMANTIC_TEST", "installed=${model.id} bytes=${artifact.bytes} shaVerified=true")
            // The application supplies a live Android memory probe and coordinates with speech.
            // An unbound coordinator intentionally has a zero-byte budget and rejects native work.
            // Instrumentation starts without a resumed activity. Ask the same workload probe
            // that the native owner invokes before each load to sample the device now.
            (context.applicationContext as com.halo.app.HaloApplication).awaitStorageBootstrap()
            val resources = ManualDependencyGraph.providerGraph.nativeResourceCoordinator
            checkNotNull(resources.budgetReevaluation).invoke()
            check(resources.budget.value.availableBytes > 0)
            Log.i("HALO_SEMANTIC_TEST", "memoryProbe=${resources.budget.value.pressure}")
            val service = WorkspaceSemanticService(isolated, db, storage, models, resources, scope)
            val notes = RoomNotebookRepository(db.notebookDao())
            val kit = notes.createNote("Kittens need fresh drinking water, cat food and a clean litter tray.", title = "Pet care")
            val bread = notes.createNote("Mix flour and yeast, let the dough rise, then bake until golden.", title = "Bread recipe")
            val sky = notes.createNote("Stars and planets can be observed through a telescope at night.", title = "Astronomy")
            notes.createNote("How should I look after a young cat?", title = "Not selected")
            val query = "How should I look after a young cat?"
            val owner = WorkspaceContextStore(db, notes, storage)
            val tools = WorkspaceToolExecutor(notes, RoomWorkspaceRepository(db.notebookDao()), owner,
                relatedSearch = { service })
            suspend fun search(local: Boolean = true) = withContext(RunToolScope(AgentRunId("related-read"), local)) {
                tools.execute(ToolCall("related", "halo_search_notebook",
                    mapOf("query" to query, "compact" to true, "related" to true)))
            }
            suspend fun reply() = JSONObject((search() as ToolExecutionResult.Success).output)
            assertEquals("MODEL", reply().getString("state"))
            val selected = service.prepareSearchModel(model.id)
            assertEquals(model.sha256, selected.sha256)
            engine = service.embeddingExecutor(model.id) as LiteRtEmbeddingProvider
            assertEquals("SOURCES", reply().getString("state"))
            service.configure(true, setOf("note:${kit.id}", "note:${bread.id}", "note:${sky.id}"))
            val count = withTimeout(180_000L) { service.buildLocalSearchIndex() }
            assertEquals(3, count)
            assertEquals(3, service.readyIndexSize())
            assertEquals("CONSENT", reply().getString("state"))
            val hits = service.searchLocalSources(query)
            assertEquals("note:${kit.id}", hits.first().sourceId)
            assertTrue(hits.first().score > hits[1].score)
            Log.i("HALO_SEMANTIC_TEST", "dimensions=${selected.dimension} chunks=$count top=pet margin=${hits.first().score - hits[1].score}")
            service.configureAssistantContext(true)
            val data = reply()
            assertEquals("READY", data.getString("state"))
            assertEquals("Pet care", data.getJSONArray("passages").getJSONObject(0).getString("title"))
            assertFalse(data.toString().contains("Not selected"))
            assertTrue(search(false) is ToolExecutionResult.Rejected)
            assertTrue(service.selectedContextExcerpts(query).first().contains("Kittens"))
            // Same index, distinct intents. Log only synthetic case IDs and elapsed times.
            val questions = listOf(
                Triple("baking", "How do I make a loaf of bread?", bread.id),
                Triple("sky", "What can I see in the night sky?", sky.id),
                Triple("lv", "Kā rūpēties par kaķēnu?", kit.id),
                Triple("pl", "Jak opiekować się małym kotem?", kit.id),
                Triple("ru", "Как ухаживать за котёнком?", kit.id),
            )
            for ((case, question, expected) in questions) {
                val start = android.os.SystemClock.elapsedRealtime()
                val matches = service.searchLocalSources(question)
                val elapsed = android.os.SystemClock.elapsedRealtime() - start
                assertTrue(matches.isNotEmpty())
                val rank = matches.indexOfFirst { it.sourceId == "note:$expected" } + 1
                Log.i("HALO_SEMANTIC_TEST", "case=$case rank=$rank ms=$elapsed")
                assertEquals(case, 1, rank)
            }
            service.configureAssistantContext(false)
            assertEquals("CONSENT", reply().getString("state"))
            assertTrue(service.selectedContextExcerpts(query).isEmpty())
            assertEquals(3, service.readyIndexSize())
            service.configureAssistantContext(true)
            WorkspaceMediaAiPolicy(db, storage).setAccess(kit.id, WorkspaceAiAccess.EXCLUDE_FROM_AI)
            assertFalse(reply().toString().contains("Kittens"))
            assertTrue(notes.saveNote(bread.id, "Changed after indexing"))
            assertEquals(1, service.readyIndexSize())
            val remaining = service.searchLocalSources(query)
            assertTrue(remaining.isNotEmpty())
            assertTrue(remaining.all { it.sourceId == "note:${sky.id}" })
            val refreshed = reply().getJSONArray("passages")
            assertTrue(refreshed.length() > 0)
            for (i in 0 until refreshed.length()) assertEquals("Astronomy", refreshed.getJSONObject(i).getString("title"))
            service.configure(false, emptySet())
            assertTrue(service.selectedContextExcerpts(query).isEmpty())
            assertEquals(0, service.readyIndexSize())
            Log.i("HALO_SEMANTIC_TEST", "assistant=true unselectedHidden=true remoteDenied=true withdrawal=true editInvalidated=true")
        } finally {
            engine?.releaseIfIdle()
            scope.coroutineContext[Job]?.cancelAndJoin()
            db.close()
            storage.clear()
            root.deleteRecursively()
        }
    }
}
