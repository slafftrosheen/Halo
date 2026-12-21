package com.halo.app.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class BrandVoiceMicPolicyTest {
    @Test fun missingSelectedModelCanBeRestoredWithoutChangingTheSelection() {
        fun enabled(installed: Boolean = false, selected: Boolean = true, allowed: Boolean = true,
                    compatible: Boolean = true, busy: Boolean = false) =
            listeningChoiceEnabled(compatible, installed, selected, allowed, busy)
        assertEquals(true, enabled())
        assertEquals(false, enabled(allowed = false))
        assertEquals(false, enabled(busy = true))
        assertEquals(false, enabled(compatible = false))
        assertEquals(false, enabled(installed = true))
        assertEquals(true, enabled(installed = true, selected = false, allowed = false))
    }

    @Test fun microphoneTestIsUserStartedAndCannotBeDuplicated() {
        assertEquals(VoiceMicAction.START, voiceMicAction(VoiceSettingsUiState()))
        assertEquals(VoiceMicAction.FINISH,
            voiceMicAction(VoiceSettingsUiState(isTesting = true, testRecording = true)))
        assertEquals(VoiceMicAction.WAIT,
            voiceMicAction(VoiceSettingsUiState(isTesting = true, testRecording = false)))
        assertEquals(VoiceMicAction.DISABLED,
            voiceMicAction(VoiceSettingsUiState(isDownloading = true)))
    }

    @Test fun modelDownloadHasPriorityOverStaleCaptureState() {
        assertEquals(VoiceMicAction.DISABLED,
            voiceMicAction(VoiceSettingsUiState(
                isDownloading = true, isTesting = true, testRecording = true
            )))
    }
}
