package com.halo.app.ui.instruments

import androidx.annotation.DrawableRes
import com.halo.app.R

/**
 * Some catalogue entries supply only the action ID and menu, without an icon.
 * Use stable IDs across languages, including the toolbar's normalized vault IDs.
 */
@DrawableRes
internal fun instrumentArtwork(id: String): Int? = when (id) {
    "studio.layer_group" -> R.drawable.ic_halo_studio_group
    "studio.clipping_mask" -> R.drawable.ic_halo_studio_crop
    "studio.perspective" -> R.drawable.ic_halo_studio_transform
    "studio.frame_animation" -> R.drawable.halo_ic_timeline
    "studio.export_copy" -> R.drawable.ic_halo_action_save
    "canvas.copy_page" -> R.drawable.ic_halo_studio_group
    "notes.organize_sections" -> R.drawable.halo_control_move
    "studio.select_sky" -> R.drawable.halo_ic_sky_day
    "studio.colour_range" -> R.drawable.halo_ic_colour_pick
    "studio.refine_edge" -> R.drawable.ic_halo_studio_select_area
    "studio.curves_layer" -> R.drawable.ic_halo_memory_timeline
    "studio.levels_layer", "canvas.stacks" -> R.drawable.ic_halo_studio_layers
    "studio.hsl" -> R.drawable.halo_ic_tint
    "studio.gradient_map", "sheets.conditional_colours" -> R.drawable.halo_ic_appearance
    "studio.lut_import" -> R.drawable.halo_ic_import
    "studio.patch", "canvas.brush_on_path" -> R.drawable.ic_halo_studio_brush
    "studio.liquify_gentle" -> R.drawable.halo_ic_smudge
    "studio.frequency_soften" -> R.drawable.ic_halo_studio_eraser
    "canvas.artboards" -> R.drawable.halo_ic_canvas
    "canvas.constraints" -> R.drawable.halo_ic_anchor
    "canvas.shape_builder" -> R.drawable.halo_ic_shapes
    "canvas.text_on_path", "notes.headers_footers" -> R.drawable.halo_ic_heading
    "canvas.make_vector" -> R.drawable.ic_halo_studio_pen
    "canvas.dimension", "measure.screen_ruler" -> R.drawable.ic_workspace_measure
    "canvas.typed_input" -> R.drawable.ic_halo_office_edit_text
    "canvas.print_sets", "notes.epub_export", "memory.export_memory" -> R.drawable.halo_ic_export
    "notes.styles_panel" -> R.drawable.halo_ic_text_size
    "notes.suggest_mode" -> R.drawable.halo_ic_suggest_edit
    "notes.version_compare", "calc.history_tape" -> R.drawable.halo_ic_history
    "notes.footnotes", "memory.source_of_a_fact" -> R.drawable.halo_ic_source
    "notes.equations", "sheets.show_formula", "calc.scientific", "sheets.formula_bar" -> R.drawable.halo_control_formula
    "notes.table_of_contents" -> R.drawable.ic_halo_office_outline
    "notes.columns", "sheets.pivot_table", "sheets.range_to_note" -> R.drawable.ic_halo_office_table
    "notes.focus_mode" -> R.drawable.halo_ic_focus_timer
    "notes.read_aloud_chapters", "study.listen_mode" -> R.drawable.halo_ic_speaker
    "sheets.data_checks", "measure.check_marks" -> R.drawable.halo_ic_check_try
    "sheets.split_text" -> R.drawable.ic_halo_studio_text
    "sheets.named_ranges" -> R.drawable.halo_ic_multi_select
    "sheets.sparklines", "calc.graphing", "sheets.charts" -> R.drawable.halo_control_chart
    "sheets.freeze_panes" -> R.drawable.ic_halo_action_lock
    "sheets.ask_the_table" -> R.drawable.halo_ic_ask_mode
    "sheets.who_owes_whom", "record.speaker_names", "album.people" -> R.drawable.ic_halo_memory_people
    "planner.3_day_view" -> R.drawable.halo_ic_week_view
    "planner.year_view" -> R.drawable.halo_ic_month_view
    "planner.travel_time" -> R.drawable.halo_ic_leave_by
    "planner.time_zones" -> R.drawable.halo_ic_language
    "planner.repeat_rules" -> R.drawable.halo_ic_repeat
    "planner.subtasks", "focus.goal" -> R.drawable.halo_ic_task
    "record.quotes" -> R.drawable.halo_ic_quote
    "record.word_search", "album.smart_search" -> R.drawable.halo_ic_search
    "record.speed_0_5_3", "vault.auto_lock_timer", "coach.tempo" -> R.drawable.halo_ic_timer
    "scan.flatten_curves" -> R.drawable.ic_halo_studio_transform
    "scan.fill_forms" -> R.drawable.halo_ic_form_fill
    "scan.redact", "vault.hide_from_search" -> R.drawable.halo_control_eye_off
    "scan.compress" -> R.drawable.ic_halo_canvas_fit
    "scan.pdf_a" -> R.drawable.ic_halo_office_pdf_page
    "album.duplicates" -> R.drawable.ic_halo_action_duplicate
    "album.places_map", "maps.bike_routes" -> R.drawable.ic_workspace_maps
    "album.shared_sets" -> R.drawable.ic_halo_action_share
    "album.edit_in_studio" -> R.drawable.ic_workspace_studio
    "vault.private_camera" -> R.drawable.halo_ic_camera
    "vault.key_backup_check" -> R.drawable.halo_ic_backup
    "memory.forget_by_topic" -> R.drawable.ic_halo_memory_forget
    "memory.pin_fact" -> R.drawable.halo_ic_pin_layout
    "study.spaced_review" -> R.drawable.ic_halo_study_review
    "study.practice_sets" -> R.drawable.ic_halo_study_practice
    "study.exam_plan", "coach.plan", "calc.date_maths" -> R.drawable.halo_ic_calendar
    "study.source_cards" -> R.drawable.ic_halo_study_source
    "study.coach_ladder_view" -> R.drawable.ic_halo_study_progress
    "study.oral_rehearsal" -> R.drawable.halo_ic_rehearse
    "maps.offline_areas", "translate.offline_packs" -> R.drawable.halo_ic_offline_pack
    "maps.saved_lists" -> R.drawable.ic_halo_office_checklist
    "maps.glasses_steps" -> R.drawable.halo_ic_glasses
    "maps.step_free_routes" -> R.drawable.ic_halo_setting_accessibility
    "coach.record_compare" -> R.drawable.ic_halo_capture_record
    "coach.pitch_line" -> R.drawable.halo_ic_activity
    "coach.gentle_feedback" -> R.drawable.ic_halo_study_hint
    "calc.money_exact" -> R.drawable.ic_workspace_checkout
    "calc.programmer" -> R.drawable.halo_ic_code
    "calc.show_steps" -> R.drawable.halo_ic_one_step
    "measure.room_to_plan" -> R.drawable.ic_halo_studio_shapes
    "measure.angle" -> R.drawable.ic_halo_studio_rotate
    "measure.height" -> R.drawable.halo_control_arrow_up
    "translate.conversation" -> R.drawable.halo_ic_conversations
    "translate.document_layout" -> R.drawable.halo_ic_file_doc
    "translate.picture_cards_kids" -> R.drawable.halo_ic_image
    "translate.vocabulary_cards" -> R.drawable.ic_halo_study_flashcard
    "focus.breaks" -> R.drawable.halo_ic_pause
    "focus.quiet_mode" -> R.drawable.ic_halo_device_offline
    "focus.ambient_sound" -> R.drawable.halo_ic_headphones
    "focus.done_log" -> R.drawable.ic_halo_status_complete
    "sheets.add_up_button" -> R.drawable.halo_ic_add
    else -> null
}
