package com.halo.runtime.cognition.skills

import com.halo.sdk.runtime.skills.SkillCategory
import com.halo.sdk.runtime.skills.SkillDescriptor
import com.halo.sdk.runtime.skills.SkillId
import com.halo.sdk.runtime.skills.SkillRisk
import com.halo.sdk.runtime.skills.SkillToolDefinition

internal fun hostActionSkills(): List<SkillDescriptor> = listOf(
    hostActionSkill(
        "halo.workspace.actions", "Workspace actions", SkillCategory.WORKSPACE,
        "Explore CSV and JSON, inspect a piano key or element, calculate loans, milestones, splits and odds, review colors and text, manage habits, belongings, expenses and limits, inspect and link memory pages, update Library items, find photos, translate text, control an active recording and prepare a file export.",
        SkillRisk.READ_ONLY to listOf(
            "halo_piano_note", "halo_screen_color", "halo_dice_odds", "halo_element", "halo_reading_time", "halo_milestone",
            "halo_split_bill", "halo_loan_estimate", "halo_date_span",
            "halo_inspect_captions", "halo_transform_excerpt", "halo_explore_csv", "halo_inspect_json", "halo_color_pair",
            "halo_review_excerpt", "halo_compare_excerpts", "halo_pick_line",
            "halo_daily_list", "halo_memory_page_connections", "halo_record_status", "halo_record_window", "halo_scan_translation_status",
            "halo_translate_text", "halo_translate_phrases", "halo_file_export_status",
        ),
        SkillRisk.REVERSIBLE to listOf(
            "halo_habit_create", "halo_habit_check_in", "halo_habit_undo", "halo_item_add", "halo_item_move", "halo_item_undo_move", "halo_expense_record",
            "halo_expense_correct", "halo_daily_rename", "halo_expense_limit", "halo_expense_clear_limit",
            "halo_memory_page_link", "halo_memory_page_tag", "halo_record_stop", "halo_record_review_trim",
            "halo_scan_keep_translation", "halo_translate_deck", "halo_album_find", "halo_library_update_item_or_suggestion",
        ),
        SkillRisk.SENSITIVE to listOf("halo_project_find","halo_project_compare","halo_project_status"),
        SkillRisk.EXTERNAL_SIDE_EFFECT to listOf(
            "halo_file_export_prepare",
        ),
    ),
    hostActionSkill(
        "halo.sessions", "Phone sessions", SkillCategory.WORKSPACE,
        "Review or change Follow Me and Pause, manage a focus timer and save a reflection on the phone.",
        SkillRisk.READ_ONLY to listOf(
            "halo_follow_me_status", "halo_pause_status", "halo_focus_status",
        ),
        SkillRisk.REVERSIBLE to listOf(
            "halo_focus_start", "halo_focus_end", "halo_focus_complete",
        ),
        SkillRisk.SENSITIVE to listOf(
            "halo_follow_me_configure", "halo_pause_start",
        ),
    ),
    hostActionSkill(
        "halo.companion.actions", "Companion devices and displays", SkillCategory.DEVICE,
        "Review captures, import selected device files, refresh supported glasses, inspect peripherals and present on a selected display.",
        SkillRisk.READ_ONLY to listOf(
            "halo_device_files_status", "halo_capture_review_status", "halo_native_device_status",
            "halo_peripherals", "halo_peripheral_details", "halo_external_displays",
        ),
        SkillRisk.EXTERNAL_SIDE_EFFECT to listOf(
            "halo_device_files_refresh", "halo_device_files_import", "halo_device_files_cancel",
            "halo_capture_review_save", "halo_capture_review_discard", "halo_native_device_refresh",
            "halo_external_display_show", "halo_external_display_page", "halo_external_display_clear",
        ),
    ),
    hostActionSkill(
        "halo.provider.accounts", "Account and speech setup", SkillCategory.WORKSPACE,
        "Inspect provider account status, open ChatGPT sign-in and review OpenRouter speech and transcription model settings.",
        SkillRisk.READ_ONLY to listOf(
            "halo_openrouter_speech_status", "halo_openrouter_transcription_status",
            "halo_chatgpt_account_status",
        ),
        SkillRisk.SENSITIVE to listOf(
            "halo_openrouter_speech_models", "halo_openrouter_speech_configure",
            "halo_openrouter_transcription_models", "halo_openrouter_transcription_configure",
            "halo_chatgpt_account_sign_in", "halo_chatgpt_account_disconnect",
        ),
    ),
    hostActionSkill(
        "halo.checkout.review", "Merchant checkout review", SkillCategory.WORKSPACE,
        "Open the merchant link, total and currency for review on the unlocked adult phone. The user completes any purchase.",
        SkillRisk.REVERSIBLE to listOf(
            "halo_review_merchant_checkout",
        ),
    ),
)

private fun hostActionSkill(
    id: String,
    name: String,
    category: SkillCategory,
    description: String,
    vararg actions: Pair<SkillRisk, List<String>>,
): SkillDescriptor {
    val definitions = actions.flatMap { (risk, names) -> names.map { SkillToolDefinition(it, risk) } }
    return SkillDescriptor(
        id = SkillId(id), name = name, description = description, category = category,
        tools = definitions.mapTo(linkedSetOf()) { it.toolId },
        toolDefinitions = definitions, risk = definitions.maxOf { it.risk },
    )
}
