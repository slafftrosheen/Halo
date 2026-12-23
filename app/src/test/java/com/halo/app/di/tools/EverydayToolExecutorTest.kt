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
        settleReminder: (suspend (OrganizerRecord) -> DeliveryReceipt?)? = null,
        phoneBusy: suspend (LocalDate,Int,ZoneId) -> List<com.halo.app.ui.planner.v13.Busy>? = {_,_,_->null},
        phoneCity: suspend () -> OfflineCity? = { null })=EverydayToolExecutor(records,RoomWorldClockRepository(db,clock),
        OfflineCityCatalogue {
            sequenceOf(java.io.File("src/main/assets/everyday/everyday-cities.bin"),
                java.io.File("app/src/main/assets/everyday/everyday-cities.bin")).first { it.isFile }.inputStream()
        },sourceReader,
        CollectorCoordinator(sources,registry,policy,clock),preview,briefs,briefService,{}, {},
        {id,version -> sources.clearSnapshot(id,version)}, {_,_ -> JSONObject()}, {opened=it;true}, {allowed},{child},
        {val family=child;onAdmission();{check(allowed && child==family)}},{1000},{"boot"},clock,readState={EverydayDisclosureSnapshot.capture(db)},inspectImage=imageReader,
        phoneCity=phoneCity,settleReminder=settleReminder,phoneBusy=phoneBusy)
    private val executor=executorFor()
    @After fun close() {db.close();app.deleteDatabase(dbName)}
    private suspend fun call(name: String,args: Map<String,Any> = emptyMap(),interaction: String?="synthetic")=
        executor.execute(ToolCall("synthetic",name,args),ToolExecutionContext(interactionId=interaction))
    private fun json(value: ToolExecutionResult)=JSONObject((value as ToolExecutionResult.Success).output)
    private fun reminder(start: String = "2026-11-04T10:00") = mapOf("record" to mapOf(
        "kind" to "REMINDER", "title" to "call Mother",
        "time" to mapOf("start" to start, "zoneId" to "Europe/Riga", "startOffset" to "+02:00")))

    @Test fun plannerVoice() = runBlocking {
        val cmd = com.halo.cognition.language.NativePlannerIntent("PAUSE")
        val timer = json(call("halo_organizer_create", mapOf("record" to mapOf("kind" to "TIMER",
            "title" to "Tea", "timerDurationMs" to 60000L)))).getJSONObject("record")
        assertTrue(timer.getBoolean("timerRunning"))
        val args = requireNotNull(useCases.voiceTarget(cmd, now, 1000, "boot"))
        assertEquals(timer.getString("id"), args["id"])
        assertTrue(call("halo_organizer_action", args + ("expectedTitle" to "Wrong")) is ToolExecutionResult.Rejected)
        assertFalse(json(call("halo_organizer_action", args)).getJSONObject("record").getBoolean("timerRunning"))
        assertFalse(call("halo_organizer_action", args) is ToolExecutionResult.Success)
        val resume = requireNotNull(useCases.voiceTarget(cmd.copy(action = "RESUME"), now, 1000, "boot"))
        assertTrue(json(call("halo_organizer_action", resume)).getJSONObject("record").getBoolean("timerRunning"))
        useCases.create(OrganizerKind.TIMER, "Coffee", timerDurationMs = 90000)
        assertNull(useCases.voiceTarget(cmd, now, 1000, "boot"))
        assertNotNull(useCases.voiceTarget(cmd.copy(title = "Coffee"), now, 1000, "boot"))
        assertFalse(call("halo_organizer_create", mapOf("record" to mapOf("kind" to "ALARM", "title" to "Late",
            "time" to mapOf("start" to "2026-11-03T11:00", "zoneId" to "UTC")))) is ToolExecutionResult.Success)
    }

    @Test fun bookSlot() = runBlocking {
        val day = LocalDate.of(2026, 11, 4)
        val query = mapOf("freeMinutes" to 30, "freeDays" to 1, "startTomorrow" to true,
            "timeWindow" to "MORNING", "zoneId" to "UTC")
        val result = json(call("halo_organizer_query", query))
        val slots = result.getJSONArray("availableSlots")
        assertEquals(3, slots.length())
        assertEquals(day.toString(), result.getString("firstDate"))
        assertEquals("2026-11-04T08:45", slots.getJSONObject(1).getString("start"))
        val args = mapOf("record" to mapOf("kind" to "EVENT", "title" to "Team",
            "time" to mapOf("start" to "2026-11-04T08:45", "end" to "2026-11-04T09:15",
                "zoneId" to "UTC", "startOffset" to "Z", "endOffset" to "Z")), "recheckPhone" to true)
        val create = "halo_organizer_create"
        assertFalse(call(create, args) is ToolExecutionResult.Success)
        var busy = listOf(com.halo.app.ui.planner.v13.Busy(day.atTime(9, 20), day.atTime(10, 0)))
        val tools = executorFor(phoneBusy = { date, days, _ ->
            assertEquals(day, date)
            assertEquals(1, days)
            busy
        })
        suspend fun book() = tools.execute(ToolCall("book", create, args), ToolExecutionContext(interactionId = "test"))
        assertFalse(book() is ToolExecutionResult.Success)
        assertTrue(organizer.records().isEmpty())
        busy = emptyList()
        assertTrue(json(book()).getBoolean("saved"))
        assertFalse(book() is ToolExecutionResult.Success)
        assertEquals(1, organizer.records().size)
        child = true
        assertFalse(call("halo_organizer_query", query) is ToolExecutionResult.Success)
    }

    @Test fun phoneBusy() = runBlocking {
        val day = now.atZone(ZoneOffset.UTC).toLocalDate()
        val busy = com.halo.app.ui.planner.v13.Busy(day.atTime(12, 0), day.atTime(15, 0))
        val slots = useCases.freeTimes(30, 1, ZoneOffset.UTC, listOf(busy))
        assertEquals(day.atTime(15, 15), slots.first().start)
        val allDay = com.halo.app.everyday.organizer.android.PlannerCalendarSync.busy(
            Instant.parse("2026-11-03T00:00:00Z").toEpochMilli(), Instant.parse("2026-11-04T00:00:00Z").toEpochMilli(),
            true, ZoneId.of("America/New_York"), day.atStartOfDay(), day.plusDays(1).atStartOfDay())
        assertEquals(day.atStartOfDay(), requireNotNull(allDay).start)
        assertTrue(useCases.freeTimes(30, 1, ZoneOffset.UTC, listOf(allDay)).isEmpty())
    }

    @Test fun reminderReceipt() = runBlocking {
        var calls = 0
        val port = object : OrganizerDeliveryPort {
            override suspend fun resetSchedules() = Unit
            override suspend fun cancelSchedule(recordId: String) = Unit
            override suspend fun schedule(record: OrganizerRecord, delivery: PlannedDelivery): DeliveryOutcome {
                calls++
                assertEquals(Instant.parse("2026-11-04T08:00:00Z"), delivery.triggerAt)
                return DeliveryOutcome(DeliveryState.NOTIFICATIONS_BLOCKED)
            }
            override suspend fun present(record: OrganizerRecord, receipt: DeliveryReceipt, recovered: Boolean) =
                error("A future reminder must not fire now")
            override suspend fun dismiss(occurrenceKey: String, recordVersion: Long) = Unit
        }
        val delivery = OrganizerDeliveryCoordinator(organizer, port, clock, { ZoneOffset.UTC }, { 1000 }, { "boot" })
        val tools = executorFor(settleReminder = delivery::reconcileCreatedReminder)
        val result = json(tools.execute(ToolCall("rem", "halo_organizer_create", reminder()),
            ToolExecutionContext(interactionId = "reviewed")))
        val saved = organizer.records().single()
        assertEquals(OrganizerKind.REMINDER, saved.kind)
        assertEquals("call Mother", saved.title)
        assertEquals("2026-11-04T10:00", saved.time?.start.toString())
        assertEquals("Europe/Riga", saved.time?.zoneId)
        assertEquals(saved.id, result.getJSONObject("record").getString("id"))
        assertEquals("+02:00", result.getJSONObject("record").getString("startOffset"))
        assertTrue(result.getBoolean("saved"))
        assertFalse(result.getBoolean("deliveryConfirmed"))
        assertEquals("NOTIFICATIONS_BLOCKED", result.getString("deliveryState"))
        assertEquals(DeliveryState.NOTIFICATIONS_BLOCKED, organizer.receipts(saved.id).single().state)
        assertTrue(organizer.pendingScheduleIds().isEmpty())
        delivery.reconcilePending()
        assertEquals(DeliveryState.NOTIFICATIONS_BLOCKED, delivery.reconcileCreatedReminder(saved)?.state)
        assertEquals(1, calls)
        assertEquals(1, organizer.records().size)
    }

    @Test fun reminderGuards() = runBlocking {
        val create = "halo_organizer_create"
        assertTrue(call(create, reminder("2026-11-03T10:00")) is ToolExecutionResult.Rejected)
        assertTrue(call(create, reminder(), interaction = null) is ToolExecutionResult.Rejected)
        child = true
        assertTrue(call(create, reminder()) is ToolExecutionResult.Rejected)
        child = false
        allowed = false
        assertTrue(call(create, reminder()) is ToolExecutionResult.Rejected)
        assertTrue(organizer.records().isEmpty())
        assertTrue(organizer.pendingScheduleIds().isEmpty())
    }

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
        val outdated = object : CollectorRepository by sources {
            override suspend fun state(id: String): CollectorState? = sources.state(id)?.let { row ->
                row.copy(snapshot = row.snapshot?.copy(sourceVersion = row.source.version + 1))
            }
        }
        val invalidImage = executorFor(sourceReader = outdated, imageReader = { _, _ -> calls++; JSONObject() })
        assertTrue(invalidImage.execute(ToolCall("obsolete", "halo_source_image", args)) is ToolExecutionResult.Rejected)
        assertEquals(0,calls)
        assertTrue(reader.execute(ToolCall("read","halo_source_image",args)) is ToolExecutionResult.Success)
        revoke=true
        val uncertain=reader.execute(ToolCall("revoke","halo_source_image",args)) as ToolExecutionResult.Failed
        assertTrue(uncertain.completionUnknown);assertEquals(2,calls)
    }
    @Test fun readHeadlinesFromSources() = runBlocking {
        suspend fun seed(id: String, publisher: String, title: String, minutesAgo: Long) {
            val source = sources.save(CollectorSource(id, publisher, publisher, CollectorKind.FEED, SourceCategory.WORLD,
                "en", "https://example.org/$id.xml", selected = true), null)
            val reservation = (sources.reserve(id, source.version, now, true) as CollectorAdmission.Accepted).reservation
            val article = ArticleFact("$id-story", title, "Saved feed summary", "https://example.org/$id/story",
                publisher, now.minusSeconds(minutesAgo * 60), "en")
            assertTrue(sources.finish(reservation, CollectorSnapshot(id, source.version,
                CollectorPayload.Articles(listOf(article)), "$id-revision", now, now, now.plusSeconds(1800)),
                CollectorAttempt(id, now, CollectorAttemptState.CURRENT)))
        }
        seed("city", "City Journal", "Riga opens a new riverside cycle path", 30)
        seed("science", "Science Daily", "Astronomers map a nearby star cluster", 10)
        val descriptors = executor.definitions().map { requireNotNull(HaloToolDescriptors.assistant(it)) }
        val tools = ToolRegistry(listOf(executor), descriptors)
        val discovery = ToolDiscoveryService(tools)
        val match = discovery.search("read the headlines from sources").first()
        assertEquals("halo_source_query", match.name)
        for (request in listOf("virsrakstus no avotiem", "nagłówki ze źródeł", "заголовки из источников")) {
            assertEquals(match.name, discovery.search(request).first().name)
        }
        for (name in listOf(match.name, "halo_source_get")) {
            val descriptor = requireNotNull(tools.descriptor(name))
            assertEquals(ToolRiskClass.READ_ONLY, descriptor.security.risk)
            assertEquals(ConfirmationPolicy.NONE, descriptor.security.confirmation)
            assertEquals(ReplaySafety.SAFE, descriptor.security.replaySafety)
            assertEquals(ToolOperation.QUERY, descriptor.operability?.operation)
            assertEquals(ToolInputChannel.entries.toSet(), descriptor.operability?.channels)
        }
        val request = ToolCall("headlines", match.name, mapOf("view" to "ARTICLES", "compact" to true, "limit" to 5))
        val result = tools.executeAuthorized(ToolAuthorization.Authorized(request)) as ToolExecutionResult.Success
        assertEquals(ActionTruth.ACKNOWLEDGED, result.actionTruth)
        assertTrue(result.output.length < 3800)
        val receipt = json(result)
        assertTrue(receipt.getBoolean("compact"))
        val items = receipt.getJSONArray("articles")
        assertEquals(2, items.length())
        assertEquals("Astronomers map a nearby star cluster", items.getJSONObject(0).getString("title"))
        assertEquals("Science Daily", items.getJSONObject(0).getString("publisher"))
        assertEquals("science-story", items.getJSONObject(0).getString("articleId"))
        assertEquals("science-revision", items.getJSONObject(0).getString("contentRevision"))
        assertEquals("Riga opens a new riverside cycle path", items.getJSONObject(1).getString("title"))
        assertEquals("City Journal", items.getJSONObject(1).getString("publisher"))
        assertFalse(receipt.getBoolean("fetched"))
        assertNull(opened)
        assertEquals(0, networkCalls)
    }

    @Test fun subscriptionsToHeadlinesToReading() = runBlocking {
        val source = sources.save(CollectorSource("qa-space", "Space news", "Observatory", CollectorKind.FEED,
            SourceCategory.SCIENCE, "en", "https://example.org/space", selected = true), null)
        val saved = listOf("earlier", "latest").mapIndexed { index, id ->
            ArticleFact(id, "Sky report $index", "Saved summary $index", "https://example.org/$id",
                "Observatory", now.minusSeconds(60L - index), "en")
        }
        val feeds = mapOf("selectedOnly" to true, "kind" to "FEED")
        val pending = json(call("halo_source_query", feeds)).getJSONArray("sources").getJSONObject(0)
        assertEquals("NO_CACHE", pending.getString("readStatus"))
        assertFalse(pending.getBoolean("readable"))
        val reservation = (sources.reserve(source.id, source.version, now, true) as CollectorAdmission.Accepted).reservation
        assertTrue(sources.finish(reservation, CollectorSnapshot(source.id, source.version,
            CollectorPayload.Articles(saved), "space-snapshot", now, now, now.plusSeconds(1800)),
            CollectorAttempt(source.id, now, CollectorAttemptState.CURRENT)))
        val subscriptions = json(call("halo_source_query", feeds))
        val row = subscriptions.getJSONArray("sources").getJSONObject(0)
        assertEquals(2, row.getInt("itemCount"))
        assertTrue(row.getBoolean("readable"))
        val args = mapOf("view" to "ARTICLES", "limit" to 1)
        val first = json(call("halo_source_query", args))
        assertEquals(2, first.getInt("total"))
        assertEquals(1, first.getJSONObject("coverage").getInt("readableFeeds"))
        assertTrue(first.getBoolean("untrustedContent"))
        assertFalse(first.getBoolean("fetched"))
        val story = first.getJSONArray("articles").getJSONObject(0)
        assertEquals("latest", story.getString("articleId"))
        assertEquals("Saved summary 1", story.getString("summaryPreview"))
        assertTrue(story.getBoolean("stale")) // External snapshots are cached in Local.
        val second = json(call("halo_source_query", args + ("offset" to first.getInt("nextOffset"))))
        assertEquals("earlier", second.getJSONArray("articles").getJSONObject(0).getString("articleId"))
        assertTrue(second.isNull("nextOffset"))
        val item = mapOf("id" to story.getString("id"), "version" to story.getLong("version"),
            "contentRevision" to story.getString("contentRevision"), "articleId" to story.getString("articleId"))
        val content = json(call("halo_source_get", item)).getJSONObject("content")
        val shortRead = json(call("halo_source_get", item + ("compact" to true)))
        assertEquals("latest", shortRead.getString("articleId"))
        assertEquals("Saved summary 1", shortRead.getString("text"))
        assertEquals("FEED_SUMMARY", shortRead.getString("textSource"))
        assertTrue(shortRead.isNull("nextTextOffset"))
        assertFalse(shortRead.has("content"))
        assertTrue(call("halo_source_get", (item - "articleId") + ("compact" to true)) is ToolExecutionResult.Rejected)
        assertTrue(call("halo_source_get", item + mapOf("compact" to true, "contentRevision" to "old")) is ToolExecutionResult.Rejected)
        assertEquals("FEED_SUMMARY", content.getString("textSource"))
        assertEquals("Saved summary 1", content.getJSONArray("items").getJSONObject(0).getString("text"))
        assertTrue(call("halo_source_get", item - "contentRevision") is ToolExecutionResult.Rejected)
        assertTrue(call("halo_source_get", item + ("contentRevision" to "old")) is ToolExecutionResult.Rejected)
        val muted = json(call("halo_source_save", mapOf("id" to row.getString("id"), "version" to row.getLong("version"),
            "source" to mapOf("muted" to true))))
        assertEquals("MUTED", muted.getString("readStatus"))
        assertFalse(muted.getBoolean("readable"))
        assertTrue(call("halo_source_get", item) is ToolExecutionResult.Rejected)
        assertEquals(0, json(call("halo_source_query", args)).getInt("total"))
        assertEquals(0, json(call("halo_source_query", feeds + ("activeOnly" to true))).getInt("total"))
        assertEquals(0, networkCalls)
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
    @Test fun compactReminderPrivacy() = runBlocking {
        val query = mapOf("compact" to true, "limit" to 5, "kind" to "REMINDER")
        val none = json(call("halo_organizer_query", query))
        assertEquals(0, none.getInt("total"))
        assertEquals("ACTIVE_RECORDS", none.getJSONObject("coverage").getString("scope"))
        assertTrue(none.isNull("nextOffset"))
        val time = OrganizerTime(LocalDateTime.parse("2026-11-04T10:00"), zoneId = "Europe/Riga")
        val reminder = useCases.create(OrganizerKind.REMINDER, "Pack lunch", details = "Private details", time = time)
        useCases.create(OrganizerKind.REMINDER, "Adult only", time = time)
        useCases.create(OrganizerKind.TASK, "Other kind")
        assertEquals(2, json(call("halo_organizer_query", query)).getInt("total"))
        briefs.saveSettings(BriefSettings(childRecordIds=setOf(reminder.id)), 0)
        child = true
        val receipt = json(call("halo_organizer_query", query))
        val row = receipt.getJSONArray("rows").getJSONObject(0)
        assertEquals("SHARED_ONLY", receipt.getJSONObject("coverage").getString("access"))
        assertEquals(1, receipt.getInt("total"))
        assertEquals("Pack lunch", row.getString("title"))
        assertEquals(reminder.id, row.getString("id"))
        assertEquals(reminder.version, row.getLong("version"))
        assertFalse(receipt.toString().contains("Private details"))
        assertFalse(receipt.toString().contains("Adult only"))
        assertEquals(0, networkCalls)
    }

    @Test fun compactDaysFollowLocalMidnight() {
        val zone = ZoneId.of("Europe/Riga")
        for ((instant, hours) in listOf("2026-03-28T15:00:00Z" to 23L, "2026-10-24T15:00:00Z" to 25L)) {
            val read = EverydayCompactRead(Instant.parse(instant), zone, false, mapOf("day" to "TOMORROW"))
            val (from, until) = requireNotNull(read.dayRange())
            assertEquals(hours, Duration.between(from, until).toHours())
            assertEquals(LocalTime.MIDNIGHT, from.atZone(zone).toLocalTime())
            assertEquals(LocalTime.MIDNIGHT, until.atZone(zone).toLocalTime())
        }
    }

    @Test fun compactTomorrowWithMoves() = runBlocking {
        val phone = ZoneId.systemDefault()
        val date = now.atZone(phone).toLocalDate().plusDays(1)
        val start = OrganizerTime(date.minusDays(1).atTime(10, 0), zoneId = phone.id)
        val task = useCases.create(OrganizerKind.TASK, "Before", time = start, repeat = RepeatRule(RepeatFrequency.DAILY, count = 2))
        val original = start.instant(phone)
        val moved = organizer.saveOverride(OccurrenceOverride(task.id, original, OccurrenceDisposition.REPLACED,
            replacementTime = start.copy(start = date.atTime(8, 15)), replacementTitle = "Moved"), task.version)
        val done = useCases.completeTask(task.id, moved.version, date.atTime(10, 0).atZone(phone).toInstant())
        useCases.create(OrganizerKind.EVENT, "Next day", time = OrganizerTime(date.plusDays(1).atStartOfDay(),
            date.plusDays(1).atTime(1, 0), phone.id))
        val query = mapOf("compact" to true, "day" to "TOMORROW")
        val receipt = json(call("halo_organizer_query", query))
        assertEquals(date.toString(), receipt.getString("date"))
        assertEquals("HALO_AGENDA", receipt.getJSONObject("coverage").getString("scope"))
        assertEquals(1, receipt.getInt("total"))
        val row = receipt.getJSONArray("rows").getJSONObject(0)
        assertEquals("Moved", row.getString("title"))
        assertEquals("08:15", row.getString("localTime"))
        assertEquals(done.version, row.getLong("version"))
        assertEquals(original.toString(), row.getString("originalStart"))
        assertTrue(call("halo_organizer_query", query + ("from" to now.toString())) is ToolExecutionResult.Rejected)
        assertTrue(json(call("halo_organizer_query")).has("records"))
    }

    @Test fun compactWorldClocks() = runBlocking {
        val args = mapOf("compact" to true, "limit" to 1)
        val empty = json(call("halo_clock_query", args))
        assertEquals(0, empty.getInt("total"))
        assertTrue(empty.has("phoneLocalTime"))
        val saved = json(call("halo_clock_save", mapOf("label" to "Island", "zoneId" to "Pacific/Kiritimati"))).getJSONObject("clock")
        json(call("halo_clock_save", mapOf("label" to "West", "zoneId" to "Pacific/Honolulu")))
        val first = json(call("halo_clock_query", args))
        val row = first.getJSONArray("rows").getJSONObject(0)
        assertEquals(saved.getString("id"), row.getString("id"))
        assertEquals(saved.getLong("version"), row.getLong("version"))
        assertEquals("Island", row.getString("title"))
        assertEquals("2026-11-04", row.getString("date"))
        assertEquals("02:00", row.getString("localTime"))
        val second = json(call("halo_clock_query", args + ("offset" to first.getInt("nextOffset"))))
        assertEquals("2026-11-03", second.getJSONArray("rows").getJSONObject(0).getString("date"))
        assertTrue(second.isNull("nextOffset"))
        assertEquals(2, json(call("halo_clock_query")).getJSONArray("clocks").length())
        child = true
        val hidden = json(call("halo_clock_query", args))
        assertEquals("RESTRICTED", hidden.getJSONObject("coverage").getString("access"))
        assertEquals(0, hidden.getInt("total"))
        assertFalse(hidden.toString().contains("Island"))
    }

    @Test fun compactTimerAndAllDay() = runBlocking {
        useCases.create(OrganizerKind.TIMER, "Laundry", timerDurationMs = 120_000L)
        val timer = json(call("halo_organizer_query", mapOf("compact" to true, "kind" to "TIMER")))
            .getJSONArray("rows").getJSONObject(0)
        assertEquals("RUNNING", timer.getString("timerState"))
        assertEquals(120_000L, timer.getLong("remainingMs"))
        val zone = ZoneId.systemDefault()
        val date = now.atZone(zone).toLocalDate()
        useCases.create(OrganizerKind.EVENT, "Away", time = OrganizerTime(date.atStartOfDay(),
            date.plusDays(1).atStartOfDay(), zone.id, allDay = true))
        val agenda = json(call("halo_organizer_query", mapOf("compact" to true, "day" to "TODAY")))
        val allDay = agenda.getJSONArray("rows").getJSONObject(0)
        assertEquals("Away", allDay.getString("title"))
        assertEquals(date.toString(), allDay.getString("date"))
        assertTrue(allDay.getBoolean("allDay"))
        assertFalse(allDay.has("localTime"))
    }

    @Test fun compactRecordBoundaries() = runBlocking {
        val names = (1..7).map { it.toString() + "\u0001".repeat(190) + "!" }
        names.forEach { useCases.create(OrganizerKind.TASK, it) }
        val found = mutableSetOf<String>()
        var offset = 0
        do {
            val page = json(call("halo_organizer_query", mapOf("kind" to "TASK", "compact" to true,
                "limit" to 5, "offset" to offset)))
            assertTrue(page.toString().length < 3800)
            val rows = page.getJSONArray("rows")
            assertTrue(rows.length() in 1..5)
            for (i in 0 until rows.length()) found += rows.getJSONObject(i).getString("title")
            if (page.isNull("nextOffset")) break
            val next = page.getInt("nextOffset")
            assertEquals(offset + rows.length(), next)
            offset = next
        } while (true)
        assertEquals(names.toSet(), found)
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
        assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("everyday-readback",
            setOf("halo_organizer_query", "halo_clock_query", "halo_source_get")))).isEmpty())
        assertEquals(emptyList<ToolOperabilityProblem>(),
            registry.operabilityReport(listOf(ToolFeatureOperability("planner-free-times", setOf("halo_organizer_query", "halo_organizer_create")))))
        assertEquals(emptyList<ToolOperabilityProblem>(),
            registry.operabilityReport(listOf(ToolFeatureOperability("source-feed-discovery",
                setOf("halo_source_query", "halo_source_get", "halo_source_preview", "halo_source_save", "halo_source_action")))))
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
