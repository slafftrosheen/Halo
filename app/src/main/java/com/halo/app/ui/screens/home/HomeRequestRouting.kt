package com.halo.app.ui.screens.home

import com.halo.cognition.language.*

internal enum class HomeRequestKind { ANSWER, LOCAL_ACTION, STOP_SPEECH, REPEAT_REPLY }

/** Match only device-owned requests whose interpretation already bypasses the answer model. */
internal fun homeRequestKind(text: String): HomeRequestKind {
    // The local composer commands are short and contain no control characters. Bound work while editing a draft.
    val command = text.trim().takeIf { it.length in 1..384 && it.none(Char::isISOControl) } ?: return HomeRequestKind.ANSWER
    if (LocalClockQuery.parse(command) != null) return HomeRequestKind.LOCAL_ACTION
    return when (val intent = NativeCommandParser.match(command).deterministicIntent) {
        NativeStopSpeechIntent -> HomeRequestKind.STOP_SPEECH
        NativeRepeatReplyIntent -> HomeRequestKind.REPEAT_REPLY
        is NativeHaloScreenIntent, is NativeTodayWidgetIntent, NativePhotoResultIntent,
        is TimerIntent, is NativeClockIntent, is VolumeIntent, is FlashlightIntent, is BrightnessIntent,
        is RingerIntent, is OpenSettingsIntent, DeviceInfoIntent, BatteryStatusIntent, NetworkStatusIntent -> HomeRequestKind.LOCAL_ACTION
        is NativeDestinationIntent -> when (intent.destination) {
            NativeDestination.PHOTO_CAPTURE, NativeDestination.PHOTO_PICKER -> HomeRequestKind.LOCAL_ACTION
            else -> HomeRequestKind.ANSWER
        }
        else -> HomeRequestKind.ANSWER
    }
}

/** Composer presentation and action callbacks use the same readiness checks. */
internal data class HomeComposerAdmission(
    val changingConversation: Boolean,
    val submitting: Boolean,
    val listening: Boolean,
    val recognizing: Boolean,
    val speaking: Boolean,
    val running: Boolean,
) {
    private val inputBusy get() = changingConversation || submitting || listening || recognizing
    val idle get() = !inputBusy && !speaking && !running

    fun canSubmit(kind: HomeRequestKind, answersAvailable: Boolean, needsReview: Boolean): Boolean = when {
        inputBusy -> false
        kind == HomeRequestKind.STOP_SPEECH -> !running || speaking
        !idle -> false
        kind == HomeRequestKind.REPEAT_REPLY -> true
        needsReview -> false
        kind == HomeRequestKind.LOCAL_ACTION -> true
        else -> answersAvailable
    }
}
