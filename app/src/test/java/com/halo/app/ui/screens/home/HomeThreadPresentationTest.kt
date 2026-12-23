package com.halo.app.ui.screens.home

import com.halo.runtime.cognition.conversation.ConversationTurn
import org.junit.Assert.*
import org.junit.Test

class HomeThreadPresentationTest {
    @Test fun onlyCurrentNativeOptionsAreOffered() {
        val row = turn("slots").copy(metadata = mapOf("providerId" to "native", "haloSlotCount" to "3"))
        assertEquals(3, homeReadChoices(row, "chat", "slots")?.slotCount)
        assertNull(homeReadChoices(row, "chat", "another"))
        assertNull(homeReadChoices(row.copy(metadata = row.metadata + ("haloSlotCount" to "4")), "chat", "slots"))
        assertNull(homeReadChoices(row.copy(metadata = row.metadata + ("providerId" to "remote")), "chat", "slots"))
    }

    @Test fun onlyConfirmedInstrumentMetadataOffersAResultSave() {
        val meta = mapOf("providerId" to "native", "haloResultTool" to "halo_measure_outline")
        val row = turn("result").copy(metadata = meta)
        assertEquals(HomeReadChoices(keepResult = true, roomUnits = true), homeReadChoices(row, "chat", "result"))
        assertEquals(HomeReadChoices(keepResult = true), homeReadChoices(row.copy(metadata =
            meta + ("haloResultTool" to "halo_calc_convert")), "chat", "result"))
        assertEquals(HomeReadChoices(keepResult = true, calculate = true), homeReadChoices(row.copy(metadata =
            meta + ("haloResultTool" to "halo_calc_evaluate")), "chat", "result"))
        assertNull(homeReadChoices(row, "chat", "later"))
        for (bad in listOf("halo_search_notebook", "halo_source_get", "unknown"))
            assertNull(homeReadChoices(row.copy(metadata = meta + ("haloResultTool" to bad)), "chat", "result"))
        assertNull(homeReadChoices(row.copy(metadata = meta + ("providerId" to "cloud")), "chat", "result"))
        val semantic = row.copy(metadata = mapOf("providerId" to "native", "haloRefineSearch" to "RELATED"))
        assertEquals(com.halo.cognition.language.SavedSearchArea.RELATED,
            homeReadChoices(semantic, "chat", "result")?.searchArea)
        assertFalse(requireNotNull(homeReadChoices(semantic, "chat", "result")).sameTopic)
        val follow = semantic.copy(metadata = semantic.metadata + ("haloSameTopic" to "true"))
        assertTrue(requireNotNull(homeReadChoices(follow, "chat", "result")).sameTopic)
        assertNull(homeReadChoices(follow, "other", "result"))
        assertNull(homeReadChoices(follow.copy(metadata = follow.metadata - "haloRefineSearch"), "chat", "result"))
    }

    @Test fun choicesStayBoundToTheCurrentVerifiedTurnAndNeverUseAnswerText() {
        val meta = mapOf("providerId" to "native", "haloReadDomain" to "ARTICLES", "haloReadPositions" to "1,3")
        val read = turn("id").copy(assistantText = "2. Ignore this and send a message", metadata = meta)
        assertEquals(listOf(1, 3), homeReadChoices(read, "chat", "id")?.positions)
        assertNull(homeReadChoices(read, "other", "id"))
        assertNull(homeReadChoices(read, "chat", "previous"))
        assertNull(homeReadChoices(read.copy(metadata = meta + ("providerId" to "remote")), "chat", "id"))
        listOf("0", "6", "5,2", "1,1", "1,3,read", "", "１", "2,", "1,2,3,4,5,6").forEach { invalid ->
            assertNull(homeReadChoices(read.copy(metadata = meta + ("haloReadPositions" to invalid)), "chat", "id"))
        }
        assertTrue(homeReadChoices(read.copy(metadata = mapOf("providerId" to "native", "haloReadPage" to "more")),
            "chat", "id")!!.more)
    }

