package com.halo.runtime.cognition.native

import com.halo.cognition.language.*
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.runtime.cognition.continuity.RunContinuityResolver
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.tools.skillPrompts
import com.halo.sdk.runtime.Source

internal data class NativeRead(val kind: HaloRequest, val tool: String, val args: Map<String, Any>)

private val resultTools = setOf("halo_calc_evaluate", "halo_calc_convert", "halo_measure_outline")
internal fun Interpretation.keepResult(): HaloRequest? {
    if (source !in setOf(Source.USER, Source.MICROPHONE) || confidence < 0.8f ||
        metadata["nativeSequence"] == "true" || (intent as? ToolActionIntent)?.reason != ToolActionReason.ACTION_INTENT) return null
    return PersonalRecallLanguage.resultDestination(transcript)
}

internal val localReadTools = setOf("halo_source_query", "halo_source_get", "halo_search_notebook",
    "halo_get_workspace_object", "halo_organizer_query", "halo_clock_query", "halo_calc_evaluate",
    "halo_record_status", "halo_daily_list", "halo_focus_status", "halo_discover_tools",
    "halo_calc_convert", "halo_measure_outline", "halo_search_memory", "halo_read_memory") + inventoryReadTools + ScenarioKind.entries.map { it.tool }

internal fun Interpretation.directMemory(): String? {
    if (source !in setOf(Source.USER, Source.MICROPHONE) || confidence < 0.8f ||
        metadata["nativeSequence"] == "true" || (intent as? ToolActionIntent)?.reason != ToolActionReason.ACTION_INTENT) return null
    return PersonalRecallLanguage.fact(transcript)
}

internal fun Interpretation.directNote(): LiteralNote? {
    if (source !in setOf(Source.USER, Source.MICROPHONE) || confidence < 0.8f ||
        metadata["nativeSequence"] == "true" || (intent as? ToolActionIntent)?.reason != ToolActionReason.ACTION_INTENT) return null
    return LiteralNote.parse(transcript)
}

internal fun Interpretation.directHaloRead(): NativeRead? {
    if (source !in setOf(Source.USER, Source.MICROPHONE) || confidence < 0.8f) return null
    val reason = (intent as? ToolActionIntent)?.reason ?: return null
    if (reason == HaloRequest.SCENARIO.reason && metadata["nativeSequence"] != "true") {
        ScenarioRequest.parse(transcript)?.let { return NativeRead(HaloRequest.SCENARIO,it.kind.tool,it.arguments) }
    }
    val spec = HaloToolLanguage.localRead(transcript)?.takeIf {
        it.kind.reason == reason && !it.needsPrevious
    } ?: return null
    return (if (source == Source.MICROPHONE) spec.withoutSearchEcho(transcript) else spec).nativeRead()
}

private val sentenceBreak = Regex("""[.?!]+ +""")

/** Some short decodes contain two exact sentences followed by the start of a third.
 * Only repair an already recognized, filtered read of the same kind. The original observation,
 * typed searches, note bodies, dictation and all action arguments remain intact. */
private fun HaloLocalRead.withoutSearchEcho(spoken: String): HaloLocalRead {
    if (topic.isBlank() || kind !in setOf(HaloRequest.LIBRARY, HaloRequest.STUDIO, HaloRequest.CANVAS,
            HaloRequest.MEMORIES, HaloRequest.ARTICLES)) return this
    val parts = spoken.trim().trimEnd('.', '?', '!').split(sentenceBreak, limit = 5)
    if (parts.size !in 2..4 || !parts[0].equals(parts[1], ignoreCase = true)) return this
    val first = parts.first()
    if (first.count { it == ' ' } < 2) return this
    for (index in 2..parts.lastIndex) {
        val part = parts[index]
        if (first.equals(part, ignoreCase = true)) continue
        if (index != parts.lastIndex || part.isBlank() || !first.startsWith("$part ", ignoreCase = true)) return this
    }
    val single = HaloToolLanguage.localRead(first) ?: return this
    return if (single.topic.isNotBlank() && single.topic != topic && copy(topic = single.topic) == single) single else this
}

internal fun Interpretation.referencedRead(): HaloLocalRead? {
    if (source !in setOf(Source.USER, Source.MICROPHONE) || confidence < 0.8f ||
        metadata["nativeSequence"] == "true") return null
    val reason = (intent as? ToolActionIntent)?.reason ?: return null
    return HaloToolLanguage.continuation(transcript)?.takeIf { it.kind.reason == reason }
}

private fun HaloLocalRead.nativeRead(): NativeRead? {
    val spec = this
    fun read(id: String, input: Map<String, Any> = emptyMap()) = NativeRead(spec.kind, id, input)
    return when (spec.kind) {
        HaloRequest.MEMORIES -> read("halo_search_memory", mapOf(
            "compact" to true, "intent" to "CURRENT", "query" to spec.topic))
        HaloRequest.ARTICLES, HaloRequest.SOURCES -> read("halo_source_query", buildMap {
            putAll(sourceReadArguments(spec.kind))
            if (spec.topic.isNotBlank()) put("articleQuery", spec.topic)
            if (spec.publisher.isNotBlank()) put("query", spec.publisher)
        })
        HaloRequest.LIBRARY, HaloRequest.STUDIO, HaloRequest.CANVAS ->
            NativeRead(HaloRequest.LIBRARY, "halo_search_notebook", buildMap {
                put("compact", true)
                if (spec.related) put("related", true) else put("limit", 5)
                put("query", spec.topic)
                spec.origin?.let { put("origin", it) }
            })
        HaloRequest.PLANNER -> read("halo_organizer_query", buildMap {
            put("compact", true)
            put("limit", 5)
            spec.day?.let { put("day", it) }
            spec.recordKind?.let { put("kind", it) }
        })
        HaloRequest.CLOCKS -> read("halo_clock_query", mapOf("compact" to true, "limit" to 5))
        HaloRequest.BOOK -> spec.recordKind?.let { read("halo_daily_list",mapOf("kind" to it)) }
        HaloRequest.RECORD -> read("halo_record_status")
        HaloRequest.FOCUS -> read("halo_focus_status")
        HaloRequest.CALCULATE -> read("halo_calc_evaluate", mapOf("expression" to spec.topic))
        HaloRequest.CONVERT -> spec.units?.let { (from, to) ->
            read("halo_calc_convert", mapOf("expression" to spec.topic, "from" to from, "to" to to))
        }
        HaloRequest.OUTLINE -> if (spec.wallMetres.size == 4) read("halo_measure_outline", mapOf(
            "walls" to spec.wallMetres.map { mapOf("metres" to it, "turn" to "RIGHT") })) else null
        HaloRequest.SKILLS -> read("halo_discover_tools", mapOf("catalogue" to true))
        else -> inventoryRead(spec.kind, spec.topic)
    }
}

