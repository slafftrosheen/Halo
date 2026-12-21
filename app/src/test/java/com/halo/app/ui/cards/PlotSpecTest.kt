package com.halo.app.ui.cards

import org.junit.Assert.*
import org.junit.Test

class PlotSpecTest {
    private val source = """
        // x 0 24 Months
        // a 0 500 100 Monthly deposit
        // b 0 1000 0 Starting balance
        // y Total
        function plot(x, a, b) { return a * x + b; }
    """.trimIndent()

    @Test fun labeledScenarioCompilesIndependentlyOfLocaleAndLineEndings() {
        val program = PlotProgram.compile(source.replace("\n", "\r\n"))
        val spec = program.spec
        assertEquals(12.0, spec.x.initial, 0.0)
        assertEquals("Monthly deposit", spec.a.label)
        assertEquals("Starting balance", spec.b.label)
        assertEquals("Total", spec.output)
        assertEquals(1200.0, program.sample(spec.x.initial, spec.a.initial, spec.b.initial)!!, 0.0)
        assertEquals(6500.0, program.sample(spec.x.high, spec.a.fromSlider(.5f), spec.b.fromSlider(.5f))!!, 0.0)
        assertEquals(0.0, spec.x.at(-0.2), 0.0)
        assertEquals(1f, spec.b.fraction(2000.0), 0f)
        assertEquals("Mēneši", PlotProgram.compile(source.replace("Months", "Mēneši")).spec.x.label)
    }

    @Test fun narrowZoomRetainsDistinctLabelsNearUpperLimit() {
        val x = PlotRange("x", 999999.998, 999999.999, 999999.9985)
        val labels = (0..160).map { plotNumber(x.initial + (x.at(it / 160.0) - x.initial) * 0.125) }
        assertEquals(161, labels.distinct().size)
        assertEquals(plotNumber(0.0), plotNumber(-0.0))
        assertNotEquals(plotNumber(100000.0), plotNumber(100001.0))
    }

    @Test fun badHeadersAndUnusedControlsFailClosed() {
        listOf("// x 10 5 reversed", "// x 1 1 constant", "// x 0 1", "// a 0 2 3 outside",
            "// x 0 1e1000 invalid", "// a 0 1 0 " + "x".repeat(37), "// b -5 5 1 b",
            "// z 3 unknown", "// y one\n// y two", "// y a\u202Eb").forEach { header ->
            assertThrows(PlotError::class.java) { PlotProgram.compile(header + "\n" + SAMPLE_PLOT) }
        }
    }
}
