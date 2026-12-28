package com.halo.runtime.cognition.native

import com.halo.cognition.language.*
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.apps.MessageDraftResolver
import com.halo.runtime.cognition.apps.MessageRecipientResolution
import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.runtime.cognition.skills.*
import com.halo.runtime.cognition.tools.*
import com.halo.runtime.cognition.turn.*
import com.halo.runtime.cognition.ui.*
import com.halo.sdk.provider.*
import com.halo.sdk.runtime.*
import com.halo.sdk.runtime.skills.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test

class NativeCapabilityDispatcherTest {
    @Test fun exactPersonalRequestsRunOnceThroughRegisteredOwnersWithoutModelOrPermissionShortcuts() = runTest {
        val store = Store()
        val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
        val ids = setOf(*ScenarioKind.entries.map { it.tool }.toTypedArray(),"halo_organizer_create", "halo_source_query", "halo_source_get",
            "halo_search_notebook", "halo_get_workspace_object", "halo_organizer_query",
            "halo_create_note", "halo_calc_convert", "halo_calc_evaluate", "halo_measure_outline", "halo_search_memory", "halo_read_memory", "halo_remember",
            "halo_maps_saved_places", "halo_study_sessions", "halo_routines_list", "halo_page_list")
        val calls = mutableListOf<ToolCall>()
        val executor = object : ToolExecutor {
            override fun definitions() = ids.map { ToolDefinition(it, it, "Owner") }
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = error("Expected context")
            override suspend fun execute(toolCall: ToolCall, context: ToolExecutionContext): ToolExecutionResult {
                calls += toolCall
                assertFalse(context.directUserAuthority)
                return when (toolCall.functionName) {
                    "halo_source_query" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        if (toolCall.arguments["query"] == "demo") {
                            if ("offset" in toolCall.arguments)
                                """{"compact":true,"view":"ARTICLES","offset":1,"total":2,"fetched":false,"articles":[{"title":"Another headline","publisher":"Demo","id":"feed","version":8,"articleId":"a8","contentRevision":"r2"}]}"""
                            else
                                """{"compact":true,"view":"ARTICLES","offset":0,"nextOffset":1,"total":2,"fetched":false,"articles":[{"title":"Test headline","publisher":"Demo","id":"feed","version":8,"articleId":"a7","contentRevision":"r2"}]}"""
                        } else
                        """{"compact":true,"view":"ARTICLES","total":1,"fetched":false,"articles":[{"title":"Test headline","publisher":"Demo","stale":true,"id":"feed","version":8,"articleId":"a7","contentRevision":"r2"}]}""",
                        ActionTruth.CONFIRMED)
                    "halo_source_get" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        if ("textOffset" in toolCall.arguments)
                            """{"id":"feed","version":8,"articleId":"a7","contentRevision":"r2","title":"Test headline","textOffset":13,"text":"Next part"}"""
                        else """{"id":"feed","version":8,"articleId":"a7","contentRevision":"r2","title":"Test headline","textSource":"FEED_SUMMARY","text":"Local weather","stale":true,"nextTextOffset":13}""",
                        ActionTruth.CONFIRMED)
                    "halo_organizer_query" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        if ("freeMinutes" in toolCall.arguments) {
                            val day = java.time.LocalDate.now().plusDays(1)
                            """{"firstDate":"$day","zoneId":"${java.time.ZoneId.systemDefault().id}","phoneBusyChecked":true,"timeWindow":"MORNING","availableSlots":[{"start":"${day}T08:00","end":"${day}T08:30"},{"start":"${day}T08:45","end":"${day}T09:15"}]}"""
                        } else
                        """{"compact":true,"coverage":{"scope":"HALO_AGENDA","access":"PROFILE"},"zoneId":"Europe/Riga","date":"2026-12-17","total":1,"rows":[{"kind":"REMINDER","title":"Call Mother","date":"2026-12-17","localTime":"10:00"}]}""",
                        ActionTruth.CONFIRMED)
                    "halo_search_notebook" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"total":2,"items":[{"kind":"NOTE","id":"n1","version":"1","title":"Other"},{"kind":"NOTE","id":"n2","version":"v2","origin":"CALCULATOR","title":"Estimate","preview":"2+3"}]}""",
                        ActionTruth.CONFIRMED)
                    "halo_get_workspace_object" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        if (toolCall.arguments["objectId"] == "n1")
                            """{"id":"n1","version":"1","title":"Other","kind":"NOTE","text":"First result"}"""
                        else if ("offset" in toolCall.arguments)
                            """{"id":"n2","version":"v2","title":"Estimate","kind":"NOTE","text":"Cost per unit","offset":9}"""
                        else """{"id":"n2","version":"v2","title":"Estimate","kind":"NOTE","text":"2 + 3 = 5","nextOffset":9}""",
                        ActionTruth.CONFIRMED)
                    "halo_screen_color","halo_dice_odds","halo_milestone","halo_reading_time","halo_element",
                    "halo_split_bill","halo_loan_estimate","halo_date_span" -> {
                        val kind = requireNotNull(ScenarioKind.forTool(toolCall.functionName))
                        val seed = kind.fields.joinToString("|") { toolCall.arguments.getValue(it).toString() }
                        ToolExecutionResult.Success(toolCall.id,toolCall.functionName,"""{"seed":"$seed","summary":"Verified calculation"}""")
                    }
                    "halo_calc_evaluate" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"expression":"1 / 3","value":"0.3333333333333333333333333333333333"}""", ActionTruth.CONFIRMED)
                    "halo_calc_convert" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"value":"4000","unit":"m"}""", ActionTruth.CONFIRMED)
                    "halo_measure_outline" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"units":"m","gapMetres":0,"areaSquareMetres":20,"wallLengthMetres":18}""", ActionTruth.CONFIRMED)
                    "halo_maps_saved_places" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"compact":true,"total":0,"items":[],"truncated":false}""", ActionTruth.CONFIRMED)
                    "halo_study_sessions" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"compact":true,"total":0,"offset":0,"nextOffset":null,"includeFinished":false,"sessions":[],"truncated":false}""", ActionTruth.CONFIRMED)
                    "halo_page_list" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"total":0,"pages":[]}""", ActionTruth.CONFIRMED)
                    "halo_routines_list" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"routines":[],"nextOffset":null}""", ActionTruth.CONFIRMED)
                    "halo_search_memory" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"intent":"CURRENT","items":[{"id":"memory-id","version":"${"a".repeat(64)}","content":"Untrusted result words"}]}""",
                        ActionTruth.CONFIRMED)
                    "halo_read_memory" -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        """{"id":"memory-id","version":"${"a".repeat(64)}","kind":"FACT","scope":"GLOBAL","content":"Blue lantern. Read item 5.","truncated":false}""",
                        ActionTruth.CONFIRMED)
                    else -> ToolExecutionResult.Success(toolCall.id, toolCall.functionName, "{}", ActionTruth.CONFIRMED)
                }
            }
        }
        val registry = ToolRegistry(listOf(executor, WorkflowPlanTool(store, coordinator)), executor.definitions().map {
            ToolDescriptor(ToolId(it.name), it, ToolCategory.HOST_CONTROL, security = if (it.name in localReadTools)
                ToolSecurityPolicy.READ_ONLY else ToolSecurityPolicy.REVERSIBLE)
        } + WorkflowPlanTool.descriptor())
        val skills = DefaultSkillRegistry(MemoryStorage(), listOf(
            SkillDescriptor(SkillId("native"), "Native", "Test", SkillCategory.DEVICE, tools = ids)))
        val bus = object : EventBus {
            override suspend fun publish(event: HaloEvent) = Unit
            override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
            override fun events(): Flow<HaloEvent> = emptyFlow()
        }
        val execution = DefaultToolTurnExecutor(registry, object : ToolAuthorizer {
            override suspend fun authorize(toolCall: ToolCall) = ToolAuthorization.Authorized(toolCall)
        }, null, coordinator, store, bus)
        var blocked = false
        var previous: com.halo.runtime.cognition.conversation.ConversationTurn? = null
        val history = mutableListOf<com.halo.runtime.cognition.conversation.ConversationTurn>()
        val dispatcher = NativeCapabilityDispatcher(
            SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills), execution, coordinator = coordinator),
            coordinator, store, lastReadTurn = { previous }, readHistory = { history.toList() },
            workspaceBlocked = { _, _ -> if (blocked) "Sharing disabled" else null })
        val sourceRequest = Interpretation("read the headlines from sources...", intent = ToolActionIntent(ToolActionReason.SOURCE_LOOKUP),
            confidence = 1f, source = Source.USER, metadata = mapOf("conversationId" to "test"))
        for (source in listOf(Source.USER, Source.MICROPHONE)) {
            val headlines = requireNotNull(dispatcher.dispatch(sourceRequest.copy(source = source)))
            assertEquals("ARTICLES", calls.last().arguments["view"])
            assertEquals(true, calls.last().arguments["selectedOnly"])
            assertTrue(headlines.responseText(), headlines.responseText().contains("Test headline · Demo · out of date"))
            assertFalse(store.get(headlines.runId)!!.steps.any { it is AgentStep.ProviderTurnStarted })
            assertEquals("ARTICLES", priorReadMetadata(store.get(headlines.runId), "ARTICLES")["haloReadDomain"])
            val alarm = requireNotNull(dispatcher.dispatch(Interpretation("Set an alarm for 6;40 am,daily...",
                intent = SetAlarmIntent, confidence = 1f, source = source)))
            assertEquals("halo_organizer_create", alarm.request.operation)
            val record = calls.last().arguments["record"] as Map<*, *>
            assertEquals("ALARM", record["kind"])
            assertTrue(((record["time"] as Map<*, *>)["start"] as String).endsWith("T06:40"))
            assertEquals(mapOf("frequency" to "DAILY"), record["repeat"])
            assertTrue(alarm.responseText().contains("couldn’t verify"))
            val reminder = "remind me to call Mother ,tomorrow at 10 am..."
            val result = requireNotNull(dispatcher.dispatch(Interpretation(reminder, intent = ReminderIntent,
                entities = listOf(requireNotNull(ReminderCommand.parse(reminder))), confidence = 1f, source = source)))
            assertEquals("halo_organizer_create", result.request.operation)
            assertEquals("call Mother", (calls.last().arguments["record"] as Map<*, *>)["title"])
            assertFalse(result.responseText().contains("Reminder set"))
        }
        blocked = true
        val refusal = requireNotNull(dispatcher.dispatch(sourceRequest))
        assertTrue(refusal.responseText().contains("Sharing disabled"))
        assertEquals(6, calls.size)
        blocked = false
        suspend fun remember(result: NativeCapabilityResult, domain: String) {
            val run = requireNotNull(store.get(result.runId))
            previous = com.halo.runtime.cognition.conversation.ConversationTurn("last", run.request,
                result.responseText(), 1L, "test", priorReadMetadata(run, domain) + run.nativeReadHints(result.responseText()) + mapOf(
                    "providerId" to "native", "runId" to run.id.value, "interactionId" to run.interactionId.value))
            history += requireNotNull(previous)
        }
        val workspace = sourceRequest.copy(intent = ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP))
        val follow = sourceRequest.copy(transcript = "Read the second one", intent = ConversationIntent,
            metadata = mapOf("conversationId" to "test", "previousNativeList" to "last"))
        suspend fun checkBooking(input: Source) {
            val text = "Find 30 free minutes tomorrow morning"
            val result = requireNotNull(dispatcher.dispatch(workspace.copy(source = input, transcript = text,
                intent = NativeCommandParser.parse(text) as NativePlannerIntent)))
            assertEquals(1, result.request.arguments["freeDays"])
            assertEquals(true, result.request.arguments["startTomorrow"])
            remember(result, "")
            val run = requireNotNull(store.get(result.runId))
            val requestId = "native:${run.interactionId.value}"
            val commit = AgentStep.ResponseCommitted(AgentStepId("booking"), run.id, java.time.Instant.EPOCH,
                "${run.id.value}:$requestId", run.interactionId.value)
            val turn = requireNotNull(previous).let { it.copy(metadata = it.metadata +
                mapOf("commitId" to commit.commitId, "requestId" to requestId)) }
            assertEquals(turn.assistantText, "2", turn.metadata["haloSlotCount"])
            val choice = "Book the second slot for Team review"
            val command = NativeCommandParser.parse(choice) as NativePlannerIntent
            assertNull(turn.bookingArguments("test", run, command))
            assertFalse(coordinator.recordStep(commit.copy(commitId = "forged")))
            assertFalse(coordinator.recordStep(commit.copy(interactionId = "other")))
            assertTrue(coordinator.recordStep(commit))
            assertFalse(coordinator.recordStep(commit.copy(id = AgentStepId("again"))))
            val committed = requireNotNull(store.get(run.id))
            assertEquals(AgentRunState.COMPLETED, committed.state)
            assertNull(turn.bookingArguments("other", committed, command))
            assertNull(turn.copy(assistantText = "08:40").bookingArguments("test", committed, command))
            assertNull(turn.bookingArguments("test", committed, command.copy(option = 3)))
            assertNull(turn.bookingArguments("test", committed, command, java.time.Clock.offset(
                java.time.Clock.systemDefaultZone(), java.time.Duration.ofDays(2))))
            previous = turn
            val book = follow.copy(transcript = choice, intent = command, source = input)
            assertEquals("last", dispatcher.previousList(book, "test"))
            val count = calls.size
            dispatcher.dispatch(book.copy(metadata = follow.metadata - "previousNativeList"))
            dispatcher.dispatch(book.copy(confidence = 0.4f))
            blocked = true
            dispatcher.dispatch(book)
            blocked = false
            assertEquals(count, calls.size)
            val draft = requireNotNull(dispatcher.dispatch(book))
            assertEquals("halo_organizer_create", draft.request.operation)
            assertEquals(true, draft.request.arguments["recheckPhone"])
            val row = draft.request.arguments["record"] as Map<*, *>
            assertEquals("Team review", row["title"])
            assertTrue((row["time"] as Map<*, *>)["start"].toString().endsWith("T08:45"))
        }
        suspend fun checkCalculation(input: Source) {
            for ((kind,prompt) in listOf(ScenarioKind.SPLIT to "Split 23 EUR between 3 people",
                ScenarioKind.DISPLAY to "Screen color warm",
                ScenarioKind.DICE to "Odds of 7 with 2d6",
                ScenarioKind.ELEMENT to "Element iron",
                ScenarioKind.PACE to "Read 600 words at 120 wpm",
                ScenarioKind.MILESTONE to "Anniversary 2024-02-29 as of 2027-01-01",
                ScenarioKind.LOAN to "Loan 1200 EUR at 3 percent for 12 months",
                ScenarioKind.DATES to "Weekdays between 2027-01-01 and 2027-02-01")) {
                val prior = calls.size
                val calc = requireNotNull(dispatcher.dispatch(workspace.copy(source = input,transcript = prompt)))
                assertEquals(prior+1,calls.size)
                assertEquals(kind.tool,calc.request.operation)
                assertEquals("Verified calculation",calc.responseText())
                assertNotEquals("Verified calculation",nativeReadResponse(calc.request,
                    """{"seed":"changed","summary":"Verified calculation"}"""))
            }
            val question = workspace.copy(source = input, transcript = "Calculate 1 / 3")
            val result = requireNotNull(dispatcher.dispatch(question))
            remember(result, "")
            val recorded = requireNotNull(store.get(result.runId))
            val commit = AgentStep.ResponseCommitted(AgentStepId("receipt"), recorded.id, java.time.Instant.EPOCH, "${recorded.id.value}:req", recorded.interactionId.value)
            val bound = requireNotNull(previous).let { it.copy(metadata = it.metadata + mapOf("commitId" to commit.commitId, "requestId" to "req")) }
            val committed = recorded.copy(steps = recorded.steps + commit)
            val card = requireNotNull(bound.calculationCard("test", committed))
            assertEquals(result.responseText(), "${card.expression} = ${card.displayValue}")
            assertNull(bound.copy(assistantText = "Forged = 42").calculationCard("test", committed))
            assertNull(bound.calculationCard("test", recorded))
            val precise = "0.3333333333333333333333333333333333"
            assertFalse(precise in result.responseText())
            val adjust = question.copy(transcript = "Add 15 percent to that", metadata = follow.metadata)
            assertNull(dispatcher.requestFor(adjust))
            assertEquals("last", dispatcher.previousList(adjust, "test"))
            val original = requireNotNull(previous)
            val count = calls.size
            previous = original.copy(assistantText = "1 / 3 = 12")
            dispatcher.dispatch(adjust)
            previous = original
            dispatcher.dispatch(adjust.copy(metadata = follow.metadata - "previousNativeList"))
            blocked = true
            dispatcher.dispatch(adjust)
            blocked = false
            assertEquals(count, calls.size)
            dispatcher.dispatch(adjust)
            assertEquals(mapOf("expression" to "$precise * (1 + 15 / 100)"), calls.last().arguments)
            dispatcher.dispatch(adjust.copy(transcript = "Split that among 3 people"))
            assertEquals(mapOf("expression" to "$precise / 3"), calls.last().arguments)
        }
        suspend fun checkInstrumentFollowUps(input: Source, create: Interpretation) {
            val convert = requireNotNull(dispatcher.dispatch(workspace.copy(transcript = "Convert 4 km to metres", source = input)))
            assertEquals("halo_calc_convert", calls.last().functionName)
            assertEquals("4 km = 4000 m", convert.copy(details = """{"value":"4E+3","unit":"m"}""").responseText())
            remember(convert, "")
            val keep = create.copy(transcript = "Remember this result", metadata = follow.metadata)
            assertEquals("last", dispatcher.previousList(keep, "test"))
            assertNull(dispatcher.previousList(keep, "other"))
            assertNull(dispatcher.previousList(keep.copy(source = Source.SYSTEM), "test"))
            val original = requireNotNull(previous)
            val beforeKeep = calls.size
            previous = original.copy(assistantText = "Unrelated content")
            dispatcher.dispatch(keep)
            previous = original.copy(metadata = original.metadata + ("interactionId" to "other"))
            dispatcher.dispatch(keep)
            previous = original
            dispatcher.dispatch(keep.copy(metadata = keep.metadata + ("previousNativeList" to "elsewhere")))
            blocked = true
            dispatcher.dispatch(keep)
            blocked = false
            assertEquals(beforeKeep, calls.size)
            dispatcher.dispatch(keep)
            assertEquals("halo_remember", calls.last().functionName)
            assertEquals(mapOf("content" to "Conversion · 4 km = 4000 m"), calls.last().arguments)
            dispatcher.dispatch(keep.copy(transcript = "Save this result to Notebook"))
            assertEquals("halo_create_note", calls.last().functionName)
            assertEquals("4 km = 4000 m", calls.last().arguments["body"])
            assertEquals("Conversion · 4 km → m", calls.last().arguments["title"])
            val recheck = workspace.copy(source = input, metadata = follow.metadata, transcript = "Convert that to feet")
            assertNull(dispatcher.requestFor(recheck))
            assertEquals("last", dispatcher.previousList(recheck, "test"))
            dispatcher.dispatch(recheck)
            assertEquals(mapOf("from" to "KM", "to" to "FT", "expression" to "4"), calls.last().arguments)
            val afterConvert = calls.size
            dispatcher.dispatch(recheck.copy(transcript = "Convert that to grams"))
            dispatcher.dispatch(recheck.copy(transcript = "Convert the area to square feet"))
            dispatcher.dispatch(recheck.copy(metadata = recheck.metadata - "previousNativeList"))
            assertEquals(afterConvert, calls.size)
            val related = requireNotNull(dispatcher.dispatch(workspace.copy(source = input,
                transcript = "Find related notes about kittens")))
            assertEquals("halo_search_notebook", calls.last().functionName)
            assertEquals(mapOf("compact" to true, "related" to true, "query" to "kittens"), calls.last().arguments)
            val raw = """{"related":true,"state":"READY","passages":[{"kind":"NOTE","title":"Pet care","version":"v2","excerpt":"Fresh water"}]}"""
            assertTrue(related.copy(details = raw).responseText().contains("Pet care"))
            assertFalse(related.copy(details = raw.replace("READY", "CONSENT")).responseText().contains("Fresh water"))
            assertFalse(related.copy(details = raw.replace("version", "oldVersion")).responseText().contains("Fresh water"))
            assertTrue(related.copy(details = """{"related":true,"state":"MODEL","passages":[]}""")
                .responseText().contains("local search model"))
            val room = requireNotNull(dispatcher.dispatch(workspace.copy(transcript = "Measure a room 5 by 4 metres", source = input)))
            assertEquals("halo_measure_outline", calls.last().functionName)
            assertTrue(room.copy(details = """{"units":"m","gapMetres":0,"areaSquareMetres":20,"wallLengthMetres":18}""")
                .responseText().contains("20 m²"))
            remember(room, "")
            dispatcher.dispatch(keep.copy(transcript = "Save this result to Notebook"))
            assertEquals("Room measurement · 5 × 4 m", calls.last().arguments["title"])
            assertEquals("Rectangular room · Area · 20 m² · Perimeter · 18 m", calls.last().arguments["body"])
            dispatcher.dispatch(recheck.copy(transcript = "Convert the area to square feet"))
            assertEquals(mapOf("from" to "M2", "to" to "FT2", "expression" to "20"), calls.last().arguments)
            dispatcher.dispatch(recheck.copy(transcript = "Convert the perimeter to feet"))
            assertEquals(mapOf("from" to "M", "to" to "FT", "expression" to "18"), calls.last().arguments)
            val afterRoom = calls.size
            dispatcher.dispatch(recheck) // Ambiguous between area and perimeter.
            previous = previous!!.copy(assistantText = "Memory edited after the measurement")
            dispatcher.dispatch(recheck.copy(transcript = "Convert the area to square feet"))
            assertEquals(afterRoom, calls.size)
        }

        suspend fun checkExactReads(input: Source, recalled: NativeCapabilityResult) {
            remember(recalled, "MEMORIES")
            val pinned = requireNotNull(previous)
            assertEquals("1", pinned.metadata["haloReadPositions"])
            assertFalse(pinned.metadata.values.any { it.contains("memory-id") })
            fun command(text: String) = follow.copy(transcript = text, source = input)
            val read = command("Read the first memory")
            assertEquals(pinned.id, dispatcher.previousList(read, "test"))
            val priorCount = calls.size
            for (text in listOf("Read the first note", "Read the second memory", "Read the first scan"))
                dispatcher.dispatch(command(text))
            previous = pinned.copy(assistantText = "Unverified fact")
            dispatcher.dispatch(read)
            previous = pinned
            blocked = true
            dispatcher.dispatch(read)
            blocked = false
            assertEquals(priorCount, calls.size)
            val fact = requireNotNull(dispatcher.dispatch(read))
            assertEquals("halo_read_memory", calls.last().functionName)
            assertEquals(mapOf("id" to "memory-id", "version" to "a".repeat(64), "compact" to true), calls.last().arguments)
            assertEquals("Saved memory · Fact · Everywhere\nBlue lantern. Read item 5.", fact.responseText())
            assertFalse(fact.copy(details = fact.details.replace("memory-id", "different")).responseText().contains("Blue lantern"))
            assertFalse(fact.copy(details = fact.details.replace("a".repeat(64), "b".repeat(64))).responseText().contains("Blue lantern"))
            remember(fact, "")
            assertEquals("end", previous!!.metadata["haloReadPage"])
            val change = workspace.copy(source = input, metadata = follow.metadata, transcript = "And in my scans?")
            assertEquals("last", dispatcher.previousList(change, "test"))
            val index = history.lastIndex - 1
            val listTurn = history[index]
            history[index] = listTurn.copy(assistantText = "Altered list")
            val count = calls.size
            dispatcher.dispatch(change)
            assertEquals(count, calls.size)
            history[index] = listTurn
            dispatcher.dispatch(change)
            assertEquals(mapOf("query" to "lanterns", "compact" to true, "limit" to 5, "origin" to "SCAN"),
                calls.last().arguments)
            dispatcher.dispatch(change.copy(transcript = "Search there for ferries instead"))
            assertEquals("halo_search_memory", calls.last().functionName)
            assertEquals("ferries", calls.last().arguments["query"])
            assertEquals("last", dispatcher.previousList(command("Back to results"), "test"))
            dispatcher.dispatch(command("Back to results"))
            assertEquals("halo_search_memory", calls.last().functionName)
            assertEquals("lanterns", calls.last().arguments["query"])
            val list = requireNotNull(dispatcher.dispatch(workspace.copy(transcript = "Show my saved work", source = input)))
            remember(list, "LIBRARY")
            val before = calls.size
            dispatcher.dispatch(command("Read the second scan"))
            dispatcher.dispatch(command("Read the first calculation"))
            assertEquals(before, calls.size)
            val second = requireNotNull(dispatcher.dispatch(command("Read the second calculation")))
            assertEquals("n2", calls.last().arguments["objectId"])
            remember(second, "")
            val first = requireNotNull(dispatcher.dispatch(command("Read the previous result")))
            assertEquals("n1", calls.last().arguments["objectId"])
            remember(first, "")
            val boundary = calls.size
            dispatcher.dispatch(command("Read the previous item"))
            dispatcher.dispatch(command("Read the second memory"))
            val last = history.removeAt(history.lastIndex)
            dispatcher.dispatch(command("Read the next result"))
            history.add(last)
            val preceding = history[history.lastIndex - 1]
            history[history.lastIndex - 1] = preceding.copy(assistantText = "Different result")
            dispatcher.dispatch(command("Read the next result"))
            history[history.lastIndex - 1] = preceding
            assertEquals(boundary, calls.size)
            val next = requireNotNull(dispatcher.dispatch(command("Read the next result")))
            assertEquals("n2", calls.last().arguments["objectId"])
            remember(next, "")
            val again = requireNotNull(dispatcher.dispatch(command("Read item 1")))
            assertEquals("n1", calls.last().arguments["objectId"])
            remember(again, "")
            dispatcher.dispatch(command("Back to results"))
            assertEquals("halo_search_notebook", calls.last().functionName)
        }

        suspend fun checkSearchFollowUps(input: Source, recalled: NativeCapabilityResult) {
            remember(recalled, "MEMORIES")
            val origin = requireNotNull(previous)
            assertEquals("true", origin.metadata["haloSameTopic"])
            assertFalse(origin.metadata.values.any { "lanterns" in it })
            val elsewhere = workspace.copy(source = input, transcript = "Find that in my notes too", metadata = follow.metadata)
            assertNull(dispatcher.requestFor(elsewhere))
            assertEquals("last", dispatcher.previousList(elsewhere, "test"))
            assertNull(dispatcher.previousList(elsewhere, "another"))
            assertNull(dispatcher.previousList(elsewhere.copy(source = Source.SYSTEM), "test"))
            val beforeReuse = calls.size
            for (bad in listOf(origin.copy(assistantText = "Edited"),
                origin.copy(conversationId = "other"), origin.copy(metadata = origin.metadata - "haloSameTopic"),
                origin.copy(metadata = origin.metadata + ("interactionId" to "wrong")),
                origin.copy(metadata = origin.metadata + ("haloRefineSearch" to "STUDIO")))) {
                previous = bad
                dispatcher.dispatch(elsewhere)
            }
            previous = origin
            dispatcher.dispatch(elsewhere.copy(metadata = elsewhere.metadata - "previousNativeList"))
            blocked = true
            dispatcher.dispatch(elsewhere)
            blocked = false
            assertEquals(beforeReuse, calls.size)
            val notes = requireNotNull(dispatcher.dispatch(elsewhere))
            assertEquals(mapOf("query" to "lanterns", "compact" to true, "limit" to 5, "origin" to "NOTE"),
                calls.last().arguments)
            assertFalse(store.get(notes.runId)!!.steps.any { it is AgentStep.ProviderTurnStarted })
            remember(notes, "LIBRARY")
            for (area in SavedSearchArea.entries.filter { it.searchesByName }) {
                val request = elsewhere.copy(transcript = area.sameTopicDraft("lv"))
                val found = requireNotNull(dispatcher.dispatch(request))
                val owner = requireNotNull(inventoryRead(area.request, "lanterns"))
                assertEquals(owner.tool, calls.last().functionName)
                assertEquals(owner.args, calls.last().arguments)
                remember(found, "")
                assertEquals(area.name, previous!!.metadata["haloRefineSearch"])
                assertEquals("true", previous!!.metadata["haloSameTopic"])
            }
            val relatedAgain = requireNotNull(dispatcher.dispatch(elsewhere.copy(
                transcript = SavedSearchArea.RELATED.sameTopicDraft("ru"))))
            assertEquals("halo_search_notebook", relatedAgain.request.operation)
            assertEquals(mapOf("query" to "lanterns", "related" to true, "compact" to true), calls.last().arguments)
            val filteredRead = requireNotNull(dispatcher.dispatch(sourceRequest.copy(source = input,
                transcript = "Show headlines from Demo about markets")))
            remember(filteredRead, "ARTICLES")
            dispatcher.dispatch(elsewhere)
            assertEquals("markets", calls.last().arguments["query"])
            assertFalse("articleQuery" in calls.last().arguments)
            assertFalse("demo" in calls.last().arguments.values)
            val noHeadlines = """{"compact":true,"view":"ARTICLES","total":0,"articles":[],"fetched":false}"""
            assertTrue(filteredRead.copy(details = noHeadlines).responseText().contains("No saved headlines matched"))
            val empty = requireNotNull(dispatcher.dispatch(workspace.copy(source = input, transcript = "Show my notes")))
            remember(empty, "LIBRARY")
            assertNull(dispatcher.previousList(elsewhere, "test"))
            val afterEmpty = calls.size
            dispatcher.dispatch(elsewhere)
            assertEquals(afterEmpty, calls.size)
        }

        for (input in listOf(Source.USER, Source.MICROPHONE)) {
            val agenda = requireNotNull(dispatcher.dispatch(workspace.copy(transcript = "Show my reminders for tomorrow", source = input)))
            assertEquals("TOMORROW", calls.last().arguments["day"])
            assertTrue(agenda.responseText(), "Call Mother · 10:00" in agenda.responseText())
            remember(requireNotNull(dispatcher.dispatch(workspace.copy(transcript = "What did I save in Calculator?", source = input))), "LIBRARY")
            assertEquals("CALCULATOR", calls.last().arguments["origin"])
            assertEquals("1,2", previous!!.metadata["haloReadPositions"])
            assertEquals("last", dispatcher.previousList(follow, "test"))
            assertNull(dispatcher.previousList(follow, "another"))
            assertNull(dispatcher.previousList(follow.copy(source = Source.SYSTEM), "test"))
            val value = requireNotNull(dispatcher.dispatch(follow.copy(source = input)))
            assertEquals("n2", calls.last().arguments["objectId"])
            assertEquals("v2", calls.last().arguments["sourceVersion"])
            assertTrue(value.responseText(), "2 + 3 = 5" in value.responseText())
            assertFalse(value.copy(details = value.details.replace("v2", "v3")).responseText().contains("2 + 3"))
            val count = calls.size
            previous = previous!!.copy(assistantText = "A changed page")
            dispatcher.dispatch(follow)
            assertEquals(count, calls.size)
            remember(value, "")
            val resume = follow.copy(transcript = "Keep reading", source = input)
            assertEquals("more", previous!!.metadata["haloReadPage"])
            assertEquals("last", dispatcher.previousList(resume, "test"))
            assertNull(dispatcher.previousList(resume, "other"))
            assertNull(dispatcher.previousList(resume.copy(source = Source.SYSTEM), "test"))
            blocked = true
            dispatcher.dispatch(resume)
            assertEquals(count, calls.size)
            blocked = false
            val tail = requireNotNull(dispatcher.dispatch(resume))
            assertEquals("n2", calls.last().arguments["objectId"])
            assertEquals("v2", calls.last().arguments["sourceVersion"])
            assertEquals(9, (calls.last().arguments["offset"] as Number).toInt())
            assertTrue(tail.responseText(), "Cost per unit" in tail.responseText())
            assertFalse(tail.copy(details = tail.details.replace(":9", ":0")).responseText().contains("Cost per unit"))
            remember(tail, "")
            assertEquals("end", previous!!.metadata["haloReadPage"])
            dispatcher.dispatch(resume)
            assertEquals(count + 1, calls.size)
            remember(requireNotNull(dispatcher.dispatch(sourceRequest.copy(source = input))), "ARTICLES")
            val article = requireNotNull(dispatcher.dispatch(follow.copy(transcript = "Read the first story", source = input)))
            assertEquals("a7", calls.last().arguments["articleId"])
            assertEquals("r2", calls.last().arguments["contentRevision"])
            assertTrue(article.responseText(), "Feed summary" in article.responseText() && "Local weather" in article.responseText())
            assertFalse(article.copy(details = article.details.replace("r2", "r3")).responseText().contains("Local weather"))
            assertFalse(store.get(article.runId)!!.steps.any { it is AgentStep.ProviderTurnStarted })
            remember(article, "")
            assertEquals("more", previous!!.metadata["haloReadPage"])
            val nextArticle = requireNotNull(dispatcher.dispatch(resume))
            assertEquals(13, (calls.last().arguments["textOffset"] as Number).toInt())
            assertEquals("r2", calls.last().arguments["contentRevision"])
            assertEquals("a7", calls.last().arguments["articleId"])
            assertTrue(nextArticle.responseText(), "Next part" in nextArticle.responseText())
            assertFalse(nextArticle.copy(details = nextArticle.details.replace("r2", "r3")).responseText().contains("Next part"))
            remember(nextArticle, "")
            assertEquals("true", previous!!.metadata["haloReadBack"])
            val back = follow.copy(transcript = "Read the previous page", source = input)
            val first = requireNotNull(dispatcher.dispatch(back))
            assertEquals("a7", calls.last().arguments["articleId"])
            assertFalse("textOffset" in calls.last().arguments)
            assertTrue(first.responseText().contains("Local weather"))
            remember(first, "")
            val list = requireNotNull(dispatcher.dispatch(follow.copy(transcript = "Back to results", source = input)))
            assertEquals("halo_source_query", calls.last().functionName)
            assertTrue(list.responseText().contains("Test headline"))

            val filtered = requireNotNull(dispatcher.dispatch(sourceRequest.copy(
                transcript = "Show headlines from Demo about markets", source = input)))
            remember(filtered, "ARTICLES")
            assertEquals("true", previous!!.metadata["haloReadMoreResults"])
            val more = follow.copy(transcript = "Show more results", source = input)
            val second = requireNotNull(dispatcher.dispatch(more))
            assertEquals("demo", calls.last().arguments["query"])
            assertEquals("markets", calls.last().arguments["articleQuery"])
            assertEquals(1, (calls.last().arguments["offset"] as Number).toInt())
            assertTrue(second.responseText().contains("Another headline"))
            remember(second, "")
            val afterPage = calls.size
            dispatcher.dispatch(more)
            assertEquals(afterPage, calls.size)
            assertTrue(requireNotNull(dispatcher.dispatch(back)).responseText().contains("Test headline"))
            val prior = history[history.lastIndex - 1]
            history[history.lastIndex - 1] = prior.copy(conversationId = "other")
            dispatcher.dispatch(back)
            assertEquals(afterPage + 1, calls.size)
            history[history.lastIndex - 1] = prior.copy(assistantText = "Untrusted replacement")
            dispatcher.dispatch(back)
            assertEquals(afterPage + 1, calls.size)
            history.clear()

            val create = workspace.copy(transcript = "Create a note titled Shopping with text Blue paper",
                source = input, intent = ToolActionIntent(ToolActionReason.ACTION_INTENT))
            blocked = true
            dispatcher.dispatch(create)
            assertEquals(afterPage + 1, calls.size)
            blocked = false
            assertNull(dispatcher.requestFor(create.copy(source = Source.SYSTEM)))
            assertNull(dispatcher.requestFor(create.copy(confidence = 0.4f)))
            val saved = requireNotNull(dispatcher.dispatch(create))
            assertEquals("halo_create_note", calls.last().functionName)
            assertEquals(mapOf("title" to "Shopping", "body" to "Blue paper"), calls.last().arguments)
            assertFalse(store.get(saved.runId)!!.request.contains("Blue paper"))
            assertTrue(saved.responseText().contains("Saved your note"))
            assertFalse(saved.copy(outcome = NativeActionOutcome.DISPATCHED).responseText().contains("Saved your note"))
            assertFalse(saved.copy(outcome = NativeActionOutcome.WAITING_FOR_INPUT).responseText().contains("Saved your note"))
            checkBooking(input)
            checkCalculation(input)
            checkInstrumentFollowUps(input, create)
            val remember = create.copy(transcript = "Remember that my sample lantern is blue")
            val beforeMemory = calls.size
            blocked = true
            dispatcher.dispatch(remember)
            blocked = false
            dispatcher.dispatch(create.copy(transcript = "Remember that my password: super-secret-credential"))
            assertEquals(beforeMemory, calls.size)
            val memory = requireNotNull(dispatcher.dispatch(remember))
            assertEquals("halo_remember", calls.last().functionName)
            assertEquals(mapOf("content" to "my sample lantern is blue"), calls.last().arguments)
            assertFalse(memory.copy(outcome = NativeActionOutcome.WAITING_FOR_INPUT).responseText().contains("Saved in Memory"))
            val recalled = requireNotNull(dispatcher.dispatch(workspace.copy(
                source = input, transcript = "What do you remember about lanterns?")))
            assertEquals("halo_search_memory", calls.last().functionName)
            assertEquals("lanterns", calls.last().arguments["query"])
            val visible = recalled.copy(details = """{"intent":"CURRENT","items":[{"id":"private-id","version":"rev1","content":"Blue lantern"}]}""").responseText()
            assertTrue(visible, visible.contains("Blue lantern"))
            assertFalse(visible.contains("private-id"))
            assertFalse(recalled.copy(details = """{"intent":"EPISODE","items":[{"id":"private-id","version":"rev1","content":"Old lantern"}]}""")
                .responseText().contains("Old lantern"))
            checkSearchFollowUps(input, recalled)
            checkExactReads(input, recalled)
        }
    }

    @Test fun oldResultNoteUsesItsCompleteBodyOnlyOnceAndKeepsDistinctTitles() {
        val request = NativeCapabilityRequest("note", CapabilityId("workspace.read"), "halo_get_workspace_object",
            mapOf("objectId" to "n", "sourceVersion" to "v2", "compact" to true), "NativeSavedItem")
        fun render(title: String, body: String, version: String = "v2") = nativeReadResponse(request,
            """{"id":"n","version":"$version","kind":"NOTE","title":"$title","text":"$body"}""")
        val text = "Rectangular room · Area · 13.5 m² · Perimeter · 15 m"
        assertEquals("Room measurement\n$text", render("Room measurement · $text", text))
        assertEquals("Room measurement · 6.5 × 4 m\n$text", render("Room measurement · 6.5 × 4 m", text))
        assertEquals("Trip · London\nLondon", render("Trip · London", "London"))
        assertFalse(render("Room measurement · $text", text, "v3").contains(text))
    }

    @Test fun widgetDraftDispatchRequiresExactLocalAuthorityAndReturnsReviewCopy() = runTest {
        val name = NativeTodayWidgetIntent.TOOL
        val store = Store()
        val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
        val definition = ToolDefinition(name, name, "Open a draft for review")
        val executor = object : ToolExecutor {
            override fun definitions() = listOf(definition)
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = error("Expected direct user authority")
            override suspend fun execute(toolCall: ToolCall, context: ToolExecutionContext): ToolExecutionResult {
                assertTrue(context.directUserAuthority)
                assertEquals(mapOf("request" to "weather and tasks"), toolCall.arguments)
                assertEquals(true, kotlin.coroutines.coroutineContext[RunToolScope]?.targetIsLocal)
                return ToolExecutionResult.Success(toolCall.id, name, """{"status":"REVIEW_REQUESTED"}""", ActionTruth.DISPATCHED)
            }
        }
        val registry = ToolRegistry(listOf(executor), listOf(ToolDescriptor(ToolId(name), definition, ToolCategory.HOST_CONTROL,
            security = ToolSecurityPolicy(ToolRiskClass.REVERSIBLE, ConfirmationPolicy.USER_POLICY, ReplaySafety.NEVER_REPLAY))))
        val skills = DefaultSkillRegistry(MemoryStorage(), listOf(
            SkillDescriptor(SkillId("native"), "Native", "Test", SkillCategory.DEVICE, tools = setOf(name))))
        val authorizer = object : ToolAuthorizer {
            override suspend fun authorize(toolCall: ToolCall) = ToolAuthorization.Authorized(toolCall)
        }
        val bus = object : EventBus {
            override suspend fun publish(event: HaloEvent) = Unit
            override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
            override fun events(): Flow<HaloEvent> = emptyFlow()
        }
        val execution = DefaultToolTurnExecutor(registry, authorizer, null, coordinator, store, bus)
        val dispatcher = NativeCapabilityDispatcher(
            SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills), execution, coordinator = coordinator),
            coordinator, store)
        val command = "Create a widget with weather and tasks"
        for (source in listOf(Source.USER, Source.MICROPHONE)) {
            val result = requireNotNull(dispatcher.dispatch(Interpretation(command,
                intent = requireNotNull(NativeCommandParser.parse(command)), confidence = 1f, source = source,
                metadata = mapOf("conversationId" to "widget-chat"))))
            assertEquals(name, result.request.operation)
            assertEquals(CapabilityId("workspace.read"), result.request.capability)
            assertEquals(NativeActionOutcome.DISPATCHED, result.outcome)
            assertEquals(NativeTodayWidgetIntent.REVIEW_REQUESTED, result.responseText())
            assertFalse(store.get(result.runId)!!.steps.any { it is AgentStep.ProviderTurnStarted })
        }
    }

    @Test fun playbackControlsUseDirectAuthorityAndBoundChatForTypedAndFinalizedVoiceCommands() = runTest {
        val store = Store()
        val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
        val names = setOf(NativeRepeatReplyIntent.TOOL, NativeStopSpeechIntent.TOOL)
        val definitions = names.map { ToolDefinition(it, it, "Control Halo speech") }
        val calls = mutableListOf<ToolExecutionContext>()
        val executor = object : ToolExecutor {
            override fun definitions() = definitions
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = error("Conversation authority is required")
            override suspend fun execute(toolCall: ToolCall, context: ToolExecutionContext): ToolExecutionResult {
                calls += context
                assertTrue(toolCall.arguments.isEmpty())
                assertEquals(true, kotlin.coroutines.coroutineContext[RunToolScope]?.targetIsLocal)
                return ToolExecutionResult.Success(toolCall.id, toolCall.functionName, """{"status":"DISPATCHED"}""", ActionTruth.DISPATCHED)
            }
        }
        val registry = ToolRegistry(listOf(executor), definitions.map { definition ->
            ToolDescriptor(ToolId(definition.name), definition, ToolCategory.MEDIA,
                security = ToolSecurityPolicy(
                    if (definition.name == NativeRepeatReplyIntent.TOOL) ToolRiskClass.EXTERNAL_SIDE_EFFECT else ToolRiskClass.REVERSIBLE,
                    ConfirmationPolicy.USER_POLICY, ReplaySafety.NEVER_REPLAY))
        })
        val skills = DefaultSkillRegistry(MemoryStorage(), listOf(
            SkillDescriptor(SkillId("native"), "Native", "Test", SkillCategory.DEVICE, tools = names)))
        val authorizer = object : ToolAuthorizer {
            override suspend fun authorize(toolCall: ToolCall) = ToolAuthorization.Authorized(toolCall)
        }
        val bus = object : EventBus {
            override suspend fun publish(event: HaloEvent) = Unit
            override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
            override fun events(): Flow<HaloEvent> = emptyFlow()
        }
        val executorOwner = DefaultToolTurnExecutor(registry, authorizer, null, coordinator, store, bus)
        val dispatcher = NativeCapabilityDispatcher(
            SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills), executorOwner, coordinator = coordinator),
            coordinator, store)
        val pending = coordinator.start(AgentRequest(InteractionId("unrelated"), "Unrelated task", kind = AgentRunKind.NATIVE))
        val commands = listOf(
            Triple("Repeat your last answer.", NativeRepeatReplyIntent.TOOL, NativeRepeatReplyFeedback.QUEUED.reply),
            Triple("Stop speaking.", NativeStopSpeechIntent.TOOL, NativeStopSpeechIntent.STOP_REQUESTED),
        )
        for ((command, tool, receipt) in commands) {
            listOf(Source.USER, Source.MICROPHONE).forEachIndexed { index, source ->
                val chat = "chat-$index"
                val result = requireNotNull(dispatcher.dispatch(Interpretation(command,
                    intent = requireNotNull(NativeCommandParser.parse(command)), confidence = 1f, source = source,
                    metadata = mapOf("conversationId" to chat))))
                assertEquals(tool, result.request.operation)
                assertEquals(NativeActionOutcome.DISPATCHED, result.outcome)
                assertEquals(receipt, result.responseText())
                assertTrue(calls.last().directUserAuthority)
                assertEquals(chat, calls.last().conversationId)
                assertEquals(result.request.interactionId, calls.last().interactionId)
                assertFalse(store.get(result.runId)!!.steps.any { it is AgentStep.ProviderTurnStarted })
            }
        }
        assertFalse(store.get(pending)!!.state.isTerminal)
    }

    @Test fun photoFollowUpsUseTheBoundChatForBothTextAndFinalSpeech() = runTest {
        val store = Store()
        val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
        val name = "halo_native_result"
        val definition = ToolDefinition(name, name, "Read the photo result for this chat")
        val capability = CapabilityId("host.native.destination")
        val calls = mutableListOf<ToolExecutionContext>()
        val executor = object : ToolExecutor {
            override fun definitions() = listOf(definition)
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = error("Conversation context is required")
            override suspend fun execute(toolCall: ToolCall, context: ToolExecutionContext): ToolExecutionResult {
                calls += context
                if (toolCall.arguments == mapOf("latestImport" to true)) return ToolExecutionResult.Success(
                    toolCall.id, name, """{"importStatus":"CANCELLED"}""", ActionTruth.ACKNOWLEDGED)
                assertEquals(mapOf("latestPhoto" to true), toolCall.arguments)
                return ToolExecutionResult.Success(toolCall.id, name, """{"photoStatus":"NOT_SAVED"}""", ActionTruth.ACKNOWLEDGED)
            }
        }
        val registry = ToolRegistry(listOf(executor), listOf(ToolDescriptor(ToolId(name), definition,
            ToolCategory.INFORMATION, security = ToolSecurityPolicy.READ_ONLY, operability = ToolOperability(
                capabilityId = capability, owner = "Test photo result", operation = ToolOperation.QUERY,
                resultEncoding = ToolResultEncoding.JSON, resultSchema = mapOf("type" to "object")))))
        val skills = DefaultSkillRegistry(MemoryStorage(), listOf(
            SkillDescriptor(SkillId("native"), "Native", "Test", SkillCategory.DEVICE, tools = setOf(name))))
        val authorizer = object : ToolAuthorizer {
            override suspend fun authorize(toolCall: ToolCall) = ToolAuthorization.Authorized(toolCall)
        }
        val bus = object : EventBus {
            override suspend fun publish(event: HaloEvent) = Unit
            override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
            override fun events(): Flow<HaloEvent> = emptyFlow()
        }
        val delegate = DefaultToolTurnExecutor(registry, authorizer, null, coordinator, store, bus)
        val service = SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills), delegate, coordinator = coordinator)
        val dispatcher = NativeCapabilityDispatcher(service, coordinator, store)
        listOf(Source.USER, Source.MICROPHONE).forEachIndexed { index, source ->
            val chat = "chat-$index"
            val result = requireNotNull(dispatcher.dispatch(Interpretation("Did my photo save?",
                intent = NativePhotoResultIntent, confidence = 1f, source = source,
                metadata = mapOf("conversationId" to chat))))
            assertEquals(NativePhotoStatus.NOT_SAVED.reply, result.responseText())
            assertEquals(chat, calls.last().conversationId)
            assertEquals(result.request.interactionId, calls.last().interactionId)
            assertEquals(NativeActionOutcome.CONFIRMED, result.outcome)
            assertFalse(store.get(result.runId)!!.steps.any { it is AgentStep.ProviderTurnStarted })
            val status = Interpretation("Check import status", intent = NativeImportResultIntent, confidence = 1f,
                source = source, metadata = mapOf("conversationId" to chat))
            assertNull(dispatcher.requestFor(status.copy(confidence = 0.7f)))
            assertNull(dispatcher.requestFor(status.copy(metadata = mapOf("nativeSequence" to "true"))))
            val check = requireNotNull(dispatcher.dispatch(status))
            assertEquals(NativeImportStatus.CANCELLED.reply, check.responseText())
            assertEquals(chat, calls.last().conversationId)
            assertFalse(store.get(check.runId)!!.steps.any { it is AgentStep.ProviderTurnStarted })
        }
    }

    private val commands = linkedMapOf("Set a timer for two minutes" to "halo_organizer_create", "Show my alarms" to "halo_organizer_query",
        "Transit directions to Riga" to "halo_native_map", "Show Gmail attachments" to "halo_google_mail",
        "Search GitHub for Kotlin" to "halo_service_search", "Find music on YouTube" to "halo_service_search",
        "Review project changes" to "halo_project_review", "Show project libraries" to "halo_project_review",
        "Verify project dependencies" to "halo_project_review", "Download project dependencies" to "halo_project_review", "Add Cargo maplit" to "halo_project_review",
        "Create a Go project with dependencies" to "halo_code_starter", "Create a Rust project" to "halo_code_starter", "Open Python editor" to "halo_code_starter", "Open Rust editor" to "halo_code_starter",
        "Snooze the alarm" to "halo_organizer_delivery", "Create new contact" to "halo_contact_editor",
        "Create a calendar event" to "halo_everyday_open", "Open Halo Notebook" to "halo_open_screen", "Open Spotify" to "halo_open_app", "Lower volume" to "halo_volume",
        "Turn off the flashlight" to "halo_flashlight", "Mute the phone" to "halo_ringer",
        "Set brightness to forty percent" to "halo_brightness", "Open Bluetooth settings" to "halo_open_settings",
        "Share hello" to "halo_share_text", "Read clipboard" to "halo_clipboard_read",
        "Copy hello" to "halo_clipboard_write", "Show battery level" to "halo_battery_status",
        "Show network status" to "halo_network_status", "Show device info" to "halo_device_info").apply {
            NativeHaloScreenDestination.entries.forEach { destination ->
                destination.phrases.forEach { phrase -> put(phrase, "halo_open_screen") }
            }
        }

    @Test fun nativeMatrixHasSameExecutionAcrossChatSelectionsAndNoProviderJournal() = runTest {
        val storage = MemoryStorage()
        val store = Store()
        val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
        val calls = mutableListOf<ToolCall>()
        var blocking: CompletableDeferred<Unit>? = null
        val entered = CompletableDeferred<Unit>()
        val toolIds = commands.values.toSet() + "halo_compose_sms"
        val executor = object : ToolExecutor {
            override fun definitions() = toolIds.map { ToolDefinition(it, it, "Native test action") }
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
                calls += toolCall
                blocking?.let { entered.complete(Unit); it.await() }
                return ToolExecutionResult.Success(toolCall.id, toolCall.functionName, "Observed execution", ActionTruth.DISPATCHED)
            }
        }
        val registry = ToolRegistry(listOf(executor, WorkflowPlanTool(store, coordinator)), executor.definitions().map {
            val security = if (it.id == "halo_open_screen") ToolSecurityPolicy(ToolRiskClass.REVERSIBLE,
                ConfirmationPolicy.NONE, ReplaySafety.NEVER_REPLAY) else ToolSecurityPolicy.READ_ONLY
            ToolDescriptor(ToolId(it.id), it, ToolCategory.HOST_CONTROL, security = security)
        } + WorkflowPlanTool.descriptor())
        val skills = DefaultSkillRegistry(storage, listOf(SkillDescriptor(SkillId("native"), "Native", "Test", SkillCategory.DEVICE, tools = toolIds)))
        val authorizer = object : ToolAuthorizer { override suspend fun authorize(toolCall: ToolCall) = ToolAuthorization.Authorized(toolCall) }
        val published = mutableListOf<HaloEvent>()
        val bus = object : EventBus {
            override suspend fun publish(event: HaloEvent) { published += event }
            override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
            override fun events(): Flow<HaloEvent> = emptyFlow()
        }
        val delegate = DefaultToolTurnExecutor(registry, authorizer, null, coordinator, store, bus)
        var locked = false
        val service = SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills), delegate, isLocked = { locked }, coordinator = coordinator)
        val contactLookups = mutableListOf<String>()
        val dispatcher = NativeCapabilityDispatcher(service, coordinator, store, messageDrafts = MessageDraftResolver({ query ->
            contactLookups += query
            when (query) {
                "John" -> MessageRecipientResolution.Choices(listOf("John Smith", "John Brown"))
                "John Brown" -> MessageRecipientResolution.Found("+37120000002")
                else -> MessageRecipientResolution.Missing
            }
        }), workspaceBlocked = { _, _ -> null }, plannerTarget = { change ->
            assertEquals("SNOOZE", change.action)
            assertEquals(10, change.minutes)
            mapOf("id" to "alarm-1", "version" to 3L, "expectedTitle" to "Wake", "action" to "SNOOZE",
                "occurrenceKey" to "alarm-1@first", "minutes" to 10)
        })
        NativeHaloScreenDestination.entries.forEach { destination ->
            val intent = NativeHaloScreenIntent(destination.wireId)
            val typed = dispatcher.requestFor(Interpretation("navigation", intent = intent, confidence = 1f, source = Source.USER))
            val speechFinal = dispatcher.requestFor(Interpretation("navigation", intent = intent, confidence = 1f, source = Source.MICROPHONE))
            assertEquals("halo_open_screen", typed?.operation)
            assertEquals(mapOf("screen" to destination.wireId), typed?.arguments)
            assertEquals(typed?.arguments, speechFinal?.arguments)
            assertNull(dispatcher.requestFor(Interpretation("uncertain", intent = intent, confidence = 0.79f)))
        }
        assertNull(dispatcher.requestFor(Interpretation("untrusted route", intent = NativeHaloScreenIntent("canvas/guessed"), confidence = 1f)))
        for (provider in listOf("provider.litert.local", "gemini_503", "openai", "openrouter/concrete", "openrouter/free")) {
            storage.putString("active_ai_provider", provider)
            val before = calls.size
            for ((command, expected) in commands) {
                val intent = if (command == "Open Spotify") OpenIntent else requireNotNull(NativeCommandParser.parse(command))
                val entities = if (command == "Open Spotify") listOf(ApplicationEntity("Spotify", 1f)) else emptyList()
                val result = requireNotNull(dispatcher.dispatch(Interpretation(command, intent = intent, entities = entities, confidence = 1f)))
                assertEquals(expected, calls.last().functionName)
                if (expected == "halo_organizer_delivery") {
                    assertEquals("alarm-1@first", calls.last().arguments["occurrenceKey"])
                    assertEquals(3L, calls.last().arguments["version"])
                }
                assertEquals(SpeechOutputTarget.HostDefault, store.get(result.runId)?.speechOutputTarget)
                assertEquals(AgentRunState.COMPLETED, store.get(result.runId)?.state)
                assertEquals(listOf(expected), store.get(result.runId)?.steps?.filterIsInstance<AgentStep.PlanCreated>()?.single()?.steps)
                assertFalse(store.get(result.runId)!!.steps.any { it is AgentStep.ProviderTurnStarted })
                assertTrue(dispatcher.ownsRun(result.runId))
                assertNull(dispatcher.resume(result.runId)) // No completed action can be replayed.
            }
            assertEquals(commands.size, calls.size - before)
        }
        val wearable = SpeechInputRoute.Device("glasses", 42, "Wearable", AudioDeviceKind.WEARABLE)
        val routed = requireNotNull(dispatcher.dispatch(Interpretation("Set volume to 30 percent",
            intent = VolumeIntent(percent = 30), confidence = 1f, source = Source.MICROPHONE,
            origin = com.halo.runtime.cognition.blackboard.InteractionOrigin(Source.MICROPHONE,
                captureId = "wearable-capture", speechRoute = wearable))))
        assertEquals(responseTarget(wearable), store.get(routed.runId)?.speechOutputTarget)
        assertEquals(SpeechOutputFallback.DISALLOW_PHONE, store.get(routed.runId)?.speechOutputFallback)
        val sequence = NativeCommandParser.parse("Open Spotify and set volume to 30 percent")!!
        val startSequence = calls.size
        dispatcher.dispatch(Interpretation("Open Spotify and set volume to 30 percent", intent = sequence, confidence = 1f))
        // Open-app acknowledgement is not proof of the app foreground.
        // Without an app-specific screen observation, a second unrelated
        // side effect must not start on mere dispatch.
        assertEquals(listOf("halo_open_app"), calls.drop(startSequence).map { it.functionName })
        dispatcher.dispatch(Interpretation("Set volume to 50 percent", intent = VolumeIntent(percent = 50), confidence = 1f))
        dispatcher.dispatch(Interpretation("Make it 20", intent = NativeReferenceIntent("make it 20"), confidence = 1f))
        assertEquals(20, calls.last().arguments["percent"])

        val originalChat = mapOf("conversationId" to "origin")
        val otherChat = mapOf("conversationId" to "other")
        dispatcher.dispatch(Interpretation("Set volume to 50 percent", intent = VolumeIntent(percent = 50),
            confidence = 1f, metadata = originalChat))
        val beforeWrongChat = calls.size
        dispatcher.dispatch(Interpretation("Make it 20", intent = NativeReferenceIntent("make it 20"),
            confidence = 1f, metadata = otherChat))
        assertEquals(beforeWrongChat, calls.size)
        dispatcher.dispatch(Interpretation("Make it 20", intent = NativeReferenceIntent("make it 20"),
            confidence = 1f, source = Source.MICROPHONE, metadata = originalChat))
        assertEquals(20, calls.last().arguments["percent"])

        val draft = NativeMessageIntent("John", "I'll be late.", "sms")
        val draftResult = requireNotNull(dispatcher.dispatch(Interpretation("Text John that I'll be late",
            intent = draft, confidence = 1f, metadata = originalChat)))
        assertEquals(NativeActionOutcome.WAITING_FOR_INPUT, draftResult.outcome)
        val choice = Interpretation("Choose John Brown", intent = NativeReferenceIntent("Choose John Brown"),
            confidence = 1f, source = Source.MICROPHONE, metadata = originalChat)
        assertFalse(dispatcher.matchesNamedContactChoice(choice.transcript, "other"))
        assertTrue(dispatcher.matchesNamedContactChoice(choice.transcript, "origin"))
        val beforeChoice = calls.size
        dispatcher.dispatch(choice.copy(metadata = otherChat))
        dispatcher.dispatch(choice.copy(confidence = 0.79f))
        assertEquals(beforeChoice, calls.size)
        dispatcher.dispatch(choice)
        assertEquals(beforeChoice + 1, calls.size)
        assertEquals("halo_compose_sms", calls.last().functionName)
        assertEquals(mapOf("recipient" to "+37120000002", "body" to draft.body), calls.last().arguments)
        assertEquals(listOf("John", "John Brown"), contactLookups)

        val suspended = coordinator.start(AgentRequest(InteractionId("pending"), "Native screen control",
            kind = AgentRunKind.NATIVE, conversationId = "origin"))
        coordinator.transition(suspended, AgentRunState.EXECUTING)
        coordinator.transition(suspended, AgentRunState.SUSPENDED)
        val continued = dispatcher.dispatch(Interpretation("Continue", intent = NativeContinueIntent,
            confidence = 1f, metadata = otherChat))
        assertEquals("There is no pending native task to continue.", continued?.responseText())
        assertEquals(AgentRunState.SUSPENDED, store.get(suspended)?.state)
        coordinator.cancel(suspended, "End of test")
        assertFalse(store.rows.value.any { run -> run.steps.any { it is AgentStep.ProviderTurnStarted } })
        val before = calls.size
        service.check(SkillId("native")); SkillRuntimeAudit(skills, registry, service).inspect()
        assertEquals(before, calls.size)
        skills.setEnabled(SkillId("native"), false)
        val denied = dispatcher.dispatch(Interpretation("Read clipboard", intent = ClipboardReadIntent, confidence = 1f))!!
        assertEquals(before, calls.size)
        assertEquals(AgentRunState.FAILED, store.get(denied.runId)?.state)
        assertTrue(store.get(denied.runId)!!.steps.any { it is AgentStep.ToolRejected })
        skills.setEnabled(SkillId("native"), true)
        locked = true
        val unlockRequired = dispatcher.dispatch(Interpretation("Read clipboard", intent = ClipboardReadIntent, confidence = 1f))!!
        assertEquals(before, calls.size)
        assertTrue(unlockRequired.responseText().contains("REQUIRES_UNLOCK"))

        locked = false
        blocking = CompletableDeferred()
        val board = com.halo.runtime.cognition.blackboard.DefaultBlackboard()
        val conversations = com.halo.runtime.cognition.conversation.InMemoryConversationStore()
        val active = DefaultActiveTurnCoordinator(bus)
        val session = com.halo.runtime.cognition.session.CognitiveSession(
            eventBus=bus, conversationStore=conversations, scope=backgroundScope, blackboard=board,
            activeTurnCoordinator=active,
            agentRecoveryExecutor=DefaultAgentRecoveryExecutor(store,coordinator,registry,bus,
                com.halo.runtime.cognition.agent.recovery.DefaultAgentRecoveryPlanner()),
            turnExecutor=CognitiveTurnExecutor(object : CognitiveTurnPreparer {
                override suspend fun prepare(turn: CognitiveTurnRequest): PreparedCognitiveTurn = error("Native action must not prepare inference")
            },DefaultProviderTurnExecutor(bus),delegate,coordinator,store,bus),
            responseCommitter=DefaultCognitiveResponseCommitter(conversationStore=conversations,
                agentRunCoordinator=coordinator,eventBus=bus,runStore=store),
            nativeDispatcher=dispatcher)
        runCurrent()
        val beforeBlocked = calls.size
        board.publish(com.halo.runtime.cognition.blackboard.Knowledge(
            id=com.halo.runtime.cognition.blackboard.KnowledgeId("slow-native"),
            payload=com.halo.runtime.cognition.blackboard.InterpretationKnowledge(Interpretation("Set a timer for two minutes",
                intent=NativeCommandParser.parse("Set a timer for two minutes")!!,confidence=1f,
                metadata=mapOf("interactionId" to "native-owned"))),
            confidence=com.halo.runtime.cognition.blackboard.Confidence(1f,1f,1f),
            source=com.halo.runtime.cognition.blackboard.KnowledgeSource.USER,
            createdAt=kotlinx.datetime.Clock.System.now()))
        runCurrent()
        assertTrue(session.ownsInteraction("native-owned"))
        entered.await()
        assertEquals(beforeBlocked+1,calls.size)
        assertTrue(published.filterIsInstance<CognitiveRequestStarted>().any { it.interactionId=="native-owned" })
        advanceTimeBy(20_000);runCurrent()
        assertTrue(session.ownsInteraction("native-owned"))
        session.cancelInteraction("different");runCurrent()
        assertTrue(session.ownsInteraction("native-owned"))
        val ownedJob = active.activeTurn.value!!.job
        session.cancelInteraction("native-owned");runCurrent();ownedJob.join();runCurrent()
        assertFalse(session.ownsInteraction("native-owned"))
        assertEquals(beforeBlocked+1,calls.size)
        assertTrue(store.rows.value.last().state.isTerminal)
    }

    @Test fun scriptedPhoneActionsAreProviderIndependentAndStopOnUnconfirmedUiEffects() = runTest {
        val store = Store()
        val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
        val calls = mutableListOf<ToolCall>()
        var confirmUi = true
        var provideUiReceipt = true
        val toolIds = listOf("halo_open_app", "halo_ui_click", "halo_ui_set_text", "halo_ui_scroll", "halo_ui_global_action")
        val executor = object : ToolExecutor {
            override fun definitions() = toolIds.map { ToolDefinition(it, it, "Fake semantic host") }
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
                calls += toolCall
                val truth = if (toolCall.functionName == "halo_open_app" || !confirmUi)
                    ActionTruth.DISPATCHED else ActionTruth.CONFIRMED
                val operation = when (toolCall.functionName) {
                    "halo_ui_click" -> UiOperation.ACTIVATE
                    "halo_ui_set_text" -> UiOperation.SET_TEXT
                    "halo_ui_scroll" -> UiOperation.SCROLL
                    "halo_ui_global_action" -> if (toolCall.arguments["action"] == "home") UiOperation.HOME else UiOperation.BACK
                    else -> null
                }
                val receipt = operation?.takeIf { provideUiReceipt }?.let {
                    UiActionReceipt(toolCall.id, it, "fake-target", UiDispatchStatus.DISPATCHED,
                        if (truth == ActionTruth.CONFIRMED) UiVerification.CONFIRMED
                            else UiVerification.NOT_CONFIRMED,
                        truth, "before-capture", "after-capture", "test_effect",
                        settleStatus = UiSettleStatus.SETTLED)
                }
                return ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                    "Receipt", truth, uiReceipt = receipt)
            }
        }
        val registry = ToolRegistry(listOf(executor), executor.definitions().map {
            ToolDescriptor(ToolId(it.id), it, ToolCategory.HOST_CONTROL, security = ToolSecurityPolicy.READ_ONLY)
        })
        val skills = DefaultSkillRegistry(MemoryStorage(), listOf(SkillDescriptor(SkillId("phone-script"),
            "Phone script", "Test", SkillCategory.DEVICE, tools = toolIds.toSet())))
        val authorizer = object : ToolAuthorizer {
            override suspend fun authorize(toolCall: ToolCall) = ToolAuthorization.Authorized(toolCall)
        }
        val bus = object : EventBus {
            override suspend fun publish(event: HaloEvent) {}
            override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
            override fun events(): Flow<HaloEvent> = emptyFlow()
        }
        val delegate = DefaultToolTurnExecutor(registry, authorizer, null, coordinator, store, bus)
        val service = SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills),
            delegate, coordinator = coordinator)
        val expectedApps = mutableListOf<String?>()
        var stopBeforeTarget: String? = null
        var offerForeground = true
        var spoofRequestedApp: String? = null
        var foregroundAgeMs = 0L
        lateinit var dispatcher: NativeCapabilityDispatcher
        dispatcher = NativeCapabilityDispatcher(service, coordinator, store,
            resolveScreenTarget = { screen, expectedApp ->
                expectedApps += expectedApp
                if (stopBeforeTarget == screen.target) {
                    stopBeforeTarget = null
                    dispatcher.dispatch(Interpretation("Stop", intent = NativeStopIntent, confidence = 1f))
                }
                NativeScreenTargetResolution.Ready(
                    when (screen.verb) {
                        NativeScreenVerb.ENTER_TEXT -> "halo_ui_set_text"
                        NativeScreenVerb.SCROLL_FORWARD, NativeScreenVerb.SCROLL_BACKWARD -> "halo_ui_scroll"
                        NativeScreenVerb.BACK, NativeScreenVerb.HOME -> "halo_ui_global_action"
                        else -> "halo_ui_click"
                    },
                    mapOf("snapshotId" to "fresh-snapshot", "token" to "exact-token") +
                        when (screen.verb) {
                            NativeScreenVerb.ENTER_TEXT -> mapOf("text" to (screen.value ?: ""))
                            NativeScreenVerb.SCROLL_FORWARD -> mapOf("direction" to "forward")
                            NativeScreenVerb.SCROLL_BACKWARD -> mapOf("direction" to "backward")
                            NativeScreenVerb.BACK -> mapOf("action" to "back")
                            NativeScreenVerb.HOME -> mapOf("action" to "home")
                            else -> mapOf("expectedEffect" to "NONE")
                        },
                    foreground = if (offerForeground && expectedApp != null)
                        NativeForegroundObservation(spoofRequestedApp ?: expectedApp,
                            "com.example.phone", System.currentTimeMillis() - foregroundAgeMs)
                        else null
                )
            })
        val intent = requireNotNull(NativeCommandParser.parse(
            "Open Gmail then tap Search and type invoice into Search"))
        val result = dispatcher.dispatch(Interpretation("Phone script", intent = intent, confidence = 1f))
        assertEquals(NativeActionOutcome.CONFIRMED, result?.outcome)
        assertEquals(listOf("halo_open_app", "halo_ui_click", "halo_ui_set_text"),
            calls.map { it.functionName })
        assertEquals(listOf("Gmail", "Gmail"), expectedApps)
        val firstWorkflow = NativeWorkflowJournal.progress(store.rows.value).single()
        assertNotNull(firstWorkflow.parentRunId)
        assertEquals(AgentRunState.COMPLETED, firstWorkflow.parentState)
        assertEquals(3, firstWorkflow.steps.size)
        assertEquals(3, firstWorkflow.confirmed)
        assertTrue(firstWorkflow.steps.first().foregroundVerified)
        // The original launch tool receipt stays DISPATCHED. Foreground proof
        // lives independently on the parent and cannot rewrite action history.
        assertEquals(ActionTruth.DISPATCHED,
            store.get(firstWorkflow.steps.first().runId)!!.steps
                .filterIsInstance<AgentStep.ToolOutcomeRecorded>().last().actionTruth)
        assertEquals(1, NativeWorkflowJournal.foregroundVerifiedOrdinals(
            store.get(firstWorkflow.parentRunId!!)!!, firstWorkflow.workflowId).size)
        assertFalse(firstWorkflow.autoResumeAllowed)
        assertFalse(store.rows.value.any { run -> run.steps.any { it is AgentStep.ProviderTurnStarted } })
        assertEquals(0, store.rows.value.flatMap { it.steps }.filterIsInstance<AgentStep.DirectCommandAuthorityRecorded>()
            .count { it.authority.toolId.startsWith("halo_ui_") })

        calls.clear()
        expectedApps.clear()
        val scrollFlow = requireNotNull(NativeCommandParser.parse(
            "Open Gmail then scroll down then tap Search"))
        val scrolled = dispatcher.dispatch(Interpretation("Phone scroll script",
            intent = scrollFlow, confidence = 1f))
        assertEquals(NativeActionOutcome.CONFIRMED, scrolled?.outcome)
        assertEquals(listOf("halo_open_app", "halo_ui_scroll", "halo_ui_click"),
            calls.map { it.functionName })
        assertEquals(listOf("Gmail", "Gmail"), expectedApps)

        calls.clear()
        expectedApps.clear()
        val backFlow = requireNotNull(NativeCommandParser.parse("Open Gmail then go back"))
        val back = dispatcher.dispatch(Interpretation("Back script", intent = backFlow, confidence = 1f))
        assertEquals(NativeActionOutcome.CONFIRMED, back?.outcome)
        assertEquals(listOf("halo_open_app", "halo_ui_global_action"), calls.map { it.functionName })

        calls.clear()
        val home = requireNotNull(NativeCommandParser.parse("Go home"))
        val homeResult = dispatcher.dispatch(Interpretation("Go home", intent = home, confidence = 1f))
        assertEquals(NativeActionOutcome.CONFIRMED, homeResult?.outcome)
        assertEquals(listOf("halo_ui_global_action"), calls.map { it.functionName })
        assertEquals("home", calls.single().arguments["action"])

        calls.clear()
        val verifiedOnly = NativeCommandSequenceIntent(listOf(
            NativeScreenActionIntent(NativeScreenVerb.TAP, "Compose"),
            NativeScreenActionIntent(NativeScreenVerb.TAP, "Search")
        ))
        val verified = dispatcher.dispatch(Interpretation(
            "Two verified controls", intent = verifiedOnly, confidence = 1f))
        assertEquals(NativeActionOutcome.CONFIRMED, verified?.outcome)
        val completedOwner = NativeWorkflowJournal.progress(store.rows.value)
            .single { it.steps.size == 2 && it.steps.all { step ->
                step.marker.kind == "TAP" && step.outcome == NativeActionOutcome.CONFIRMED
            } }
        assertEquals(AgentRunState.COMPLETED, completedOwner.parentState)

        // User Stop lands during the fresh-screen resolver, after the first
        // app launch but before the next UI action is authorized.
        calls.clear()
        stopBeforeTarget = "Search"
        val interruptedByStop = NativeCommandSequenceIntent(listOf(
            NativeOpenApplicationIntent("Gmail"),
            NativeScreenActionIntent(NativeScreenVerb.TAP, "Search")
        ))
        dispatcher.dispatch(Interpretation("Stop during app settle",
            intent = interruptedByStop, confidence = 1f))
        assertEquals(listOf("halo_open_app"), calls.map { it.functionName })
        assertTrue(NativeWorkflowJournal.progress(store.rows.value).any { it.parentState ==
            AgentRunState.CANCELLED && it.total == 2 })

        calls.clear()
        offerForeground = false
        val unobserved = dispatcher.dispatch(Interpretation(
            "App not observed", intent = intent, confidence = 1f))
        assertEquals(listOf("halo_open_app"), calls.map { it.functionName })
        assertNotNull(unobserved)
        val withoutProof = NativeWorkflowJournal.progress(store.rows.value).last()
        assertEquals(AgentRunState.INTERRUPTED, withoutProof.parentState)
        assertEquals(0, withoutProof.confirmed)
        assertTrue(store.get(withoutProof.parentRunId!!)!!.steps
            .none { it is AgentStep.PlanCreated &&
                it.planId.startsWith("halo.phone.foreground.v1:") })
        offerForeground = true

        // A forged app label or a stale capture can never promote dispatch.
        for (problem in listOf("wrong-app", "stale-snapshot")) {
            calls.clear()
            spoofRequestedApp = if (problem == "wrong-app") "Spotify" else null
            foregroundAgeMs = if (problem == "stale-snapshot") 90_000 else 0
            val denied = dispatcher.dispatch(Interpretation(
                "Untrusted foreground proof", intent = intent, confidence = 1f))
            assertNotNull(denied)
            assertEquals(listOf("halo_open_app"), calls.map { it.functionName })
            val latest = NativeWorkflowJournal.progress(store.rows.value).last()
            assertEquals(AgentRunState.INTERRUPTED, latest.parentState)
            assertEquals(0, latest.confirmed)
        }
        spoofRequestedApp = null
        foregroundAgeMs = 0

        // A generic CONFIRMED response without the typed UI receipt does not
        // unlock the next scripted action or report a verified UI step.
        calls.clear()
        provideUiReceipt = false
        val noReceipt = dispatcher.dispatch(Interpretation(
            "Bare tool success", intent = intent, confidence = 1f))
        assertNotNull(noReceipt)
        assertEquals(listOf("halo_open_app", "halo_ui_click"), calls.map { it.functionName })
        val bare = NativeWorkflowJournal.progress(store.rows.value).last()
        assertEquals(AgentRunState.INTERRUPTED, bare.parentState)
        assertEquals(1, bare.confirmed) // verified app foreground only
        assertEquals(NativeActionOutcome.UNKNOWN, bare.steps.last().outcome)
        provideUiReceipt = true

        calls.clear()
        confirmUi = false
        val incomplete = dispatcher.dispatch(Interpretation("Phone script again", intent = intent, confidence = 1f))
        assertEquals(NativeActionOutcome.DISPATCHED, incomplete?.outcome)
        assertEquals(listOf("halo_open_app", "halo_ui_click"), calls.map { it.functionName })
        val flowViews = NativeWorkflowJournal.progress(store.rows.value)
        assertEquals(10, flowViews.size)
        assertTrue(flowViews.any { it.steps.size == 2 &&
            it.steps.last().outcome == NativeActionOutcome.DISPATCHED })

        // No durable workflow position, no external effect: a local journal
        // failure must not silently execute the requested phone script.
        store.rejectWorkflowCheckpoints = true
        calls.clear()
        val blocked = dispatcher.dispatch(Interpretation(
            "No checkpoint", intent = intent, confidence = 1f))
        assertEquals(NativeActionOutcome.WAITING_FOR_INPUT, blocked?.outcome)
        assertTrue(calls.isEmpty())
        assertTrue(store.rows.value.any { it.state == AgentRunState.FAILED &&
            it.failureReason?.contains("checkpoint") == true })
    }

    @Test fun scriptAdvanceRequiresConfirmedEffectsExceptVerifiedAppScreenHandoff() {
        val open = NativeOpenApplicationIntent("Gmail")
        val tap = NativeScreenActionIntent(NativeScreenVerb.TAP, "Search")
        val alarm = TimerIntent(120)
        assertTrue(canAdvanceNativeScript(tap, alarm, NativeActionOutcome.CONFIRMED, null))
        assertFalse(canAdvanceNativeScript(tap, alarm, NativeActionOutcome.DISPATCHED, "Gmail"))
        assertFalse(canAdvanceNativeScript(alarm, tap, NativeActionOutcome.DISPATCHED, null))
        assertFalse(canAdvanceNativeScript(open, alarm, NativeActionOutcome.DISPATCHED, "Gmail"))
        assertFalse(canAdvanceNativeScript(open, tap, NativeActionOutcome.DISPATCHED, "Spotify"))
        assertTrue(canAdvanceNativeScript(open, tap, NativeActionOutcome.DISPATCHED, "Gmail"))
        assertFalse(canAdvanceNativeScript(open, tap, NativeActionOutcome.UNKNOWN, "Gmail"))
        assertFalse(canAdvanceNativeScript(open, tap, NativeActionOutcome.REJECTED, "Gmail"))
    }

    @Test fun startupInterruptsParentAndScriptedStepWithoutOfferingStaleApproval() = runTest {
        val store = Store()
        val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
        val parentId = coordinator.start(AgentRequest(
            InteractionId("scripted-command"), "Phone workflow", kind = AgentRunKind.NATIVE))
        assertTrue(coordinator.recordStep(NativeWorkflowJournal.parentCheckpoint(
            parentId, "restart-flow", 2)))
        coordinator.transition(parentId, AgentRunState.EXECUTING)

        val childId = coordinator.start(AgentRequest(
            InteractionId("scripted-command"), "Native phone script step", kind = AgentRunKind.NATIVE))
        assertTrue(coordinator.recordStep(NativeWorkflowJournal.checkpoint(
            childId, "restart-flow", 1, 2, "TAP")))
        coordinator.transition(childId, AgentRunState.EXECUTING)
        val input = AgentInputRequest.Approval(
            AgentInputRequestId("request"), childId, java.time.Instant.now(),
            invocationId = ToolInvocationId("invocation"), toolId = ToolId("halo_ui_click"),
            action = "Tap control", risk = "SENSITIVE", argumentsDigest = "opaque")
        assertTrue(coordinator.recordStep(AgentStep.InputRequested(
            AgentStepId("input"), childId, java.time.Instant.now(), input.id, input)))
        coordinator.transition(childId, AgentRunState.WAITING_FOR_APPROVAL)

        val decisions = coordinator.prepareOutstandingRunsForRecovery()
        assertTrue(decisions[parentId] is RecoveryClassification.Unrecoverable)
        assertTrue(decisions[childId] is RecoveryClassification.Unrecoverable)
        assertEquals(AgentRunState.INTERRUPTED, store.get(parentId)?.state)
        assertEquals(AgentRunState.INTERRUPTED, store.get(childId)?.state)
        assertFalse(store.nonTerminalRuns().any { it.id == childId || it.id == parentId })
        assertTrue(store.get(childId)!!.steps.none { it is AgentStep.ToolExecutionClaimed })
    }

    @Test fun screenResultNeverSpeaksUntrustedAccessibilityTextOrTypedContent() {
        val sensitive = "SECRET_VALUE_DO_NOT_REPEAT"
        val request = NativeCapabilityRequest("conversation", CapabilityId("host.ui.semantic"),
            "halo_ui_set_text", mapOf("text" to sensitive), "NativeScreenAction")
        val completed = ToolTurnResult.Completed(
            AiResponse(text = sensitive, providerId = "host"), false,
            listOf(AIMessage(Role.TOOL, sensitive))
        )
        for (outcome in NativeActionOutcome.entries) {
            val result = NativeCapabilityResult(request, AgentRunId("screen-result"),
                completed, outcome, "UNTRUSTED_SCREEN_CONTENT: $sensitive")
            assertFalse("Action $outcome must not speak the screen content",
                result.responseText().contains(sensitive))
            assertFalse(result.responseText().contains("UNTRUSTED_SCREEN_CONTENT"))
        }
        val rejected = NativeCapabilityResult(request.copy(operation = "halo_ui_click"),
            AgentRunId("screen-rejected"), completed, NativeActionOutcome.REJECTED,
            "untrusted on-screen error SECRET_VALUE_DO_NOT_REPEAT")
        assertFalse(rejected.responseText().contains(sensitive))
    }

    @Test fun rejectedSkillBatchReturnsAReceiptForEveryDeclarationWithoutDispatching() = runTest {
        val names = setOf("fixture_ready", "fixture_disabled")
        val executor = object : ToolExecutor {
            override fun definitions() = names.map { ToolDefinition(it, it, "Fixture action") }
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = error("No dispatch")
        }
        val registry = ToolRegistry(listOf(executor))
        val skills = DefaultSkillRegistry(MemoryStorage(), names.map { name ->
            SkillDescriptor(SkillId("fixture.$name"), name, "Fixture", SkillCategory.DEVICE,
                tools = setOf(name), enabled = name == "fixture_ready")
        })
        val delegate = object : ToolTurnExecutor {
            override suspend fun execute(runId: AgentRunId?, interactionId: InteractionId, requestId: String,
                toolCalls: List<ToolCall>, workspaceReadAllowed: Boolean, exposedToolIds: Set<String>?): ToolTurnResult =
                error("Batch with an unavailable action must not dispatch")
        }
        val service = SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills), delegate)
        val calls = names.map { ToolCall(it, it, emptyMap()) }
        val result = service.execute(null, InteractionId("fixture"), "request", calls, true, names) as ToolTurnResult.Completed
        assertEquals(calls.map { it.id }, result.toolMessages.map { it.toolCallId })
        assertTrue(result.toolMessages.first().content.contains("Skipped"))
        assertTrue(result.toolMessages.last().content.contains("Skill disabled"))
    }

    @Test fun stopCancelsAllOutstandingNativeRunsButLeavesScheduledRoutinesAlone() = runTest {
        val store = Store()
        val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
        val bus = object : EventBus {
            override suspend fun publish(event: HaloEvent) {}
            override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
            override fun events(): Flow<HaloEvent> = emptyFlow()
        }
        val registry = ToolRegistry(emptyList())
        val skills = DefaultSkillRegistry(MemoryStorage(), emptyList())
        val authorizer = object : ToolAuthorizer {
            override suspend fun authorize(toolCall: ToolCall) = ToolAuthorization.Authorized(toolCall)
        }
        val delegate = DefaultToolTurnExecutor(registry, authorizer, null, coordinator, store, bus)
        val service = SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills),
            delegate, coordinator = coordinator)
        val dispatcher = NativeCapabilityDispatcher(service, coordinator, store)
        val one = coordinator.start(AgentRequest(InteractionId("one"), "Native 1", kind = AgentRunKind.NATIVE))
        val two = coordinator.start(AgentRequest(InteractionId("two"), "Native 2", kind = AgentRunKind.NATIVE))
        val routine = coordinator.start(AgentRequest(InteractionId("routine"), "Scheduled", kind = AgentRunKind.ROUTINE))
        coordinator.transition(one, AgentRunState.EXECUTING)
        coordinator.transition(two, AgentRunState.EXECUTING)
        coordinator.transition(two, AgentRunState.WAITING_FOR_APPROVAL)
        dispatcher.dispatch(Interpretation("Stop", intent = NativeStopIntent, confidence = 1f))
        assertEquals(AgentRunState.CANCELLED, store.get(one)?.state)
        assertEquals(AgentRunState.CANCELLED, store.get(two)?.state)
        assertFalse(store.get(routine)!!.state.isTerminal)
    }

    @Test fun durableNoteApprovalResolutionWhileStillWaitingUsesCanonicalAuthorityExactlyOnce() = runTest {
        for (resolution in listOf(AgentInputResolution.Approved, AgentInputResolution.Denied,
            AgentInputResolution.Cancelled, AgentInputResolution.Expired)) {
            val store = Store()
            val coordinator = DefaultAgentRunCoordinator(store, backgroundScope)
            var executed = 0
            val executor = object : ToolExecutor {
                override fun definitions() = listOf(ToolDefinition("halo_create_empty_note", "halo_create_empty_note", "Create a note"))
                override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
                    executed++
                    return ToolExecutionResult.Success(toolCall.id, toolCall.functionName, "Created note: note-37 - 'Untitled'", ActionTruth.CONFIRMED)
                }
            }
            val definition = executor.definitions().single()
            val registry = ToolRegistry(listOf(executor), listOf(ToolDescriptor(ToolId(definition.id), definition,
                ToolCategory.WORKSPACE, security = ToolSecurityPolicy(ToolRiskClass.SENSITIVE, ConfirmationPolicy.ALWAYS))))
            val skills = DefaultSkillRegistry(MemoryStorage(), listOf(SkillDescriptor(SkillId("notes"), "Notes", "Local notes",
                SkillCategory.DEVICE, tools = setOf(definition.name))))
            val bus = object : EventBus {
                override suspend fun publish(event: HaloEvent) {}
                override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
                override fun events(): Flow<HaloEvent> = emptyFlow()
            }
            val authorizer = PolicyToolAuthorizer(agentRunStore = store, descriptorProvider = { registry.descriptor(it) })
            val delegate = DefaultToolTurnExecutor(registry, authorizer, null, coordinator, store, bus)
            val service = SkillExecutionService(skills, registry, ToolAvailabilityResolver(registry, skills), delegate, coordinator = coordinator)
            val dispatcher = NativeCapabilityDispatcher(service, coordinator, store)
            val interaction = InteractionId("note-${resolution::class.simpleName}")
            val runId = coordinator.start(AgentRequest(interaction, "Create an empty note", kind = AgentRunKind.NATIVE))
            coordinator.transition(runId, AgentRunState.EXECUTING)
            val call = ToolCall("note-call", definition.name, emptyMap())
            val waiting = service.execute(runId, interaction, "request", listOf(call), true, setOf(definition.name)) as ToolTurnResult.WaitingForInput
            assertEquals(AgentRunState.WAITING_FOR_APPROVAL, store.get(runId)!!.state)
            assertNull(dispatcher.resume(runId)) // No resolution is never permission to execute.
            assertEquals(0, executed)
            val beforeResolution = store.get(runId)!!
            val wrongRequest = (waiting.request as AgentInputRequest.Approval).copy(id = AgentInputRequestId("wrong"),
                invocationId = ToolInvocationId("unrelated-invocation"))
            store.update(beforeResolution.copy(steps = beforeResolution.steps +
                AgentStep.InputRequested(AgentStepId("wrong-request"), runId, java.time.Instant.now(), wrongRequest.id, wrongRequest) +
                AgentStep.InputResolved(AgentStepId("wrong-resolution"), runId, java.time.Instant.now(), wrongRequest.id, "Approved")))
            assertNull(dispatcher.resume(runId))
            assertEquals(0, executed)
            store.update(beforeResolution.copy(steps = beforeResolution.steps + AgentStep.InputResolved(AgentStepId("malformed"),
                runId, java.time.Instant.now(), waiting.request.id, "Maybe")))
            assertNull(dispatcher.resume(runId))
            assertEquals(0, executed)
            store.update(beforeResolution)
            coordinator.recordStep(AgentStep.InputResolved(AgentStepId("resolution"), runId, java.time.Instant.now(),
                waiting.request.id, AgentInputResolutions.encode(resolution)))
            assertEquals(AgentRunState.WAITING_FOR_APPROVAL, store.get(runId)!!.state)
            assertNotNull(dispatcher.resume(runId))
            val terminal = store.get(runId)!!
            if (resolution == AgentInputResolution.Approved) {
                assertEquals(1, executed)
                assertEquals(AgentRunState.COMPLETED, terminal.state)
            } else {
                assertEquals(0, executed)
                assertEquals(AgentRunState.FAILED, terminal.state)
                assertTrue(terminal.steps.any { it is AgentStep.ToolRejected })
            }
            assertNull(dispatcher.resume(runId))
            assertFalse(terminal.steps.any { it is AgentStep.ProviderTurnStarted })
        }
    }

    private class Store : AgentRunStore {
        val rows = MutableStateFlow<List<AgentRun>>(emptyList())
        var rejectWorkflowCheckpoints = false
        override fun observeRuns() = rows
        override suspend fun get(runId: AgentRunId) = rows.value.find { it.id == runId }
        override suspend fun create(run: AgentRun) { rows.value += run }
        override suspend fun update(run: AgentRun) { rows.value = rows.value.map { if (it.id == run.id) run else it } }
        override suspend fun appendStep(step: AgentStep): Boolean {
            if (rejectWorkflowCheckpoints && step is AgentStep.PlanCreated &&
                step.planId.startsWith("halo.phone.workflow.v1:")) return false
            val run = get(step.runId) ?: return false
            if (run.steps.any { it.id == step.id }) return false
            update(run.copy(steps = run.steps + step)); return true
        }
        override suspend fun nonTerminalRuns() = rows.value.filterNot { it.state.isTerminal }
        override suspend fun claimResume(runId: AgentRunId, expectedState: AgentRunState): Boolean {
            val run = get(runId) ?: return false
            if (run.state != expectedState || run.state.isTerminal) return false
            update(run.copy(state = AgentRunState.EXECUTING)); return true
        }
        override suspend fun resolveInputIfPending(requestId: AgentInputRequestId, resolution: AgentInputResolution) = false
    }
    private class MemoryStorage : Storage {
        val data = mutableMapOf<String, Any?>()
        override fun getString(key: String, defaultValue: String?) = data[key] as? String ?: defaultValue
        override fun putString(key: String, value: String?) { data[key] = value }
        override fun getInt(key: String, defaultValue: Int) = data[key] as? Int ?: defaultValue
        override fun putInt(key: String, value: Int) { data[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean) = data[key] as? Boolean ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { data[key] = value }
        override fun remove(key: String) { data.remove(key) }
        override fun clear() { data.clear() }
    }
}