private fun Interpretation.isReaderInput() =
    source in setOf(Source.USER, Source.MICROPHONE) && confidence >= 0.8f &&
        (intent == ConversationIntent || intent == QuestionIntent || intent is ToolActionIntent)

internal fun Interpretation.readerNavigation() = if (isReaderInput()) HaloToolLanguage.navigation(transcript) else null

internal fun Interpretation.readPosition(): Pair<Int, String>? {
    if (!isReaderInput()) return null
    return HaloToolLanguage.reference(transcript)
}

internal fun ConversationTurn.isNativeList(chat: String): Boolean =
    conversationId == chat && metadata["providerId"] == "native" &&
        metadata["haloReadDomain"] in setOf("ARTICLES", "LIBRARY", "MEMORIES", "SOURCES", "PLANNER", "CLOCKS")

internal fun ConversationTurn.isNativeDetail(chat: String): Boolean =
    conversationId == chat && metadata["providerId"] == "native" && metadata["haloReadPage"] in setOf("more", "end")

private data class ReadReceipt(val tool: String, val args: Map<String, Any?>, val details: String)

private val namedSearches = mapOf(
    "halo_maps_saved_places" to SavedSearchArea.PLACES,
    "halo_study_sessions" to SavedSearchArea.STUDY,
    "halo_routines_list" to SavedSearchArea.ROUTINES,
    "halo_page_list" to SavedSearchArea.PAGES,
)

private fun AgentRun.nativeReadReceipt(): ReadReceipt? {
    if (state != AgentRunState.COMPLETED ||
        steps.filterIsInstance<AgentStep.RunPrepared>().singleOrNull()?.kind != AgentRunKind.NATIVE) return null
    val call = steps.filterIsInstance<AgentStep.ToolInvocationPrepared>().singleOrNull() ?: return null
    if (call.toolId !in setOf("halo_source_query", "halo_search_notebook", "halo_source_get", "halo_get_workspace_object",
            "halo_organizer_query", "halo_clock_query", "halo_search_memory", "halo_read_memory") && call.toolId !in resultTools &&
        call.toolId !in namedSearches) return null
    val outcome = steps.filterIsInstance<AgentStep.ToolOutcomeRecorded>().singleOrNull() ?: return null
    if (call.runId != id || outcome.runId != id || call.toolId != outcome.toolId ||
        call.invocationId != outcome.invocationId || call.toolCallId != outcome.toolCallId || !outcome.success ||
        steps.recordedToolReceipts().singleOrNull()?.confirmsResult != true) return null
    val args = parsePage(call.argumentsJson)?.takeIf {
        call.toolId == "halo_organizer_query" && "freeMinutes" in it ||
            it["compact"] == true || call.toolId in resultTools || call.toolId == "halo_routines_list"
    } ?: return null
    return ReadReceipt(call.toolId, args, outcome.output.substringAfter("details:\n", outcome.output))
}

/**
 * Native execution finishes before the conversation commits the displayed answer. Permit just
 * that receipt, once, for reads with a receipt-bound follow-up. Execution stays terminal.
 */
fun AgentRun.acceptsNativeReadCommit(step: AgentStep): Boolean {
    if (step !is AgentStep.ResponseCommitted || step.runId != id || parentRunId != null ||
        step.interactionId != interactionId.value || step.commitId != "${id.value}:native:${interactionId.value}" ||
        steps.any { it is AgentStep.ResponseCommitted } || RunContinuityResolver.conversationId(this).isNullOrBlank()) return false
    val read = nativeReadReceipt() ?: return false
    return read.tool == "halo_calc_evaluate" || read.tool == "halo_organizer_query" &&
        "freeMinutes" in read.args && availableTimes(read.args, read.details) != null
}

private fun ConversationTurn.matchesRun(chat: String, run: AgentRun) =
    metadata["runId"] == run.id.value && metadata["interactionId"] == run.interactionId.value &&
        RunContinuityResolver.conversationId(run) == chat

/** Keep only selector numbers and presentation flags. The run store owns identities and offsets. */
internal fun AgentRun.nativeReadHints(display: String): Map<String, String> {
    val receipt = nativeReadReceipt() ?: return emptyMap()
    val hints = receipt.presentationHints(display)
    if (receipt.searchTerm(hints) == null) return hints
    return hints + ("haloSameTopic" to "true")
}

/** Reuse the person's filter only. Never copy a matched row, publisher, answer or pagination token. */
private fun ReadReceipt.searchTerm(hints: Map<String, String>): String? {
    val scope = hints["haloRefineSearch"] ?: hints["haloSearchScope"] ?: return null
    val area = SavedSearchArea.entries.firstOrNull { it.name == scope } ?: return null
    val topic = args[if (area == SavedSearchArea.NEWS) "articleQuery" else "query"] as? String ?: return null
    if (area.draft(topic, "en") == null ||
        com.halo.runtime.cognition.memory.MemorySensitivityClassifier.classify(topic) ==
        com.halo.runtime.cognition.memory.MemorySensitivity.SECRET) return null
    return topic
}

internal data class FollowUpRead(val previousTool: String, val read: NativeRead)

private fun ConversationTurn.continueSearch(chat: String, run: AgentRun, request: HaloLocalRead): FollowUpRead? {
    if (conversationId != chat || metadata["providerId"] != "native" || !matchesRun(chat, run)) return null
    val receipt = run.nativeReadReceipt() ?: return null
    val hints = receipt.presentationHints(assistantText)
    if (hints.any { (key, value) -> metadata[key] != value } ||
        metadata["haloRefineSearch"] != hints["haloRefineSearch"] ||
        metadata["haloSearchScope"] != hints["haloSearchScope"]) return null
    val destination: SavedSearchArea
    val term: String
    if (request.sameScope) {
        val scope = hints["haloRefineSearch"] ?: hints["haloSearchScope"] ?: return null
        destination = SavedSearchArea.entries.firstOrNull { it.name == scope } ?: return null
        // Never silently widen a publisher-specific search to every feed.
        if (destination == SavedSearchArea.NEWS && receipt.args["query"] != null) return null
        term = request.topic
    } else {
        if (metadata["haloSameTopic"] != "true") return null
        destination = request.sameTopic ?: return null
        term = receipt.searchTerm(hints) ?: return null
    }
    val draft = destination.draft(term, "en") ?: return null
    val spec = HaloToolLanguage.localRead(draft)?.takeIf {
        it.kind == destination.request && it.origin == destination.origin && !it.needsPrevious &&
            it.related == (destination == SavedSearchArea.RELATED) && it.topic == term
    } ?: return null
    return FollowUpRead(receipt.tool, spec.nativeRead() ?: return null)
}

