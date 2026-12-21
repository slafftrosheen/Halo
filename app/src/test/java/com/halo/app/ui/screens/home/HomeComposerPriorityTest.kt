package com.halo.app.ui.screens.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeComposerPriorityTest {
    @Test fun onlyAnActualShellStopReplacesTheComposerStop() {
        for (compact in listOf(false, true)) for (draft in listOf("", "next request")) {
            assertEquals(false, showComposerButton(HomeComposerAction.STOP, true, true, compact, draft))
            assertEquals(true, showComposerButton(HomeComposerAction.STOP, true, false, compact, draft))
            assertEquals(true, showComposerButton(HomeComposerAction.STOP, false, true, compact, draft))
        }
        assertEquals(true, showComposerButton(HomeComposerAction.SEND, true, true, true, "stop speaking"))
    }
    @Test fun usableDraftChoosesSendAndEmptyComposerChoosesVoice() {
        assertEquals(HomeComposerAction.SEND, homeComposerPrimaryAction("Question", true, true, false, true))
        assertEquals(HomeComposerAction.VOICE, homeComposerPrimaryAction(" ", true, true, false, true))
    }
    @Test fun stopWinsAndSetupOrReviewRetainsPriorityOutsideComposer() {
        assertEquals(HomeComposerAction.STOP, homeComposerPrimaryAction("Question", false, true, true, true))
        assertEquals(HomeComposerAction.NONE, homeComposerPrimaryAction("Question", true, true, false, false))
        assertEquals(HomeComposerAction.NONE, homeComposerPrimaryAction("Question", false, true, false, true))
        assertEquals(HomeComposerAction.NONE, homeComposerPrimaryAction("", true, false, false, true))
    }
}