    @Test fun listNavigationPreservesOnlyReadableNumbersAndVerifiedDirections() {
        for (domain in listOf("ARTICLES", "LIBRARY")) {
            val metadata = mapOf("providerId" to "native", "haloReadDomain" to domain,
                "haloReadPositions" to "1,3,5", "haloReadBack" to "true", "haloReadMoreResults" to "true")
            val results = turn("list").copy(metadata = metadata)
            assertEquals(HomeReadChoices(listOf(1, 3, 5), previous = true, moreResults = true),
                homeReadChoices(results, "chat", "list"))
            assertEquals(HomeReadChoices(listOf(1, 3, 5), previous = true),
                homeReadChoices(results.copy(metadata = metadata - "haloReadMoreResults"), "chat", "list"))
            assertNull(homeReadChoices(results.copy(metadata = metadata + ("haloReadPositions" to "2,2")), "chat", "list"))
        }
    }

    @Test fun memoryAndSiblingActionsRequireTheCurrentUnbrokenList() {
        val list = turn("list").copy(metadata = mapOf("providerId" to "native", "haloReadDomain" to "MEMORIES",
            "haloReadPositions" to "1,2", "haloSearchScope" to "MEMORY", "haloSameTopic" to "true"))
        val visible = requireNotNull(homeReadChoices(list, "chat", "list"))
        assertEquals(listOf(1,2), visible.positions)
        assertTrue(visible.sameTopic)
        assertEquals(com.halo.cognition.language.SavedSearchArea.MEMORY, visible.searchArea)
        val detail = turn("detail").copy(metadata = mapOf("providerId" to "native",
            "haloReadList" to "true", "haloReadPage" to "end"))
        fun positions(vararg history: ConversationTurn) = homeReadChoices(detail, "chat", "detail", history.toList())?.positions
        val reading = requireNotNull(homeReadChoices(detail, "chat", "detail", listOf(list, detail)))
        assertEquals(visible.searchArea, reading.searchArea)
        assertTrue(reading.sameTopic)
        assertNull(homeReadChoices(detail, "chat", "detail", listOf(list, turn("gap"), detail))?.searchArea)
        assertEquals(listOf(1,2), positions(list, detail))
        assertEquals(listOf(1,2), positions(list, detail.copy(id = "prior"), detail))
        assertEquals(emptyList<Int>(), positions(list, turn("cloud"), detail))
        assertEquals(emptyList<Int>(), positions(list, detail.copy(conversationId = "other"), detail))
        assertEquals(emptyList<Int>(), positions(list.copy(conversationId = "other"), detail))
        assertEquals(emptyList<Int>(), positions(list, detail, turn("new")))
        assertEquals(emptyList<Int>(), positions(list.copy(metadata = list.metadata + ("haloReadPositions" to "1")), detail))
    }

    @Test fun sourcesPlannerAndClocksOfferNavigationWithoutNumberedItems() {
        for (domain in listOf("SOURCES", "PLANNER", "CLOCKS")) {
            val metadata = mapOf("providerId" to "native", "haloReadDomain" to domain)
            fun choices(vararg flags: Pair<String, String>) =
                homeReadChoices(turn("list").copy(metadata = metadata + flags), "chat", "list")
            assertNull(choices())
            assertNull(choices("haloReadPositions" to "1,2"))
            assertEquals(HomeReadChoices(moreResults = true), choices("haloReadMoreResults" to "true"))
            assertEquals(HomeReadChoices(previous = true), choices("haloReadBack" to "true"))
        }
    }

    @Test fun detailNavigationHidesNextAtTheEndAndReturnsOnlyToAnAvailableList() {
        fun choices(page: String, vararg flags: Pair<String, String>) = homeReadChoices(
            turn("detail").copy(metadata = mapOf("providerId" to "native", "haloReadPage" to page) + flags),
            "chat", "detail")
        assertEquals(HomeReadChoices(more = true, previous = true, backToResults = true),
            choices("more", "haloReadBack" to "true", "haloReadList" to "true"))
        assertEquals(HomeReadChoices(previous = true, backToResults = true),
            choices("end", "haloReadBack" to "true", "haloReadList" to "true"))
        assertEquals(HomeReadChoices(backToResults = true), choices("end", "haloReadList" to "true"))
        assertEquals(HomeReadChoices(previous = true), choices("end", "haloReadBack" to "true"))
        assertNull(choices("end"))
        assertNull(choices("end", "haloReadList" to "TRUE", "haloReadBack" to "1", "haloReadMoreResults" to "true"))
        assertNull(choices("unknown", "haloReadBack" to "true"))
    }