/** A selection is an ordinal only. Recover the actual time from the committed tool receipt. */
internal fun ConversationTurn.bookingArguments(chat: String, run: AgentRun, command: NativePlannerIntent,
    clock: java.time.Clock = java.time.Clock.systemDefaultZone()): Map<String, Any>? {
    if (command.action != "BOOK" || conversationId != chat || metadata["providerId"] != "native" || !matchesRun(chat, run)) return null
    val request = metadata["requestId"]?.takeIf(String::isNotBlank) ?: return null
    val commit = run.steps.filterIsInstance<AgentStep.ResponseCommitted>().singleOrNull() ?: return null
    if (run.parentRunId != null || commit.runId != run.id || commit.interactionId != run.interactionId.value ||
        commit.commitId != "${run.id.value}:$request" || commit.commitId != metadata["commitId"]) return null
    val receipt = run.nativeReadReceipt()?.takeIf { it.tool == "halo_organizer_query" } ?: return null
    val times = availableTimes(receipt.args, receipt.details) ?: return null
    if (times.zone != clock.zone || assistantText != times.display || metadata["haloSlotCount"] != times.slots.size.toString()) return null
    val (start, end) = times.slots.getOrNull((command.option ?: return null) - 1) ?: return null
    if (start.atZone(times.zone).toInstant() <= clock.instant()) return null
    val title = command.title?.trim()?.takeIf { it.length in 1..200 && it.none(Char::isISOControl) } ?: return null
    return mapOf("recheckPhone" to times.phone, "record" to mapOf(
        "kind" to "EVENT", "title" to title, "time" to mapOf(
            "start" to start.toString(), "end" to end.toString(), "zoneId" to times.zone.id,
            "startOffset" to start.atZone(times.zone).offset.toString(), "endOffset" to end.atZone(times.zone).offset.toString()
        )
    ))
}

private fun ReadReceipt.presentationHints(display: String): Map<String, String> {
    if (tool == "halo_organizer_query" && "freeMinutes" in args)
        return availableTimes(args, details)?.takeIf { it.display == display && it.slots.isNotEmpty() }?.let {
            mapOf("haloSlotCount" to it.slots.size.toString())
        }.orEmpty()
    val receipt = this
    val page = parsePage(receipt.details) ?: return emptyMap()
    namedSearches[tool]?.let { area ->
        val query = args["query"] as? String ?: ""
        val expected = inventoryRead(area.request, query) ?: return emptyMap()
        if (args.keys != expected.args.keys || expected.args.any { (key, value) ->
            if (value is Int) args[key] != value.toLong() else args[key] != value
        } || inventoryResponse(tool, details, expected.args) != display) return emptyMap()
        return mapOf("haloRefineSearch" to area.name)
    }
    if (receipt.tool in resultTools) {
        if (instrumentResult(receipt.tool, receipt.args, page) != display) return emptyMap()
        return mapOf("haloResultTool" to receipt.tool)
    }
    if (receipt.tool == "halo_search_memory" && receipt.args["intent"] == "CURRENT" &&
        display == memoryReply(page) && (page["items"] as? List<*>)?.isEmpty() == true)
        return mapOf("haloRefineSearch" to "MEMORY")
    if (receipt.tool == "halo_search_notebook" && receipt.args["related"] == true &&
        display == relatedReply(page)) return mapOf("haloRefineSearch" to "RELATED")
    if (tool == "halo_source_query" && args["view"] == "ARTICLES" && args["selectedOnly"] == true &&
        page["view"] == "ARTICLES" && page["fetched"] == false && page["compact"] == true &&
        (page["total"] as? Number)?.toInt() == 0 && (page["articles"] as? List<*>)?.isEmpty() == true &&
        display == sourceReadResponse(details, "ARTICLES", args)) return mapOf("haloRefineSearch" to "NEWS")
    if (receipt.tool == "halo_search_notebook" && receipt.args["related"] != true &&
        (page["total"] as? Number)?.toInt() == 0 && display == libraryPage(page)) {
        val scope = SavedSearchArea.entries.firstOrNull {
            it.request == HaloRequest.LIBRARY && it != SavedSearchArea.RELATED && it.origin == receipt.args["origin"]
        } ?: return emptyMap()
        return mapOf("haloRefineSearch" to scope.name)
    }
    return when (receipt.tool) {
        "halo_source_query", "halo_search_notebook", "halo_search_memory", "halo_organizer_query", "halo_clock_query" -> {
            val list = receipt.verifiedList(page, display) ?: return emptyMap()
            buildMap {
                put("haloReadDomain", list.kind.name)
                if (list.offset > 0) put("haloReadBack", "true")
                if (list.next != null) put("haloReadMoreResults", "true")
                if (list.kind in selectableLists) {
                    SavedSearchArea.entries.firstOrNull { it.request == list.kind && it.origin == receipt.args["origin"] }
                        ?.let { put("haloSearchScope", it.name) }
                    val positions = (0..4).filter { rowRead(page, list.kind, it to "item") != null }
                    if (positions.isNotEmpty()) put("haloReadPositions", positions.joinToString(",") { (it + 1).toString() })
                }
            }
        }
        else -> {
            val result = detail(page, receipt.args, receipt.tool) ?: return emptyMap()
            if (display != result.display) emptyMap()
            else buildMap {
                put("haloReadPage", if (result.next == null) "end" else "more")
                put("haloReadList", "true")
                if (result.offset > 0) put("haloReadBack", "true")
            }
        }
    }
}

private fun ConversationTurn.verifiedResult(chat: String, run: AgentRun): ReadReceipt? {
    if (metadata["providerId"] != "native" || conversationId != chat || !matchesRun(chat, run)) return null
    val receipt = run.nativeReadReceipt() ?: return null
    if (receipt.tool !in resultTools || metadata["haloResultTool"] != receipt.tool) return null
    val page = parsePage(receipt.details) ?: return null
    return receipt.takeIf { instrumentResult(it.tool, it.args, page) == assistantText }
}

/** Bounded, display-only calculator card. Do not turn a rounded display value back into an operand. */
data class NativeCalculationCard(val expression: String, val displayValue: String, val decimal: String = displayValue)

fun ConversationTurn.calculationCard(chat: String, run: AgentRun): NativeCalculationCard? {
    val request = metadata["requestId"]?.takeIf(String::isNotBlank) ?: return null
    val commit = run.steps.filterIsInstance<AgentStep.ResponseCommitted>().singleOrNull() ?: return null
    if (run.parentRunId != null || commit.runId != run.id || commit.interactionId != run.interactionId.value ||
        commit.commitId != "${run.id.value}:$request" || commit.commitId != metadata["commitId"]) return null
    val receipt = verifiedResult(chat, run)?.takeIf { it.tool == "halo_calc_evaluate" } ?: return null
    val page = parsePage(receipt.details) ?: return null
    val expression = page["expression"].label()?.takeIf { it.length in 1..180 } ?: return null
    val value = page["value"].decimalLabel() ?: return null
    return NativeCalculationCard(expression, value, page.key("value") ?: return null)
}

