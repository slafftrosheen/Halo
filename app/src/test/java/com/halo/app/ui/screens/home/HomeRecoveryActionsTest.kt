package com.halo.app.ui.screens.home

import org.junit.Assert.*
import org.junit.Test

class HomeRecoveryActionsTest {
    private val ready = HomeRecoveryOptions(false, false, false, true, true, false, true, true)
    private fun actions(options: HomeRecoveryOptions, calls: MutableList<String> = mutableListOf()) =
        homeRecoveryActions(options, { calls += "activity" }, { calls += "retry" },
            { calls += "answers" }, { calls += "microphone" }, { calls += "voice" })

    @Test fun reviewAnswerSetupAndMicrophoneSetupEachKeepTheirOwnCallback() {
        val calls = mutableListOf<String>()
        val actions = actions(ready.copy(needsReview = true, retryable = true,
            needsRecovery = true, answersNeedSetup = true, microphoneGranted = false), calls)
        assertEquals(listOf("review", "setup-answers", "enable-voice"), actions.map { it.id })
        actions.forEach { it.onInvoke() }
        assertEquals(listOf("activity", "answers", "microphone"), calls)
    }
    @Test fun currentConversationRetryRemainsDisabledUntilDraftCanBeSent() {
        val pending = ready.copy(retryable = true, canRetry = false)
        assertFalse(actions(pending).single().enabled)
        assertTrue(actions(pending.copy(canRetry = true)).single().enabled)
        assertTrue(actions(pending.copy(sameConversation = false)).isEmpty())
        val calls = mutableListOf<String>()
        actions(pending.copy(canRetry = true), calls).single().onInvoke()
        assertEquals(listOf("retry"), calls)
    }
    @Test fun unknownSubmissionRecoveryAndVoiceSetupRemainReachable() {
        val calls = mutableListOf<String>()
        actions(ready.copy(needsRecovery = true, speechReady = false), calls).forEach { it.onInvoke() }
        assertEquals(listOf("activity", "voice"), calls)
        calls.clear()
        actions(ready.copy(microphoneGranted = false, speechReady = false), calls).single().onInvoke()
        assertEquals(listOf("microphone"), calls)
        assertTrue(actions(ready).isEmpty())
    }
    @Test fun currentDraftDecidesRetryWhileAnswerSetupRemainsReachable() {
        val calls = mutableListOf<String>()
        val answer = ready.copy(retryable = true, canRetry = false, answersNeedSetup = true)
        assertFalse(actions(answer).first { it.id == "retry" }.enabled)
        val local = actions(answer.copy(canRetry = true), calls)
        assertTrue(local.first { it.id == "retry" }.enabled)
        local.forEach { it.onInvoke() }
        assertEquals(listOf("retry", "answers"), calls)
    }
}
