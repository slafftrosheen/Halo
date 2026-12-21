package com.halo.app.ui.screens.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.halo.app.R
import com.halo.app.ui.toolkit.normalizeToolQuery
import com.halo.cognition.language.HaloRequest
import com.halo.cognition.language.HaloToolLanguage

/** Examples are static localized requests. No user or tool data is read to populate this list. */
data class HomeLocalExamples(
    val request: HaloRequest,
    @DrawableRes val icon: Int,
    val prompts: List<Int>,
) {
    /** A translation that no longer parses must never silently become a provider question. */
    internal fun accepts(prompt: String): Boolean {
        val read = HaloToolLanguage.localRead(prompt) ?: return false
        return read.kind == request && !read.needsPrevious
    }
}

// Each example set has exactly one owner. A working sibling operation cannot unlock a disabled one.
private fun localTool(id: String, group: HomeToolGroup, @StringRes title: Int, @StringRes detail: Int,
    request: HaloRequest, tool: String, @DrawableRes icon: Int, vararg prompts: Int) =
    HomeToolDescriptor(id, group, title, detail, HomeToolAction.LOCAL_DRAFT, setOf(tool),
        examples = HomeLocalExamples(request, icon, prompts.toList()))

internal val homeLocalActions = listOf(
    localTool("work.calculate", HomeToolGroup.WORK, R.string.home_tool_calculator, R.string.local_tools_calc_detail,
        HaloRequest.CALCULATE, "halo_calc_evaluate", R.drawable.ic_workspace_calc,
        R.string.local_tools_percent, R.string.local_tools_total, R.string.local_tools_expression),
    localTool("work.convert", HomeToolGroup.WORK, R.string.local_tools_units, R.string.local_tools_units_detail,
        HaloRequest.CONVERT, "halo_calc_convert", R.drawable.halo_ic_repeat,
        R.string.local_tools_length, R.string.local_tools_time, R.string.local_tools_temperature),
    localTool("work.room", HomeToolGroup.WORK, R.string.local_tools_room, R.string.local_tools_room_detail,
        HaloRequest.OUTLINE, "halo_measure_outline", R.drawable.ic_workspace_measure,
        R.string.local_tools_area, R.string.local_tools_perimeter),
    localTool("work.planner", HomeToolGroup.WORK, R.string.chat_shortcut_planner, R.string.chat_shortcut_planner_detail,
        HaloRequest.PLANNER, "halo_organizer_query", R.drawable.ic_workspace_planner,
        R.string.chat_shortcut_agenda, R.string.chat_shortcut_reminders, R.string.chat_shortcut_tasks),
    localTool("phone.clocks", HomeToolGroup.PHONE, R.string.chat_shortcut_clock, R.string.chat_shortcut_clock_detail,
        HaloRequest.CLOCKS, "halo_clock_query", R.drawable.ic_halo_screen_clock, R.string.chat_shortcut_clocks),
    localTool("work.focus", HomeToolGroup.WORK, R.string.chat_shortcut_focus, R.string.chat_shortcut_focus_detail,
        HaloRequest.FOCUS, "halo_focus_status", R.drawable.ic_workspace_focus, R.string.chat_shortcut_focus_status),
    localTool("phone.record", HomeToolGroup.PHONE, R.string.chat_shortcut_record, R.string.chat_shortcut_record_detail,
        HaloRequest.RECORD, "halo_record_status", R.drawable.ic_workspace_record, R.string.chat_shortcut_record_status),
    localTool("find.library", HomeToolGroup.FIND, R.string.local_tools_library, R.string.local_tools_library_detail,
        HaloRequest.LIBRARY, "halo_search_notebook", R.drawable.halo_ic_notebook,
        R.string.local_tools_across, R.string.local_tools_related),
    localTool("find.notes", HomeToolGroup.FIND, R.string.chat_shortcut_notes, R.string.chat_shortcut_notes_detail,
        HaloRequest.LIBRARY, "halo_search_notebook", R.drawable.ic_workspace_record,
        R.string.chat_shortcut_find_notes, R.string.chat_shortcut_find_scans, R.string.chat_shortcut_find_record),
    localTool("find.projects", HomeToolGroup.FIND, R.string.chat_shortcut_work, R.string.chat_shortcut_work_detail,
        HaloRequest.LIBRARY, "halo_search_notebook", R.drawable.ic_workspace_canvases,
        R.string.chat_shortcut_find_canvas, R.string.chat_shortcut_find_studio, R.string.chat_shortcut_find_sheets),
    localTool("find.results", HomeToolGroup.FIND, R.string.chat_shortcut_results, R.string.chat_shortcut_results_detail,
        HaloRequest.LIBRARY, "halo_search_notebook", R.drawable.ic_workspace_measure,
        R.string.chat_shortcut_find_calculator, R.string.chat_shortcut_find_measure,
        R.string.chat_shortcut_find_translate, R.string.chat_shortcut_find_maps),
    localTool("find.places", HomeToolGroup.FIND, R.string.local_tools_places, R.string.local_tools_places_detail,
        HaloRequest.MAPS, "halo_maps_saved_places", R.drawable.ic_workspace_maps,
        R.string.local_tools_list_places, R.string.local_tools_find_place),
    localTool("work.goals", HomeToolGroup.WORK, R.string.local_tools_study, R.string.local_tools_study_detail,
        HaloRequest.STUDY_SESSIONS, "halo_study_sessions", R.drawable.ic_workspace_study,
        R.string.local_tools_list_study, R.string.local_tools_find_goal),
    localTool("phone.routines", HomeToolGroup.PHONE, R.string.local_tools_routines, R.string.local_tools_routines_detail,
        HaloRequest.ROUTINES, "halo_routines_list", R.drawable.halo_ic_routines,
        R.string.local_tools_list_routines, R.string.local_tools_find_routine),
    localTool("phone.pages", HomeToolGroup.PHONE, R.string.local_tools_pages, R.string.local_tools_pages_detail,
        HaloRequest.PAGES, "halo_page_list", R.drawable.halo_ic_home,
        R.string.local_tools_list_pages, R.string.local_tools_find_page),
    localTool("find.memory", HomeToolGroup.FIND, R.string.local_tools_memory, R.string.home_search_memory_hint,
        HaloRequest.MEMORIES, "halo_search_memory", R.drawable.ic_workspace_memory,
        R.string.local_tools_find_fact),
    localTool("find.headlines", HomeToolGroup.FIND, R.string.local_tools_news, R.string.home_search_news_hint,
        HaloRequest.ARTICLES, "halo_source_query", R.drawable.halo_ic_sources,
        R.string.local_tools_find_news),
    localTool("phone.voices", HomeToolGroup.PHONE, R.string.local_tools_voices, R.string.local_tools_voices_detail,
        HaloRequest.OUTPUT_VOICES, "halo_get_voice_configuration", R.drawable.halo_ic_speaker,
        R.string.local_tools_list_voices),
    localTool("phone.recognition", HomeToolGroup.PHONE, R.string.local_tools_speech, R.string.local_tools_speech_detail,
        HaloRequest.VOICES, "halo_speech_inventory", R.drawable.halo_ic_mic,
        R.string.local_tools_list_models, R.string.local_tools_find_model),
    localTool("phone.providers", HomeToolGroup.PHONE, R.string.local_tools_providers, R.string.local_tools_providers_detail,
        HaloRequest.PROVIDERS, "halo_provider_catalog", R.drawable.halo_ic_model,
        R.string.local_tools_list_providers),
)

