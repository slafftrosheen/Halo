package com.halo.app.di.tools

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.halo.app.ai.ProviderConfigurationCommand
import com.halo.app.ai.ProviderConfigurationControl
import com.halo.app.ai.ProviderConfigurationSnapshot
import com.halo.app.audio.VoiceExperienceSettings
import com.halo.app.automation.RoutineManagementActions
import com.halo.app.data.AppDatabase
import com.halo.app.data.ObjectProvenance
import com.halo.app.data.notebook.WorkspaceObjectEntity
import com.halo.app.data.routine.RoomRoutineRepository
import com.halo.app.data.study.StudyRepository
import com.halo.app.data.toolkit.HaloMapCoordinate
import com.halo.app.data.toolkit.HaloMapsStore
import com.halo.app.data.toolkit.HaloPlaceWindow
import com.halo.app.data.toolkit.HaloSavedPlace
import com.halo.app.data.workspace.*
import com.halo.app.di.tools.host.*
import com.halo.app.study.StudyUseCases
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.native.*
import com.halo.runtime.cognition.routine.*
import com.halo.runtime.cognition.tools.CapabilityId
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.runtime.cognition.turn.ToolTurnResult
import com.halo.sdk.provider.AiResponse
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.runtime.study.StudyLanguagePreferences
import com.halo.sdk.runtime.study.StudySessionLifecycle
import com.halo.sdk.runtime.study.TutorStage
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercise the real owner encodings and native response boundary, without granting device permissions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class InventoryReadContractTest {
    private fun render(tool: String, data: String, args: Map<String, Any> = emptyMap()): String {
        assertTrue("Owner output would become a truncated payload", data.length <= 4096)
        val request = NativeCapabilityRequest("read", CapabilityId("workspace.read"), tool, args, "ToolActionIntent")
        val turn = ToolTurnResult.Completed(AiResponse("", providerId = "host"), false, emptyList())
        return NativeCapabilityResult(request, AgentRunId("inventory"), turn, NativeActionOutcome.CONFIRMED, data).responseText()
    }

    @Test fun mapsSearchFiltersBeforeTakingFiveAndNeverSpeaksCoordinates() = runBlocking {
        val tools = HaloLocalInstrumentTools()
        val name = "halo_maps_saved_places"
        val args = mapOf("compact" to true, "query" to "rīga")
        assertTrue(tools.execute(ToolCall("without-local-run", name, args)) is ToolExecutionResult.Rejected)
        val places = List(48) { i ->
            HaloSavedPlace("private-$i", "v1", if (i < 42) "Cafe $i" else "Rīga $i", HaloMapCoordinate(56.9, 24.1))
        }
        val window = HaloPlaceWindow(places, truncated = true)
        val data = tools.placeList(window, true, "rīga").toString()
        assertFalse("private" in data || "latitude" in data || "longitude" in data)
        val response = render(name, data, args)
        assertTrue(response, "5 of 6" in response && "Rīga 42" in response && "Rīga 47" !in response)
        assertTrue("1,000 most recently updated Maps records" in response)
        val noMatch = tools.placeList(window, true, "private").toString()
        assertTrue("No saved place name matched" in render(name, noMatch, args + ("query" to "private")))
        val versioned = tools.placeList(window, false, "rīga").getJSONArray("items").getJSONObject(0)
        assertEquals("private-42", versioned.getString("id"))
        assertEquals(56.9, versioned.getDouble("latitude"), 0.001)
    }

    @Test fun placeCandidatesRequireAnActiveMapsNoteValidCoordinatesAndContinuingAccess() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val dao = db.workspaceContextDao()
            val source = "halo-maps-place"
            val coordinates = """{"latitude":56.9,"longitude":24.1}"""
            suspend fun record(id: String, origin: String = source, lifecycle: String = "ACTIVE", type: String = "NOTE",
                metadata: String = coordinates, updated: Long = 1L) {
                db.notebookDao().insertWorkspaceObject(WorkspaceObjectEntity(id, type, id, 1L, updated, "USER",
                    lifecycle, false, "PENDING", id))
                dao.provenance(ObjectProvenance(id, origin, id, metadata))
            }
            record("Park")
            record("Plain note", origin = "map-notes")
            record("Archived", lifecycle = "ARCHIVED")
            record("Canvas", type = "CANVAS")
            record("Malformed", metadata = "{}", updated = 2L)
            val rows = dao.savedPlaceCandidates(source)
            assertEquals(listOf("Malformed", "Park"), rows.map { it.id })
            assertEquals(listOf("Park"), HaloMapsStore.placeWindow(rows) {}.places.map { it.title })
            val capped = HaloMapsStore.placeWindow(List(1000) { rows.first() } + rows.last()) {}
            assertTrue(capped.truncated && capped.places.isEmpty())
            var checks = 0
            val revoked = runCatching { HaloMapsStore.placeWindow(rows) { check(++checks <= rows.size) } }
            assertTrue(revoked.exceptionOrNull() is IllegalStateException)
            assertTrue(runCatching { HaloMapsStore.placeWindow(emptyList()) { error("Revoked") } }.isFailure)
        } finally { db.close() }
    }

    @Test fun studyFindsGoalsBeyondTheFirstPageWithoutSearchingSourcesOrFinishedWork() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            var now = 1000L
            val repository = StudyRepository(db, db.studyDao(), now = { ++now })
            val tools = WorkspaceStudyActions(db, repository, StudyUseCases(repository))
            val name = "halo_study_sessions"
            val languages = StudyLanguagePreferences("lv", "ru", "en")
            val oldest = repository.createSession(listOf("private-source"), null, languages, "x".repeat(155) + " Rīga")
            repeat(24) { repository.createSession(emptyList(), null, languages, "Practice $it") }
            val finished = repository.createSession(emptyList(), null, languages, "Rīga finished")
            assertTrue(repository.updateProgress(finished.id, TutorStage.ASK, null, false, StudySessionLifecycle.COMPLETED, now))
            suspend fun output(args: Map<String, Any>) =
                (tools.execute(ToolCall("study", name, args)) as ToolExecutionResult.Success).output
            val args = mapOf("compact" to true, "query" to "rīga")
            val data = output(args)
            assertEquals(1, JSONObject(data).getInt("total"))
            assertFalse("sessionId" in data || "private" in data || "version" in data || "finished" in data)
            assertTrue("Rīga · Ask" in render(name, data, args))
            val page = mapOf("compact" to true)
            val all = output(page)
            assertEquals(5, JSONObject(all).getInt("nextOffset"))
            assertTrue("5 of 25" in render(name, all, page))
            val hidden = args + ("query" to "private-source")
            assertTrue("No matching goal" in render(name, output(hidden), hidden))
            val full = JSONObject(output(mapOf("query" to "rīga", "includeFinished" to true)))
            assertEquals(2, full.getInt("total"))
            val row = full.getJSONArray("sessions").getJSONObject(1)
            assertEquals(oldest.id, row.getString("sessionId"))
            assertEquals(WorkspaceStudyActions.sessionVersion(oldest), row.getString("version"))
            for (query in listOf(" ", "z".repeat(81), "a\nb", 42)) {
                assertTrue(tools.execute(ToolCall("bad", name, args + ("query" to query))) is ToolExecutionResult.Rejected)
            }
        } finally { db.close() }
    }

    @Test fun directConversionsAndRoomMeasurementsUseTheInstrumentOwners() = runBlocking {
        val tools = HaloLocalInstrumentTools()
        suspend fun receipt(tool: String, args: Map<String, Any>): String {
            val result = tools.execute(ToolCall("instrument-test", tool, args)) as ToolExecutionResult.Success
            return render(tool, result.output, args)
        }
        assertEquals("2 km = 2000 m", receipt("halo_calc_convert",
            mapOf("expression" to "2", "from" to "KM", "to" to "M")))
        val room = receipt("halo_measure_outline", mapOf("walls" to listOf(5, 4, 5, 4)
            .map { mapOf("metres" to it.toDouble(), "turn" to "RIGHT") }))
        assertTrue(room, "Area · 20 m²" in room && "Perimeter · 18 m" in room)
        val portion = receipt("halo_calc_evaluate", mapOf("expression" to "15% of 80"))
        assertTrue(portion, portion.endsWith("= 12"))
    }

    @Test fun compactProvidersRetainTheSelectionAndNoPrivateFields() = runBlocking {
        val owner = object : ProviderConfigurationControl {
            override suspend fun providerConfigurations() = List(64) { index ->
                ProviderConfigurationSnapshot("private-id-" + index, "Provider " + index + " https://private.test", "REMOTE",
                    index > 60, index == 63, "READY", "CACHED", "provider-configuration:" + "a".repeat(64), emptyList())
            }
            override suspend fun providerConfiguration(providerId: String): ProviderConfigurationSnapshot? = error("No detail")
            override suspend fun requestProviderCheck(providerId: String, expectedVersion: String,
                command: ProviderConfigurationCommand, admitted: () -> Boolean): ProviderConfigurationSnapshot? = error("No network")
        }
        val tools = ProviderConfigurationTools(owner) { true }
        val name = "halo_provider_catalog"
        val args = mapOf("compact" to true)
        val call = ToolCall("read", name, args)
        val result = tools.execute(call) as ToolExecutionResult.Success
        assertFalse(result.output.contains("private"))
        assertFalse(result.output.contains("sourceVersion"))
        val reply = render(name, result.output, args)
        assertTrue(reply.contains("5 of 64"))
        assertTrue(reply.contains("1. Provider 63"))
        assertTrue(reply.contains("Configured · Selected"))
        assertFalse(reply.contains("READY"))
        val search = args + ("query" to "provider 44")
        val match = tools.execute(ToolCall("find", name, search)) as ToolExecutionResult.Success
        assertEquals(1, JSONObject(match.output).getInt("total"))
        assertTrue(render(name, match.output, search).contains("Provider 44"))
        val hidden = tools.execute(ToolCall("find", name, args + ("query" to "private.test"))) as ToolExecutionResult.Success
        assertEquals(0, JSONObject(hidden.output).getInt("total"))
        assertTrue(tools.execute(ToolCall("bad", name, args + ("query" to " "))) is ToolExecutionResult.Rejected)
        assertTrue(ProviderConfigurationTools(owner) { false }.execute(call) is ToolExecutionResult.Rejected)
        assertTrue(tools.execute(ToolCall("bad", name, mapOf("compact" to "true"))) is ToolExecutionResult.Rejected)
        val full = tools.execute(ToolCall("full", name, emptyMap())) as ToolExecutionResult.Success
        assertTrue(JSONObject(full.output).getJSONArray("providers").getJSONObject(0).has("sourceVersion"))
    }

    @Test fun routineOwnerPagesWithinTheJournalBudgetWithoutRunningAnything() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repository = RoomRoutineRepository(db.routineDao())
            val scheduler = object : RoutineScheduler {
                override suspend fun schedule(routine: Routine): RoutineScheduleResult = error("No scheduling")
                override suspend fun cancel(routineId: RoutineId): Unit = error("No cancellation")
                override suspend fun reconcile(): Unit = error("No reconciliation")
            }
            val owner = RoutineManagementActions(repository, scheduler, {}, {}, { "" }, { error("No execution") })
            val now = Instant.parse("2026-10-25T00:00:00Z")
            repeat(32) { index ->
                repository.upsert(Routine(RoutineId("private-" + index), "Morning " + index, true,
                    RoutineTrigger.NetworkAvailable, actions = listOf(RoutineAction("halo_routine_message", """{"message":"private"}""")),
                    createdAt = now, updatedAt = now))
            }
            val tools = RoutineManagementTools(owner) { true }
            val name = "halo_routines_list"
            val args = mapOf("limit" to 5)
            val result = tools.execute(ToolCall("read", name, args)) as ToolExecutionResult.Success
            assertEquals(5, JSONObject(result.output).getInt("nextOffset"))
            val reply = render(name, result.output, args)
            assertTrue(reply.contains("Morning"))
            assertTrue(reply.contains("Enabled"))
            assertTrue(reply.contains("More routines"))
            assertFalse(reply.contains("private"))
            assertFalse(reply.contains("routine:"))
            val search = args + ("query" to "morning 31")
            val match = tools.execute(ToolCall("find", name, search)) as ToolExecutionResult.Success
            assertTrue(render(name, match.output, search).contains("Morning 31 · Enabled"))
            assertTrue(JSONObject(match.output).isNull("nextOffset"))
            val second = tools.execute(ToolCall("more", name, mapOf("query" to "morning 2", "offset" to 5,
                "limit" to 5))) as ToolExecutionResult.Success
            assertEquals(10, JSONObject(second.output).getInt("nextOffset"))
            val body = tools.execute(ToolCall("body", name, args + ("query" to "private"))) as ToolExecutionResult.Success
            assertEquals(0, JSONObject(body.output).getJSONArray("routines").length())
            assertTrue(tools.execute(ToolCall("bad", name, args + ("query" to 4))) is ToolExecutionResult.Rejected)
            for (bad in listOf(0, 33, 2.5)) {
                assertTrue(tools.execute(ToolCall("bad", name, mapOf("limit" to bad))) is ToolExecutionResult.Rejected)
            }
        } finally {
            db.close()
        }
    }

    @Test fun pageSummariesNeverReturnEditTokensOrLiveWidgetData() {
        val pages = List(24) { SavedAdaptivePage(AdaptivePageRef("page-" + it, 1L), "Week " + it,
            AdaptiveLayout(listOf(AdaptiveSlot.WEATHER, AdaptiveSlot.TASKS))) }
        val tools = HaloLocalInstrumentTools()
        val compact = tools.pageList(pages, compact = true).toString()
        val reply = render("halo_page_list", compact, mapOf("compact" to true))
        assertTrue(reply.contains("5 of 24"))
        assertTrue(reply.contains("Week 0 · 2 sections"))
        assertFalse(compact.contains("pageId"))
        assertFalse(reply.contains("TASKS"))
        val sample = tools.pageList(pages, compact = true, query = "week 23")
        assertEquals(1, sample.getInt("total"))
        assertTrue(render("halo_page_list", sample.toString(), mapOf("compact" to true, "query" to "week 23"))
            .contains("Week 23 · 2 sections"))
        assertEquals(0, tools.pageList(pages, compact = true, query = "weather").getInt("total"))
        val full = tools.pageList(pages, compact = false).getJSONArray("pages")
        assertEquals(24, full.length())
        assertEquals(1L, full.getJSONObject(0).getLong("revision"))
    }

    @Test fun outputChoicesAndRecognitionFilesRenderFromDifferentOwners() = runBlocking {
        val state = VoiceConfigurationState("en", VoiceExperienceSettings(), true, listOf("en"),
            VoiceAdditionalState(kokoroVoiceId = 3, kokoroVersion = "private", kokoroVoiceCount = 103))
        val voices = VoiceConfigurationTools({ state }, { _, _ -> error("No voice edits") }, { true }, { true })
        val voice = voices.execute(ToolCall("read", "halo_get_voice_configuration", emptyMap())) as ToolExecutionResult.Success
        val reply = render(voice.toolId, voice.output)
        assertTrue(reply.contains("0–102"))
        assertTrue(reply.contains("Voice 3"))
        assertFalse(reply.contains("private"))
        val queryVoice = mapOf("voiceId" to 3)
        val selected = voices.execute(ToolCall("find", voice.toolId, queryVoice)) as ToolExecutionResult.Success
        assertTrue(render(voice.toolId, selected.output, queryVoice).contains("available and selected"))
        assertEquals(JSONObject(voice.output).getLong("revision"), JSONObject(selected.output).getLong("revision"))
        for (invalid in listOf(-1, 103, 2.5, "3")) {
            assertTrue(voices.execute(ToolCall("bad", voice.toolId, mapOf("voiceId" to invalid))) is ToolExecutionResult.Rejected)
        }
        val owner = object : SpeechInventoryControl {
            override suspend fun current() = SpeechInventorySnapshot("speech-inventory:" + "a".repeat(64), "AUTOMATIC",
                null, "en", false, null, false, false, 0, 0, null, false,
                listOf(SpeechAssetMetadata("tiny", "Whisper Tiny", "private", "speech-asset:" + "a".repeat(64), true, 1000, true)))
            override suspend fun dispatch(modelId: String, sourceVersion: String, assetVersion: String, action: String,
                admitted: () -> Boolean, artifactVersion: String?): String = error("No model changes")
        }
        val speech = SpeechInventoryTools(owner) { true }
        val result = speech.execute(ToolCall("read", "halo_speech_inventory", emptyMap())) as ToolExecutionResult.Success
        val models = render(result.toolId, result.output)
        assertTrue(models.contains("Whisper Tiny"))
        assertFalse(models.contains("private"))
        assertFalse(models.contains("Kokoro"))
        val args = mapOf("query" to "tiny")
        val found = speech.execute(ToolCall("find", result.toolId, args)) as ToolExecutionResult.Success
        assertTrue(render(result.toolId, found.output, args).contains("Whisper Tiny"))
        val absent = mapOf("query" to "private")
        val missing = speech.execute(ToolCall("find", result.toolId, absent)) as ToolExecutionResult.Success
        assertTrue(render(result.toolId, missing.output, absent).contains("No matching recognition model"))
    }
}