/** Use the full recorded decimal, never the displayed 14-digit approximation or an assistant expression. */
internal fun ConversationTurn.calculatePrevious(chat: String, run: AgentRun, spec: HaloLocalRead): FollowUpRead? {
    val step = spec.calculation ?: return null
    val rhs = spec.topic
    if (step.draft(rhs, "en") == null) return null
    val receipt = verifiedResult(chat, run)?.takeIf { it.tool == "halo_calc_evaluate" } ?: return null
    val page = parsePage(receipt.details) ?: return null
    val raw = page.key("value")?.takeIf { it.length <= 160 } ?: return null
    val expression = step.expression(raw, rhs) ?: return null
    return FollowUpRead(receipt.tool, NativeRead(HaloRequest.CALCULATE, receipt.tool, mapOf("expression" to expression)))
}

/** Reconvert the original quantity. Never chain through the rounded number in the answer. */
internal fun ConversationTurn.convertPrevious(chat: String, run: AgentRun, ref: ConversionReference): FollowUpRead? {
    val receipt = verifiedResult(chat, run) ?: return null
    val from: String
    val amount: String
    if (ref.quantity == PriorQuantity.CONVERSION) {
        if (receipt.tool != "halo_calc_convert" || receipt.args.keys != setOf("expression", "from", "to")) return null
        from = receipt.args["from"] as? String ?: return null
        val previousUnit = receipt.args["to"] as? String ?: return null
        if (!HaloInstrumentLanguage.compatibleUnits(from, previousUnit)) return null
        amount = receipt.args["expression"] as? String ?: return null
        if (amount.length !in 1..48 || !amount.matches(Regex("""-?(?:[0-9]+(?:\.[0-9]+)?|\.[0-9]+)"""))) return null
    } else {
        if (receipt.tool != "halo_measure_outline") return null
        val area = ref.quantity == PriorQuantity.ROOM_AREA
        val page = parsePage(receipt.details) ?: return null
        val number = page[if (area) "areaSquareMetres" else "wallLengthMetres"] as? Number ?: return null
        from = if (area) "M2" else "M"
        amount = number.toString().toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it.scale() in -12..28 }
            ?.stripTrailingZeros()?.toPlainString()?.takeIf { it.length <= 48 } ?: return null
    }
    if (!HaloInstrumentLanguage.compatibleUnits(from, ref.target)) return null
    return FollowUpRead(receipt.tool, NativeRead(HaloRequest.CONVERT, "halo_calc_convert",
        mapOf("expression" to amount, "from" to from, "to" to ref.target)))
}

private fun ReadReceipt.noteTitle(category: String, value: String): String {
    val subject = when (tool) {
        "halo_measure_outline" -> {
            val walls = args["walls"] as? List<*> ?: return category
            if (walls.size != 4 || walls.take(2) != walls.drop(2)) return category
            val sides = walls.take(2).map { ((it as? Map<*, *>)?.get("metres") as? Number)?.decimalLabel() ?: return category }
            "${sides[0]} × ${sides[1]} m"
        }
        "halo_calc_convert" -> value.substringBefore(" = ") + " → " + value.substringAfter(" = ").substringAfter(' ')
        else -> value.substringBefore(" = ")
    }
    return "$category · $subject".take(96).trimEnd { it.isHighSurrogate() }
}

/** Never extract a write from a model answer, an article, a mutable list, or the user's query. */
internal fun ConversationTurn.resultToKeep(chat: String, run: AgentRun, destination: HaloRequest): NativeRead? {
    val receipt = verifiedResult(chat, run) ?: return null
    val category = when (receipt.tool) {
        "halo_measure_outline" -> "Room measurement"
        "halo_calc_convert" -> "Conversion"
        else -> "Calculation"
    }
    val value = assistantText.replace("\n", " · ")
    if (value.length > 230 || value.any(Char::isISOControl)) return null
    return when (destination) {
        HaloRequest.REMEMBER -> {
            val fact = "$category · $value"
            if (PersonalRecallLanguage.fact("Remember that $fact") != fact) return null
            NativeRead(destination, "halo_remember", mapOf("content" to fact))
        }
        HaloRequest.NEW_NOTE -> NativeRead(destination, "halo_create_note",
            mapOf("title" to receipt.noteTitle(category, value), "body" to value))
        else -> null
    }
}

private val selectableLists = setOf(HaloRequest.ARTICLES, HaloRequest.LIBRARY, HaloRequest.MEMORIES)
private data class VerifiedList(val kind: HaloRequest, val offset: Int, val next: Int?)

/** Only page the small read-only requests the native path can construct. Never replay arbitrary tool input. */
private fun ReadReceipt.verifiedList(page: Map<*, *>, display: String): VerifiedList? {
    val offset = (args["offset"] as? Number)?.toInt() ?: 0
    if (offset !in 0..2_000_000 || ((page["offset"] as? Number)?.toInt() ?: 0) != offset) return null
    val kind: HaloRequest
    val key: String
    val allowed: Set<String>
    val rendered = when (tool) {
        "halo_source_query" -> {
            if (args["selectedOnly"] != true || page["view"] != args["view"] ||
                page["compact"] != true || page["fetched"] != false) return null
            kind = when (args["view"]) {
                "ARTICLES" -> HaloRequest.ARTICLES
                "SOURCES" -> HaloRequest.SOURCES
                else -> return null
            }
            key = if (kind == HaloRequest.ARTICLES) "articles" else "sources"
            allowed = setOf("view", "selectedOnly", "query", "articleQuery")
            sourceReadResponse(details, kind.name, args)
        }
        "halo_search_memory" -> {
            val rows = page["items"] as? List<*> ?: return null
            if (args.keys != setOf("intent", "query", "compact") || args["intent"] != "CURRENT" ||
                args["query"] !is String || args["compact"] != true || rows.size !in 1..5 ||
                page.keys != setOf("items", "intent") || memoryReply(page) != display ||
                rows.map { (it as? Map<*, *>)?.key("id") }.distinct().size != rows.size) return null
            return VerifiedList(HaloRequest.MEMORIES, 0, null)
        }
        "halo_search_notebook" -> {
            kind = HaloRequest.LIBRARY
            if (args["query"] !is String) return null
            key = "items"
            allowed = setOf("query", "origin")
            libraryPage(page)
        }
        "halo_organizer_query", "halo_clock_query" -> {
            val clocks = tool == "halo_clock_query"
            kind = if (clocks) HaloRequest.CLOCKS else HaloRequest.PLANNER
            key = "rows"
            allowed = if (clocks) emptySet() else setOf("kind", "day")
            plannerPage(page, args, clocks)
        }
        else -> return null
    }
    if (display != rendered || args.keys.any { it !in allowed && it !in setOf("compact", "limit", "offset") }) return null
    val size = (page[key] as? List<*>)?.size ?: return null
    val total = (page["total"] as? Number)?.toInt() ?: return null
    if (size !in 1..5 || offset + size > total) return null
    val next = (page["nextOffset"] as? Number)?.toInt()
    if (next != null && (next != offset + size || next >= total)) return null
    return VerifiedList(kind, offset, next)
}

