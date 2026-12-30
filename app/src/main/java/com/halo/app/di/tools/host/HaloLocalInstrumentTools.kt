package com.halo.app.di.tools.host

import android.app.KeyguardManager
import com.halo.app.data.toolkit.AmountOperation
import com.halo.app.data.toolkit.DateOperation
import com.halo.app.data.toolkit.WordOperation
import com.halo.app.data.toolkit.amounts
import com.halo.app.data.toolkit.days
import com.halo.app.data.toolkit.bits
import com.halo.app.data.toolkit.CalcUnit
import com.halo.app.data.toolkit.CalcUnitKind
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.data.toolkit.HaloCurrencyRates
import com.halo.app.data.toolkit.HaloMapsStore
import com.halo.app.ui.toolkit.MapAccessRequest
import com.halo.app.ui.toolkit.MapAccessReviews
import com.halo.app.ui.toolkit.HaloRecordAuthority
import com.halo.app.data.toolkit.HaloPlaceWindow
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.HaloSavedPlace
import com.halo.app.data.toolkit.MeasurementPoint
import com.halo.app.data.toolkit.readWalls
import com.halo.app.data.toolkit.measuredWallsSchema
import com.halo.app.data.toolkit.marks
import com.halo.app.data.toolkit.angle
import com.halo.app.data.toolkit.height
import com.halo.app.data.workspace.AdaptiveLayout
import com.halo.app.data.workspace.AdaptivePageChanged
import com.halo.app.data.workspace.AdaptivePageRef
import com.halo.app.data.workspace.AdaptivePageStore
import com.halo.app.data.workspace.AdaptiveWidgetStyle
import com.halo.app.data.workspace.AdaptivePlanner
import com.halo.app.data.workspace.AdaptiveSlot
import com.halo.app.data.workspace.SavedAdaptivePage
import com.halo.app.data.workspace.AdaptivePageDestination
import com.halo.app.data.workspace.AdaptivePageEntry
import com.halo.app.data.workspace.AdaptiveRoutineExport
import com.halo.app.data.workspace.AdaptiveWidgetExport
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.di.tools.inventoryExcerpt
import com.halo.app.di.tools.inventoryQuery
import com.halo.app.di.tools.inventoryQuerySchema
import com.halo.app.everyday.organizer.OrganizerOccurrence
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Typed and spoken requests act through the same instrument owners as the UI. */
internal class HaloLocalInstrumentTools(private val foregroundUnlocked: () -> Boolean = { false }) : ToolExecutor {
    override fun definitions(): List<ToolDefinition> = catalogue

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        val name = toolCall.functionName
        val input = toolCall.arguments
        fun reject(reason: String, kind: ToolRejectionKind) =
            ToolExecutionResult.Rejected(toolCall.id, name, reason, kind)
        if (name.startsWith("halo_maps_")) {
            if (coroutineContext[RunToolScope]?.targetIsLocal != true)
                return reject("Maps accepts only an on-device run", ToolRejectionKind.PERMISSION_REQUIRED)
            val family = Graph.kidsPreferences
            if (!family.loadedState.value || family.enabled.value)
                return reject("Maps requires the grown-up space", ToolRejectionKind.PERMISSION_REQUIRED)
            if (name != "halo_maps_distance" &&
                Graph.applicationContext.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false)
                return reject("Unlock the phone to read or change saved places and plans", ToolRejectionKind.PERMISSION_REQUIRED)
        }
        val pageRevision = if (name.startsWith("halo_page_")) {
            if (coroutineContext[RunToolScope]?.targetIsLocal != true)
                return reject("Pages require an on-device run", ToolRejectionKind.PERMISSION_REQUIRED)
            runCatching { Graph.kidsPreferences.adultActionRevision() }.getOrElse {
                return reject("Pages require the grown-up space", ToolRejectionKind.PERMISSION_REQUIRED)
            }
        } else null

        fun verifyPageAccess() {
            Graph.kidsPreferences.requireAdultAction(checkNotNull(pageRevision))
            Graph.haloPause.requireActive()
            if (name != "halo_page_plan_sections" &&
                Graph.applicationContext.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false)
                throw PagesLocked()
        }

        suspend fun exactPage(): SavedAdaptivePage {
            require(input.keys == setOf("pageId", "revision"))
            val ref = input.pageRef()
            return withContext(Dispatchers.IO) {
                AdaptivePageStore(Graph.applicationContext).requirePage(ref).also { verifyPageAccess() }
            }
        }

