package com.halo.app.ui.screens.home

import com.halo.cognition.language.*

internal enum class HomeRequestKind { ANSWER, LOCAL_ACTION, STOP_SPEECH, REPEAT_REPLY }

/** Present recorded operation IDs only. The underlying plan is unchanged. */
internal fun homeActionDescription(operation: String): String? = when (operation) {
    "halo_organizer_create" -> "Add an item to Planner"
    "halo_source_query" -> "Check your sources and saved headlines"
    "halo_organizer_action", "halo_organizer_delivery" -> "Review Planner change"
    "halo_search_notebook" -> "Search your saved work"
    "halo_search_memory" -> "Check your saved memories"
    "halo_remember" -> "Review a personal memory"
    "halo_get_workspace_object" -> "Read the saved item"
    "halo_source_get" -> "Read the selected story"
    "halo_clock_query" -> "Check your world clocks"
    "halo_organizer_query" -> "Check your Planner"
    "halo_focus_status" -> "Check your Focus timer"
    "halo_record_status" -> "Check the recorder"
    "halo_maps_saved_places" -> "List saved places"
    "halo_study_sessions" -> "Find Study sessions"
    "halo_calc_evaluate" -> "Calculate the result"
    "halo_calc_convert" -> "Convert the units"
    "halo_measure_outline" -> "Calculate the room area and perimeter"
    "halo_provider_catalog" -> "Check your answer providers"
    "halo_get_voice_configuration" -> "Check local voices"
    "halo_speech_inventory" -> "Check speech models"
    "halo_routines_list" -> "Find saved routines"
    "halo_page_list" -> "Find saved Today pages"
    "halo_discover_tools" -> "Check available skills"
    "halo_create_note" -> "Save a note in Notebook"
    "halo_native_destination" -> "Review the Android action"
    "halo_native_map" -> "Review directions in Maps"
    "halo_service_search" -> "Review external search"
    "halo_code_starter" -> "Prepare a local coding example"
    "halo_project_review" -> "Review the most recently saved project"
    "halo_google_mail" -> "Review read-only Gmail access"
    "halo_native_result" -> "Check the Android result"
    else -> null
}

/** Match only device-owned requests whose interpretation already bypasses the answer model. */
internal fun homeRequestKind(text: String): HomeRequestKind {
    // The local composer commands are short and contain no control characters. Bound work while editing a draft.
    val command = text.trim().takeIf { it.length in 1..384 && it.none(Char::isISOControl) } ?: return HomeRequestKind.ANSWER
    if (com.halo.runtime.cognition.native.parseSheetReview(command) != null || LocalClockQuery.parse(command) != null) return HomeRequestKind.LOCAL_ACTION
    if (AlarmCommand.parse(command) != null || ReminderCommand.parse(command) != null ||
        com.halo.cognition.language.LiteralNote.parse(command) != null ||
        PersonalRecallLanguage.fact(command) != null ||
        PersonalRecallLanguage.resultDestination(command) != null ||
        HaloToolLanguage.localRead(command) != null || HaloToolLanguage.reference(command) != null ||
        HaloToolLanguage.navigation(command) != null)
        return HomeRequestKind.LOCAL_ACTION
    return when (val intent = NativeCommandParser.match(command).deterministicIntent) {
        NativeStopSpeechIntent -> HomeRequestKind.STOP_SPEECH
        NativeRepeatReplyIntent -> HomeRequestKind.REPEAT_REPLY
        is NativeCodeStarterIntent, is com.halo.cognition.language.NativeProjectReviewIntent, is NativeMapDirectionsIntent, is NativeGoogleMailIntent, is NativeServiceSearchIntent, NativeImportResultIntent,
        is NativeHaloScreenIntent, is NativeTodayWidgetIntent, NativePhotoResultIntent,
        NativeCalendarEditorIntent, is NativePlannerIntent, is TimerIntent, is NativeClockIntent, is VolumeIntent, is FlashlightIntent, is BrightnessIntent,
        is RingerIntent, is OpenSettingsIntent, DeviceInfoIntent, BatteryStatusIntent, GlassesBatteryIntent, GlassesStatusIntent, NetworkStatusIntent -> HomeRequestKind.LOCAL_ACTION
        is NativeDestinationIntent -> when (intent.destination) {
            NativeDestination.PHOTO_CAPTURE -> HomeRequestKind.LOCAL_ACTION
            else -> if (ChatPhoneAction.entries.any { it.destination == intent.destination })
                HomeRequestKind.LOCAL_ACTION else HomeRequestKind.ANSWER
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
