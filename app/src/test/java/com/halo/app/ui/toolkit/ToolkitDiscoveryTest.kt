package com.halo.app.ui.toolkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolkitDiscoveryTest {
    @Test fun recentToolsAreBoundedAndMoveToFront() {
        val recent = listOf("record","sheets","scan","maps","planner","scan")
            .fold(emptyList<String>(), HaloToolkit::recentAfter)
        assertEquals(listOf("scan","planner","maps","sheets"), recent)
    }

    @Test fun everydayRequestsFindActionsAcrossWorkspaces() {
        val available = HaloToolkit.tools
        val names = available.associateWith { it.route }
        val tasks = available.associateWith(::toolkitTaskDescription)
        for ((query, route) in listOf(
            "make a reminder" to "planner", "set a timer" to "focus", "record a meeting" to "record",
            "wind" to "winddown", "sleep timer" to "winddown", "звуки сна" to "winddown",
            "scan a PDF" to "scan", "qr" to "scan", "barcode" to "scan", "plan a route" to "maps", "nagraj spotkanie" to "record",
            "ierakstit sapulci" to "record", "записать встречу" to "record",
            "reorder photos" to "album", "average column" to "sheets",
            "quick phrases" to "translate", "rozmówki" to "translate", "frāzes" to "translate",
            "перерыв" to "focus", "distance km" to "maps",
        )) assertEquals(query, route, searchToolkit(available, query, names, tasks).firstOrNull()?.route)
    }

    @Test fun sixWorkspacesIncludeEveryExistingActionExactlyOnce() {
        val workspaces = ToolkitWorkspace.entries
        val routes = workspaces.flatMap { it.routes.toList() }
        assertEquals(6, workspaces.size)
        assertEquals(routes.distinct(), routes)
        assertEquals(HaloToolkit.tools.map { it.route }.toSet(), routes.toSet())
    }
    private val tools = listOf("studio", "scan", "record", "study", "study?photoCoach=true").map {
        requireNotNull(HaloToolkit.tool(it))
    }
    private val titles = tools.zip(listOf("Halo Studio", "Halo Scan", "Halo Record", "Mācības", "Photo Coach")).toMap()
    private val descriptions = tools.associateWith(::toolkitTaskDescription)

    @Test fun spellingHintsRequireAnExplicitChoiceAndRespectAvailableRoutes() {
        for (misspelling in listOf("stduio", "studo", "studiio", "stadio")) {
            assertEquals(listOf("studio"), similarToolNames(tools, misspelling, titles).map { it.route })
            assertTrue(similarToolNames(tools.drop(1), misspelling, titles).isEmpty())
        }
        assertTrue(results("stduio").isEmpty())
        assertTrue(similarToolNames(tools, "sca", titles).isEmpty())
        assertTrue(similarToolNames(tools, "stu", titles).isEmpty())
        assertTrue(similarToolNames(tools, "other", titles).isEmpty())
    }

    private fun results(query: String, available: List<ToolkitTool> = tools) =
        searchToolkit(available, query, titles, descriptions).map(ToolkitTool::route)

    @Test fun everydayTasksFindTheToolsThatDoThem() {
        assertEquals("scan", results("How do I extract text?").first())
        assertEquals("scan", results("scan receipts").first())
        assertEquals("studio", results("edit SVG").first())
        assertEquals("record", results("voice recorder").first())
    }

    @Test fun namesRankBeforeRelatedMatchesAndRespectAvailableDestinations() {
        assertEquals("study", results("macibas").first())
        assertEquals("study?photoCoach=true", results("photo coach").first())
        assertTrue(results("ocr", tools.filterNot { it.route == "scan" }).isEmpty())
        assertTrue(results("?!").isEmpty())
        assertEquals(tools.map(ToolkitTool::route), results(" "))
    }

    @Test fun newInstrumentsAreDiscoverableAcrossAppLanguages() {
        val available = listOf("calc", "measure").map { requireNotNull(HaloToolkit.tool(it)) }
        val names = available.associateWith { it.route }
        val descriptions = available.associateWith(::toolkitTaskDescription)
        for ((query, route) in listOf("room area" to "measure", "platiba" to "measure", "obwod" to "measure",
            "периметр" to "measure", "speed conversion" to "calc", "vienibas" to "calc",
            "GB to MiB" to "calc", "spiediens" to "calc", "ciśnienie" to "calc", "энергия" to "calc")) {
            assertEquals(route, searchToolkit(available, query, names, descriptions).first().route)
        }
    }
}