        suspend fun presentPage(page: SavedAdaptivePage, destination: AdaptivePageDestination, result: JSONObject,
            receiptField: String): ToolExecutionResult {
            val request = AdaptivePageEntry(destination, page.ref, checkNotNull(pageRevision))
            val dispatched = withContext(Dispatchers.Main.immediate) {
                verifyPageAccess()
                foregroundUnlocked() && Graph.requestedHaloScreen.compareAndSet(null,
                    com.halo.app.ui.shell.HaloDeepLinks.PREFIX + request.route())
            }
            if (!dispatched) return reject("Open Halo on the unlocked phone to view this page.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
            return ToolExecutionResult.Success(toolCall.id, name,
                result.put(receiptField, true).toString(), ActionTruth.DISPATCHED)
        }

        return try {
            if (pageRevision != null) verifyPageAccess()
            val json = when (name) {
                "halo_page_plan_sections" -> {
                    require(input.keys == setOf("request"))
                    val request = input.text("request").trim()
                    require(request.isNotEmpty() && request.none(Char::isISOControl))
                    val requested = AdaptivePlanner.select(request, AdaptiveSlot.entries.toSet(), 7)
                    JSONObject().put("sections", JSONArray(requested.map { it.name })).put("needsChoice", requested.isEmpty())
                }
                "halo_page_list" -> {
                    require(input.keys.all { it == "compact" || it == "query" })
                    require("compact" !in input || input["compact"] is Boolean)
                    val query = input.inventoryQuery()
                    withContext(Dispatchers.IO) {
                        val pages = AdaptivePageStore(Graph.applicationContext).pages()
                        verifyPageAccess()
                        pageList(pages, input["compact"] == true, query)
                    }
                }
                "halo_page_open_saved" -> {
                    val page = exactPage()
                    return presentPage(page, AdaptivePageDestination.OPEN, pageJson(page), "openRequested")
                }
                "halo_page_widget_preview", "halo_page_open_widget_review" -> {
                    val page = exactPage()
                    val plan = AdaptiveWidgetExport.from(page.layout)
                    val result = JSONObject().put("pageId", page.ref.id).put("revision", page.ref.revision)
                        .put("canCreateWidget", plan.available.isNotEmpty())
                        .put("availableSections", JSONArray(plan.available.map { it.name }))
                        .put("omittedBlocks", JSONArray(plan.unsupported.map { it.name }))
                        .put("configuration", if (plan.available.isEmpty()) JSONObject() else JSONObject(plan.config().fields()))
                    if (name == "halo_page_widget_preview") result else {
                        if (plan.available.isEmpty())
                            return reject("That page has no blocks supported by the launcher widget.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                        return presentPage(page, AdaptivePageDestination.WIDGET, result, "reviewRequested")
                    }
                }
                "halo_page_routine_preview", "halo_page_open_routine_review" -> {
                    val page = exactPage()
                    val plan = AdaptiveRoutineExport.from(page.layout)
                    val result = JSONObject().put("pageId", page.ref.id).put("revision", page.ref.revision)
                        .put("canCreateRoutine", plan.sections.isNotEmpty())
                        .put("omittedBlocks", JSONArray(plan.unsupported.map { it.name }))
                        .put("actions", JSONArray(plan.actions().map {
                            JSONObject().put("toolId", it.toolId).put("arguments", it.argumentsJson)
                        }))
                    if (name == "halo_page_routine_preview") result else {
                        if (plan.sections.isEmpty())
                            return reject("That page has no blocks supported by routines.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                        return presentPage(page, AdaptivePageDestination.ROUTINE, result, "reviewRequested")
                    }
                }
                "halo_page_save" -> {
                    require(input.keys.all { it in setOf("title", "sections", "large", "style", "pageId", "revision") })
                    val previous = if ("pageId" in input || "revision" in input) input.pageRef() else null
                    val slots = input.slots("sections")
                    val large = if ("large" in input) input.slots("large") else emptyList()
                    val store = AdaptivePageStore(Graph.applicationContext)
                    val style = input["style"]?.let { AdaptiveWidgetStyle.valueOf(input.text("style")) }
                        ?: previous?.let { store.requirePage(it).layout.style } ?: AdaptiveWidgetStyle.CARDS
                    val page = store.save(previous, input.text("title").trim(),
                        AdaptiveLayout(slots, large.toSet(), style), ::verifyPageAccess)
                    pageJson(page)
                }
                "halo_page_remove" -> {
                    require(input.keys == setOf("pageId", "revision"))
                    val ref = input.pageRef()
                    AdaptivePageStore(Graph.applicationContext).delete(ref, ::verifyPageAccess)
                    JSONObject().put("pageId", ref.id).put("removed", true)
                }
                "halo_calc_evaluate" -> {
                    val result = HaloCalcEngine.calculate(input.text("expression"))
                    JSONObject().put("expression", result.expression).put("value", result.result.stripTrailingZeros().toString())
                        .apply { if (input["steps"] == true) put("steps", JSONArray(result.steps)) }
                }
                "halo_calc_money" -> {
                    val amounts = HaloCalcEngine.amounts(AmountOperation.valueOf(input.text("operation")), input.text("amount"),
                        input.text("percent"), input.integer("people"))
                    JSONObject().put("base", amounts.base.toPlainString()).put("adjustment", amounts.adjustment.toPlainString())
                        .put("total", amounts.total.toPlainString()).put("shares", JSONArray(amounts.shares.map {
                            JSONObject().put("people", it.count).put("each", it.amount.toPlainString())
                        }))
                }
                "halo_calc_dates" -> {
                    val span = HaloCalcEngine.days(DateOperation.valueOf(input.text("operation")), input.text("from"),
                        if ("to" in input) input.text("to") else null, if ("offset" in input) input.integer("offset") else null)
                    JSONObject().put("from", span.start.toString()).put("to", span.end.toString())
                        .put("days", span.days).put("weekdays", span.weekdays)
                }
                "halo_calc_bits" -> {
                    val word = HaloCalcEngine.bits(WordOperation.valueOf(input.text("operation")), input.integer("width"),
                        input.integer("radix"), input.text("left"), if ("right" in input) input.text("right") else null)
                    JSONObject().put("unsigned", word.unsigned.toString()).put("signed", word.signed.toString())
                        .put("binary", word.digits(2)).put("octal", word.digits(8)).put("hex", word.digits(16))
                        .put("width", word.width).put("wrapped", word.wrapped)
                }
                "halo_calc_convert" -> {
                    val from = CalcUnit.valueOf(input.text("from"))
                    val to = CalcUnit.valueOf(input.text("to"))
                    if (from.kind != to.kind) return reject(
                        "Choose units of the same kind, for example kWh to kJ or GB to MiB.",
                        ToolRejectionKind.INVALID_ARGUMENTS,
                    )
                    val rate = input["rate"] as? String
                    val currency = from.kind == CalcUnitKind.CURRENCY && to.kind == CalcUnitKind.CURRENCY && from != to
                    val reference = if (currency && rate == null && !Graph.kidsPreferences.enabled.value)
                        HaloCurrencyRates.saved(Graph.applicationContext) else null
                    val result = HaloCalcEngine.convert(input.text("expression"), from, to, rate ?: reference?.crossRate(from, to))
                    JSONObject().put("value", result.stripTrailingZeros().toString()).put("unit", to.symbol)
                        .put("manualRate", currency && rate != null).apply {
                            if (reference != null) put("referenceDate", reference.date.toString()).put("referenceSource", "ECB")
                        }
                }
                "halo_calc_graph" -> {
                    val samples = HaloCalcEngine.graph(input.text("formula"), input.number("from"), input.number("through"), 81)
                    val other = if ("compare" in input) HaloCalcEngine.graph(input.text("compare"),
                        input.number("from"), input.number("through"), samples.size) else null
                    JSONObject().put("points", JSONArray(samples.mapIndexed { i, sample ->
                        JSONObject().put("x", sample.x).put("y", sample.y ?: JSONObject.NULL).apply {
                            if (other != null) put("compare", other[i].y ?: JSONObject.NULL)
                        }
                    }))
                }
                "halo_measure_estimate" -> JSONObject().put("centimetres", HaloMeasurement.imageEstimate(
                    input.number("reference_cm"), input.number("reference_px"), input.number("measured_px"),
                )).put("estimated", true)
                "halo_measure_angle" -> {
                    val points = requireNotNull(input["points"] as? List<*>)
                    require(points.size == 4)
                    val p = points.map { raw ->
                        val point = requireNotNull(raw as? Map<*, *>)
                        require(point.keys == setOf("x", "y"))
                        MeasurementPoint(requireNotNull(point["x"] as? Number).toDouble(),
                            requireNotNull(point["y"] as? Number).toDouble())
                    }
                    JSONObject().put("degrees", HaloMeasurement.angle(p[0], p[1], p[2], p[3]))
                }
                "halo_measure_height" -> JSONObject().put("metres", HaloMeasurement.height(input.number("horizontalMetres"),
                    input.number("upperDegrees"), input.number("lowerDegrees"))).put("estimated", true)
                "halo_measure_marks" -> {
                    fun millimetres(key: String) = input.text(key).also {
                        require(it.matches(Regex("[0-9]{1,7}(?:[.,][0-9]{1,3})?")))
                    }.replace(',', '.').toBigDecimal()
                    val marks = HaloMeasurement.marks(millimetres("length"), millimetres("inset"), input.integer("count"))
                    JSONObject().put("positionsMm", JSONArray(marks.map { it.stripTrailingZeros().toPlainString() }))
                }
                "halo_measure_outline" -> {
                    val room = HaloMeasurement.roomPoints(HaloMeasurement.readWalls(input["walls"]))
                    val measurements = HaloMeasurement.roomMeasurements(room)
                    JSONObject().put("points", JSONArray(room.map { JSONObject().put("x", it.x).put("y", it.y) }))
                        .put("units", "m").put("wallLengthMetres", measurements.wallLength)
                        .put("gapMetres", measurements.gap).apply { measurements.area?.let { put("areaSquareMetres", it) } }
                }
                "halo_maps_distance" -> distanceReport(input)
                "halo_maps_saved_places" -> {
                    require(input.keys.all { it == "query" || it == "compact" || it == "collection" })
                    require("compact" !in input || input["compact"] is Boolean)
                    val compact = input["compact"] == true
                    val query = if (compact) input.inventoryQuery() else if ("query" !in input) "" else
                        input.text("query").also { require(it.length <= 120 && it.none(Char::isISOControl)) }.trim()
                    val collection = if ("collection" !in input) null else input.text("collection").trim().also {
                        require(it.length in 1..60 && it.none(Char::isISOControl))
                    }
                    val window = HaloMapsStore.placeWindow(collection)
                    if (Graph.applicationContext.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false)
                        return reject("Unlock the phone to read saved places", ToolRejectionKind.PERMISSION_REQUIRED)
                    placeList(window, compact, query)
                }
                "halo_maps_keep_place" -> placeJson(HaloMapsStore.keep(input.text("title"), HaloMapsStore.coordinate(input.text("coordinates"))))
                "halo_maps_leave_by" -> {
                    val next = HaloMapsStore.nextDeparture()
                    if (next == null) JSONObject().put("found", false)
                    else JSONObject().put("found", true).put("eventId", next.eventId).put("eventVersion", next.eventVersion)
                        .put("title", next.title).put("departAt", next.departAt.toString())
                }
                "halo_maps_arrived" -> {
                    val place = HaloMapsStore.readPlace(input.text("place_id"))
                        ?.takeIf { it.version == input.text("place_version") }
                        ?: return reject("The saved place changed. Find the current place before opening its plans.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                    val arrival = HaloMapsStore.arrived(place)
                    JSONObject().put("placeId", place.id).put("placeVersion", place.version)
                        .put("upcoming", JSONArray(arrival.upcoming.map(::eventJson)))
                        .put("previous", JSONArray(arrival.previous.map(::eventJson)))
                }
                "halo_maps_access_review" -> {
                    require(input.keys == setOf("from", "to"))
                    if (!foregroundUnlocked()) return reject("Open Halo on the unlocked phone.", ToolRejectionKind.PERMISSION_REQUIRED)
                    val from = HaloMapsStore.coordinate(input.text("from"))
                    val to = HaloMapsStore.coordinate(input.text("to"))
                    val request = MapAccessRequest(from, to, null, null, HaloRecordAuthority.current(Graph.haloPause))
                    val accepted = withContext(Dispatchers.Main.immediate) { foregroundUnlocked() && MapAccessReviews.present(request) }
                    if (!accepted) return reject("Finish the previous review first.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                    return ToolExecutionResult.Success(toolCall.id, name, JSONObject()
                        .put("reviewRequested", true).put("profile", "WHEELCHAIR").put("sent", false)
                        .put("directKm", HaloMapsStore.straightLineKm(from, to)).toString(), ActionTruth.DISPATCHED)
                }
                "halo_maps_go_home" -> {
                    if (input.isNotEmpty()) return reject("The saved Home place is selected on the phone.", ToolRejectionKind.INVALID_ARGUMENTS)
                    val family = Graph.kidsPreferences
                    val revision = family.adultActionRevision()
                    if (!foregroundUnlocked()) return reject("Open Halo on the unlocked adult phone.", ToolRejectionKind.PERMISSION_REQUIRED)
                    val place = HaloMapsStore.homePlace() ?: return reject("Choose a saved Home place in halo maps first.",
                        ToolRejectionKind.RESOURCE_UNAVAILABLE)
                    val route = com.halo.app.ui.shell.HaloDeepLinks.PREFIX +
                        "maps/offline?placeId=${android.net.Uri.encode(place.id)}"
                    val dispatched = withContext(Dispatchers.Main.immediate) {
                        family.requireAdultAction(revision)
                        Graph.haloPause.requireActive()
                        foregroundUnlocked() && Graph.requestedHaloScreen.compareAndSet(null, route)
                    }
                    if (!dispatched) return reject("The phone cannot open a new Maps page right now.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                    return ToolExecutionResult.Success(toolCall.id, name, JSONObject().put("opened", "maps").toString(),
                        ActionTruth.DISPATCHED)
                }
                else -> return reject("Unknown local instrument operation", ToolRejectionKind.TOOL_UNKNOWN)
            }
            ToolExecutionResult.Success(toolCall.id, name, json.toString())
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: java.time.DateTimeException) { reject("Supply a valid ISO date", ToolRejectionKind.INVALID_ARGUMENTS) }
        catch (_: PagesLocked) { reject("Unlock the phone to read or change saved pages", ToolRejectionKind.PERMISSION_REQUIRED) }
        catch (_: AdaptivePageChanged) { reject("The saved page changed. List saved pages again.", ToolRejectionKind.RESOURCE_UNAVAILABLE) }
        catch (_: IllegalArgumentException) { reject("The inputs are outside the supported format or range", ToolRejectionKind.INVALID_ARGUMENTS) }
        catch (_: ArithmeticException) { reject("The calculation is undefined or exceeds the supported range", ToolRejectionKind.INVALID_ARGUMENTS) }
        catch (_: Exception) { reject("The operation could not finish on this phone", ToolRejectionKind.CAPABILITY_UNAVAILABLE) }
    }

    private class PagesLocked : IllegalStateException()

    internal fun distanceReport(input: Map<String, Any?>): JSONObject {
        require(input.keys.all { it in setOf("from", "to", "via") })
        val via = if ("via" in input) requireNotNull(input["via"] as? List<*>) else emptyList<Any>()
        require(via.size <= 30)
        val points = (listOf(input.text("from")) + via.map { requireNotNull(it as? String) } + input.text("to"))
            .map(HaloMapsStore::coordinate)
        val legs = points.zipWithNext(HaloMapsStore::straightLineKm)
        return JSONObject().put("km", legs.sum()).put("basis", "straight-line")
            .put("legsKm", JSONArray(legs)).put("directKm", HaloMapsStore.straightLineKm(points.first(), points.last()))
    }

    internal fun placeList(window: HaloPlaceWindow, compact: Boolean, query: String): JSONObject {
        val matches = window.places.filter { it.title.contains(query, ignoreCase = true) }
        val items = if (compact) matches.take(5).map { JSONObject().put("title", it.title.inventoryExcerpt(query)) }
            else matches.take(40).map(::placeJson)
        return JSONObject().put("compact", compact).put("total", matches.size).put("truncated", window.truncated)
            .put("items", JSONArray(items))
    }

    internal fun pageList(pages: List<SavedAdaptivePage>, compact: Boolean, query: String = ""): JSONObject {
        val matches = pages.filter { it.title.contains(query, ignoreCase = true) }
        return if (compact) JSONObject().put("total", matches.size).put("pages", JSONArray(matches.take(5).map { page ->
            JSONObject().put("title", page.title).put("sections", JSONArray(page.layout.slots.map { it.name }))
        })) else JSONObject().put("pages", JSONArray(matches.map(::pageJson)))
    }

    private fun pageJson(page: SavedAdaptivePage) = JSONObject().put("pageId", page.ref.id)
        .put("revision", page.ref.revision).put("title", page.title)
        .put("sections", JSONArray(page.layout.slots.map { it.name }))
        .put("large", JSONArray(page.layout.slots.filter { it in page.layout.large }.map { it.name }))
        .put("style", page.layout.style.name)

    private fun Map<String, Any?>.pageRef(): AdaptivePageRef {
        val number = requireNotNull(this["revision"] as? Number)
        val revision = number.toLong()
        require(number.toDouble() == revision.toDouble())
        return AdaptivePageRef(text("pageId"), revision)
    }

    private fun Map<String, Any?>.slots(key: String): List<AdaptiveSlot> {
        val entries = requireNotNull(this[key] as? List<*>)
        require(entries.size <= 9 && entries.distinct() == entries)
        return entries.map { AdaptiveSlot.valueOf(requireNotNull(it as? String)) }
    }

    private fun placeJson(place: HaloSavedPlace) = JSONObject().put("id", place.id).put("version", place.version)
        .put("title", place.title).put("latitude", place.coordinate.latitude).put("longitude", place.coordinate.longitude)

    private fun eventJson(event: OrganizerOccurrence) = JSONObject().put("id", event.record.id)
        .put("version", event.record.version).put("title", event.record.title)
        .put("start", event.start.toString()).put("allDay", event.allDay)

    private fun Map<String, Any?>.text(key: String): String = requireNotNull(this[key] as? String)
    private fun Map<String, Any?>.integer(key: String): Int {
        val n = number(key)
        return n.toInt().also { require(it.toDouble() == n) }
    }
    private fun Map<String, Any?>.number(key: String): Double =
        requireNotNull((this[key] as? Number)?.toDouble()?.takeIf(Double::isFinite))

    companion object {
        private val expression = mapOf("type" to "string", "maxLength" to 180)
        private val coordinate = mapOf("type" to "string", "maxLength" to 48)
        private val number = mapOf("type" to "number")
        private val unit = mapOf("type" to "string", "enum" to CalcUnit.entries.map { it.name })

        private fun definition(id: String, description: String, args: Map<String, Any>, vararg required: String) =
            ToolDefinition(id, id, description, mapOf("type" to "object", "properties" to args, "required" to required.toList(), "additionalProperties" to false))

        private val pageIdentity = mapOf(
            "pageId" to mapOf("type" to "string", "maxLength" to 36),
            "revision" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 9_007_199_254_740_991L),
        )
        private val sectionList = mapOf("type" to "array", "maxItems" to 9, "uniqueItems" to true,
            "items" to mapOf("type" to "string", "enum" to AdaptiveSlot.entries.map { it.name }))

        private val catalogue = listOf(
            definition("halo_page_plan_sections", "Suggest an ordered list of local Today sections for an adult's request. Use for made-for-you and page layout requests. This does not fetch content, save a page or open a screen.",
                mapOf("request" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 280)), "request"),
            definition("halo_page_list", "List saved Today pages with their current identifiers, exact layout revisions, and section order. Optional query matches part of the title before limiting results. Use compact=true for up to five titles and section lists without edit tokens.",
                mapOf("compact" to mapOf("type" to "boolean"), "query" to inventoryQuerySchema)),
            definition("halo_page_widget_preview", "Derive the launcher widget configuration from a saved Today page at its exact revision. Returns the available sections, omitted page blocks and a suggested configuration. Android placement requires the person to review and add it in Today.",
                pageIdentity, "pageId", "revision"),
            definition("halo_page_open_widget_review", "Open the launcher widget review on the unlocked phone for a saved Today page at its exact revision. The person then chooses sections and confirms placement with Android.",
                pageIdentity, "pageId", "revision"),
            definition("halo_page_open_saved", "Open a saved Today page and its live blocks at the exact listed revision on the unlocked phone.",
                pageIdentity, "pageId", "revision"),
            definition("halo_page_routine_preview", "Get ordered read-only routine actions and omitted blocks from the exact saved Today page revision. No routine is saved or scheduled.",
                pageIdentity, "pageId", "revision"),
            definition("halo_page_open_routine_review", "Open a review for turning a saved Today page into a scheduled routine. Use the listed pageId and revision. The person must review and save the action, time, and delivery settings.",
                pageIdentity, "pageId", "revision"),
            definition("halo_page_save", "Create and save a custom Today widget from chat as a declarative live layout. Choose an ordered set of native data sections, large sections and a style: CARDS, COMPACT, or SPOTLIGHT (emphasizes the first section). Read back from Saved widgets on Today or halo_page_list. To edit, provide the current pageId and revision. Always requests confirmation. For Android placement use halo_page_open_widget_review after saving.",
                pageIdentity + mapOf("title" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 80),
                    "sections" to (sectionList + ("minItems" to 1)), "large" to sectionList,
                    "style" to mapOf("type" to "string", "enum" to AdaptiveWidgetStyle.entries.map { it.name })), "title", "sections"),
            definition("halo_page_remove", "Remove one saved Today page at the exact listed revision. Always requests confirmation.",
                pageIdentity, "pageId", "revision"),
            definition("halo_calc_evaluate", "Evaluate an arithmetic expression or a supported phrase such as 15% of 84. Scientific angles are radians. Set steps=true for the evaluation order.",
                mapOf("expression" to expression, "steps" to mapOf("type" to "boolean")), "expression"),
            definition("halo_calc_money", "Split a decimal amount into 1–100 shares with exact cents. Use ADD_PERCENT (0 for none), DISCOUNT or INCLUDED_TAX. Percent 0–100. Each share group gives people and amount per person.",
                mapOf("amount" to mapOf("type" to "string", "maxLength" to 13),
                    "operation" to mapOf("type" to "string", "enum" to AmountOperation.entries.map { it.name }),
                    "percent" to mapOf("type" to "string", "maxLength" to 6),
                    "people" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 100)),
                "amount", "operation", "percent", "people"),
            definition("halo_calc_dates", "Date maths with ISO dates. BETWEEN needs to and no offset. ADD_DAYS or ADD_WEEKDAYS needs a signed offset and no to. Counts exclude start, include end, and ignore public holidays.",
                mapOf("operation" to mapOf("type" to "string", "enum" to DateOperation.entries.map { it.name }),
                    "from" to mapOf("type" to "string", "maxLength" to 10), "to" to mapOf("type" to "string", "maxLength" to 10),
                    "offset" to mapOf("type" to "integer", "minimum" to -1000000, "maximum" to 1000000)), "operation", "from"),
            definition("halo_calc_bits", "Fixed-width integer arithmetic and base conversion. Use digits without prefixes. Omit right for NOT and CONVERT only. For SHL, SHR (logical), ASR (signed), right is a decimal shift count up to width. Wrapped means discarded high bits or unsigned underflow.",
                mapOf("operation" to mapOf("type" to "string", "enum" to WordOperation.entries.map { it.name }),
                    "left" to mapOf("type" to "string", "maxLength" to 65), "right" to mapOf("type" to "string", "maxLength" to 65),
                    "radix" to mapOf("type" to "integer", "enum" to listOf(2, 8, 10, 16)),
                    "width" to mapOf("type" to "integer", "enum" to listOf(8, 16, 32, 64))), "operation", "width", "radix", "left"),
            definition("halo_calc_convert", "Convert units of the same kind, including energy (KWH to KJ), pressure (BAR to PSI) and storage (GB to MIB). MB is decimal, MIB is binary. Currency uses the dated ECB table saved on this phone or an explicit rate supplied by the user. Do not invent a rate.",
                mapOf("expression" to expression, "from" to unit, "to" to unit, "rate" to mapOf("type" to "string", "maxLength" to 32)),
                "expression", "from", "to"),
            definition("halo_calc_graph", "Calculate sampled points of one or two expressions in x. Optional compare uses the same range. Undefined points have null y.",
                mapOf("formula" to expression, "from" to number, "through" to number, "compare" to expression), "formula", "from", "through"),
            definition("halo_measure_estimate", "Estimate length from a known reference and two pixel lengths on a shared plane. Use actual marked image distances, never guess from the image.",
                mapOf("reference_cm" to number, "reference_px" to number, "measured_px" to number),
                "reference_cm", "reference_px", "measured_px"),
            definition("halo_measure_outline", "Sketch a right-angle room from measured walls in metres. Returns total wall length, closing gap and floor area for a simple closed outline. The turn follows each wall.",
                mapOf("walls" to measuredWallsSchema), "walls"),
            definition("halo_measure_angle", "Angle in degrees (0–180) from four explicit ordered points defining two directed segments AB and CD. Use the same unit on both axes.",
                mapOf("points" to mapOf("type" to "array", "minItems" to 4, "maxItems" to 4,
                    "items" to mapOf("type" to "object", "properties" to mapOf("x" to number, "y" to number),
                        "required" to listOf("x", "y"), "additionalProperties" to false))), "points"),
            definition("halo_measure_height", "Estimate vertical height from measured horizontal distance and two angles from one point relative to horizontal. Negative angles are below eye level.",
                mapOf("horizontalMetres" to number, "upperDegrees" to number, "lowerDegrees" to number),
                "horizontalMetres", "upperDegrees", "lowerDegrees"),
            definition("halo_measure_marks", "Evenly space 2–100 marks between equal insets. Inputs and returned positions from the left edge in mm to three decimal places. Use zero for no inset.",
                mapOf("length" to mapOf("type" to "string", "maxLength" to 11), "inset" to mapOf("type" to "string", "maxLength" to 11),
                    "count" to mapOf("type" to "integer", "minimum" to 2, "maximum" to 100)), "length", "inset", "count"),
            definition("halo_maps_distance", "Calculate the straight-line distance between latitude/longitude pairs on this phone. Optional via adds up to 30 intermediate points in order. Never road distance.",
                mapOf("from" to coordinate, "to" to coordinate,
                    "via" to mapOf("type" to "array", "items" to coordinate, "maxItems" to 30)), "from", "to"),
            definition("halo_maps_saved_places", "Find saved Maps places by title on an unlocked adult device. Optional collection restricts matches to an exact Notebook list of 1–32 current saved places in visiting order. If truncated, total covers only the 1000 most recently updated records checked. Compact returns up to five matching titles without coordinates or identifiers. For compact requests omit query to list, or use 1–80 characters. Normal requests return up to 40 exact places. Never assume a place is the current location.",
                mapOf("query" to mapOf("type" to "string", "maxLength" to 120), "compact" to mapOf("type" to "boolean"),
                    "collection" to mapOf("type" to "string", "maxLength" to 60))),
            definition("halo_maps_keep_place", "Keep an explicitly reviewed place name and coordinate pair in Library. Always requests confirmation.",
                mapOf("title" to mapOf("type" to "string", "maxLength" to 120), "coordinates" to coordinate), "title", "coordinates"),
            definition("halo_maps_leave_by", "Read the next timed Planner event with a saved departure lead time on this phone. No route or traffic estimate.",
                emptyMap()),
            definition("halo_maps_arrived", "Show upcoming and previous Planner events at an explicitly selected saved place. Opening it does not detect or track location.",
                mapOf("place_id" to mapOf("type" to "string", "maxLength" to 256),
                    "place_version" to mapOf("type" to "string", "maxLength" to 40)), "place_id", "place_version"),
            definition("halo_maps_access_review", "Prepare a private wheelchair routing review with two distinct latitude,longitude pairs explicitly supplied by the user. Reports direct distance and the proposed profile. No external sharing, route or accessibility claim. Only a separate press in Maps can send coordinates to HeiGIT.",
                mapOf("from" to coordinate, "to" to coordinate), "from", "to"),
            definition("halo_maps_go_home", "For take me home, open offline Maps to the Home place chosen by the person. It does not start location or navigation.",
                emptyMap()),
        )

