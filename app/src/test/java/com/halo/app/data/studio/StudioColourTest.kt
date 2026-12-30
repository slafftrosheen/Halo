package com.halo.app.data.studio

import org.junit.Assert.*
import org.junit.Test

class StudioColourTest {
    @Test fun neutralAdjustmentsAreExactAndPreserveAlpha() {
        val neutral = StudioTone()
        val table = neutral.response()
        assertArrayEquals(IntArray(256) { it }, table)
        val edited = neutral.changed(mapOf("hue" to 120, "gamma" to 80))
        assertEquals(0x5a00ff00, edited.pixel(0x5aff0000, edited.response()))
        assertEquals(0x00010203, edited.pixel(0x00010203, edited.response()))
        assertTrue(runCatching { neutral.changed(mapOf("white" to 0)) }.isFailure)
        assertTrue(runCatching { neutral.changed(mapOf("unknown" to 12)) }.isFailure)
    }

    @Test fun cubeRedAxisRunsFirstAndMalformedDataDoesNotBecomeAFilter() {
        val cube = buildString {
            append("LUT_3D_SIZE 2\n")
            for (b in 0..1) for (g in 0..1) for (r in 0..1) append("$r $g $b\n")
        }
        val table = StudioColourCube.parse(cube)
        for (color in listOf(0x43000000, 0x7f102300, 0x68ff0022, 0x70ff88ff, 0x42ffffff))
            assertEquals(color, table.map(color))
        for (invalid in listOf(cube.substringBeforeLast("1 1 1"), cube + "1 0 0", "DOMAIN_MAX 1 1 0\n$cube",
                cube.replace("0 1 0", "0 NaN 0"), "LUT_3D_SIZE 64\n")) {
            assertTrue(runCatching { StudioColourCube.parse(invalid) }.isFailure)
        }
    }
}
