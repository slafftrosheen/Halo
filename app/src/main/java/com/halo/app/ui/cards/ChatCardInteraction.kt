package com.halo.app.ui.cards

import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.conversation.isPlaybackControl
import com.halo.runtime.cognition.interaction.PresentationMetadata

/** Answer-card progress is user annotation, never a change to the answer, plan or Study grade. */
internal data class ChatCardInteraction(val card: HaloCardData, val index: Int, val state: Int, val version: String) {
    val key get() = "chatCard.v1.$index"
    fun checked(row: Int) = state and (1 shl row) != 0
    fun change(row: Int, checked: Boolean?): Int = when (val body = card.body) {
        is HaloCardBody.Items -> {
            require(row in body.rows.indices && checked != null)
            if (checked) state or (1 shl row) else state and (1 shl row).inv()
        }
        is HaloCardBody.Quiz -> { require(row in body.options.indices && checked == null); row }
        else -> error("Not an interactive answer card")
    }
}

internal fun chatCardInteractions(turn: ConversationTurn): List<ChatCardInteraction> {
    val commit = turn.metadata["commitId"]?.takeIf(String::isNotBlank) ?: return emptyList()
    if (turn.isPlaybackControl || turn.metadata["providerId"].isNullOrBlank() || turn.metadata["providerId"] == "native" ||
        turn.assistantText.length > 12_000) return emptyList()
    val presentation = PresentationMetadata.decode(turn.metadata)
    return homeHaloCards(turn.id, turn.userText, turn.assistantText, presentation, HaloCardSource("Chat")).mapIndexedNotNull { i, card ->
        val initial = when (val body = card.body) {
            is HaloCardBody.Items -> if (card.type == HaloCardType.CHECKLIST && body.rows.size in 1..12)
                body.rows.foldIndexed(0) { n, mask, row -> if (row.checked) mask or (1 shl n) else mask } else return@mapIndexedNotNull null
            is HaloCardBody.Quiz -> if (body.options.size in 2..12) -1 else return@mapIndexedNotNull null
            else -> return@mapIndexedNotNull null
        }
        val value = turn.metadata["chatCard.v1.$i"]
        val state = if (value == null) initial else value.substringAfter(':').toIntOrNull() ?: return@mapIndexedNotNull null
        val version = ToolArgumentCanonicalizer.sha256Hex(listOf(turn.conversationId, turn.id, commit, turn.userText, turn.assistantText, i.toString(), card.id, card.body.toString(), value.orEmpty()).joinToString { "${it.length}:$it" })
        ChatCardInteraction(card, i, state, version)
    }
}
