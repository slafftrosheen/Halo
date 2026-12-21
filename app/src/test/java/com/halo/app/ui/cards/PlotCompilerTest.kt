package com.halo.app.ui.cards

import com.halo.app.ui.glass.components.splitHaloMarkdown
import org.junit.Assert.*
import org.junit.Test

class PlotCompilerTest {
    private fun compile(expr: String) = PlotProgram.compile("function plot(x, a, b) { return $expr; }")
    private fun eval(expr: String) = compile(expr).sample(3.0, 2.0, 4.0)

    @Test fun precedenceOptionalInputsAndCalls() {
        assertEquals(2.0, PlotProgram.compile(SAMPLE_PLOT).sample(Math.PI / 2, 2.0, 0.0)!!, 1e-10)
        assertEquals(0, PlotProgram.compile("function plot(x){return x}").parameters)
        assertEquals(2, compile("b").parameters)
        assertEquals(14.0, eval("a + x * b")!!, 0.0)
        assertEquals(20.0, eval("(a + x) * b")!!, 0.0)
        assertEquals(1.0, eval("8 / 4 / 2")!!, 0.0)
        assertEquals(-8.0, eval("-Math.pow(a, x)")!!, 0.0)
        assertEquals(2.0, eval("Math.max(Math.sqrt(b), Math.abs(Math.cos(Math.PI)))")!!, 0.0)
        assertEquals(3.0, eval("Math.min(1e2, Math.log(Math.exp(x)))")!!, 1e-10)
    }

    @Test fun missingSamplesRemainGaps() {
        assertNull(eval("x / 0"))
        assertNull(eval("Math.sqrt(-1)"))
        assertNull(eval("Math.exp(1000)"))
        assertNull(eval("Math.pow(10, 300)"))
        assertEquals(0.0, eval("a - a")!!, 0.0)
    }

    @Test fun rejectsSideEffectsUnknownFunctionsUnboundedProgramsAndAmbiguousTokens() {
        listOf("fetch(x)", "Math.random()", "x; alert(1)", "Math.sin.constructor(x)", "x = 2", "x++",
            "--x", "x // test", "x^2", "x ** 2", "1.2.3", "1e9999", "Math.pow(4)", "Math.sin(1,2)",
            "1+".repeat(70) + "0", "(".repeat(32) + "1" + ")".repeat(32), "x ".repeat(600)).forEach {
            assertThrows(PlotError::class.java) { compile(it) }
        }
        listOf("function plot(x){return b;}", "function plot(x){return\nx;}", SAMPLE_PLOT + " plot(1)",
            "function plot(x, a){while(true){} }", "").forEach {
            assertThrows(PlotError::class.java) { PlotProgram.compile(it) }
        }
    }

    @Test fun onlyClosedAndBoundedPlotFencesAreEligible() {
        val open = "```halo-plot\n$SAMPLE_PLOT\n"
        assertFalse(splitHaloMarkdown(open).single().isPlot())
        assertFalse(splitHaloMarkdown(open + "~~~").single().isPlot())
        assertTrue(splitHaloMarkdown(open + "```").single().isPlot())
        assertTrue(splitHaloMarkdown("~~~js\r\n$SAMPLE_PLOT\r\n~~~").single().isPlot())
        assertFalse(splitHaloMarkdown("```js\nalert(1)\n```").single().isPlot())
        assertFalse(splitHaloMarkdown(open + "x".repeat(1025) + "\n```").single().isPlot())
    }
}
