package com.halo.app.data.toolkit

import com.halo.app.di.tools.host.HaloLocalInstrumentTools
import com.halo.cognition.language.HaloRequest
import com.halo.cognition.language.HaloToolLanguage
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HaloInstrumentLanguageOwnerTest {
    private val tools = HaloLocalInstrumentTools()

    private suspend fun runTool(text: String): JSONObject {
        val read = requireNotNull(HaloToolLanguage.localRead(text)) { text }
        val call = when (read.kind) {
            HaloRequest.CALCULATE -> ToolCall("calc", "halo_calc_evaluate", mapOf("expression" to read.topic))
            HaloRequest.CONVERT -> {
                val (source, target) = requireNotNull(read.units)
                ToolCall("convert", "halo_calc_convert", mapOf("expression" to read.topic, "from" to source, "to" to target))
            }
            HaloRequest.OUTLINE -> ToolCall("room", "halo_measure_outline", mapOf(
                "walls" to read.wallMetres.map { mapOf("metres" to it, "turn" to "RIGHT") }))
            else -> error(text)
        }
        return JSONObject((tools.execute(call) as ToolExecutionResult.Success).output)
    }

    @Test fun calculatorReceiptsUseExactTotalsDiscountsAndPercentages() = runBlocking {
        for ((request, value) in listOf(
            "Sum 0.10, 0.20 and 0.30" to "0.6",
            "What is 20 percent off 75?" to "60",
            "Calculate the total of 75 with a 20 percent tip" to "90",
            "Split 82,50 between 3 people" to "27.5",
            "Subtract 4.5 from 7" to "2.5",
            "Aprēķini 12,5% no 40" to "5",
        )) assertEquals(request, value, HaloCalcEngine.display(runTool(request).getString("value").toBigDecimal()))
    }

    @Test fun measurementsAndConversionsUseTheSameRegisteredUnitsAsTheEditor() = runBlocking {
        suspend fun check(text: String, value: String, unit: CalcUnit) {
            val result = runTool(text)
            assertEquals(text, unit.symbol, result.getString("unit"))
            assertEquals(text, value, HaloCalcEngine.display(result.getString("value").toBigDecimal()))
            assertFalse(result.getBoolean("manualRate"))
        }
        check("How many minutes in 1.5 hours?", "90", CalcUnit.MIN)
        check("Convert 2.5 sq. m to cm²", "25000", CalcUnit.CM2)
        check("How many liters are in 1 US liquid gallon?", "3.785411784", CalcUnit.L)
        check("Convert 0.75 cubic metres to litres", "750", CalcUnit.L)
        check("Convert 36 km/h to m/s", "10", CalcUnit.M_S)
        check("Convert −40 degrees Celsius to Fahrenheit", "-40", CalcUnit.F)
        val room = runTool("Find the area and perimeter of a 4.5 by 3 metre room")
        assertEquals(0.0, room.getDouble("gapMetres"), 1e-8)
        assertEquals(13.5, room.getDouble("areaSquareMetres"), 1e-8)
        assertEquals(15.0, room.getDouble("wallLengthMetres"), 1e-8)
    }
}
