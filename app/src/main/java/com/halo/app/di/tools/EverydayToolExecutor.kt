package com.halo.app.di.tools

import com.halo.app.everyday.EverydayWriteAuthority
import com.halo.app.everyday.organizer.*
import com.halo.app.everyday.collectors.*
import com.halo.app.everyday.briefing.*
import com.halo.app.everyday.presentation.*
import com.halo.app.data.everyday.OrganizerCodec
import com.halo.app.data.everyday.BriefCodec
import com.halo.app.data.everyday.CollectorCodec
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.runtime.cognition.ui.UiConsequenceHint
import com.halo.runtime.cognition.ui.UiTargetPreview
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.*
import org.json.*
import java.time.*
import java.util.UUID

/** Runtime adapter only: repositories/services remain the sole mutation, scheduling and network owners. */
class EverydayToolExecutor(
    private val organizer: OrganizerUseCases,
    private val clocks: WorldClockRepository,
    private val cities: OfflineCityCatalogue,
    private val sources: CollectorRepository,
    private val coordinator: CollectorCoordinator,
    private val preview: CollectorPreview,
    private val briefs: BriefRepository,
    private val briefService: EverydayBriefService,
    private val readBrief: suspend (String)->Unit,
    private val stopReading: ()->Unit,
    private val clearSource: suspend (String,Long)->Unit,
    private val widgetAction: suspend (String,Map<String,Any?>)->JSONObject,
    private val open: suspend (EverydayTarget)->Boolean,
    private val canAccess: ()->Boolean,
    private val kids: ()->Boolean,
    private val authority: ()->(()->Unit),
    private val elapsedMs: ()->Long,
    private val bootId: ()->String,
    private val clock: Clock = Clock.systemUTC(),
    private val power: ()->Boolean = {false},
    private val ready: suspend ()->Unit = {},
    private val readState: (suspend ()->Any)? = null,
    private val articleContent: (String?) -> ArticleContent? = { null },
    private val inspectImage: suspend (ArticleImage, String) -> JSONObject = { _, _ -> error("Vision is not available") },
    private val dayContext: suspend (Map<String, Any?>) -> JSONObject = { error("Day context is not available") },
    private val localFactContent: suspend (LocalFact) -> String? = { null },
    private val plannerStorage: com.halo.sdk.runtime.Storage? = null,
    private val todayOverview: suspend (Instant?) -> JSONObject = { error("Today is not available") },
    private val receiptTotals: suspend (String, String) -> JSONObject = { _, _ -> error("Library totals are unavailable") },
    private val examSchedule: suspend (LocalDate, List<Pair<String, Long>>) -> Pair<StudyExamSchedule, List<OrganizerLink>> =
        { date, lessons -> require(lessons.isEmpty()); StudyExamSchedule(date, emptyList()) to emptyList() },
    private val knowledge: () -> OfflineKnowledge = { error("Offline knowledge is unavailable") },
    private val keepArticle: (suspend (SavedArticleIdentity) -> com.halo.app.data.workspace.WorkspaceContinuityItem)? = null,
    private val phoneCity: suspend () -> OfflineCity? = { null },
    private val phoneBusy: suspend (LocalDate, Int, ZoneId) -> List<com.halo.app.ui.planner.v13.Busy>? = { _, _, _ -> null },
    private val settleReminder: (suspend (OrganizerRecord) -> DeliveryReceipt?)? = null,
) : ToolExecutor, ToolPreflightProvider {
    override fun definitions() = EverydayToolContracts.definitions.filter { it.name != "halo_source_keep_article" || keepArticle != null }
    override suspend fun preflight(toolCall: ToolCall): ToolPreflightResult {
        val settings = when (toolCall.functionName) {
            "halo_today_weather_city" -> toolCall.arguments
            "halo_source_save" -> toolCall.arguments["source"] as? Map<*, *>
            else -> null
        }
        val preview = if (settings?.get("usePhoneLocation") == true) {
            val follows = settings["followPhoneLocation"] == true
            UiTargetPreview(appLabel = "halo", packageName = null,
                action = if (follows) "Follow phone location" else "Match the phone location to a city once",
                targetLabel = if (follows) "Updates the matched city whenever you open halo" else null,
                role = null, region = null, consequence = UiConsequenceHint.PERMISSION_LIKE)
        } else null
        return ToolPreflightResult.Validated(toolCall, preview = preview)
    }

    override suspend fun execute(toolCall: ToolCall)=execute(toolCall,ToolExecutionContext())
    override suspend fun execute(toolCall: ToolCall,context: ToolExecutionContext): ToolExecutionResult = withContext(Dispatchers.IO) {
        var mutationStarted=false
        fun rejected(kind: ToolRejectionKind)=ToolExecutionResult.Rejected(toolCall.id,toolCall.functionName,
            "Everyday action unavailable or changed. Read the exact current record/source/configuration and review again; never replay an uncertain mutation.",kind)
        try {
            val definition=definitions().find {it.name==toolCall.functionName} ?: return@withContext rejected(ToolRejectionKind.TOOL_UNKNOWN)
            EverydayToolContracts.validate(toolCall.arguments,definition.parameters)
            ready()
            if(!canAccess()) return@withContext rejected(ToolRejectionKind.PERMISSION_REQUIRED)
            val check=authority();check()
            val child=kids()
            val a=toolCall.arguments
            val childAction=toolCall.functionName=="halo_everyday_open" || toolCall.functionName=="halo_brief_action" && a["action"] in setOf("BUILD","READ","STOP")
            if(child && (toolCall.functionName.startsWith("halo_knowledge_") ||
                    toolCall.functionName == "halo_organizer_query" && "freeMinutes" in a ||
                    toolCall.functionName in setOf("halo_library_receipt_totals", "halo_widget_query", "halo_day_context", "halo_today_overview", TODAY_WEATHER_READ_TOOL, "halo_planner_calendars") ||
                    toolCall.functionName !in EverydayToolContracts.queries && !childAction)) return@withContext rejected(ToolRejectionKind.PERMISSION_REQUIRED)
            if(toolCall.functionName !in EverydayToolContracts.queries && context.interactionId.isNullOrBlank()) return@withContext rejected(ToolRejectionKind.PERMISSION_REQUIRED)
            val disclosure=if(toolCall.functionName in EverydayToolContracts.queries || toolCall.functionName=="halo_brief_action" && a["action"] in setOf("BUILD","READ"))
                com.halo.app.everyday.EverydayReadAuthority.capture() else null
            val canonical=if(disclosure!=null) readDisclosureState() else null
            val result=EverydayWriteAuthority.run(check) {
                // Registry descriptors authorize execution and produce content-free traces. This adapter never parses chat text.
                mutationStarted=toolCall.functionName !in EverydayToolContracts.queries && toolCall.functionName !in setOf("halo_source_preview","halo_everyday_open")
                dispatch(toolCall.functionName,a,child) { mutationStarted = true }
            }
            val encoded=result.toString()
            if(disclosure!=null) check(readDisclosureState()==canonical) {"Everyday disclosure authority changed"}
            check();ensureActive()
            disclosure?.let(com.halo.app.everyday.EverydayReadAuthority::requireCurrent)
            val truth = when (toolCall.functionName) {
                in EverydayToolContracts.queries -> ActionTruth.ACKNOWLEDGED
                "halo_everyday_open", "halo_widget_pin" -> {
                    if (!result.optBoolean(if (toolCall.functionName == "halo_everyday_open") "dispatched" else "requested")) {
                        return@withContext ToolExecutionResult.Failed(toolCall.id, toolCall.functionName,
                            "Android or Halo did not accept the requested handoff.", code = "EVERYDAY_HANDOFF_UNAVAILABLE")
                    }
                    ActionTruth.DISPATCHED
                }
                "halo_brief_action" -> if (a["action"] in setOf("READ", "STOP")) ActionTruth.DISPATCHED else ActionTruth.CONFIRMED
                "halo_source_action" -> when (a["action"]) {
                    "CANCEL" -> ActionTruth.DISPATCHED
                    "REFRESH" -> if (result.optBoolean("admitted") &&
                        result.optLong("version", -1) == a.long("version") &&
                        result.optString("attempt") in setOf("CURRENT", "NOT_MODIFIED"))
                        ActionTruth.CONFIRMED else ActionTruth.ACKNOWLEDGED
                    else -> ActionTruth.CONFIRMED
                }
                else -> ActionTruth.CONFIRMED
            }
            ToolExecutionResult.Success(toolCall.id,toolCall.functionName,encoded,truth)
        } catch(cancelled: CancellationException) { throw cancelled }
        catch(error: Exception) {
            when {
                error is PhoneCityUnavailable -> ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName,
                    "No nearby city could be read from the phone. Check Android location access or choose a city by name.",
                    ToolRejectionKind.RESOURCE_UNAVAILABLE)
                mutationStarted && toolCall.functionName == "halo_source_image" -> ToolExecutionResult.Failed(toolCall.id,toolCall.functionName,
                    "Image analysis could not be confirmed or disclosed. Do not automatically repeat a potentially billed request.", completionUnknown=true,code="SOURCE_IMAGE_UNCERTAIN")
                toolCall.functionName == "halo_source_get" && (error is CollectorConflict || error is IllegalArgumentException) ->
                    ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName,
                        "The saved item or its version is unavailable. Use halo_source_query to check readStatus and get the current id, version and contentRevision. Do not refresh automatically.",
                        if (error is CollectorConflict) ToolRejectionKind.RESOURCE_UNAVAILABLE else ToolRejectionKind.INVALID_ARGUMENTS)
                error is SlotUnavailable -> ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName,
                    "This time or its calendar access changed. Check availability again before booking.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                error is OrganizerConflict || error is CollectorConflict -> rejected(ToolRejectionKind.RESOURCE_UNAVAILABLE)
                error is IllegalArgumentException -> rejected(ToolRejectionKind.INVALID_ARGUMENTS)
                mutationStarted -> ToolExecutionResult.Failed(toolCall.id,toolCall.functionName,
                    "Everyday outcome is unknown. Read the exact current state before continuing; do not repeat this mutation.",completionUnknown=true,code="EVERYDAY_UNCERTAIN")
                else -> rejected(ToolRejectionKind.RESOURCE_UNAVAILABLE)
            }
        }
    }

    private suspend fun readDisclosureState(): Any = readState?.invoke() ?: Triple(briefs.settings().version,
        sources.states().map {it.source.id to it.source.version}.sortedBy {it.first},
        organizer.repository.records(true).map {it.id to it.version}.sortedBy {it.first})

    private class PhoneCityUnavailable : IllegalStateException()

    private suspend fun requirePhoneCity(): OfflineCity = phoneCity() ?: throw PhoneCityUnavailable()

    private suspend fun record(id: String,child: Boolean): OrganizerRecord {
        val value=requireNotNull(organizer.repository.get(id))
        if(child) require(value.deletedAt==null && id in briefs.settings().childRecordIds)
        return value
    }
    private suspend fun source(id: String,version: Long,child: Boolean,content: Boolean=false): CollectorState {
        val value=requireNotNull(sources.state(id));if(value.source.version!=version) throw CollectorConflict("Source changed")
        if(child) require(value.source.childApproved && value.source.external)
        if(content || child) require(value.source.selected && value.source.enabled && !value.source.muted)
        return value
    }
    private suspend fun dispatch(name: String,a: Map<String,Any?>,child: Boolean, effectStarted: () -> Unit): JSONObject {
        fun id()=a.string("id")
        fun version()=a.long("version")
        return when(name) {
            "halo_library_receipt_totals" -> receiptTotals(a.string("merchant"), a.string("month"))
            "halo_today_overview" -> todayOverview(a.optionalString("reportAt")?.let(Instant::parse))
            TODAY_WEATHER_READ_TOOL -> readSavedTodayWeather(sources.states(), clock.instant())
            "halo_today_weather_city" -> {
                val usePhone = a["usePhoneLocation"] == true
                val followPhone = a["followPhoneLocation"] == true
                require(usePhone != ("cityId" in a))
                require(!followPhone || usePhone)
                val city = if (usePhone) requirePhoneCity() else requireNotNull(cities.get(a.string("cityId")))
                val saved = setTodayWeatherCity(sources, city, version(), followPhone)
                JSONObject().put("id", saved.id).put("city", city.name).put("version", saved.version)
                    .put("followPhoneLocation", saved.followPhoneLocation)
            }
            "halo_day_context" -> dayContext(a)
            "halo_organizer_query" -> {
                if (a.keys.any { it in setOf("freeMinutes", "freeDays", "zoneId", "startTomorrow", "timeWindow") }) {
                    require(a.keys - setOf("startTomorrow", "timeWindow") == setOf("freeMinutes", "freeDays", "zoneId"))
                    val zone = ZoneId.of(a.string("zoneId"))
                    require(!child)
                    val asOf = clock.instant()
                    val days = a.long("freeDays").toInt()
                    val tomorrow = a["startTomorrow"] == true
                    val window = com.halo.app.ui.planner.v13.PlannerWindow.valueOf(a.optionalString("timeWindow") ?: "ANY")
                    val first = asOf.atZone(zone).toLocalDate().plusDays(if (tomorrow) 1L else 0L)
                    val busy = phoneBusy(first, days, zone)
                    val slots = organizer.freeTimes(a.long("freeMinutes"), days, zone, busy.orEmpty(), asOf, tomorrow, window)
                    return JSONObject().put("firstDate", first.toString()).put("timeWindow", window.name)
                        .put("phoneBusyChecked", busy != null).put("zoneId", zone.id).put("availableSlots", JSONArray(slots.map {
                        JSONObject().put("start", it.start.toString()).put("end", it.end.toString())
                    }))
                }
                val offset=a.optionalLong("offset")?.toInt() ?: 0
                val kinds=a.optionalString("kind")?.let {setOf(OrganizerKind.valueOf(it))} ?: OrganizerKind.entries.toSet()
                val grants=if(child) briefs.settings().childRecordIds else null
                val calendar=a.optionalString("calendar")?.let(OrganizerCalendar::valueOf)
                fun visible(row: OrganizerRecord) = (grants == null || row.id in grants) && (calendar == null || row.calendar == calendar)
                val zone = ZoneId.systemDefault()
                val compact = if (a["compact"] == true) EverydayCompactRead(clock.instant(), zone, child, a) else null
                require(compact != null || "day" !in a && "limit" !in a)
                val range = compact?.dayRange()
                require(range == null || "from" !in a && "until" !in a)
                if(range != null || a.containsKey("from") || a.containsKey("until")) {
                    val from = range?.first ?: Instant.parse(a.string("from"))
                    val until = range?.second ?: Instant.parse(a.string("until"))
                    require(until>from && Duration.between(from,until).toDays()<=366)
                    val rows=organizer.agenda(from,until,kinds).filter {visible(it.record)}
                    if (compact != null) {
                        val query = a.optionalString("query")?.trim().orEmpty()
                        return compact.agenda(rows.filter { it.record.title.contains(query, ignoreCase = true) }, from, until)
                    }
                    JSONObject().put("occurrences",JSONArray(rows.drop(offset).take(50).map { row ->
                        occurrence(if (child) row.copy(examLessons = emptyList()) else row)
                    }))
                        .put("nextOffset",if(offset+50<rows.size) offset+50 else JSONObject.NULL)
                } else {
                    val rows=organizer.search(a.optionalString("query").orEmpty()).filter {it.kind in kinds && visible(it)}
                        .map {if(child) it.copy(parentId=it.parentId?.takeIf {id -> id in grants.orEmpty()}) else it}
                    if (compact != null) return compact.records(rows, organizer.repository, elapsedMs(), bootId())
                    JSONObject().put("records",JSONArray(rows.drop(offset).take(50).map { summary(it) }))
                        .put("nextOffset",if(offset+50<rows.size) offset+50 else JSONObject.NULL)
                }
            }
            "halo_organizer_get" -> {
                val value=record(id(),child)
                val overrides=organizer.repository.overrides(value.id)
                val disclosed=if(child) value.copy(links=emptyList(),parentId=value.parentId?.takeIf {it in briefs.settings().childRecordIds}, studyExam = null) else value
                JSONObject().put("record",JSONObject(OrganizerCodec.encode(disclosed)))
                    .put("overrides",JSONArray(overrides.take(100).map { JSONObject().put("originalStart",it.originalStart.toString()).put("disposition",it.disposition.name)
                        .put("version",it.version).put("title",it.replacementTitle).put("replacementStart",it.replacementTime?.start?.toString()) }))
                    .put("omittedOverrides",(overrides.size-100).coerceAtLeast(0))
                    .put("deliveries",JSONArray(organizer.repository.receipts(value.id).sortedByDescending {it.updatedAt}.take(20).map { receipt(it) }))
                    .apply {a.optionalString("originalStart")?.let {at -> put("occurrence",occurrence(requireNotNull(OrganizerRecurrence.exact(disclosed,overrides,Instant.parse(at),ZoneId.systemDefault()))))}}
            }
            "halo_organizer_create" -> {
                val p=a.map("record");val kind=OrganizerKind.valueOf(p.string("kind"))
                val start = p.optionalMap("time")?.let(::time)
                // Approval may arrive after the exact proposed instant. Never roll it to the next day.
                if (kind == OrganizerKind.ALARM || kind == OrganizerKind.REMINDER && "repeat" !in p ||
                    kind == OrganizerKind.EVENT && start?.startOffset != null && "repeat" !in p) {
                    require(requireNotNull(start).instant(ZoneId.systemDefault()) > clock.instant())
                }
                val examDate = p.optionalString("examDate")?.let(LocalDate::parse)
                val lessonRefs = p.optionalMaps("examLessons").map { it.string("sessionId") to it.long("version") }
                require(examDate != null || lessonRefs.isEmpty())
                val plan = examDate?.let {
                    require(!child && kind == OrganizerKind.EVENT && requireNotNull(start).instant(ZoneId.systemDefault()) > clock.instant())
                    examSchedule(it, lessonRefs)
                }
                val recheck = a["recheckPhone"] as? Boolean
                if (recheck != null) {
                    require(!child && kind == OrganizerKind.EVENT && plan == null && "repeat" !in p)
                    checkPhoneAvailability(requireNotNull(start), recheck, phoneBusy)
                    EverydayWriteAuthority.requireCurrent()
                }
                val value=organizer.create(kind,p.string("title"),p.optionalString("details").orEmpty(),start,p.optionalMap("repeat")?.let(::repeat),
                    p.optionalString("priority")?.let(TaskPriority::valueOf) ?: TaskPriority.NORMAL,p.optionalString("parentId"),p.optionalLong("notifyBeforeMinutes")?.toInt(),
                    p.optionalLong("timerDurationMs"),(links(p) + plan?.second.orEmpty()).distinct(),p.optionalString("sourceUrl"),p.optionalString("sourceLabel"),
                    p.optionalString("location").orEmpty(),p.optionalLong("leaveBeforeMinutes")?.toInt(),
                    p.optionalString("calendar")?.let(OrganizerCalendar::valueOf) ?: OrganizerCalendar.PERSONAL, studyExam = plan?.first, requireFree = recheck != null)
                val result = saved(value)
                if ((kind == OrganizerKind.REMINDER && value.repeat == null || kind in setOf(OrganizerKind.ALARM, OrganizerKind.TIMER)) && settleReminder != null) {
                    EverydayWriteAuthority.requireCurrent()
                    val receipt = try {
                        settleReminder.invoke(value)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null // The record is already durable. The outbox remains responsible for retries.
                    }
                    if (receipt != null && receipt.recordId == value.id && receipt.recordVersion == value.version) {
                        result.put("deliveryState", receipt.state.name)
                    }
                }
                result
            }
            "halo_organizer_edit" -> {
                val value=organizer.requireCurrent(id(),version());val p=a.map("patch");require(p.isNotEmpty())
                val clear=(a["clear"] as? List<*>)?.filterIsInstance<String>().orEmpty().toSet();require(clear.intersect(p.keys).isEmpty())
                fun <T> field(key: String,current: T?,parse: ()->T): T? = if(key in clear) null else if(key in p) parse() else current
                val next=value.copy(title=p.optionalString("title") ?: value.title,details=p.optionalString("details") ?: value.details,
                    time=field("time",value.time){time(p.map("time"))},repeat=field("repeat",value.repeat){repeat(p.map("repeat"))},
                    parentId=field("parentId",value.parentId){p.string("parentId")},notifyBeforeMinutes=field("notifyBeforeMinutes",value.notifyBeforeMinutes){p.long("notifyBeforeMinutes").toInt()},
                    sourceUrl=field("sourceUrl",value.sourceUrl){p.string("sourceUrl")},sourceLabel=field("sourceLabel",value.sourceLabel){p.string("sourceLabel")},
                    priority=p.optionalString("priority")?.let(TaskPriority::valueOf) ?: value.priority,location=p.optionalString("location") ?: value.location,
                    leaveBeforeMinutes=field("leaveBeforeMinutes",value.leaveBeforeMinutes){p.long("leaveBeforeMinutes").toInt()},
                    calendar=p.optionalString("calendar")?.let(OrganizerCalendar::valueOf) ?: value.calendar,
                    links=if("links" in p) links(p) else value.links)
                saved(organizer.repository.save(next,value.version,a["resetOccurrences"]==true))
            }
            "halo_organizer_action" -> {
                a.optionalString("expectedTitle")?.let { require(organizer.requireCurrent(id(), version()).title == it) }
                val at=a.optionalString("originalStart")?.let(Instant::parse)
                val value=when(a.string("action")) {
                    "COMPLETE" -> organizer.completeTask(id(),version(),at)
                    "REOPEN" -> organizer.reopenTask(id(),version(),at)
                    "CANCEL" -> organizer.cancel(id(),version())
                    "TRASH" -> organizer.repository.delete(id(),version())
                    "RESTORE" -> organizer.repository.restore(id(),version())
                    "PAUSE" -> organizer.pauseTimer(id(),version())
                    "RESUME" -> organizer.resumeTimer(id(),version())
                    else -> organizer.stopTimer(id(),version())
                };saved(value)
            }
            "halo_organizer_occurrence" -> {
                val value=organizer.requireCurrent(id(),version());require(value.repeat!=null)
                val at=Instant.parse(a.string("originalStart"));val exceptions=organizer.repository.overrides(id())
                // Validate against authored slots, including a currently cancelled occurrence being reset.
                require(OrganizerRecurrence.contains(value,at,ZoneId.systemDefault()))
                val action=a.string("action")
                if(action=="RESET") saved(organizer.repository.removeOverride(id(),at,version()))
                else {
                    val prior=exceptions.find {it.originalStart==at}
                    val replacement=a.optionalMap("time")?.let(::time)
                    require(action!="REPLACE" || replacement!=null)
                    saved(organizer.repository.saveOverride(OccurrenceOverride(id(),at,when(action){"REPLACE" -> if(prior?.disposition==OccurrenceDisposition.COMPLETED) OccurrenceDisposition.COMPLETED else OccurrenceDisposition.REPLACED;"COMPLETE" -> OccurrenceDisposition.COMPLETED;else -> OccurrenceDisposition.CANCELLED},
                        replacement ?: prior?.replacementTime,a.optionalString("title") ?: prior?.replacementTitle,prior?.version ?: 1,
                        a.optionalString("details") ?: prior?.replacementDetails,a.optionalString("location") ?: prior?.replacementLocation,a.optionalString("sourceUrl") ?: prior?.sourceUrlOverride),version()))
                }
            }
            "halo_organizer_delivery" -> {
                val target = organizer.requireCurrent(id(),version())
                a.optionalString("expectedTitle")?.let { require(target.title == it) }
                val receipt=requireNotNull(organizer.repository.receipts(id()).find {it.occurrenceKey==a.string("occurrenceKey") && it.recordVersion==version()})
                if(a.string("action")=="SNOOZE") saved(organizer.repository.snoozeDelivery(receipt.occurrenceKey,version(),Duration.ofMinutes(a.long("minutes")),elapsedMs(),bootId())).put("snoozed", receipt.occurrenceKey)
                else JSONObject().put("dismissed",organizer.repository.dismissDelivery(receipt.occurrenceKey,version())).put("occurrenceKey",receipt.occurrenceKey)
            }
            "halo_planner_reschedule" -> saved(organizer.rescheduleEvent(id(), version(), Instant.parse(a.string("originalStart")),
                OrganizerScheduleEdit.valueOf(a.string("operation")), a.long("steps").toInt()))
            "halo_planner_calendars" -> calendarSettings(PlannerCalendarPreferences.read(requireNotNull(plannerStorage)))
            "halo_planner_calendar_appearance" -> {
                val visible = a["visible"] as? Boolean
                val color = a.optionalString("color")?.let(PlannerCalendarColor::valueOf)
                require(visible != null || color != null)
                calendarSettings(PlannerCalendarPreferences.update(requireNotNull(plannerStorage), version(),
                    OrganizerCalendar.valueOf(a.string("calendar")), visible, color))
            }
            "halo_clock_query" -> {
                val rows=if(child) emptyList() else clocks.all()
                if (a["compact"] == true) return EverydayCompactRead(clock.instant(), ZoneId.systemDefault(), child, a).clocks(rows)
                require("offset" !in a && "limit" !in a)
                JSONObject().put("phoneZoneId",ZoneId.systemDefault().id).put("clocks",JSONArray(rows.map {worldClock(it)}))
                    .put("cities",JSONArray(a.optionalString("query")?.let {cities.search(it,limit=20)}.orEmpty().map {city -> JSONObject().put("cityId",city.id).put("label",city.name).put("countryCode",city.countryCode).put("zoneId",city.zoneId).put("latitude",city.latitude).put("longitude",city.longitude)}))
                    .put("cityAttribution",OfflineCityCatalogue.ATTRIBUTION)
            }
            "halo_clock_save" -> {
                require(a.containsKey("id")==a.containsKey("version"))
                val value=WorldClockRecord(a.optionalString("id") ?: UUID.randomUUID().toString(),a.string("label"),a.string("zoneId"))
                JSONObject().put("clock",worldClock(clocks.save(value,a.optionalLong("version")))).put("saved",true)
            }
            "halo_clock_action" -> {
                when(a.string("action")) {
                    "REMOVE" -> JSONObject().put("clock",worldClock(clocks.remove(id(),version()))).put("saved",true)
                    "RESTORE" -> JSONObject().put("clock",worldClock(clocks.restore(id(),version()))).put("saved",true)
                    else -> {val rows=a.maps("clocks");require(rows.map {it.string("id")}.distinct().size==rows.size)
                        clocks.reorder(rows.map {it.string("id")},rows.associate {it.string("id") to it.long("version")});JSONObject().put("saved",true)}
                }
            }
            "halo_source_query" -> SavedSourceDirectory(clock.instant(), power()).query(sources.states(), a, child)
            "halo_knowledge_catalogue" -> JSONObject().put("packs", JSONArray(knowledge().catalogue().map {
                val pack = it.pack
                JSONObject().put("id", pack.id).put("title", pack.title).put("publisher", pack.publisher)
                    .put("url", pack.sourceUrl).put("searchable", pack.searchable)
                    .put("revision", it.snapshot?.revision ?: JSONObject.NULL)
                    .put("retrievedAt", it.snapshot?.retrievedAt ?: JSONObject.NULL)
                    .put("entryCount", it.snapshot?.entries?.size ?: 0)
            }))
            "halo_knowledge_search" -> {
                val hits = knowledge().search(a.string("query"), a.optionalString("packId"), a.optionalString("revision"))
                JSONObject().put("untrustedContent", true).put("matches", JSONArray(hits.map {
                    JSONObject().put("packId", it.pack.id).put("publisher", it.pack.publisher)
                        .put("revision", it.revision).put("retrievedAt", it.retrievedAt)
                        .put("title", it.entry.title).put("text", it.entry.text).put("url", it.entry.url)
                }))
            }
            "halo_knowledge_download" -> {
                val packId = a.string("packId")
                val result = knowledge().download(packId)
                JSONObject().put("id", packId).put("revision", result.revision).put("retrievedAt", result.retrievedAt)
                    .put("entryCount", result.entries.size)
            }
            "halo_source_get" -> {
                val value = source(id(), version(), child, true)
                val cached = value.currentSourceSnapshot()
                val detail = a["articleId"] != null || a["itemId"] != null
                if (detail || (a.optionalLong("offset") ?: 0) > 0) require(a["contentRevision"] != null)
                if (a["contentRevision"] != null && cached?.contentRevision != a["contentRevision"]) {
                    throw CollectorConflict("Saved source content changed")
                }
                require(a["articleId"] == null || cached?.payload is CollectorPayload.Articles)
                require(!detail || (a.optionalLong("offset") ?: 0) == 0L)
                require(a["articleId"] == null || a["itemId"] == null)
                require(detail || (a.optionalLong("textOffset") ?: 0) == 0L)
                require(a["articleId"] != null || (a.optionalLong("imageOffset") ?: 0) == 0L)
                val payload = (cached?.payload as? CollectorPayload.Local)?.takeIf { a["itemId"] != null }?.let { local ->
                    val item = requireNotNull(local.items.find { it.id == a["itemId"] })
                    CollectorPayload.Local(local.items.map { if (it.id == item.id) it.copy(summary = localFactContent(it) ?: it.summary) else it })
                } ?: cached?.payload
                val compact = a["compact"] == true
                if (compact) require(a["articleId"] != null && (a.optionalLong("imageOffset") ?: 0) == 0L)
                val content = SavedSourcePages.read(payload, a, articleContent)
                if (compact) compactArticleReceipt(sourceSummary(value), content)
                else sourceSummary(value).put("content", content)
            }
            "halo_source_keep_article" -> {
                val saved = requireNotNull(keepArticle).invoke(SavedArticleIdentity(id(), version(),
                    a.string("contentRevision"), a.string("articleId")))
                JSONObject().put("objectId", saved.objectId).put("sourceVersion", saved.version)
            }
            "halo_source_preview" -> {
                val value=preview.inspect(a.string("url"),CollectorKind.valueOf(a.string("kind")),a.string("language"))
                val articles = ((value.result as? CollectorFetchResult.Updated)?.payload as? CollectorPayload.Articles)?.items.orEmpty()
                JSONObject().put("validated",value.result is CollectorFetchResult.Updated).put("saved",false).put("title",value.candidate.title)
                    .put("endpoint",value.candidate.endpoint).put("requestedUrl",value.requestedUrl)
                    .put("discoveredFeed",value.discoveredFeed).put("websiteWithoutFeed",value.websiteWithoutFeed)
                    .put("sample",JSONArray(articles.take(3).map { it.title }))
                    .put("untrustedContent",true)
                    .put("result",when(val result=value.result){
                        is CollectorFetchResult.Unavailable -> result.reason
                        is CollectorFetchResult.Updated -> "Preview available"
                        CollectorFetchResult.NotModified -> "No new preview"
                    })
            }
            "halo_source_image" -> {
                val current = source(id(), version(), child, true)
                val snapshot = current.currentSourceSnapshot() ?: throw CollectorConflict("Saved source image changed")
                require(snapshot.contentRevision == a.string("contentRevision"))
                val article = requireNotNull((snapshot.payload as? CollectorPayload.Articles)?.items?.find { it.id == a.string("articleId") })
                val images = articleContent(article.contentKey)?.images ?: article.images
                val image = requireNotNull(images.find { it.assetKey == a.string("assetKey") })
                effectStarted()
                inspectImage(image, a.string("question")).put("sourceId", id()).put("version", version())
                    .put("contentRevision", snapshot.contentRevision).put("articleId", article.id)
            }
            "halo_source_save" -> {
                val p=a.map("source");require(a.containsKey("id")==a.containsKey("version"))
                val old=a.optionalString("id")?.let {source(it,version(),false).source}
                val kind=p.optionalString("kind")?.let(CollectorKind::valueOf) ?: requireNotNull(old).kind
                require(kind.usesCityCoordinates || kind in setOf(CollectorKind.FEED,CollectorKind.ALERTS,CollectorKind.PUBLIC_CALENDAR) || old!=null && "kind" !in p)
                val followRequest = p["followPhoneLocation"] as? Boolean
                val usePhone = p["usePhoneLocation"] == true
                require(followRequest != true || usePhone)
                val phone = if (usePhone) {
                    require(kind.usesCityCoordinates && "place" !in p)
                    requirePhoneCity()
                } else null
                val place = phone?.weatherPlace() ?: p.optionalMap("place")?.let {
                    WeatherPlace(it.string("name"), (it["latitude"] as Number).toDouble(),
                        (it["longitude"] as Number).toDouble(), it.string("zoneId"))
                } ?: old?.place
                val followsPhone = followRequest ?: (!usePhone && "place" !in p && old?.followPhoneLocation == true)
                val endpoint = when (kind) {
                    CollectorKind.WEATHER -> OpenMeteoParser.endpoint(requireNotNull(place))
                    CollectorKind.AIR_QUALITY -> OpenMeteoAirQuality.endpoint(requireNotNull(place))
                    else -> p.optionalString("endpoint") ?: old?.endpoint
                }
                endpoint?.let(CollectorUrlPolicy::validate)
                val next=CollectorSource(old?.id ?: "custom:${UUID.randomUUID()}",p.optionalString("title") ?:
                    if (phone != null && (old == null || old.title == old.place?.name)) phone.name else requireNotNull(old).title,
                    p.optionalString("publisher") ?: old?.publisher ?: if (kind.usesCityCoordinates) "Open-Meteo" else "User-selected source",
                    kind,p.optionalString("category")?.let(SourceCategory::valueOf) ?: old?.category ?: SourceCategory.CUSTOM,
                    p.optionalString("language") ?: old?.language ?: "en",endpoint,
                    if (kind == CollectorKind.AIR_QUALITY) OpenMeteoAirQuality.ATTRIBUTION_URL else old?.attributionUrl,
                    p["selected"] as? Boolean ?: old?.selected ?: false,
                    p["enabled"] as? Boolean ?: old?.enabled ?: true,p["muted"] as? Boolean ?: old?.muted ?: false,p.optionalLong("refreshMinutes")?.toInt() ?: old?.refreshMinutes ?: 60,
                    place,p["childApproved"] as? Boolean ?: (old?.childApproved == true),old?.version ?: 1,
                    followPhoneLocation = followsPhone)
                require(!next.childApproved || old?.childApproved == true && old.endpoint == next.endpoint && old.kind == next.kind) {
                    "Open Source settings and confirm the device screen lock to approve this source for Kids."
                }
                val saved=sources.save(next,old?.version)
                sourceSummary(requireNotNull(sources.state(saved.id))).put("saved",true).put("fetched",false)
            }
            "halo_source_action" -> {
                val value=source(id(),version(),child)
                when(a.string("action")) {
                    "REFRESH" -> {require(value.source.selected && value.source.enabled);val receipt=coordinator.refreshDetailed(id(),manual=true,expectedVersion=value.source.version)
                        receipt.state?.let(::sourceSummary)?.put("admitted",receipt.admitted) ?: JSONObject().put("available",false)}
                    "CANCEL" -> {coordinator.cancel(id());JSONObject().put("cancellationRequested",true)}
                    "CLEAR_CACHE" -> {clearSource(id(),version());JSONObject().put("cleared",true)}
                    else -> {require(value.source.external);sources.remove(id(),version());JSONObject().put("removed",true)}
                }
            }
            "halo_brief_query" -> {
                val value=a.optionalString("id")?.let {requireNotNull(briefService.visible(it))}
                if(value!=null) brief(value)
                else JSONObject().put("briefs",JSONArray(briefs.recent(30).filter {(!child || it.audience==BriefAudience.KIDS) && briefService.visible(it.id)!=null}.map {briefSummary(it)}))
                    .put("settings",if(child) JSONObject().put("sharedRecordCount",briefs.settings().childRecordIds.size) else JSONObject(BriefCodec.encode(briefs.settings())))
            }
            "halo_brief_action" -> when(a.string("action")) {
                "BUILD" -> brief(briefService.build(a.optionalString("period")?.let(BriefPeriod::valueOf) ?: BriefPeriod.ON_DEMAND,
                    if(child) BriefAudience.KIDS else a.optionalString("audience")?.let(BriefAudience::valueOf) ?: BriefAudience.EVERYDAY)).put("saved",true).put("fetched",false)
                "READ" -> {val value=requireNotNull(briefService.visible(id()));readBrief(value.id);JSONObject().put("playbackRequested",true).put("audible",false).put("completed",false)}
                "STOP" -> {stopReading();JSONObject().put("stopRequested",true)}
                "REMOVE" -> {briefs.remove(id());JSONObject().put("removed",true)}
                else -> {briefs.clear();JSONObject().put("cleared",true)}
            }
            "halo_brief_settings" -> {
                val old=briefs.settings();check(old.version==version());val p=a.map("settings");require(p.isNotEmpty())
                fun at(key: String,original: LocalTime)=p.optionalString(key)?.let(LocalTime::parse) ?: original
                fun ids(key: String,current: Set<String>)=if(key in p) (p[key] as List<*>).filterIsInstance<String>().toSet() else current
                val next=old.copy(proactive=p["proactive"] as? Boolean ?: old.proactive,morning=at("morning",old.morning),evening=at("evening",old.evening),
                    quietEnabled=p["quietEnabled"] as? Boolean ?: old.quietEnabled,quietStart=at("quietStart",old.quietStart),quietEnd=at("quietEnd",old.quietEnd),
                    headlineLimit=p.optionalLong("headlineLimit")?.toInt() ?: old.headlineLimit,taskLimit=p.optionalLong("taskLimit")?.toInt() ?: old.taskLimit,
                    pinnedRecordIds=ids("pinnedRecordIds",old.pinnedRecordIds),childRecordIds=ids("childRecordIds",old.childRecordIds))
                require((next.pinnedRecordIds+next.childRecordIds).all {organizer.repository.get(it)?.deletedAt==null && organizer.repository.get(it)!=null})
                JSONObject().put("settings",JSONObject(BriefCodec.encode(briefs.saveSettings(next,old.version)))).put("saved",true)
            }
            "halo_everyday_open" -> {
                val target=when(a.string("instrument")) {
                    "ORGANIZER" -> if(a["id"]==null) EverydayTarget.Organizer else {val row=record(id(),child);require(row.deletedAt==null && row.version==version());EverydayTarget.Record(row.id,row.version,a.optionalString("originalStart")?.let(Instant::parse))}
                    "SOURCE" -> {val row=source(id(),version(),child,true);EverydayTarget.Source(row.source.id,row.source.version,row.snapshot?.contentRevision,a.optionalString("articleId"))}
                    "BRIEF" -> if(a["id"]==null) EverydayTarget.BriefLatest else EverydayTarget.Brief(requireNotNull(briefService.visible(id())).id)
                    else -> if(a["zoneId"]!=null) EverydayTarget.Clock(ZoneId.of(a.string("zoneId")).id,a.optionalString("label").orEmpty()) else EverydayTarget.Clocks
                }
                JSONObject().put("dispatched",open(target)).put("viewed",false)
            }
            else -> widgetAction(name,a)
        }
    }
    private fun summary(r: OrganizerRecord)=JSONObject().put("id",r.id).put("version",r.version).put("kind",r.kind.name).put("title",r.title).put("status",r.status.name)
        .put("priority",r.priority.name).put("start",r.time?.start?.toString()).put("zoneId",r.time?.zoneId).put("repeating",r.repeat!=null)
        .put("calendar",r.calendar.name)
    private fun calendarSettings(settings: PlannerCalendarSettings)=JSONObject().put("version",settings.version).put("calendars",
        JSONArray(OrganizerCalendar.entries.map { calendar ->
            val appearance = settings.appearance(calendar)
            JSONObject().put("calendar",calendar.name).put("visible",appearance.visible).put("color",appearance.color.name)
        }))
    private fun saved(r: OrganizerRecord)=JSONObject().put("record",summary(r)
        .put("startOffset", r.time?.startOffset?.toString()).put("end", r.time?.end?.toString())
        .put("endOffset", r.time?.endOffset?.toString()).put("timerDurationMs", r.timer?.durationMs)
        .put("timerRunning", r.timer?.let { it.startedAt != null }).put("frequency", r.repeat?.frequency?.name)
        .put("weekdays", r.repeat?.weekdays?.takeIf { it.isNotEmpty() }?.let { JSONArray(it.sorted().map { day -> day.name }) })).put("saved",true).put("deliveryConfirmed",false)
    private fun occurrence(o: OrganizerOccurrence)=summary(o.record).put("originalStart",o.originalStart.toString()).put("startInstant",o.start.toString()).put("endInstant",o.end?.toString()).put("completed",o.completed)
        .put("examLessonIds", JSONArray(o.examLessons.map { it.sessionId }))
    private fun receipt(r: DeliveryReceipt)=JSONObject().put("occurrenceKey",r.occurrenceKey).put("recordVersion",r.recordVersion).put("triggerAt",r.triggerAt.toString()).put("state",r.state.name).put("updatedAt",r.updatedAt.toString()).put("snoozedUntil",r.snoozedUntil?.toString())
    private fun worldClock(r: WorldClockRecord)=JSONObject().put("id",r.id).put("version",r.version).put("label",r.label).put("zoneId",r.zoneId).put("position",r.position).put("deleted",r.deletedAt!=null)
    private fun sourceSummary(s: CollectorState) = SavedSourceDirectory(clock.instant(), power()).summary(s)
    private fun briefSummary(b: EverydayBrief)=JSONObject().put("id",b.id).put("period",b.period.name).put("audience",b.audience.name).put("date",b.date.toString()).put("zoneId",b.zoneId).put("generatedAt",b.generatedAt.toString())
    private fun brief(b: EverydayBrief)=briefSummary(b).put("facts",JSONArray(b.facts.take(30).map {f -> JSONObject().put("id",f.id).put("kind",f.kind.name).put("title",f.title.take(200)).put("detail",f.detail.take(400)).put("sourceId",f.sourceId).put("revision",f.revision).put("at",f.at?.toString()).put("url",f.externalUrl)}))
        .put("sources",JSONArray(b.sources.map {s -> JSONObject().put("id",s.id).put("version",s.version).put("publisher",s.publisher).put("retrievedAt",s.retrievedAt?.toString()).put("expiresAt",s.expiresAt?.toString()).put("attempt",s.attempt.name)}))
        .put("baselineMissing",b.baselineMissing).put("changes",JSONArray(b.changes.take(30).map {c -> JSONObject().put("kind",c.kind.name).put("factId",c.factId).put("sourceId",c.sourceId)}))
    private fun time(p: Map<String,Any?>)=OrganizerTime(LocalDateTime.parse(p.string("start")),p.optionalString("end")?.let(LocalDateTime::parse),
        p.string("zoneId"),p["allDay"]==true,p["followDeviceZone"]==true,p.optionalString("startOffset")?.let(ZoneOffset::of),
        p.optionalString("endOffset")?.let(ZoneOffset::of)).also(OrganizerTime::validate)
    private fun repeat(p: Map<String,Any?>)=RepeatRule(RepeatFrequency.valueOf(p.string("frequency")),p.optionalLong("interval")?.toInt() ?: 1,
        (p["weekdays"] as? List<*>)?.map {DayOfWeek.valueOf(it as String)}?.toSet().orEmpty(),p.optionalLong("count")?.toInt(),p.optionalString("until")?.let(Instant::parse))
    private fun links(p: Map<String,Any?>)=p.optionalMaps("links").map {OrganizerLink(it.string("objectId"),it.optionalString("relation") ?: "RELATED_TO")}
}

internal fun Map<String,Any?>.string(key: String)=get(key) as? String ?: throw IllegalArgumentException("Missing $key")
internal fun Map<String,Any?>.optionalString(key: String)=get(key) as? String
internal fun Map<String,Any?>.long(key: String)=(get(key) as? Number)?.toLong() ?: throw IllegalArgumentException("Missing $key")
internal fun Map<String,Any?>.optionalLong(key: String)=(get(key) as? Number)?.toLong()
@Suppress("UNCHECKED_CAST") internal fun Map<String,Any?>.map(key: String)=get(key) as? Map<String,Any?> ?: throw IllegalArgumentException("Missing $key")
@Suppress("UNCHECKED_CAST") internal fun Map<String,Any?>.optionalMap(key: String)=get(key) as? Map<String,Any?>
@Suppress("UNCHECKED_CAST") internal fun Map<String,Any?>.maps(key: String)=(get(key) as? List<Map<String,Any?>>) ?: throw IllegalArgumentException("Missing $key")
@Suppress("UNCHECKED_CAST") internal fun Map<String,Any?>.optionalMaps(key: String)=(get(key) as? List<Map<String,Any?>>).orEmpty()
