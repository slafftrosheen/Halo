package com.halo.app.ui.toolkit

import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.RoomWall
import com.halo.app.di.tools.host.HaloLocalInstrumentTools
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.runtime.cognition.tools.ToolFeatureOperability
import com.halo.runtime.cognition.tools.ToolRegistry
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MeasureOwnerParityTest {
    private val tools = HaloLocalInstrumentTools()
    private val outlineId = "halo_measure_outline"

    @Test fun measureFeaturesAreRegisteredAndUseTheExistingTypedOwner() {
        val descriptors = tools.definitions().map { requireNotNull(HaloLocalInstrumentTools.descriptor(it)) }
        val registry = ToolRegistry(listOf(tools), descriptors)
        val feature = ToolFeatureOperability("measure", setOf(outlineId, "halo_measure_estimate"))
        val problems = registry.operabilityReport(listOf(feature))
        assertTrue(problems.toString(), problems.isEmpty())
    }

    private suspend fun outline(walls: List<RoomWall>): ToolExecutionResult {
        val args = walls.map { mapOf("metres" to it.metres, "turn" to if (it.left) "LEFT" else "RIGHT") }
        return tools.execute(ToolCall("room", outlineId, mapOf("walls" to args)))
    }

    @Test fun typedReceiptsMatchPreviewBeforeAndAfterClosingAndForCrossedWalls() = runBlocking {
        val plan = requireNotNull(lRoomWalls(5.0, 4.0, 2.0, 1.0))
        val open = plan.dropLast(1)
        val closed = open + RoomWall(requireNotNull(closingWallMetres(open)), false)
        assertEquals(plan, closed)
        for (walls in listOf(open, closed, closed + closed)) {
            val points = HaloMeasurement.roomPoints(walls)
            val summary = HaloMeasurement.roomMeasurements(points)
            val response = outline(walls) as ToolExecutionResult.Success
            val receipt = JSONObject(response.output)
            assertEquals("m", receipt.getString("units"))
            assertEquals(points.size, receipt.getJSONArray("points").length())
            assertEquals(summary.wallLength, receipt.getDouble("wallLengthMetres"), 1e-8)
            assertEquals(summary.gap, receipt.getDouble("gapMetres"), 1e-8)
            assertEquals(summary.area != null, receipt.has("areaSquareMetres"))
            summary.area?.let { assertEquals(it, receipt.getDouble("areaSquareMetres"), 1e-8) }
        }
    }

    @Test fun typedOwnerRejectsUnusableWallLengthsAndOutlinesBeyondTheEditorLimit() = runBlocking {
        assertTrue(outline(emptyList()) is ToolExecutionResult.Rejected)
        assertTrue(outline(listOf(RoomWall(.001, false))) is ToolExecutionResult.Rejected)
        assertTrue(outline(listOf(RoomWall(100.01, true))) is ToolExecutionResult.Rejected)
        assertTrue(outline(List(121) { RoomWall(1.0, true) }) is ToolExecutionResult.Rejected)
    }
}