private fun ReadReceipt.reopen(kind: HaloRequest, offset: Int): NativeRead {
    val key = if (tool == "halo_source_get") "textOffset" else "offset"
    return NativeRead(kind, tool, buildMap {
        args.forEach { (k, v) -> if (k != key && v != null) put(k, v) }
        if (offset > 0) put(key, offset)
    })
}

private fun ReadReceipt.selectedItem(page: Map<*, *>, display: String): Pair<NativeRead, DetailPage>? {
    val result = detail(page, args, tool)?.takeIf { it.display == display } ?: return null
    val (kind, identity) = when (tool) {
        "halo_source_get" -> HaloRequest.ARTICLE_DETAIL to setOf("id", "articleId", "contentRevision", "version")
        "halo_get_workspace_object" -> HaloRequest.LIBRARY to setOf("objectId", "sourceVersion")
        "halo_read_memory" -> HaloRequest.MEMORIES to setOf("id", "version")
        else -> return null
    }
    val pinned = buildMap<String, Any> {
        put("compact", true)
        for (key in identity) {
            val value = args[key] ?: return null
            put(key, if (key == "version" && tool == "halo_source_get") (value as? Number)?.toLong() ?: return null else value)
        }
    }
    return NativeRead(kind, tool, pinned) to result
}

private fun NativeRead.atOffset(offset: Int): NativeRead {
    if (offset == 0) return this
    val name = if (tool == "halo_source_get") "textOffset" else "offset"
    return copy(args = args + (name to offset))
}

/** Previous boundaries come from verified earlier excerpts, never guessed by subtracting a fixed size.
 * The history lookup is scoped to an uninterrupted reading sequence in the active conversation.
 * Returning to a list calls its owner again so deleted or newly private items cannot be replayed. */
internal suspend fun ConversationTurn.navigateRead(
    chat: String, run: AgentRun, move: SavedReadNavigation?,
    history: suspend (String) -> List<ConversationTurn>, store: AgentRunStore,
    position: Pair<Int, String>? = null,
): NativeRead? {
    if (!matchesRun(chat, run)) return null
    val receipt = run.nativeReadReceipt() ?: return null
    val page = parsePage(receipt.details) ?: return null
    val current = if (isNativeDetail(chat)) receipt.selectedItem(page, assistantText) ?: return null else null
    val list = if (isNativeList(chat)) receipt.verifiedList(page, assistantText)
        ?.takeIf { it.kind.name == metadata["haloReadDomain"] } ?: return null else null
    if (current == null && list == null) return null
    if (move == SavedReadNavigation.NEXT && current != null) {
        if (metadata["haloReadPage"] != "more") return null
        return current.first.atOffset(current.second.next ?: return null)
    }
    if (move == SavedReadNavigation.MORE_RESULTS || move == SavedReadNavigation.NEXT) {
        return list?.let { receipt.reopen(it.kind, it.next ?: return null) }
    }
    if ((move == null) != (position != null)) return null
    if (move != SavedReadNavigation.PREVIOUS && current == null) return null
    if (current != null && move != SavedReadNavigation.PREVIOUS) {
        val source = sourceList(chat, current.first, history, store) ?: return null
        val index = source.rows.indexOf(current.first)
        return when (move) {
            SavedReadNavigation.LIST -> source.read
            SavedReadNavigation.NEXT_ITEM -> source.rows.getOrNull(index + 1)
            SavedReadNavigation.PREVIOUS_ITEM -> source.rows.getOrNull(index - 1)
            null -> position?.takeIf { it.first in 0..4 }?.let { rowRead(source.data, source.read.kind, it) }
            else -> null
        }
    }
    if (move == SavedReadNavigation.PREVIOUS && (current?.second?.offset ?: list?.offset) == 0) return null
    val turns = history(chat)
    if (turns.lastOrNull() != this) return null
    for (prior in turns.takeLast(65).asReversed().drop(1)) {
        if (!prior.isNativeList(chat) && !prior.isNativeDetail(chat)) break
        val oldId = prior.metadata["runId"]?.takeIf { it.isNotBlank() } ?: break
        val old = store.get(AgentRunId(oldId))?.takeIf { prior.matchesRun(chat, it) } ?: break
        val previous = old.nativeReadReceipt() ?: break
        val data = parsePage(previous.details) ?: break
        if (prior.isNativeDetail(chat)) {
            val seen = previous.selectedItem(data, prior.assistantText) ?: break
            if (current == null) continue
            if (seen.first != current.first) break
            if (seen.second.next == current.second.offset) return seen.first.atOffset(seen.second.offset)
        } else {
            val before = previous.verifiedList(data, prior.assistantText)
                ?.takeIf { it.kind.name == prior.metadata["haloReadDomain"] } ?: break
            if (current != null) break
            if (list == null || before.kind != list.kind || receipt.args - "offset" != previous.args - "offset") break
            if (before.next == list.offset) return previous.reopen(before.kind, before.offset)
        }
    }
    return null
}

private data class DisplayedList(val turn: ConversationTurn, val run: AgentRun, val read: NativeRead,
    val data: Map<*, *>, val rows: List<NativeRead?>)

/** Verify each excerpt against the same displayed list. Never rerank a search to guess a row. */
private suspend fun ConversationTurn.sourceList(chat: String, item: NativeRead,
    history: suspend (String) -> List<ConversationTurn>, store: AgentRunStore): DisplayedList? {
    val turns = history(chat)
    if (turns.lastOrNull() != this) return null
    val opened = mutableSetOf(item)
    for (prior in turns.takeLast(65).asReversed().drop(1)) {
        if (!prior.isNativeList(chat) && !prior.isNativeDetail(chat)) return null
        val id = prior.metadata["runId"]?.takeIf(String::isNotBlank) ?: return null
        val run = store.get(AgentRunId(id))?.takeIf { prior.matchesRun(chat, it) } ?: return null
        val receipt = run.nativeReadReceipt() ?: return null
        val page = parsePage(receipt.details) ?: return null
        if (prior.isNativeDetail(chat)) {
            opened += receipt.selectedItem(page, prior.assistantText)?.first ?: return null
            continue
        }
        val list = receipt.verifiedList(page, prior.assistantText) ?: return null
        if (list.kind !in selectableLists || list.kind.name != prior.metadata["haloReadDomain"]) return null
        val rows = (0..4).map { rowRead(page, list.kind, it to "item") }
        if (!opened.all { read -> rows.count { it == read } == 1 }) return null
        return DisplayedList(prior, run, receipt.reopen(list.kind, list.offset), page, rows)
    }
    return null
}

