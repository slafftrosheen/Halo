package com.halo.app.ui.screens.notebook

import com.halo.app.data.PersistedTurn
import com.halo.app.ui.presence.shellChildCanonicalTools
import org.junit.Assert.*
import org.junit.Test

class SavedChatSearchTest {
    private fun turn(id: String, question: String, answer: String) =
        PersistedTurn(id, "chat", question, answer, 0, "{}")

    @Test fun excerptOpensTheMatchingTurnInsteadOfAlwaysPreviewingTheLastReply() {
        val turns = listOf(
            turn("earlier", "Supplies for Saturday", "Bring three pencils and paper."),
            turn("latest", "What time is it?", "Nine in the morning."),
        )
        val match = requireNotNull(matchSavedChat("Workshop", turns, "  PENCILS "))
        assertEquals("earlier", match.turnId)
        assertEquals("Bring three pencils and paper.", match.excerpt)
    }

    @Test fun titleMatchesStillOpenAndMissingMatchesAreExcluded() {
        val turns = listOf(turn("only", "First question", "First answer"))
        assertEquals(SavedChatMatch(null, null), matchSavedChat("Workshop", turns, "workshop"))
        assertEquals(SavedChatMatch(null, null), matchSavedChat("Workshop", turns, " "))
        assertNull(matchSavedChat("Workshop", turns, "missing"))
    }

    @Test fun openingAMatchingTurnKeepsSavedChatToolsAvailable() {
        val tools = shellChildCanonicalTools("notebook/conversation/{conversationId}?turnId={turnId}")
        assertTrue("halo_saved_chat_get" in tools)
        assertTrue("halo_saved_chats_search" in tools)
    }
}
