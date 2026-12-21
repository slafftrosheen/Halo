package com.halo.app.di

import com.halo.app.context.*
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.data.workspace.*
import com.halo.app.ui.everyday.plannerReminderCandidate
import com.halo.app.ui.planner.v13.NaturalAdd
import com.halo.app.ui.toolkit.scanRows
import com.halo.cognition.language.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class AstraFlowTest {
    @Test fun sameClockAcrossPlannerAndChat() {
        val now = LocalDateTime.of(2026, 12, 21, 14, 0)
        val command = "Напомни позвонить маме завтра в 10"
        val expected = LocalDateTime.of(2026, 12, 22, 10, 0)
        val planner = plannerReminderCandidate(command, now.toLocalDate(), now)
        assertEquals(expected, planner.start)
        assertEquals("позвонить маме", planner.title)
        val natural = NaturalAdd.parse(command, now.toLocalDate())
        assertEquals(expected.toLocalDate(), natural.date)
        assertEquals(expected.toLocalTime(), natural.time)
        for (request in listOf(command, "Atgādini piezvanīt rīt plkst. 10", "Przypomnij mi zadzwonić jutro o 10")) {
            val parsed = requireNotNull(ReminderCommand.parse(request))
            assertEquals("tomorrow at 10:00", ReminderTemporalValidation.canonical(requireNotNull(parsed.temporalExpression), now.toLocalTime()))
        }
        assertNull(ReminderCommand.parse(command + ":71")?.temporalExpression)
        assertNull(NaturalAdd.parse(command + ":71", now.toLocalDate()).time)
    }

    @Test fun exactDecimalStepsAndZero() {
        val original = HaloCalcEngine.calculate("12 × 8").result
        fun next(input: String, step: CalculationStep, operand: String) =
            requireNotNull(HaloCalcEngine.continueFrom(input, step, operand)).result.stripTrailingZeros().toPlainString()
        assertEquals("96", original.toPlainString())
        val plus = next("96", CalculationStep.INCREASE, "15")
        assertEquals("110.4", plus)
        assertEquals("27.6", next(plus, CalculationStep.DIVIDE, "4"))
        assertEquals("0.100000000000001", next("0.000000000000001", CalculationStep.ADD, "0,1"))
        assertNull(HaloCalcEngine.continueFrom("96", CalculationStep.DIVIDE, "0,0"))
        assertEquals(CalculationStep.INCREASE, HaloToolLanguage.continuation("+15%")?.calculation)
        assertEquals(CalculationStep.DIVIDE, HaloToolLanguage.continuation("÷4")?.calculation)
    }

    @Test fun audioSampleDoesNotSurviveReconnectOrTimeout() {
        val cache = GlassesBatterySamples()
        val transport = Any()
        val token = cache.read(transport, 10, 80, 20)
        assertNotNull(token)
        assertEquals(token, cache.read(transport, 10, 80, 50))
        assertNotEquals(token, cache.read(Any(), 10, 80, 50))
        assertNull(cache.read(null, 10, 80, 50))
        assertNull(cache.read(transport, 10, 80, 300011))
        assertNull(cache.read(transport, 10, 101, 50))
    }

    @Test fun controlsAndProtectedCapture() {
        assertEquals(NativeHaloScreenIntent("calc"), NativeCommandParser.parse("Открой калькулятор"))
        assertEquals(TimerIntent(120), NativeCommandParser.parse("Поставь таймер на две минуты"))
        assertEquals(NativeRepeatReplyIntent, NativeCommandParser.parse("Повтори"))
        assertEquals(NativeStopSpeechIntent, NativeCommandParser.parse("Стоп"))
        assertEquals(GlassesBatteryIntent, NativeCommandParser.parse("Сколько заряда у очков?"))
        assertEquals(NativeDestinationIntent(NativeDestination.PHOTO_CAPTURE), NativeCommandParser.parse("Сделай снимок"))
    }

    @Test fun visibleNumbersMatchChartAndRangeGuards() {
        val csv = WorkspaceCsv.parse("Day,Value\nMon,12\nTue,=B2*2\nWed,18\nThu,=B5")
        val rows = setOf(1,2,3)
        val literal = csv.calculate(1, true, SheetCalculation.TOTAL, selected = rows)
        assertEquals("30", literal.value?.toPlainString())
        assertEquals(mapOf("B3" to "FORMULA"), literal.skipped)
        val shown = csv.calculate(1, true, SheetCalculation.TOTAL, displayed = true)
        assertEquals("54", shown.value?.toPlainString())
        assertEquals("#ERROR", shown.skipped["B5"])
        val range = requireNotNull(sheetRange("demo", 1, "B2:B4", listOf("B2","B3","B4")))
        assertEquals(shown.numbers, sheetChartData(csv, range).points)
        assertNull(sheetRange("demo", 1, "B2:B4", listOf("B2","B4")))
        assertNull(sheetRange("demo", 1, "B2:C4", emptyList()))
        for (count in listOf(22,23,40)) assertEquals(count, sheetRange("demo", 1, "B1:B$count", emptyList())?.rows?.size)
        assertNull(sheetRange("demo", 1, "B1:B41", emptyList()))
        assertEquals(listOf("Tue", "24,5"), WorkspaceCsv.parse(scanRows("Tue 24,5")).rows.single())
    }

    @Test fun changedDocumentInvalidatesVoiceSelection() {
        val context = CurrentScreenContext()
        val lease = context.attach("sheets")
        val fields = CurrentScreenMetadata("sheets", CurrentScreenSuite.WORKSPACE, "sheets", "doc", "1", listOf("B2","B3","B4"))
        context.publish(lease, fields)
        val token = requireNotNull(context.read()).snapshot
        assertEquals(fields, context.read(token)?.metadata)
        context.publish(lease, fields.copy(sourceVersion = "2"))
        assertNull(context.read(token))
        context.detach(lease)
        assertNull(context.read())
    }
}