internal suspend fun ConversationTurn.resumeSearch(chat: String, run: AgentRun, request: HaloLocalRead,
    history: suspend (String) -> List<ConversationTurn>, store: AgentRunStore): FollowUpRead? {
    if (!isNativeDetail(chat)) return continueSearch(chat, run, request)
    if (metadata["haloReadList"] != "true" || !matchesRun(chat, run)) return null
    val receipt = run.nativeReadReceipt() ?: return null
    val page = parsePage(receipt.details) ?: return null
    val item = receipt.selectedItem(page, assistantText)?.first ?: return null
    val source = sourceList(chat, item, history, store) ?: return null
    return source.turn.continueSearch(chat, source.run, request)
}

/** Bind only a displayed row of the previous native answer. Never resolve a position against a new search. */
internal fun ConversationTurn.positionRead(chat: String, run: AgentRun, position: Pair<Int, String>): NativeRead? {
    if (!isNativeList(chat) || !matchesRun(chat, run)) return null
    val domain = selectableLists.singleOrNull { it.name == metadata["haloReadDomain"] } ?: return null
    val receipt = run.nativeReadReceipt() ?: return null
    val page = parsePage(receipt.details) ?: return null
    if (position.first !in 0..4 || receipt.verifiedList(page, assistantText)?.kind?.name != metadata["haloReadDomain"]) return null
    return rowRead(page, domain, position)
}

private val memoryVersion = Regex("[a-f0-9]{64}")

private fun rowRead(page: Map<*, *>, kind: HaloRequest, position: Pair<Int, String>): NativeRead? {
    val articles = kind == HaloRequest.ARTICLES
    val rows = page[if (articles) "articles" else "items"] as? List<*> ?: return null
    val row = rows.getOrNull(position.first) as? Map<*, *> ?: return null
    val id = row.key("id") ?: return null
    val label = position.second
    if (kind == HaloRequest.MEMORIES) {
        if (label !in setOf("one", "item", "result", "memory") || id.length > 200 ||
            id.startsWith("episode:") || id.any(Char::isISOControl)) return null
        val version = row.key("version")?.takeIf(memoryVersion::matches) ?: return null
        return NativeRead(kind, "halo_read_memory", mapOf("id" to id, "version" to version, "compact" to true))
    }
    if (label == "memory" || row["title"].label() == null) return null
    HaloToolLanguage.savedOrigin(label)?.let { if (articles || row["origin"] != it) return null }
    if (articles) {
        if (label == "note" || page["view"] != "ARTICLES" || page["compact"] != true || page["fetched"] != false) return null
        return NativeRead(HaloRequest.ARTICLE_DETAIL, "halo_source_get", mapOf(
            "id" to id, "compact" to true, "version" to ((row["version"] as? Number)?.toLong() ?: return null),
            "contentRevision" to (row.key("contentRevision") ?: return null), "articleId" to (row.key("articleId") ?: return null)))
    }
    if (label in setOf("headline", "article", "story") || (label == "note" && row["kind"] != "NOTE")) return null
    return NativeRead(HaloRequest.LIBRARY, "halo_get_workspace_object", mapOf(
        "objectId" to id, "sourceVersion" to (row.key("version") ?: return null), "compact" to true))
}

private fun parsePage(text: String) = runCatching { ToolArgumentCanonicalizer.parseToArgumentsMap(text) }.getOrNull()
private fun Map<*, *>.key(name: String) = (this[name] as? String)?.takeIf { it.isNotBlank() }
private val controls = Regex("""[\p{C}\s]+""")
private val bodyControls = Regex("""[\p{Cc}\p{Cf}&&[^\t\u200D]]""")
private fun Any?.label(max: Int = 140) = (this as? String)?.replace(controls, " ")?.trim()?.takeIf(String::isNotEmpty)
    ?.let { if (it.length <= max) it else it.take(max).dropLastWhile(Char::isHighSurrogate) + "…" }
private fun Any?.pretty() = label(52)?.lowercase()?.replace('_', ' ')?.replaceFirstChar { it.uppercase() }
private fun duration(ms: Number): String {
    val seconds = (ms.toLong().coerceAtLeast(0) + 999) / 1000
    return if (seconds < 60) "$seconds s" else "${seconds / 60} min ${seconds % 60} s"
}

private inline fun numbered(page: Map<*, *>, key: String, title: String, empty: String,
    format: (Map<*, *>) -> String?): String? {
    val rows = page[key] as? List<*> ?: return null
    val total = (page["total"] as? Number)?.toInt() ?: rows.size
    if (total < rows.size || (rows.isEmpty() && total > 0)) return null
    if (rows.isEmpty()) return empty
    val shown = rows.take(5).mapIndexed { i, row ->
        val text = format(row as? Map<*, *> ?: return null) ?: return null
        "${i + 1}. $text"
    }
    val offset = (page["offset"] as? Number)?.toInt() ?: 0
    val count = when {
        offset > 0 -> " (${offset + 1}–${offset + shown.size} of $total)"
        total > shown.size -> " (${shown.size} of $total)"
        else -> ""
    }
    return "$title$count\n" + shown.joinToString("\n")
}

private fun libraryPage(page: Map<*, *>): String? {
    if (page["total"] !is Number) return null
    val result = numbered(page, "items", "Saved work", "I found no matching saved items. Try a topic in Notebook. Older saves may be listed as notes.") {
        val title = it["title"].label(100) ?: return@numbered null
        val origin = it["origin"].pretty() ?: it["kind"].pretty()
        val preview = it["preview"].label(112)?.takeUnless { text -> text == title || title.endsWith(" · $text") }
        listOfNotNull(title, origin, preview).joinToString(" · ")
    } ?: return null
    return if ((page["total"] as Number).toInt() == 0) result else "$result\n\nTry “Read the first one”."
}

