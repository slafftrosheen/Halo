package com.halo.app.interaction

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ui.theme.HostlessHaloTheme as HaloTheme
import com.halo.runtime.cognition.interaction.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HaloApprovalRound2Test {
    @get:Rule val compose = createComposeRule()

    private val id = InteractionSurfaceId("confirm-review")
    private val surface = InteractionSurface(
        id = id, runId = null, interactionId = null, inputRequestId = null,
        kind = InteractionSurfaceKind.CONFIRMATION,
        title = "Permission required", message = "Check this action",
        content = InteractionContent.Confirmation(
            subject = "Send an email",
            detail = "Send the draft to the selected recipient",
            risk = InteractionRiskPresentation(InteractionRiskLevel.EXTERNAL_SIDE_EFFECT),
        ),
        actions = listOf(
            InteractionAction(InteractionActionId("yes"), "Send it", InteractionActionSemantic.CONFIRM),
            InteractionAction(InteractionActionId("no"), "Decline", InteractionActionSemantic.DENY),
        ),
        presentation = InteractionPresentationPolicy(),
        createdAt = Instant.EPOCH, expiresAt = null,
        provenance = InteractionSurfaceProvenance(InteractionSurfaceSource.SYSTEM),
    )

    @Test fun exactMemoryReviewStatesWhatWillBeReadAndKeepsTheChoiceExplicit() {
        val emitted = mutableListOf<InteractionResponse>()
        val fact = surface.copy(content = InteractionContent.Confirmation(
            subject = "Read saved memory", detail = "Read",
            risk = InteractionRiskPresentation(InteractionRiskLevel.READ_ONLY, "Read"),
        ))
        compose.setContent {
            HaloTheme { InteractionSurfaceRenderer(fact, emitted::add, mode = SurfaceRenderMode.FULL) }
        }
        compose.onNodeWithText("Read saved memory").assertExists()
        compose.onNodeWithText("HALO will read the selected entry for this reply.").assertExists()
        compose.onNodeWithText("The reply may include personal details.").assertExists()
        compose.onNodeWithText("Read").assertDoesNotExist()
        assertTrue(emitted.isEmpty())
        compose.onNodeWithText("Decline").performClick()
        assertEquals(listOf(InteractionResponse.Denied(id)), emitted)
    }

    @Test fun notePreviewUsesLiteralTextAndWaitsForExplicitApproval() {
        val emitted = mutableListOf<InteractionResponse>()
        val note = surface.copy(content = InteractionContent.Confirmation(
            subject = "Save to Notebook", detail = "Bluebird\n\nViolet lanterns at dawn",
            risk = InteractionRiskPresentation(InteractionRiskLevel.REVERSIBLE,
                "Adds one note. You can edit or delete it later."),
        ))
        compose.setContent {
            HaloTheme { InteractionSurfaceRenderer(note, emitted::add, mode = SurfaceRenderMode.FULL) }
        }
        compose.onNodeWithText("Save to Notebook").assertIsDisplayed()
        compose.onNodeWithText("Bluebird\n\nViolet lanterns at dawn").assertExists()
        compose.onNodeWithText("Adds one note. You can edit or delete it later.").assertExists()
        assertTrue(emitted.isEmpty())
        compose.onNodeWithText("Decline").performClick()
        assertEquals(listOf(InteractionResponse.Denied(id)), emitted)
    }

    @Test fun compactApprovalNeverRespondsBeforeAnExplicitAction() {
        val emitted = mutableListOf<InteractionResponse>()
        compose.setContent {
            HaloTheme(darkTheme = true) {
                InteractionSurfaceRenderer(surface, onRespond = emitted::add,
                    mode = SurfaceRenderMode.COMPACT)
            }
        }
        compose.onNodeWithText("Needs your approval").assertExists()
        compose.onNodeWithText("Send an email").assertExists()
        compose.onNodeWithText("Send the draft to the selected recipient").assertExists()
        compose.onNodeWithText("This reaches beyond halo.").assertExists()
        assertTrue(emitted.isEmpty())
        compose.onNodeWithText("Send it").performClick()
        assertEquals(listOf(InteractionResponse.Confirmed(id)), emitted)
        compose.onNodeWithText("Decline").assertIsNotEnabled()
    }

    @Test fun explicitDeclineIsNotAnApproval() {
        val emitted = mutableListOf<InteractionResponse>()
        compose.setContent {
            HaloTheme {
                InteractionSurfaceRenderer(surface, onRespond = emitted::add,
                    mode = SurfaceRenderMode.COMPACT)
            }
        }
        compose.onNodeWithText("Decline").performClick()
        assertEquals(listOf(InteractionResponse.Denied(id)), emitted)
    }
}
