package com.halo.app.ui.screens.home

import com.halo.app.data.workspace.*
import com.halo.runtime.cognition.native.ChartPointMove
import org.junit.Assert.*
import org.junit.Test

class VoiceChartInteractionTest {
    private val controls = VoiceAction.STOP
    private fun actions(review: Boolean = false, fault: Boolean = false, processing: Boolean = false,
        speaking: Boolean = false, muted: Boolean = false, paused: Boolean = false, buffered: Boolean = true,
        retry: Boolean = false) = voiceControls(fault, review, retry, processing, speaking, muted, false, paused,
            !paused, false, true, buffered)

    @Test fun panelRespectsCaptureAndPlaybackOwnership() {
        assertEquals(listOf(VoiceAction.FINISH, VoiceAction.MUTE, VoiceAction.REPEAT, controls), actions())
        assertFalse(VoiceAction.FINISH in actions(buffered = false))
        assertEquals(listOf(VoiceAction.LISTEN, VoiceAction.REPEAT, controls), actions(paused = true))
        assertEquals(listOf(VoiceAction.RESUME, VoiceAction.INTERRUPT, controls), actions(muted = true, paused = true))
        assertEquals(listOf(VoiceAction.INTERRUPT, VoiceAction.PAUSE, VoiceAction.MUTE, controls), actions(speaking = true))
        assertEquals(listOf(controls), actions(processing = true))
        assertEquals(listOf(VoiceAction.REVIEW, controls), actions(review = true, speaking = true))
        assertEquals(listOf(VoiceAction.OUTPUT, controls), actions(fault = true, review = true, speaking = true))
        assertEquals(listOf(VoiceAction.TRANSCRIPT, controls), actions(retry = true))
    }

    @Test fun voiceAndGesturesNavigateOnlyNumericRowsWithoutInventingPointsOrWrapping() {
        val chart = SheetChartData(SheetChartSelection("sheet", 2, 1, listOf(1,2,4,6,9)), listOf(
            SheetNumber(1, "0.1".toBigDecimal()), SheetNumber(4, "0.10".toBigDecimal()),
            SheetNumber(6, "-6".toBigDecimal()), SheetNumber(9, "0".toBigDecimal())))
        assertEquals(1, chart.moveFocus(ChartPointMove.HIGHEST, 6))
        assertEquals(6, chart.moveFocus(ChartPointMove.LOWEST, null))
        assertEquals(4, chart.moveFocus(ChartPointMove.NEXT, null))
        assertEquals(4, chart.moveFocus(ChartPointMove.PREVIOUS, 6))
        assertEquals(9, chart.moveFocus(ChartPointMove.LAST, 1))
        assertEquals(1, chart.moveFocus(ChartPointMove.FIRST, 4))
        assertEquals(6, chart.moveFocus(ChartPointMove.CURRENT, 6))
        assertNull(chart.moveFocus(ChartPointMove.CURRENT, 2))
        assertNull(chart.moveFocus(ChartPointMove.PREVIOUS, 1))
        assertNull(chart.moveFocus(ChartPointMove.NEXT, 9))
        assertNull(chart.copy(points = emptyList()).moveFocus(ChartPointMove.FIRST, null))
    }
}
