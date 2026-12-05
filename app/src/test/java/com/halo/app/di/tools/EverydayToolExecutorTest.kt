package com.halo.app.di.tools

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.halo.app.data.AppDatabase
import com.halo.app.data.everyday.*
import com.halo.app.everyday.briefing.*
import com.halo.app.everyday.collectors.*
import com.halo.app.everyday.organizer.*
import com.halo.app.everyday.presentation.*
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],application=Application::class)
class EverydayToolExecutorTest {
    private val app=ApplicationProvider.getApplicationContext<Application>()
    // Robolectric includes the method name in its Windows temp path; keep native SQLite below MAX_PATH.
    private val dbName="e.db"
    private val db=Room.databaseBuilder(app,AppDatabase::class.java,dbName).setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING).allowMainThreadQueries().build()
    private val now=Instant.parse("2026-11-03T12:00:00Z")
    private val clock=Clock.fixed(now,ZoneOffset.UTC)
    private val organizer=RoomOrganizerRepository(db,clock)
    private val useCases=OrganizerUseCases(organizer,clock,{ZoneOffset.UTC},{1000},{"boot"})
    private val sources=RoomCollectorRepository(db)
    private val briefs=RoomBriefRepository(db,clock)
    private var child=false
    private var allowed=true
    private var networkCalls=0
    private val policy=object: RemoteDispatchPolicy {
        override val revision=0L
        override fun acquire(request: RemoteDispatchRequest,expectedRevision: Long,recordActivity: Boolean,cancel: ()->Unit): RemoteDispatchLease=throw RemoteDispatchBlocked()
    }
    private val registry=CollectorRegistry(listOf(object: Collector {
        override val kind=CollectorKind.FEED
        override suspend fun fetch(source: CollectorSource,cached: CollectorSnapshot?): CollectorFetchResult {networkCalls++;error("Local must not fetch")}
    }))
    private val briefService=EverydayBriefService(briefs,sources,organizer,{com.halo.app.daily.DailyAssistantSnapshot()},
        {if(child) BriefAudience.KIDS else BriefAudience.EVERYDAY},{emptySet()},{true},clock,{ZoneOffset.UTC})
    private var opened: EverydayTarget?=null
    private fun executorFor(records: OrganizerUseCases=useCases,sourceReader: CollectorRepository=sources,
        imageReader: suspend (ArticleImage,String)->JSONObject = {_,_->error("Not configured")},onAdmission: ()->Unit = {},
        preview: CollectorPreview = CollectorPreview(sources,registry,policy,clock),
        phoneCity: suspend () -> OfflineCity? = { null })=EverydayToolExecutor(records,RoomWorldClockRepository(db,clock),
        OfflineCityCatalogue {
            sequenceOf(java.io.File("src/main/assets/everyday/everyday-cities.bin"),
                java.io.File("app/src/main/assets/everyday/everyday-cities.bin")).first { it.isFile }.inputStream()
        },sourceReader,
        CollectorCoordinator(sources,registry,policy,clock),preview,briefs,briefService,{}, {},
        {id,version -> sources.clearSnapshot(id,version)}, {_,_ -> JSONObject()}, {opened=it;true}, {allowed},{child},
        {val family=child;onAdmission();{check(allowed && child==family)}},{1000},{"boot"},clock,readState={EverydayDisclosureSnapshot.capture(db)},inspectImage=imageReader,phoneCity=phoneCity)
    private val executor=executorFor()
    @After fun close() {db.close();app.deleteDatabase(dbName)}
    private suspend fun call(name: String,args: Map<String,Any> = emptyMap(),interaction: String?="synthetic")=
        executor.execute(ToolCall("synthetic",name,args),ToolExecutionContext(interactionId=interaction))
    private fun json(value: ToolExecutionResult)=JSONObject((value as ToolExecutionResult.Success).output)
    @Test fun todayCitySelectionSavesBundledCityAndGuardsAgainstStaleVersions() = runBlocking {
        val initial = mapOf("cityId" to "456172", "version" to 0)
        val saved = json(call("halo_today_weather_city", initial))
        assertEquals("Riga", saved.getString("city"))
        assertEquals(1L, sources.state(TODAY_WEATHER_ID)?.source?.version)
        assertTrue(call("halo_today_weather_city", initial) is ToolExecutionResult.Rejected)
        val same = json(call("halo_today_weather_city", initial + ("version" to 1)))
        assertEquals(1L, same.getLong("version"))
        assertEquals(0, networkCalls)
    }

    @Test fun weatherReadReturnsOnlyFreshSelectedWeatherAndNeverRefreshes() = runBlocking {
        assertEquals("NO_SOURCE", json(call(TODAY_WEATHER_READ_TOOL)).getString("status"))
        json(call("halo_today_weather_city", mapOf("cityId" to "456172", "version" to 0)))
        assertEquals("NO_FORECAST", json(call(TODAY_WEATHER_READ_TOOL)).getString("status"))
        val source = requireNotNull(sources.state(TODAY_WEATHER_ID)).source
        val place = requireNotNull(source.place)
        val reservation = (sources.reserve(source.id, source.version, now, true) as CollectorAdmission.Accepted).reservation
        val day = WeatherDay(LocalDate.of(2026, 11, 3), 5.0, -1.0, 10, 2)
        val payload = CollectorPayload.Weather(WeatherFact(place, now, 3.0, 2, listOf(day)))
        assertTrue(sources.finish(reservation,
            CollectorSnapshot(source.id, source.version, payload, "weather-fixture", now, now, now.plusSeconds(60)),
            CollectorAttempt(source.id, now, CollectorAttemptState.CURRENT)))
        val weatherRead = call(TODAY_WEATHER_READ_TOOL) as ToolExecutionResult.Success
        assertEquals(ActionTruth.ACKNOWLEDGED, weatherRead.actionTruth)
        val result = json(weatherRead)
        assertEquals("READY", result.getString("status"))
        assertEquals(source.version, result.getLong("sourceVersion"))
        val weather = result.getJSONObject("weather")
        assertEquals("Riga", weather.getString("city"))
        assertEquals(3.0, weather.getDouble("temperatureC"), 0.0)
        assertEquals(1, weather.getJSONArray("days").length())
        assertFalse(result.has("events"))
        assertFalse(result.has("news"))
        val expired = readSavedTodayWeather(sources.states(), now.plusSeconds(60))
        assertEquals("STALE", expired.getString("status"))
        assertTrue(expired.getJSONObject("weather").isNull("temperatureC"))
        assertEquals(0, networkCalls)
    }

    @Test fun phoneCityCanSetWeatherAndAirQualityWithoutPublishingTheFix() = runBlocking {
        var nearby: OfflineCity? = OfflineCity("456172", "Riga", "LV", 56.95, 24.11, "Europe/Riga", 600000)
        val typed = executorFor(phoneCity = { nearby })
        suspend fun execute(name: String, values: Map<String, Any>) =
            typed.execute(ToolCall("test", name, values), ToolExecutionContext(interactionId = "test"))
        val weather = mapOf("usePhoneLocation" to true, "version" to 0)
        assertEquals("Riga", json(execute("halo_today_weather_city", weather)).getString("city"))
        assertTrue(execute("halo_today_weather_city", weather + ("cityId" to "456172")) is ToolExecutionResult.Rejected)
        val air = mapOf("source" to mapOf("kind" to "AIR_QUALITY", "usePhoneLocation" to true))
        val airResult = json(execute("halo_source_save", air))
        val savedAir = requireNotNull(sources.state(airResult.getString("id")))
        assertEquals(OpenMeteoAirQuality.endpoint(requireNotNull(nearby).weatherPlace()), savedAir.source.endpoint)
        nearby = null
        assertTrue(execute("halo_today_weather_city", weather + ("version" to 1)) is ToolExecutionResult.Rejected)
        assertEquals(1L, sources.state(TODAY_WEATHER_ID)?.source?.version)
        assertEquals(0, networkCalls)
    }
    @Test fun followedCityUpdatesWeatherAndAirTogetherAndAStaleLookupCannotOverrideAFixedCity() = runBlocking {
        val riga = OfflineCity("456172", "Riga", "LV", 56.95, 24.11, "Europe/Riga", 600000)
        val daugavpils = OfflineCity("460413", "Daugavpils", "LV", 55.88, 26.53, "Europe/Riga", 78000)
        val typed = executorFor(phoneCity = { riga })
        suspend fun execute(name: String, values: Map<String, Any>) =
            json(typed.execute(ToolCall("test", name, values), ToolExecutionContext(interactionId = "test")))
        val phone = mapOf("usePhoneLocation" to true, "followPhoneLocation" to true)
        val preview = typed.preflight(ToolCall("test", "halo_today_weather_city", phone + ("version" to 0)))
        assertTrue((preview as ToolPreflightResult.Validated).preview?.forceConfirmation == true)
        val weather = execute("halo_today_weather_city", phone + ("version" to 0))
        val air = execute("halo_source_save", mapOf("source" to
            (phone + mapOf("kind" to "AIR_QUALITY", "title" to "Local pollen", "selected" to true))))
        assertTrue(weather.getBoolean("followPhoneLocation"))
        assertTrue(air.getBoolean("followPhoneLocation"))
        val airId = air.getString("id")

        updatePhoneCitySources(sources, { null }) { }
        assertEquals(1L, sources.state(TODAY_WEATHER_ID)?.source?.version)
        updatePhoneCitySources(sources, { daugavpils }) { }
        assertEquals(2L, sources.state(TODAY_WEATHER_ID)?.source?.version)
        assertEquals("Daugavpils", sources.state(TODAY_WEATHER_ID)?.source?.title)
        assertEquals("Local pollen", sources.state(airId)?.source?.title)
        assertEquals(OpenMeteoAirQuality.endpoint(daugavpils.weatherPlace()), sources.state(airId)?.source?.endpoint)
        updatePhoneCitySources(sources, { daugavpils }) { }
        assertEquals(2L, sources.state(airId)?.source?.version)

        updatePhoneCitySources(sources, {
            setTodayWeatherCity(sources, daugavpils, expectedVersion = 2)
            riga
        }) { }
        assertFalse(requireNotNull(sources.state(TODAY_WEATHER_ID)).source.followPhoneLocation)
        assertEquals("Daugavpils", sources.state(TODAY_WEATHER_ID)?.source?.place?.name)
        assertEquals("Riga", sources.state(airId)?.source?.place?.name)
        assertEquals(0, networkCalls)
    }

    @Test fun olderSourceSettingsDecodeAsFixedCity() {
        val source = StarterSourceCatalogue.weather(WeatherPlace("Riga", 56.95, 24.11, "Europe/Riga"))
        val oldJson = JSONObject(CollectorCodec.encode(source)).apply { remove("followPhoneLocation") }
        assertEquals(source, CollectorCodec.source(oldJson.toString()))
    }
    @Test fun sourceImageUsesExactSavedIdentityAndDoesNotReplayAnUndisclosedInference()=runBlocking {
        val source=sources.save(CollectorSource("qa-images","QA images","QA",CollectorKind.FEED,SourceCategory.CUSTOM,"en",
            "https://example.org/feed",selected=true),null)
        val reservation=(sources.reserve(source.id,source.version,now,true) as CollectorAdmission.Accepted).reservation
        val key="a".repeat(64)
        val image=ArticleImage("https://example.org/photo.png",assetKey=key,mimeType="image/png")
        val payload=CollectorPayload.Articles(listOf(ArticleFact("one","QA","Text","https://example.org/story","QA",now,"en",images=listOf(image))))
        assertTrue(sources.finish(reservation,CollectorSnapshot(source.id,source.version,payload,"rev-1",now,now,now.plusSeconds(3600)),
            CollectorAttempt(source.id,now,CollectorAttemptState.CURRENT)))
        var calls=0;var revoke=false
        val reader=executorFor(imageReader={saved,_->assertEquals(image,saved);calls++;if(revoke) allowed=false;JSONObject().put("analysis","A blue kite")})
        val args=mapOf<String,Any>("id" to source.id,"version" to source.version,"contentRevision" to "rev-1","articleId" to "one","assetKey" to key,"question" to "What is shown?")
        assertTrue(reader.execute(ToolCall("stale","halo_source_image",args+("contentRevision" to "stale"))) is ToolExecutionResult.Rejected)
        assertEquals(0,calls)
        assertTrue(reader.execute(ToolCall("read","halo_source_image",args)) is ToolExecutionResult.Success)
        revoke=true
        val uncertain=reader.execute(ToolCall("revoke","halo_source_image",args)) as ToolExecutionResult.Failed
        assertTrue(uncertain.completionUnknown);assertEquals(2,calls)
    }
    @Test fun articleTopicSearchReturnsExactSavedReadIdentityAndExcludesMutedFeeds() = runBlocking {
        val source = sources.save(CollectorSource("qa-topic", "Science feed", "QA", CollectorKind.FEED, SourceCategory.CUSTOM,
            "en", "https://example.org/science", selected = true), null)
        val reservation = (sources.reserve(source.id, source.version, now, true) as CollectorAdmission.Accepted).reservation
        val article = ArticleFact("orbit-data", "Planet orbits", "An article explaining the Kepler model.",
            "https://example.org/orbits", "QA", now, "en")
        assertTrue(sources.finish(reservation, CollectorSnapshot(source.id, source.version,
            CollectorPayload.Articles(listOf(article)), "qa-revision", now, now, now.plusSeconds(1800)),
            CollectorAttempt(source.id, now, CollectorAttemptState.CURRENT)))
        val query = mapOf("articleQuery" to "orbit kepler")
        val hit = json(call("halo_source_query", query)).getJSONArray("articles").getJSONObject(0)
        assertEquals(article.id, hit.getString("articleId"))
        assertEquals("qa-revision", hit.getString("contentRevision"))
        assertTrue(call("halo_source_get", mapOf("id" to hit.getString("id"), "version" to hit.getLong("version"),
            "articleId" to hit.getString("articleId"), "contentRevision" to hit.getString("contentRevision"))) is ToolExecutionResult.Success)
        sources.save(source.copy(muted = true), source.version)
        assertEquals(0, json(call("halo_source_query", query)).getJSONArray("articles").length())
        assertEquals(0, networkCalls)
    }
    @Test fun typedCreateMoveCompleteTrashUndoUseTheSameCanonicalRecordAndRejectStaleVersions()=runBlocking {
        val created=json(call("halo_organizer_create",mapOf("record" to mapOf("kind" to "TASK","title" to "Local plan"))))
        val id=created.getJSONObject("record").getString("id")
        val edited=json(call("halo_organizer_edit",mapOf("id" to id,"version" to 1,"patch" to mapOf("title" to "Moved plan"))))
        assertEquals(2,edited.getJSONObject("record").getLong("version"))
        assertTrue(call("halo_organizer_edit",mapOf("id" to id,"version" to 1,"patch" to mapOf("title" to "Stale"))) is ToolExecutionResult.Rejected)
        json(call("halo_organizer_action",mapOf("id" to id,"version" to 2,"action" to "TRASH")))
        assertNotNull(organizer.get(id)!!.deletedAt)
        json(call("halo_organizer_action",mapOf("id" to id,"version" to 3,"action" to "RESTORE")))
        assertNull(organizer.get(id)!!.deletedAt);assertEquals("Moved plan",organizer.get(id)!!.title)
    }
    @Test fun selectedSourceRefreshInLocalPerformsZeroTransportCallsAndRetainsTheSource()=runBlocking {
        val source=sources.save(StarterSourceCatalogue.external().first().copy(selected=true),null)
        val localRefresh = call("halo_source_action",mapOf("id" to source.id,"version" to source.version,"action" to "REFRESH"))
            as ToolExecutionResult.Success
        assertEquals(ActionTruth.ACKNOWLEDGED, localRefresh.actionTruth)
        val result=json(localRefresh)
        assertEquals("LOCAL_ONLY",result.getString("attempt"));assertEquals(0,networkCalls);assertFalse(result.getBoolean("admitted"))
    }
    @Test fun sourcePreviewFindsTheDeclaredFeedAndReturnsItsReviewedEndpointWithoutSaving() = runBlocking {
        val website = "https://example.org/news"
        val base = "https://example.org/world/index.html"
        val endpoint = "https://example.org/world/feed.xml?a=1&b=2"
        val requests = mutableListOf<String>()
        val permits = object : RemoteDispatchPolicy {
            override val revision = 0L
            override fun acquire(request: RemoteDispatchRequest, expectedRevision: Long, recordActivity: Boolean,
                cancel: () -> Unit): RemoteDispatchLease {
                assertEquals(RemoteOperation.CONNECTED_SERVICE, request.operation)
                return object : RemoteDispatchLease {
                    override fun requireCurrent() = Unit
                    override fun finish(outcome: RemoteDispatchOutcome, providerReportedCostUsd: String?) = Unit
                }
            }
        }
        val preview = CollectorPreview(sources, registry, permits, clock, downloadFeedPreview = { url ->
            requests += url
            when (url) {
                website -> ArticleDownload(("""
                    <html><head>
                    <link rel="alternate" type="application/rss+xml" href="http://example.net/unsafe.xml">
                    <link type="application/atom+xml" href="https://localhost/private" rel="alternate">
                    <link href="feed.xml?a=1&amp;b=2#feed" type="application/rss+xml" rel="alternate">
                    </head></html>
                """).trimIndent().toByteArray(), "text/html", base)
                endpoint -> ArticleDownload(
                    "<rss version=\"2.0\"><channel><item><guid>1</guid><title>Report</title><link>/report</link></item></channel></rss>".toByteArray(),
                    "application/rss+xml", endpoint)
                else -> error("Unexpected endpoint: $url")
            }
        })
        val args = mapOf("url" to website, "kind" to "FEED", "language" to "en")
        val result = json(executorFor(preview = preview).execute(ToolCall("link", "halo_source_preview", args),
            ToolExecutionContext(interactionId = "preview")))
        assertTrue(result.getBoolean("validated"))
        assertTrue(result.getBoolean("discoveredFeed"))
        assertFalse(result.getBoolean("saved"))
        assertEquals(endpoint, result.getString("endpoint"))
        assertEquals("Report", result.getJSONArray("sample").getString(0))
        assertEquals(listOf(website, endpoint), requests)
        assertTrue(sources.states().isEmpty())
        assertTrue(executorFor(preview = preview).execute(ToolCall("no-context", "halo_source_preview", args)) is ToolExecutionResult.Rejected)
        child = true
        assertTrue(executorFor(preview = preview).execute(ToolCall("kids", "halo_source_preview", args),
            ToolExecutionContext(interactionId = "kids")) is ToolExecutionResult.Rejected)
        assertEquals(2, requests.size)
    }
    @Test fun freeTimesUseSavedEventsAndNeverBook() = runBlocking {
        val event = useCases.create(OrganizerKind.EVENT, "Lunch", time = OrganizerTime(
            LocalDateTime.parse("2026-11-03T12:30"), LocalDateTime.parse("2026-11-03T13:30"), "UTC",
        ))
        val arguments = mapOf("freeMinutes" to 30, "freeDays" to 3, "zoneId" to "UTC")
        val result = json(call("halo_organizer_query", arguments))
        val slots = result.getJSONArray("availableSlots")
        assertEquals(3, slots.length())
        assertEquals("2026-11-03T13:45", slots.getJSONObject(0).getString("start"))
        assertEquals(listOf(event.id), organizer.records().map { it.id })
        assertEquals(0, networkCalls)
        assertTrue(call("halo_organizer_query", arguments + ("query" to "Lunch")) is ToolExecutionResult.Rejected)
        child = true
        assertTrue(call("halo_organizer_query", arguments) is ToolExecutionResult.Rejected)
    }
    @Test fun kidsReadOnlyExplicitlySharedOrganizerAndCannotMutateOrReadAdultSources()=runBlocking {
        val adult=useCases.create(OrganizerKind.TASK,"Adult-only")
        val shared=useCases.create(OrganizerKind.TASK,"Shared")
        briefs.saveSettings(BriefSettings(childRecordIds=setOf(shared.id)),0)
        child=true
        val result=json(call("halo_organizer_query"));assertFalse(result.toString().contains("Adult-only"));assertTrue(result.toString().contains("Shared"))
        assertTrue(call("halo_organizer_get",mapOf("id" to adult.id)) is ToolExecutionResult.Rejected)
        assertTrue(call("halo_organizer_create",mapOf("record" to mapOf("kind" to "TASK","title" to "No"))) is ToolExecutionResult.Rejected)
        assertEquals(2,organizer.records().size)
    }
    @Test fun sharedChildRecordDoesNotExposeItsAdultLinksOrUnsharedParentIdentity()=runBlocking {
        val parent=useCases.create(OrganizerKind.TASK,"Parent private")
        val shared=useCases.create(OrganizerKind.TASK,"Shared",parentId=parent.id,links=listOf(OrganizerLink("private-note")))
        briefs.saveSettings(BriefSettings(childRecordIds=setOf(shared.id)),0)
        child=true
        val result=json(call("halo_organizer_get",mapOf("id" to shared.id))).toString()
        assertFalse(result.contains("private-note"));assertFalse(result.contains(parent.id));assertFalse(result.contains("Parent private"))
    }
    @Test fun completedRecurringOccurrenceRemainsCompletedWhenMovedByATool()=runBlocking {
        val task=useCases.create(OrganizerKind.TASK,"Recurring",time=OrganizerTime(LocalDateTime.parse("2026-11-03T09:00"),zoneId="UTC"),repeat=RepeatRule(RepeatFrequency.DAILY,count=3))
        val at=task.time!!.instant(ZoneOffset.UTC)
        val completed=useCases.completeTask(task.id,task.version,at)
        json(call("halo_organizer_occurrence",mapOf("id" to task.id,"version" to completed.version,"originalStart" to at.toString(),"action" to "REPLACE",
            "time" to mapOf("start" to "2026-11-04T11:00","zoneId" to "UTC"))))
        val override=organizer.overrides(task.id).single()
        assertEquals(OccurrenceDisposition.COMPLETED,override.disposition)
        assertEquals(LocalDateTime.parse("2026-11-04T11:00"),override.replacementTime!!.start)
    }
    @Test fun aReadStartingDuringAnUncommittedWalGrantChangeCannotInheritOldDisclosureAuthority()=runBlocking {withTimeout(10000) {
        val record=useCases.create(OrganizerKind.TASK,"Revoked WAL secret")
        briefs.saveSettings(BriefSettings(childRecordIds=setOf(record.id)),0);child=true
        val invalidated=CompletableDeferred<Unit>();val commit=CompletableDeferred<Unit>();val admitted=CompletableDeferred<Unit>()
        val writer=async(Dispatchers.IO) {db.withTransaction {briefs.saveSettings(BriefSettings(),1);invalidated.complete(Unit);commit.await()}}
        invalidated.await()
        val reader=executorFor(onAdmission={admitted.complete(Unit)})
        val request=async {reader.execute(ToolCall("wal","halo_organizer_get",mapOf("id" to record.id)),ToolExecutionContext())}
        admitted.await()
        try {assertNull(withTimeoutOrNull(100) {request.await()})} finally {commit.complete(Unit)}
        writer.await()
        val result=request.await()
        assertTrue(result is ToolExecutionResult.Rejected);assertFalse(result.toString().contains(record.title));assertTrue(child)
    }}
    @Test fun aHeldOrganizerReadCannotReturnAfterItsGrantIsRevokedWithinTheSameKidsSession()=runBlocking {withTimeout(10000) {
        val record=useCases.create(OrganizerKind.TASK,"Temporarily shared secret")
        briefs.saveSettings(BriefSettings(childRecordIds=setOf(record.id)),0);child=true
        val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
        val held=object: OrganizerRepository by organizer {
            override suspend fun overrides(id: String): List<OccurrenceOverride> {entered.complete(Unit);release.await();return organizer.overrides(id)}
        }
        val reader=executorFor(OrganizerUseCases(held,clock,{ZoneOffset.UTC},{1000},{"boot"}))
        val request=async {reader.execute(ToolCall("held","halo_organizer_get",mapOf("id" to record.id)),ToolExecutionContext())}
        entered.await();briefs.saveSettings(BriefSettings(),1);release.complete(Unit)
        val result=request.await()
        assertTrue(result is ToolExecutionResult.Rejected);assertFalse(result.toString().contains(record.title));assertTrue(child)
    }}
    @Test fun aHeldSourceReadCannotDiscloseAnApprovalRevokedWithinTheSameKidsSession()=runBlocking {withTimeout(10000) {
        val source=sources.save(StarterSourceCatalogue.external().first().copy(title="Temporarily approved source",selected=true,childApproved=true),null)
        child=true
        val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
        val held=object: CollectorRepository by sources {
            override suspend fun state(id: String): CollectorState? {val value=sources.state(id);entered.complete(Unit);release.await();return value}
        }
        val reader=executorFor(sourceReader=held)
        val request=async {reader.execute(ToolCall("held","halo_source_get",mapOf("id" to source.id,"version" to source.version)),ToolExecutionContext())}
        entered.await();sources.save(source.copy(childApproved=false),source.version);release.complete(Unit)
        val result=request.await()
        assertTrue(result is ToolExecutionResult.Rejected);assertFalse(result.toString().contains(source.title));assertTrue(child)
    }}
    @Test fun childrenCannotReadAdultLauncherConfiguration()=runBlocking {
        child=true
        assertTrue(call("halo_widget_query") is ToolExecutionResult.Rejected)
    }
    @Test fun deterministicBriefBuildDoesNotFetchAndNavigationReportsDispatchOnly()=runBlocking {
        val value=json(call("halo_brief_action",mapOf("action" to "BUILD","period" to "ON_DEMAND")))
        assertTrue(value.getBoolean("saved"));assertFalse(value.getBoolean("fetched"));assertEquals(0,networkCalls)
        val handoff = call("halo_everyday_open", mapOf("instrument" to "BRIEF", "id" to value.getString("id")))
            as ToolExecutionResult.Success
        assertEquals(ActionTruth.DISPATCHED, handoff.actionTruth)
        val result=json(handoff)
        assertTrue(result.getBoolean("dispatched"));assertFalse(result.getBoolean("viewed"));assertTrue(opened is EverydayTarget.Brief)
    }
    @Test fun malformedNestedInputAndMissingWriteInteractionCannotReachAnOwner()=runBlocking {
        assertTrue(call("halo_organizer_create",mapOf("record" to mapOf("kind" to "TASK","title" to "No","execute" to "command"))) is ToolExecutionResult.Rejected)
        assertTrue(call("halo_organizer_create",mapOf("record" to mapOf("kind" to "TASK","title" to "No")),interaction=null) is ToolExecutionResult.Rejected)
        assertTrue(organizer.records().isEmpty())
    }
    @Test fun everyDefinitionHasCentralCapabilitiesNeverReplayWritesAndPersonalDisclosureClassification() {
        assertEquals(EverydayToolContracts.names,PersonalConfigurationToolAccess.everyday)
        val descriptors = EverydayToolContracts.definitions.map { requireNotNull(HaloToolDescriptors.assistant(it)) }
        val registry = ToolRegistry(listOf(executor), descriptors)
        assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("today", setOf("halo_today_overview", TODAY_WEATHER_READ_TOOL, "halo_today_weather_city")))).isEmpty())
        assertEquals(emptyList<ToolOperabilityProblem>(),
            registry.operabilityReport(listOf(ToolFeatureOperability("planner-free-times", setOf("halo_organizer_query")))))
        assertEquals(emptyList<ToolOperabilityProblem>(),
            registry.operabilityReport(listOf(ToolFeatureOperability("source-feed-discovery", setOf("halo_source_preview", "halo_source_save")))))
        EverydayToolContracts.definitions.forEach {definition ->
            val descriptor=HaloToolDescriptors.assistant(definition)
            assertNotNull(definition.name,descriptor)
            assertNotNull(definition.name,descriptor!!.operability)
            assertTrue(definition.name,definition.name in WorkspaceToolAccess.readTools)
            if(definition.name !in EverydayToolContracts.queries) assertEquals(ReplaySafety.NEVER_REPLAY,descriptor.security.replaySafety)
            else if (definition.name == "halo_source_image") {
                assertEquals(ConfirmationPolicy.USER_POLICY, descriptor.security.confirmation)
                assertEquals(ReplaySafety.NEVER_REPLAY, descriptor.security.replaySafety)
            } else assertEquals(ConfirmationPolicy.NONE,descriptor.security.confirmation)
        }
    }
}