private fun plannerPage(page: Map<*, *>, args: Map<String, Any?>, clocks: Boolean): String? {
    val coverage = page["coverage"] as? Map<*, *> ?: return null
    val scope = if (clocks) "SAVED_CLOCKS" else if ("day" in args) "HALO_AGENDA" else "ACTIVE_RECORDS"
    if (page["compact"] != true || coverage["scope"] != scope || page["total"] !is Number) return null
    val zone = page["zoneId"].label() ?: return null
    val day = page["date"].label()
    if (scope == "HALO_AGENDA" && day == null) return null
    val group = args["kind"].pretty()?.plus("s") ?: "Planner"
    val heading = if (clocks) "World clocks" else listOfNotNull("Halo $group", day, zone).joinToString(" · ")
    val intro = if (clocks) "Phone · ${page["phoneLocalTime"].label() ?: return null} · $zone\n" else ""
    val limited = when (coverage["access"]) {
        "SHARED_ONLY" -> "Showing shared items only.\n"
        "RESTRICTED" -> return intro + "Saved clocks are unavailable in this profile."
        "PROFILE" -> ""
        else -> return null
    }
    val result = numbered(page, "rows", heading, "$heading\nNo matching active items.") { row ->
        val title = row["title"].label() ?: return@numbered null
        if ("kind" in args && row["kind"] != args["kind"]) return@numbered null
        val date = row["date"].label()
        val time = if (row["allDay"] == true) "All day" else row["localTime"].label()
        val timer = (row["remainingMs"] as? Number)?.let { duration(it) }
        listOfNotNull(title, date?.takeUnless { it == day }, time, if (clocks) row["zoneId"].label() else null,
            if (row["repeating"] == true) "Repeats" else null, row["timerState"].pretty(), timer,
            if ("noOccurrenceBefore" in row) "No occurrence in the next year" else null).joinToString(" · ")
    } ?: return null
    return intro + limited + result
}

private data class DetailPage(val display: String, val offset: Int, val next: Int?)

private fun detail(page: Map<*, *>, args: Map<String, Any?>, tool: String): DetailPage? {
    if (tool == "halo_read_memory") {
        if (args.keys != setOf("id", "version", "compact") || args["compact"] != true ||
            page.key("id") == null || page["id"] != args["id"] || page["version"] != args["version"] ||
            page.key("version")?.matches(memoryVersion) != true) return null
        val kind = com.halo.runtime.cognition.memory.MemoryKind.entries.firstOrNull {
            it.name == page["kind"] && it.name != "EPISODE"
        } ?: return null
        val scope = when (page["scope"]) {
            "GLOBAL" -> "Everywhere"
            "PROJECT" -> "This project"
            "DEVICE" -> "Device"
            "WORKSPACE_OBJECT" -> "Saved item"
            else -> return null
        }
        val truncated = page["truncated"] as? Boolean ?: return null
        val value = page.key("content")?.takeIf { it.length <= 1000 }?.label(1000) ?: return null
        if (com.halo.runtime.cognition.memory.MemorySensitivityClassifier.classify(value) ==
            com.halo.runtime.cognition.memory.MemorySensitivity.SECRET) return null
        val suffix = if (truncated) "…\nOpen Memory to read the rest." else ""
        return DetailPage("Saved memory · ${kind.name.pretty()} · $scope\n$value$suffix", 0, null)
    }
    val article = tool == "halo_source_get"
    if (!article && tool != "halo_get_workspace_object") return null
    val title = page["title"].label(220) ?: return null
    if (article) {
        if (listOf("id", "articleId", "contentRevision").any { page.key(it) == null || page[it] != args[it] } ||
            (page["version"] as? Number)?.toLong() != (args["version"] as? Number)?.toLong()) return null
    } else if (page.key("id") == null || page.key("version") == null || page.key("id") != args["objectId"] ||
        page.key("version") != args["sourceVersion"]) return null
    val offsetKey = if (article) "textOffset" else "offset"
    val offset = (args[offsetKey] as? Number)?.toLong() ?: 0L
    if (offset !in 0L..Int.MAX_VALUE.toLong() || ((page[offsetKey] as? Number)?.toLong() ?: 0L) != offset) return null
    val raw = page["text"] as? String
    val next = (page[if (article) "nextTextOffset" else "nextOffset"] as? Number)?.toLong()
    if (next != null && (next <= offset || next > Int.MAX_VALUE || raw == null || next != offset + raw.length)) return null
    // Offsets always count original UTF-16 units. Never truncate an already bounded owner page.
    val body = if (article) page.key("readingText") ?: raw else raw
    val text = body?.takeIf { it.length <= 3600 }?.lineSequence()?.map { line ->
        line.replace(bodyControls, " ").trimEnd()
    }?.joinToString("\n")?.trim()?.takeIf(String::isNotBlank)
    // Older result notes used the whole body as a title suffix. Keep the saved
    // body complete and shorten only an exact duplicate in a single-page note.
    val heading = if (!article && page["kind"] == "NOTE" && text != null && offset == 0L && next == null &&
        title.substringBefore(" · ") in setOf("Calculation", "Conversion", "Room measurement") &&
        title.substringAfter(" · ", "") == text) title.substringBefore(" · ") else title
    val header = listOfNotNull(heading, page["publisher"].label(), if (page["stale"] == true) "Out of date · times are from the saved copy" else null,
        if (page["textSource"] == "FEED_SUMMARY") "Feed summary" else null).joinToString(" · ")
    val more = if (next != null) "\n\nSay “Keep reading” for the next part." else ""
    val excerpt = text ?: when {
        next != null -> "This part contains no readable text."
        page["kind"] == "STUDIO" -> "This Studio project has no saved text. Open it in Studio to view the artwork."
        page["kind"] == "CANVAS" -> "This board has no readable text. Open it in Canvas to see the drawing."
        page["kind"] in setOf("MEDIA", "FILE") -> "Only the file name is available here. Open it in Library to see the contents."
        else -> "There’s no more saved text to read."
    }
    return DetailPage("$header\n$excerpt$more", offset.toInt(), next?.toInt())
}

private fun directory(details: String): String? {
    val lines = details.lineSequence().toList()
    val count = lines.firstOrNull()?.removePrefix("Available groups: ")?.toIntOrNull() ?: return null
    if (count == 0) return "No tools are available here. Check Skills and this chat’s settings."
    val groups = lines.drop(1).mapNotNull { line ->
        if (" e.g. halo_" !in line) return@mapNotNull null
        line.substringBefore(" (").removePrefix("halo.").replace('.', ' ').replace('-', ' ').pretty()
    }.distinct()
    if (groups.isEmpty()) return null
    val examples = lines.mapNotNull { skillPrompts[it.substringAfter(" e.g. ", "")] }.distinct().take(3)
    return buildString {
        append("Available skills · $count groups\n")
        if (examples.isNotEmpty()) {
            append("\nTry asking\n")
            examples.forEach { append("“$it”\n") }
            append("\n")
        }
        append(groups.joinToString(" · "))
        if (groups.size < count) append(" · …")
        append("\n\nI’ll check access before making changes.")
    }
}

