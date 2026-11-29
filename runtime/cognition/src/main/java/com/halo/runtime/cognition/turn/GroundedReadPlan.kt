package com.halo.runtime.cognition.turn

import com.halo.cognition.language.GroundedHaloRead

internal const val GROUNDED_READ_UNAVAILABLE = "HALO_GROUNDED_READ_UNAVAILABLE"
internal const val REQUESTED_ACTION_UNAVAILABLE = "HALO_REQUESTED_ACTION_UNAVAILABLE"

internal data class GroundedReadPlan(
    val requiredTools: List<String>,
    val instructions: String,
    val supportingTools: List<String> = emptyList(),
) {
    val toolNames: List<String> get() = requiredTools + supportingTools
}

internal fun GroundedHaloRead.readPlan(): GroundedReadPlan = when (this) {
    GroundedHaloRead.WEATHER -> GroundedReadPlan(listOf("halo_today_weather_read"),
        "Read the saved weather on Halo Today. Match a future day to the returned forecast dates in the city's time zone. " +
            "Use returned observations only for current conditions. Report stale data or a missing date without guessing.")
    GroundedHaloRead.NOTIFICATIONS -> GroundedReadPlan(listOf("halo_list_notifications"),
        "Report only the permitted live notification titles in the result. This sample does not establish which messages " +
            "were unread, seen, dismissed or missed. State the coverage limit and do not infer restricted notifications.")
    GroundedHaloRead.ORGANIZER -> GroundedReadPlan(listOf("halo_organizer_query"),
        "Use the current time and phone time zone to query the requested Organizer window. For today or tomorrow use the full " +
            "local calendar day; for upcoming or next requests start at the current time. Filter by REMINDER for reminders " +
            "or EVENT for appointments and meetings. Follow pagination if necessary. If no matching occurrence is returned, " +
            "state the exact window checked. Saved Organizer results do not cover an unqueried external calendar.",
        supportingTools = listOf("halo_current_time"))
    GroundedHaloRead.GLASSES_FILES -> GroundedReadPlan(listOf("halo_saved_devices", "halo_device_files_status"),
        "Resolve the exact saved glasses first. Ask which device if more than one matches. Use its actual deviceId and start " +
            "at offset 0 with the requested media kind. Use only the current catalogue and its counts. An unavailable or " +
            "incomplete catalogue does not mean the glasses contain zero files. Do not refresh or start Wi-Fi for this read.")
    GroundedHaloRead.STORAGE -> GroundedReadPlan(listOf("halo_storage_status"),
        "Report only Halo's saved storage usage and backup-folder status. Do not infer total device capacity or free space.")
    GroundedHaloRead.FOCUS -> GroundedReadPlan(listOf("halo_focus_status"),
        "Use active and remainingMs from the timer. Distinguish a break from a focus session when present. " +
            "Give a rounded remaining duration; never start or end the timer from this question.")
    GroundedHaloRead.STUDY -> GroundedReadPlan(listOf("halo_study_current"),
        "Read the currently attached Study lesson and report only the saved attempt, exercise or course state available in " +
            "the result. If no lesson is attached, say so. An attempt or opened lesson does not establish mastery.")
}