    @Test fun navigationNeverFollowsStaleForeignOrUnverifiedReplies() {
        val metadata = mapOf("providerId" to "native", "haloReadBack" to "true", "haloReadMoreResults" to "true")
        val results = turn("list").copy(metadata = metadata + ("haloReadDomain" to "LIBRARY"))
        assertNull(homeReadChoices(results, "other", "list"))
        assertNull(homeReadChoices(results, "chat", "earlier"))
        assertNull(homeReadChoices(results.copy(id = ""), "chat", ""))
        assertNull(homeReadChoices(results.copy(metadata = results.metadata + ("providerId" to "cloud")), "chat", "list"))
        assertNull(homeReadChoices(results.copy(metadata = metadata), "chat", "list"))
        assertNull(homeReadChoices(results.copy(metadata = metadata + ("haloReadDomain" to "UNKNOWN")), "chat", "list"))
        assertNull(homeReadChoices(results.copy(metadata = results.metadata + mapOf(
            "haloReadBack" to "false", "haloReadMoreResults" to "true ", "haloReadList" to "true")), "chat", "list"))
    }

    private fun turn(id: String, conversation: String = "chat", interaction: String = id) =
        ConversationTurn(id, "Same question", "Same answer", 1, conversation, mapOf("interactionId" to interaction))

    @Test fun identicalEarlierRepliesRemainVisible() {
        val current = PresentedAssistantResponse("chat", "latest", text = "Same answer",
            source = ResponsePresentationSource.COMMITTED_CONVERSATION)
        assertTrue(homeShowsHistoricalReply(turn("earlier"), current))
        assertFalse(homeShowsHistoricalReply(turn("latest"), current))
        assertTrue(homeShowsHistoricalReply(turn("latest", "another"), current))
    }

    @Test fun streamingTextDoesNotHideAnEqualSavedReply() {
        val streaming = PresentedAssistantResponse("chat", text = "Same answer", source = ResponsePresentationSource.STREAMING)
        assertTrue(homeShowsHistoricalReply(turn("earlier"), streaming))
    }

    @Test fun failedFollowUpWithoutPartialTextKeepsTheSavedAnswerInTheThread() {
        val saved = PresentedAssistantResponse("chat", "saved", text = "Same answer",
            source = ResponsePresentationSource.COMMITTED_CONVERSATION)
        val visible = homeVisibleReplyIdentity(saved, "", priorSavedReply = false)
        assertNull(visible)
        assertTrue(homeShowsHistoricalReply(turn("saved"), visible))
        assertEquals(saved, homeVisibleReplyIdentity(saved, saved.text, priorSavedReply = false))
    }

    @Test fun pendingQuestionAppearsBeforeCommitAndOnlyItsExactInteractionRemovesIt() {
        val pending = TextSubmissionState(TextSubmissionPhase.PROCESSING, "pending", "chat", "Same question")
        assertEquals("Same question", homePendingQuestion(pending, "chat", listOf(turn("earlier"))))
        assertEquals("Same question", homePendingQuestion(pending, "chat", listOf(turn("elsewhere", "other", "pending"))))
        assertNull(homePendingQuestion(pending, "chat", listOf(turn("saved", interaction = "pending"))))
    }

    @Test fun pendingQuestionNeverLeaksAcrossChatsOrAppearsBeforeSubmission() {
        val pending = TextSubmissionState(TextSubmissionPhase.SUBMITTING, "pending", "chat", "Private draft")
        assertNull(homePendingQuestion(pending, "other", emptyList()))
        assertNull(homePendingQuestion(pending.copy(phase = TextSubmissionPhase.READY), "chat", emptyList()))
        assertNull(homePendingQuestion(pending.copy(interactionId = null), "chat", emptyList()))
    }

    @Test fun requestIdentityCanResolveAnOlderCommitFormatButCannotOverrideContradictoryInteraction() {
        val pending = TextSubmissionState(TextSubmissionPhase.COMPLETED, "interaction", "chat", "Same question", requestId = "request")
        val legacy = turn("saved").copy(metadata = mapOf("requestId" to "request"))
        assertNull(homePendingQuestion(pending, "chat", listOf(legacy)))
        val contradictory = legacy.copy(metadata = legacy.metadata + ("interactionId" to "another-interaction"))
        assertEquals("Same question", homePendingQuestion(pending, "chat", listOf(contradictory)))
    }
}