        fun descriptor(definition: ToolDefinition): ToolDescriptor? {
            val id = definition.name
            if (catalogue.none { it.name == id }) return null
            val widgetReview = id == "halo_page_open_widget_review"
            val widgetPreview = id == "halo_page_widget_preview"
            val routinePreview = id == "halo_page_routine_preview"
            val routineReview = id == "halo_page_open_routine_review"
            val pageOpen = id == "halo_page_open_saved"
            val pageEntry = pageOpen || widgetReview || routineReview
            val pageExport = widgetPreview || routinePreview
            val pageSave = id == "halo_page_save"
            val pageRemove = id == "halo_page_remove"
            val pageWrite = pageSave || pageRemove
            val writes = id == "halo_maps_keep_place" || pageWrite
            val access = id == "halo_maps_access_review"
            val presents = id == "halo_maps_go_home" || access || pageEntry
            val capability = CapabilityId(if (writes) "workspace.write" else "workspace.read")
            val shape = when (id) {
                "halo_page_plan_sections" -> mapOf("sections" to "array", "needsChoice" to "boolean")
                "halo_page_list" -> mapOf("pages" to "array", "total" to "integer")
                "halo_page_widget_preview", "halo_page_open_widget_review" -> mapOf("pageId" to "string", "revision" to "integer",
                    "canCreateWidget" to "boolean", "availableSections" to "array", "omittedBlocks" to "array", "configuration" to "object") +
                    if (widgetReview) mapOf("reviewRequested" to "boolean") else emptyMap()
                "halo_page_open_saved" -> mapOf("pageId" to "string", "revision" to "integer", "title" to "string",
                    "sections" to "array", "large" to "array", "style" to "string", "openRequested" to "boolean")
                "halo_page_routine_preview", "halo_page_open_routine_review" -> mapOf("pageId" to "string", "revision" to "integer",
                    "canCreateRoutine" to "boolean", "omittedBlocks" to "array", "actions" to "array") +
                    if (routineReview) mapOf("reviewRequested" to "boolean") else emptyMap()
                "halo_page_save" -> mapOf("pageId" to "string", "revision" to "integer", "title" to "string",
                    "sections" to "array", "large" to "array", "style" to "string")
                "halo_page_remove" -> mapOf("pageId" to "string", "removed" to "boolean")
                "halo_calc_evaluate" -> mapOf("expression" to "string", "value" to "string", "steps" to "array")
                "halo_calc_money" -> mapOf("base" to "string", "adjustment" to "string", "total" to "string", "shares" to "array")
                "halo_calc_dates" -> mapOf("from" to "string", "to" to "string", "days" to "integer", "weekdays" to "integer")
                "halo_calc_bits" -> mapOf("unsigned" to "string", "signed" to "string", "binary" to "string",
                    "octal" to "string", "hex" to "string", "width" to "integer", "wrapped" to "boolean")
                "halo_calc_convert" -> mapOf("value" to "string", "unit" to "string", "manualRate" to "boolean",
                    "referenceDate" to "string", "referenceSource" to "string")
                "halo_calc_graph" -> mapOf("points" to "array")
                "halo_measure_estimate" -> mapOf("centimetres" to "number", "estimated" to "boolean")
                "halo_measure_marks" -> mapOf("positionsMm" to "array")
                "halo_measure_angle" -> mapOf("degrees" to "number")
                "halo_measure_height" -> mapOf("metres" to "number", "estimated" to "boolean")
                "halo_measure_outline" -> mapOf("points" to "array", "units" to "string", "wallLengthMetres" to "number", "gapMetres" to "number", "areaSquareMetres" to "number")
                "halo_maps_distance" -> mapOf("km" to "number", "basis" to "string", "directKm" to "number", "legsKm" to "array")
                "halo_maps_saved_places" -> mapOf("items" to "array", "compact" to "boolean", "total" to "integer", "truncated" to "boolean")
                "halo_maps_keep_place" -> mapOf("id" to "string", "version" to "string", "title" to "string", "latitude" to "number", "longitude" to "number")
                "halo_maps_arrived" -> mapOf("placeId" to "string", "placeVersion" to "string", "upcoming" to "array", "previous" to "array")
                "halo_maps_access_review" -> mapOf("profile" to "string", "reviewRequested" to "boolean",
                    "directKm" to "number", "sent" to "boolean")
                "halo_maps_go_home" -> mapOf("opened" to "string")
                else -> mapOf("found" to "boolean", "eventId" to "string", "eventVersion" to "integer",
                    "title" to "string", "departAt" to "string")
            }
            val owner = when {
                id == "halo_page_plan_sections" -> "AdaptivePlanner"
                widgetPreview || widgetReview -> "AdaptiveWidgetExport"
                routinePreview || routineReview -> "AdaptiveRoutineExport"
                id.startsWith("halo_page_") -> "AdaptivePageStore"
                id.startsWith("halo_calc") -> "HaloCalcEngine"
                id.startsWith("halo_measure") -> "HaloMeasurement"
                else -> "HaloMapsStore"
            }
            return ToolDescriptor(
                id = ToolId(id), definition = definition, category = when {
                    writes -> ToolCategory.WORKSPACE
                    presents -> ToolCategory.HOST_CONTROL
                    else -> ToolCategory.INFORMATION
                },
                keywords = when (owner) {
                    "AdaptivePlanner" -> setOf("make a page", "made for you", "page layout", "собери страницу")
                    "AdaptivePageStore" -> setOf("saved page", "today page", "page layout", "custom widget", "create widget", "save widget")
                    "AdaptiveWidgetExport" -> setOf("page widget", "today widget", "launcher layout")
                    "AdaptiveRoutineExport" -> setOf("page routine", "schedule Today page", "расписание страницы")
                    "HaloCalcEngine" -> if (id == "halo_calc_convert") setOf(
                        "convert", "conversion", "units", "calculator", "energy", "pressure", "storage",
                        "pārvērst", "vienības", "przelicz", "jednostki", "перевести", "единицы",
                    ) + CalcUnit.entries.map { it.symbol.lowercase() }.filter { it.length > 1 }
                    else setOf("calc", "calculator", "graph", "вычислить", "калькулятор")
                    "HaloMeasurement" -> setOf("measure", "room", "estimate", "линейка", "измерить")
                    else -> if (access) setOf("step free", "wheelchair", "без ступеней", "bez pakāpieniem", "bez schodów")
                        else if (presents) setOf("maps", "take me home", "карты", "домой")
                        else setOf("maps", "places", "coordinates", "карты", "координаты", "места")
                },
                requirements = setOf(ToolRequirement.Capability(capability)),
                security = if (writes) ToolSecurityPolicy(
                    if (pageRemove) ToolRiskClass.DESTRUCTIVE else ToolRiskClass.REVERSIBLE,
                    ConfirmationPolicy.ALWAYS, ReplaySafety.NEVER_REPLAY)
                    else if (access) ToolSecurityPolicy(ToolRiskClass.REVERSIBLE, ConfirmationPolicy.ALWAYS, ReplaySafety.NEVER_REPLAY)
                    else if (presents) ToolSecurityPolicy(ToolRiskClass.REVERSIBLE, ConfirmationPolicy.USER_POLICY, ReplaySafety.NEVER_REPLAY)
                    else ToolSecurityPolicy.READ_ONLY,
                execution = ToolExecutionPolicy(maxOutputChars = when (id) {
                    "halo_calc_evaluate" -> 24_000
                    "halo_calc_graph", "halo_measure_outline", "halo_maps_arrived" -> 8_000
                    "halo_maps_saved_places", "halo_page_list" -> 24_000
                    else -> ToolExecutionPolicy.DEFAULT_MAX_OUTPUT
                }),
                presentation = when {
                    access -> ToolPresentation(title = "Prepare wheelchair route review", actionVerb = "Review",
                        sensitiveArguments = setOf("from", "to"))
                    id == "halo_maps_saved_places" -> ToolPresentation(title = "List saved places", actionVerb = "Read", sensitiveArguments = setOf("query", "collection"))
                    id == "halo_page_list" -> ToolPresentation(title = "List saved Today pages", actionVerb = "Read", sensitiveArguments = setOf("query"))
                    pageSave -> ToolPresentation(title = "Save Today page", actionVerb = "Save", targetArgument = "title")
                    pageRemove -> ToolPresentation(title = "Remove Today page", actionVerb = "Remove", targetArgument = "pageId")
                    writes -> ToolPresentation(title = "Keep place", actionVerb = "Keep", targetArgument = "title")
                    else -> null
                },
                operability = ToolOperability(capabilityId = capability, owner = owner,
                    operation = when {
                        pageExport -> ToolOperation.EXPORT
                        pageWrite -> ToolOperation.EDIT
                        writes -> ToolOperation.CREATE
                        presents -> ToolOperation.PRESENT
                        else -> ToolOperation.QUERY
                    },
                    resultEncoding = ToolResultEncoding.JSON,
                    resultSchema = mapOf("type" to "object", "properties" to shape.mapValues { mapOf("type" to it.value) },
                        "required" to when (id) {
                            "halo_maps_leave_by" -> listOf("found")
                            "halo_maps_saved_places" -> listOf("items")
                            "halo_page_list" -> listOf("pages")
                            "halo_calc_evaluate" -> listOf("expression", "value")
                            "halo_calc_convert" -> listOf("value", "unit", "manualRate")
                            "halo_measure_outline" -> listOf("points", "units", "wallLengthMetres", "gapMetres")
                            else -> shape.keys.toList()
                        }, "additionalProperties" to false),
                    sourceVersionArguments = when {
                        pageWrite || pageExport || pageEntry -> setOf("revision")
                        id == "halo_maps_arrived" -> setOf("place_version")
                        else -> emptySet()
                    },
                    resultIdFields = when {
                        pageWrite || pageExport || pageEntry -> setOf("pageId")
                        writes -> setOf("id")
                        else -> emptySet()
                    },
                    limitations = if (access) setOf("Local adult review only. Sending coordinates requires separate Power mode approval in Maps. Accessibility cannot be verified.") else when (owner) {
                        "AdaptivePlanner" -> setOf("The planning result contains section identifiers. Today resolves the current collector data separately.")
                        "AdaptivePageStore" -> setOf("Adult on-device use. Stored widgets contain layout identifiers, style and a title.")
                        "AdaptiveWidgetExport" -> setOf("The configuration contains section choices only. Android requires personal confirmation for widget placement.")
                        "AdaptiveRoutineExport" -> setOf("Read-only local summaries. Schedule and delivery require review and save in Halo.")
                        "HaloCalcEngine" -> setOf("Currency conversion uses a saved dated ECB reference rate or a rate supplied by the person. This tool does not fetch rates.")
                        "HaloMeasurement" -> setOf("Camera point placement and phone level are on-device interactions. Typed measures require explicit numeric inputs.")
                        else -> setOf("Adult local runs only. Organic Maps provides offline routing and region downloads. Live departures are off.")
                    }),
            )
        }
    }
}