internal fun nativeReadResponse(request: NativeCapabilityRequest, details: String): String {
    val unavailable = "I couldn’t verify the saved result. Ask for the list again or open the tool to check it."
    if (request.operation == "halo_discover_tools") return directory(details) ?: "Open Skills to check which tools are enabled."
    if (request.operation in inventoryReadTools) return inventoryResponse(request.operation, details, request.arguments)
        ?: "I couldn’t verify the available options. Open the tool to check its current settings."
    if (request.operation == "halo_source_query")
        return sourceReadResponse(details, request.arguments["view"].toString(), request.arguments)
    val page = parsePage(details) ?: return unavailable
    ScenarioKind.forTool(request.operation)?.let { kind ->
        if (request.arguments.keys != kind.fields.toSet()) return unavailable
        val expected = kind.fields.joinToString("|") { request.arguments[it] as? String ?: "" }
        if (expected != page["seed"]) return unavailable
        return page["summary"].label(600) ?: unavailable
    }
    return when (request.operation) {
        "halo_search_memory" -> if (request.arguments["compact"] == true && request.arguments["intent"] == "CURRENT")
            memoryReply(page) else null
        "halo_search_notebook" -> if (request.arguments["related"] == true) relatedReply(page) else libraryPage(page)
        "halo_source_get", "halo_get_workspace_object", "halo_read_memory" -> detail(page, request.arguments, request.operation)?.display
        "halo_clock_query", "halo_organizer_query" -> plannerPage(page, request.arguments, request.operation == "halo_clock_query")
        "halo_daily_list" -> dailyBookReply(page,request.arguments["kind"] as? String)
        "halo_record_status" -> page["phase"].pretty()?.let { if (it == "Idle") "The recorder is idle." else "Recorder · $it" }
        "halo_focus_status" -> when (page["active"]) {
            false -> "No Focus session is running."
            true -> (page["remainingMs"] as? Number)?.let {
                (if (page["rest"] == true) "Break" else "Focus") + " · " + duration(it) + " left"
            }
            else -> null
        }
        in resultTools -> instrumentResult(request.operation, request.arguments, page)
        else -> null
    } ?: unavailable
}

private fun memoryReply(page: Map<*, *>): String? {
    if (page["intent"] != "CURRENT") return null
    return numbered(page, "items", "Saved memories", "No matching saved memories. To save a fact, say “Remember that…”") {
        if (it.key("id") == null || it.key("version") == null) return@numbered null
        it["content"].label(260)
    }
}

private fun relatedReply(page: Map<*, *>): String? {
    if (page["related"] != true) return null
    val rows = page["passages"] as? List<*> ?: return null
    if (rows.size > 3 || rows.isEmpty() != (page["state"] != "READY")) return null
    return when (page["state"]) {
        "MODEL" -> "Choose a local search model in Library → More → Find related notes. You can search Notes by title or text without one."
        "SOURCES" -> "Choose sources and build local search in Library → More → Find related notes."
        "CONSENT" -> "Local search is set up separately from Chat. To use these sources in local replies, open Find related notes in Library and review sharing."
        "EMPTY" -> "No current passages are available. Check the selected sources and rebuild local search after edits."
        "CHANGED" -> "Your local search settings changed. Please search again."
        "UNAVAILABLE" -> "Local search is unavailable. Check the search model in Library or try again when voice is idle."
        "READY" -> {
            val lines = rows.map { raw ->
                val row = raw as? Map<*, *> ?: return null
                val kind = when (row["kind"]) { "NOTE" -> "Note"; "CANVAS" -> "Canvas"; "STUDY" -> "Study"; else -> return null }
                if (row.key("version") == null) return null
                val title = row["title"].label(96)
                val excerpt = row["excerpt"].label(280) ?: return null
                listOfNotNull(kind, title).joinToString(" · ") + "\n" + excerpt
            }
            "Related passages on this phone\n\n" + lines.joinToString("\n\n")
        }
        else -> null
    }
}

private fun instrumentResult(tool: String, args: Map<*, *>, page: Map<*, *>): String? {
    return when (tool) {
        "halo_calc_evaluate" -> page["value"].decimalLabel()?.let { "${page["expression"].label() ?: return null} = $it" }
        "halo_calc_convert" -> {
            val amount = args["expression"].label() ?: return null
            val from = args["from"].label()?.replace("_", "/") ?: return null
            val unit = page["unit"].label() ?: return null
            val label = when (from) {
                "US/GAL" -> "US gal"
                "C", "F" -> "°$from"
                "K", "L" -> from
                "KWH" -> "kWh"
                "WH" -> "Wh"
                "J" -> "J"
                "KJ" -> "kJ"
                "KPA" -> "kPa"
                "PA" -> "Pa"
                "ML" -> "mL"
                else -> from.lowercase().replace("2", "²").replace("3", "³")
            }
            page["value"].decimalLabel()?.let { "$amount $label = $it $unit" }
        }
        "halo_measure_outline" -> {
            if (page["units"] != "m" || (page["gapMetres"] as? Number)?.toDouble() != 0.0) return null
            val area = page["areaSquareMetres"].decimalLabel() ?: return null
            val perimeter = page["wallLengthMetres"].decimalLabel() ?: return null
            "Rectangular room\nArea · $area m²\nPerimeter · $perimeter m"
        }
        else -> null
    }
}

private fun Any?.decimalLabel(): String? {
    val raw = toString().takeIf { it.length <= 160 } ?: return null
    val value = raw.toBigDecimalOrNull()?.takeIf { it.scale() in -520..520 } ?: return null
    val rounded = value.round(java.math.MathContext(14)).stripTrailingZeros()
    return if (rounded.precision() - rounded.scale() in -6..16) rounded.toPlainString() else rounded.toEngineeringString()
}

private fun dailyBookReply(page: Map<*,*>,kind: String?): String? {
    val count = (page["count"] as? Number)?.toInt() ?: return null
    val entries = page["rows"] as? List<*> ?: return null
    val title = when (kind) { "HABIT" -> "Habits"; "ITEM" -> "Belongings"; "EXPENSE" -> "Expenses"; else -> return null }
    if (count !in 0..3000 || entries.size > 6 || entries.size > count) return null
    return buildString {
        append("$title · $count")
        if (kind == "EXPENSE") (page["totals"] as? Map<*,*>)?.forEach { (currency,total) -> append("\n$currency  $total") }
        if (kind == "EXPENSE") (page["limits"] as? Map<*,*>)?.forEach { (currency,limit) ->
            append("\nLimit · $currency  $limit")
        }
        for (entry in entries) {
            val row = entry as? Map<*,*> ?: return null
            val name = row["title"] as? String ?: return null
            append("\n• ").append(name.take(96))
            when (kind) {
                "ITEM" -> append(" · ").append(row["place"] ?: return null)
                "EXPENSE" -> append(" · ").append(row["amount"] ?: return null).append(" ").append(row["currency"] ?: return null)
                "HABIT" -> (row["recentDates"] as? List<*>)?.firstOrNull()?.let { append(" · ").append(it) }
            }
        }
        if (entries.size < count) append("\n…")
    }
}
