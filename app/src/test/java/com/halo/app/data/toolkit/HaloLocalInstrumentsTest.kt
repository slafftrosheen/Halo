package com.halo.app.data.toolkit

import com.halo.app.di.tools.host.HaloLocalInstrumentTools
import com.halo.runtime.cognition.tools.ConfirmationPolicy
import com.halo.runtime.cognition.tools.ReplaySafety
import com.halo.runtime.cognition.tools.ToolFeatureOperability
import com.halo.runtime.cognition.tools.ToolOperabilityReview
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.runtime.cognition.tools.ToolRegistry
import com.halo.app.ui.toolkit.defaultPair
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HaloLocalInstrumentsTest {
    @Test fun everyCategoryStartsWithDistinctCompatibleUnits() {
        for (kind in CalcUnitKind.entries) {
            val (from, to) = kind.defaultPair
            assertTrue(from != to && from.kind == kind && to.kind == kind)
        }
    }

    @Test fun assistantAndCalculatorShareEnergyPressureAndStorageResults() = runBlocking {
        val tools = HaloLocalInstrumentTools()
        val id = "halo_calc_convert"
        val descriptors = tools.definitions().map { requireNotNull(HaloLocalInstrumentTools.descriptor(it)) }
        val registry = ToolRegistry(listOf(tools), descriptors)
        assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("converter", setOf(id)))).isEmpty())
        suspend fun convert(amount: String, from: CalcUnit, to: CalcUnit) = tools.execute(
            ToolCall("conversion", id, mapOf("expression" to amount, "from" to from.name, "to" to to.name)))
        suspend fun checkResult(amount: String, from: CalcUnit, to: CalcUnit, expected: String) {
            val response = convert(amount, from, to) as ToolExecutionResult.Success
            val receipt = JSONObject(response.output)
            assertEquals(to.symbol, receipt.getString("unit"))
            assertEquals(false, receipt.getBoolean("manualRate"))
            assertEquals(expected, HaloCalcEngine.display(receipt.getString("value").toBigDecimal()))
            assertEquals(expected, HaloCalcEngine.display(HaloCalcEngine.convert(amount, from, to)))
        }
        checkResult("1,5", CalcUnit.KWH, CalcUnit.KJ, "5400")
        checkResult("1", CalcUnit.KCAL, CalcUnit.J, "4184")
        checkResult("2.4", CalcUnit.BAR, CalcUnit.KPA, "240")
        checkResult("1", CalcUnit.GIB, CalcUnit.MIB, "1024")
        checkResult("2 + 3", CalcUnit.GB, CalcUnit.MB, "5000")
        checkResult("1", CalcUnit.GIB, CalcUnit.MB, "1073.741824")
        assertTrue(convert("1", CalcUnit.GB, CalcUnit.KWH) is ToolExecutionResult.Rejected)
    }

    @Test fun everyLocalInstrumentHasABuiltInSkillOwner() {
        val skill = com.halo.runtime.cognition.skills.DefaultSkillRegistry.defaultBuiltInSkills()
            .single { it.id.value == "halo.instruments" }
        val instruments = HaloLocalInstrumentTools().definitions().map { it.name }.toSet() +
            com.halo.app.di.tools.host.ScanPaperTextTools.NAMES + com.halo.cognition.language.NativeTodayWidgetIntent.TOOL
        assertEquals(instruments, skill.tools)
        assertEquals(com.halo.sdk.runtime.skills.SkillRisk.DESTRUCTIVE,
            skill.toolDefinitions.single { it.toolId == "halo_page_remove" }.risk)
    }
    @Test
    fun calculatorUsesRightAssociativePowersAndTracesActualSteps() {
        val calculation = HaloCalcEngine.calculate("-2^2 + 2^3^2")
        assertEquals("508", HaloCalcEngine.display(calculation.result))
        assertTrue("2 ^ 9 = 512" in calculation.steps)
        assertEquals("-4 + 512 = 508", calculation.steps.last())
        assertEquals("12.6", HaloCalcEngine.display(HaloCalcEngine.calculate("15% of 84").result))
        assertEquals("21", HaloCalcEngine.display(HaloCalcEngine.calculate("Раздели 63 на 3").result))
    }

    @Test
    fun plotLeavesUndefinedValuesAndCurrencyRequiresAReviewedRate() {
        val points = HaloCalcEngine.graph("1/x", -1.0, 1.0, 3)
        assertEquals(-1.0, requireNotNull(points.first().y), 0.0)
        assertNull(points[1].y)
        assertEquals(1.0, requireNotNull(points.last().y), 0.0)
        assertEquals("32", HaloCalcEngine.display(HaloCalcEngine.convert("0", CalcUnit.C, CalcUnit.F)))
        assertThrows(IllegalArgumentException::class.java) { HaloCalcEngine.convert("20", CalcUnit.EUR, CalcUnit.GBP) }
        assertEquals("16", HaloCalcEngine.display(HaloCalcEngine.convert("20", CalcUnit.EUR, CalcUnit.GBP, "0,8")))
    }

    @Test
    fun roomAreaIsOnlyReportedForSimpleClosedOutlines() {
        fun measure(vararg walls: Double) = HaloMeasurement.roomMeasurements(HaloMeasurement.roomPoints(
            walls.map { RoomWall(kotlin.math.abs(it), it < 0) }))
        val rectangle = measure(3.0, 4.0, 3.0, 4.0)
        assertEquals(12.0, requireNotNull(rectangle.area), 1e-8)
        assertEquals(14.0, rectangle.wallLength, 1e-8)
        val open = measure(3.0, 4.0)
        assertEquals(5.0, open.gap, 1e-8)
        assertNull(open.area)
        assertNull(measure(2.0, 2.0, 2.0, 2.0, 2.0, 2.0, 2.0, 2.0).area)
        assertEquals(8.0, requireNotNull(measure(3.0, 2.0, -1.0, 1.0, 2.0, 3.0).area), 1e-8)
    }

    @Test
    fun convertersShareExactAreaVolumeAndSpeedDefinitions() {
        assertEquals("10000", HaloCalcEngine.display(HaloCalcEngine.convert("1", CalcUnit.M2, CalcUnit.CM2)))
        assertEquals("3.785411784", HaloCalcEngine.display(HaloCalcEngine.convert("1", CalcUnit.US_GAL, CalcUnit.L)))
        assertEquals("10", HaloCalcEngine.display(HaloCalcEngine.convert("36", CalcUnit.KM_H, CalcUnit.M_S)))
        assertThrows(IllegalArgumentException::class.java) { HaloCalcEngine.convert("2", CalcUnit.M2, CalcUnit.M3) }
    }

    @Test
    fun photoMeasurementAccountsForAspectRatioAndRejectsTinyReferences() {
        val marks = listOf(MeasurementPoint(0.0, 0.0), MeasurementPoint(.25, 0.0),
            MeasurementPoint(.2, 0.0), MeasurementPoint(.2, 1.0))
        assertEquals(20.0, HaloMeasurement.imageEstimate(200, 100, marks, 10.0), 0.0)
        assertThrows(IllegalArgumentException::class.java) { HaloMeasurement.imageEstimate(10.0, 3.0, 100.0) }
    }

    @Test
    fun roomOutlineClosesWhenTheMeasuredRectangleCloses() {
        val outline = HaloMeasurement.roomPoints(listOf(4.0, 3.0, 4.0, 3.0).map { RoomWall(it, false) })
        assertEquals(MeasurementPoint(4.0, 3.0), outline[2])
        assertEquals(outline.first(), outline.last())
    }

    @Test
    fun coordinatesAcceptDecimalCommasAndDistanceCrossesTheDateLine() {
        assertEquals(HaloMapCoordinate(56.95, 24.1), HaloMapsStore.coordinate("56,95; 24,10"))
        assertThrows(IllegalArgumentException::class.java) { HaloMapsStore.coordinate("91, 24") }
        val distance = HaloMapsStore.straightLineKm(HaloMapCoordinate(0.0, 179.9), HaloMapCoordinate(0.0, -179.9))
        assertEquals(22.239, distance, .001)
    }

    @Test
    fun arrivalMatchesExactPlaceEvidenceAndRejectsAmbiguousNames() {
        val place = HaloSavedPlace("saved-place", "1", "Café Rīts", HaloMapCoordinate(56.95, 24.1))
        assertTrue(HaloMapsStore.matchesPlace(place, "", listOf("saved-place"), false))
        assertTrue(HaloMapsStore.matchesPlace(place, "  CAFÉ   RĪTS ", emptyList(), true))
        assertTrue(HaloMapsStore.matchesPlace(place, "56.95, 24.1", emptyList(), false))
        assertTrue(!HaloMapsStore.matchesPlace(place, "Café Rīts", emptyList(), false))
        assertTrue(!HaloMapsStore.matchesPlace(place, "Near Café Rīts", emptyList(), true))
        assertTrue(!HaloMapsStore.matchesPlace(place, "56.96, 24.1", emptyList(), true))
    }

    @Test
    fun localToolsPublishTextAndVoiceContractsAndRequireConfirmationForSavingPlace() {
        val definitions = HaloLocalInstrumentTools().definitions()
        val descriptors = definitions.map { requireNotNull(HaloLocalInstrumentTools.descriptor(it)) }
        val feature = ToolFeatureOperability("halo-11-instruments", definitions.map { it.name }.toSet())
        assertTrue(feature.toolIds.containsAll(setOf("halo_page_plan_sections", "halo_page_list", "halo_page_save", "halo_page_remove")))
        for (name in listOf("halo_page_save", "halo_page_remove")) {
            val change = descriptors.single { it.name == name }
            assertEquals(ConfirmationPolicy.ALWAYS, change.security.confirmation)
            assertEquals(ReplaySafety.NEVER_REPLAY, change.security.replaySafety)
            assertEquals(setOf("revision"), change.operability?.sourceVersionArguments)
        }
        assertEquals(emptyList<Any>(), ToolOperabilityReview.inspect(listOf(feature), descriptors))
        val preview = descriptors.single { it.name == "halo_page_widget_preview" }
        assertEquals(com.halo.runtime.cognition.tools.ToolOperation.EXPORT, preview.operability?.operation)
        assertEquals(setOf("revision"), preview.operability?.sourceVersionArguments)
        val review = descriptors.single { it.name == "halo_page_open_widget_review" }
        assertEquals(com.halo.runtime.cognition.tools.ToolOperation.PRESENT, review.operability?.operation)
        assertEquals(ReplaySafety.NEVER_REPLAY, review.security.replaySafety)
        assertEquals(setOf("revision"), review.operability?.sourceVersionArguments)
        val routinePreview = descriptors.single { it.name == "halo_page_routine_preview" }
        assertEquals(com.halo.runtime.cognition.tools.ToolOperation.EXPORT, routinePreview.operability?.operation)
        assertEquals(setOf("revision"), routinePreview.operability?.sourceVersionArguments)
        for (name in listOf("halo_page_open_saved", "halo_page_open_routine_review")) {
            val entry = descriptors.single { it.name == name }
            assertEquals(com.halo.runtime.cognition.tools.ToolOperation.PRESENT, entry.operability?.operation)
            assertEquals(setOf("revision"), entry.operability?.sourceVersionArguments)
            assertEquals(ReplaySafety.NEVER_REPLAY, entry.security.replaySafety)
        }
        val keep = descriptors.single { it.name == "halo_maps_keep_place" }
        assertEquals(ConfirmationPolicy.ALWAYS, keep.security.confirmation)
        assertEquals(ReplaySafety.NEVER_REPLAY, keep.security.replaySafety)
    }
}
