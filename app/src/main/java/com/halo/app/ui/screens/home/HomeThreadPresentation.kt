package com.halo.app.ui.screens.home

import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.cognition.language.SavedSearchArea

internal data class HomeReadChoices(
    val positions: List<Int> = emptyList(),
    val more: Boolean = false,
    val previous: Boolean = false,
    val backToResults: Boolean = false,
    val moreResults: Boolean = false,
    val searchArea: SavedSearchArea? = null,
    val keepResult: Boolean = false,
    val sameTopic: Boolean = false,
    val roomUnits: Boolean = false,
    val calculate: Boolean = false,
    val slotCount: Int = 0,
)

/** Use the verified turn metadata only. Display text and publisher content never supply a prompt. */
internal fun homeReadChoices(turn: ConversationTurn?, chat: String?, turnId: String?,
    history: List<ConversationTurn> = emptyList()): HomeReadChoices? {
    if (turn == null || chat.isNullOrBlank() || turn.conversationId != chat || turnId.isNullOrBlank() || turn.id != turnId ||
        turn.metadata["providerId"] != "native") return null
    turn.metadata["haloSlotCount"]?.toIntOrNull()?.takeIf { it in 1..3 }?.let {
        return HomeReadChoices(slotCount = it)
    }
    if (turn.metadata["haloResultTool"] in setOf("halo_calc_evaluate", "halo_calc_convert", "halo_measure_outline"))
        return HomeReadChoices(keepResult = true, roomUnits = turn.metadata["haloResultTool"] == "halo_measure_outline",
            calculate = turn.metadata["haloResultTool"] == "halo_calc_evaluate")
    turn.metadata["haloRefineSearch"]?.let { name ->
        val scope = SavedSearchArea.entries.firstOrNull { it.name == name } ?: return null
        return HomeReadChoices(searchArea = scope, sameTopic = turn.metadata["haloSameTopic"] == "true")
    }
    val previous = turn.metadata["haloReadBack"] == "true"
    val page = turn.metadata["haloReadPage"]
    if (page != null) {
        if (page != "more" && page != "end") return null
        val backToResults = turn.metadata["haloReadList"] == "true"
        // Only offer the numbers from an uninterrupted sequence in this chat.
        // The runtime independently rechecks every receipt before opening a sibling.
        val source = if (backToResults && history.lastOrNull() == turn) {
            val list = history.takeLast(65).asReversed().dropWhile {
                it.conversationId == chat && it.metadata["providerId"] == "native" &&
                    it.metadata["haloReadPage"] in setOf("more", "end") && it.metadata["haloReadList"] == "true"
            }.firstOrNull()
            if (list != null && "haloReadPage" !in list.metadata && "haloReadDomain" in list.metadata)
                homeReadChoices(list, chat, list.id)?.takeIf { it.positions.isNotEmpty() }
            else null
        } else null
        val positions = source?.positions?.takeIf { it.size > 1 }.orEmpty()
        return HomeReadChoices(positions, more = page == "more", previous = previous, backToResults = backToResults,
            searchArea = source?.searchArea, sameTopic = source?.sameTopic == true)
            .takeIf { it.more || it.previous || it.backToResults }
    }

    val hasReadableItems = when (turn.metadata["haloReadDomain"]) {
        "ARTICLES", "LIBRARY", "MEMORIES" -> true
        "SOURCES", "PLANNER", "CLOCKS" -> false
        else -> return null
    }
    val positions = turn.metadata["haloReadPositions"]?.let { raw ->
        if (!hasReadableItems || raw.length !in 1..9) return null
        val indices = raw.split(',').map { token ->
            token.singleOrNull()?.takeIf { it in '1'..'5' }?.digitToInt() ?: return null
        }
        if (indices != indices.distinct().sorted()) return null
        indices
    }.orEmpty()
    val moreResults = turn.metadata["haloReadMoreResults"] == "true"
    val area = if (!hasReadableItems) null else SavedSearchArea.entries.firstOrNull {
        it.name == turn.metadata["haloSearchScope"] && it.request.name == turn.metadata["haloReadDomain"]
    }
    return HomeReadChoices(positions, previous = previous, moreResults = moreResults, searchArea = area,
        sameTopic = area != null && turn.metadata["haloSameTopic"] == "true")
        .takeIf { it.positions.isNotEmpty() || it.previous || it.moreResults || it.searchArea != null }
}

internal fun homeVisibleReplyIdentity(presented: PresentedAssistantResponse?, visibleText: String,
    priorSavedReply: Boolean): PresentedAssistantResponse? =
    presented.takeIf { visibleText.isNotBlank() && !priorSavedReply }

/** The committed turn, never equal prose, identifies the reply rendered by the live card. */
internal fun homeShowsHistoricalReply(turn: ConversationTurn, presented: PresentedAssistantResponse?): Boolean =
    turn.assistantText.isNotBlank() &&
        !(presented?.conversationId == turn.conversationId && presented.turnId == turn.id)

/** Show an admitted/in-flight question until its exact interaction is represented in the transcript. */
internal fun homePendingQuestion(submission: TextSubmissionState, conversationId: String?,
    turns: List<ConversationTurn>): String? {
    if (conversationId.isNullOrBlank() || submission.conversationId != conversationId ||
        submission.phase == TextSubmissionPhase.READY || submission.draft.isBlank() ||
        submission.interactionId.isNullOrBlank()) return null
    val committed = turns.any { turn ->
        if (turn.conversationId != conversationId) false
        else {
            val interaction = turn.metadata["interactionId"]?.takeIf(String::isNotBlank)
            val request = turn.metadata["requestId"]?.takeIf(String::isNotBlank)
            interaction == submission.interactionId || (interaction == null &&
                !submission.requestId.isNullOrBlank() && request == submission.requestId)
        }
    }
    return submission.draft.takeUnless { committed }
}