/** Rank existing entries only. The composer stays local and neither context nor a match authorizes a use. */
internal fun contextualLocalTool(draft: String, receipt: HomeToolResultReceipt?): String? {
    if (draft.isNotBlank()) {
        val read = HaloToolLanguage.localRead(draft.takeIf { it.length <= 500 } ?: return null) ?: return null
        return homeLocalActions.firstOrNull { it.examples?.request == read.kind }?.toolIds?.singleOrNull()
    }
    return receipt?.takeIf { it.kind == HomeToolReceiptKind.CONFIRMED }?.toolId
}

/** Pair the title with the example or explanation that matched the search. */
internal fun HomeToolDescriptor.catalogPreview(query: String, text: (Int) -> String): Int? {
    val prompts = examples?.prompts.orEmpty()
    if (query.isBlank()) return prompts.firstOrNull() ?: description
    val terms = normalizeToolQuery(query).split(' ').filter(String::isNotEmpty)
    val label = text(title)
    fun matches(id: Int): Boolean {
        val visible = label + " " + text(id)
        if (terms.isEmpty()) return query.trim() in visible
        val normalized = normalizeToolQuery(visible)
        return terms.all { it in normalized }
    }
    return prompts.firstOrNull(::matches) ?: description.takeIf(::matches)
}
