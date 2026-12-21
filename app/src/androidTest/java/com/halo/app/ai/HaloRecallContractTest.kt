package com.halo.app.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.halo.app.di.ManualDependencyGraph
import com.halo.runtime.cognition.tools.ToolFeatureOperability
import com.halo.runtime.cognition.tools.ToolOperation
import com.halo.runtime.cognition.tools.ToolRiskClass
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Read the real installed registry without touching saved content, changing modes or calling a provider. */
@RunWith(AndroidJUnit4::class)
class HaloRecallContractTest {
    @Test fun installedLocalReadOwnersExposeClosedReadOnlyContracts() {
        val registry = ManualDependencyGraph.toolRegistry
        val features = listOf(
            ToolFeatureOperability("current-memory", setOf("halo_search_memory", "halo_read_memory")),
            ToolFeatureOperability("saved-work", setOf("halo_search_notebook", "halo_get_workspace_object")),
            ToolFeatureOperability("saved-stories", setOf("halo_source_query", "halo_source_get")),
            ToolFeatureOperability("planner", setOf("halo_clock_query", "halo_organizer_query")),
            ToolFeatureOperability("instruments", setOf("halo_calc_evaluate", "halo_maps_saved_places",
                "halo_measure_estimate", "halo_measure_outline", "halo_calc_convert",
                "halo_study_sessions", "halo_record_status", "halo_focus_status")),
            ToolFeatureOperability("directory", setOf("halo_discover_tools")),
            ToolFeatureOperability("inventory", setOf("halo_get_voice_configuration", "halo_speech_inventory",
                "halo_routines_list", "halo_provider_catalog", "halo_page_list")),
        )
        val note = ToolFeatureOperability("reviewed-save", setOf("halo_create_note", "halo_remember"))
        val problems = registry.operabilityReport(features + note)
        for (id in note.toolIds) {
            val writer = requireNotNull(registry.descriptor(id))
            assertEquals(id, ToolOperation.CREATE, writer.operability?.operation)
            assertEquals(id, ToolRiskClass.REVERSIBLE, writer.security.risk)
            assertEquals(id, "NEVER_REPLAY", writer.security.replaySafety.name)
            if (id == "halo_remember") assertEquals("ALWAYS", writer.security.confirmation.name)
        }
        assertTrue("Installed read contracts $problems", problems.isEmpty())
        for (id in features.flatMap { it.toolIds }) {
            val owner = requireNotNull(registry.descriptor(id)) { id }
            assertEquals(id, ToolRiskClass.READ_ONLY, owner.security.risk)
            assertEquals(id, ToolOperation.QUERY, owner.operability?.operation)
        }
    }
}
