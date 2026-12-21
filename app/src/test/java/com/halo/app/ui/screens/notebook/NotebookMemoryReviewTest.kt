package com.halo.app.ui.screens.notebook

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.data.memory.MemoryConflict
import com.halo.app.data.memory.MemoryRecord
import com.halo.app.data.memory.MemoryStatus
import com.halo.app.data.memory.PersonalMemoryCodec
import com.halo.app.data.memory.PersonalSuggestionEntity
import com.halo.app.ui.theme.HostlessHaloTheme as HaloTheme
import com.halo.runtime.cognition.memory.*
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NotebookMemoryReviewTest {
    @get:Rule val compose = createComposeRule()
    private fun row(kind: String, state: String, json: String) =
        PersonalSuggestionEntity("a", "memory:a", kind, json, state, 0L, 0L, 1)

    private val proposal = MemoryProposal(MemoryProposalId("candidate"), "Use Celsius", MemoryKind.PREFERENCE,
        MemoryScope.GLOBAL, null, .8f, MemoryProposalOrigin.USER_EXPLICIT,
        listOf(MemoryEvidenceRef(MemoryEvidenceKind.CONVERSATION_TURN, "turn")), createdAt = Instant.EPOCH)

    @Test fun onlySafePendingRowsAppearInTheQueue() {
        fun candidate(p: MemoryProposal) = row("MEMORY", "PENDING", PersonalMemoryCodec.proposal(p))
        val valid = candidate(proposal)
        assertEquals(listOf(valid), listOf(valid, valid.copy(state = "ACCEPTED"), valid.copy(json = "{}"),
            valid.copy(kind = "PROCEDURE"), candidate(proposal.copy(sensitivity = MemorySensitivity.SECRET)),
            candidate(proposal.copy(content = "My password")), candidate(proposal.copy(scope = MemoryScope.CONVERSATION,
                scopeId = "temporary"))).mapNotNull { it.reviewableSuggestion()?.row })
    }

    @Test fun editingInvalidatesApprovalUntilTheNewConflictIsReviewed() {
        val previous = MemoryRecord("prior", "Use Fahrenheit", MemoryKind.PREFERENCE, MemoryScope.GLOBAL, null,
            1, 2, null, null, null, MemoryStatus.ACTIVE)
        val revised = CompletableDeferred<MemoryConflict>()
        var accepted: Pair<String, String?>? = null
        compose.setContent {
            HaloTheme(fontScale = 1.5f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FactSuggestion(proposal, null, false,
                        check = { if (it == proposal.content) MemoryConflict(MemoryConflictKind.NEW, emptyList()) else revised.await() },
                        accept = { content, id -> accepted = content to id },
                        dismiss = { fail("Editing must not dismiss a suggestion") })
                }
            }
        }
        compose.mainClock.advanceTimeBy(300)
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Remember") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Edit").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Use Celsius at work")
        compose.onNodeWithText("Remember").assertIsNotEnabled()
        assertNull(accepted)
        revised.complete(MemoryConflict(MemoryConflictKind.CONFLICTS, listOf(previous)))
        compose.mainClock.advanceTimeBy(300)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Use new").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Use Fahrenheit").assertExists()
        compose.onNodeWithText("Use new").performScrollTo().performClick()
        assertEquals("Use Celsius at work" to "prior", accepted)
    }

    @Test fun onlyDecodablePendingMemoryProposalsAreCounted() {
        val valid = """{"id":"memory-1","content":"I like short tutorials","kind":"PREFERENCE","scope":"GLOBAL","scopeId":null,"confidence":0.6,"origin":"USER_EXPLICIT","evidence":[],"conflicts":[],"created":1,"sensitivity":"NORMAL","subject":"tutorials"}"""
        // The kind alone is insufficient: invalid/corrupt payloads cannot generate a review count.
        assertEquals(0, notebookReviewableMemoryCount(listOf(
            row("MEMORY", "PENDING", "not-json"),
            row("PROCEDURE", "PENDING", valid),
            row("MEMORY", "ACCEPTED", valid)
        )))
    }

    @Test fun tappingNonEmptyMemoryReviewOpensTheExistingReviewOwner() {
        var opens = 0
        compose.setContent { HaloTheme { NotebookPendingMemoryReview(2) { opens++ } } }
        compose.onNodeWithText("2 things halo could remember").assertExists().performClick()
        assertEquals(1, opens)
    }

    @Test fun noReviewBannerForEmptyQueue() {
        compose.setContent { HaloTheme { NotebookPendingMemoryReview(0) {} } }
        compose.onNodeWithText("Review").assertDoesNotExist()
    }
}
