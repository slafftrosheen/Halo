package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class HaloInstrumentLanguageTest {
    private fun expect(text: String, expected: HaloLocalRead) {
        assertEquals(text, expected, HaloToolLanguage.localRead(text))
        assertEquals(text, expected.kind, HaloRequests.match(text))
        assertEquals(text, expected.kind.reason, ConversationSemantics.actionReason(text))
    }

    @Test fun resolvesQuantityFirstAndUnitFirstWithoutReversingTheConversion() {
        fun check(text: String, input: String, from: String, to: String) =
            expect(text, HaloLocalRead(HaloRequest.CONVERT, topic = input, units = from to to))
        check("How many minutes are in 1.5 hours?", "1.5", "H", "MIN")
        check("How many seconds are there in 90 mins?", "90", "MIN", "S")
        check("Could you convert 2.75 sq. metres into sq ft?", "2.75", "M2", "FT2")
        check("What’s 12 m2 in cm²?", "12", "M2", "CM2")
        check("Convert 15 sq ft to square metres", "15", "FT2", "M2")
        check("How many litres in 0.125 m^3?", "0.125", "M3", "L")
        check("Convert 2 US gallons to liters", "2", "US_GAL", "L")
        check("Convert 2,5 L into mL", "2.5", "L", "ML")
        check("36 km/hr in meters per second", "36", "KM_H", "M_S")
        check("What is −40 degrees Celsius in °F?", "-40", "C", "F")
        check("How many kilojoules in 2 kilowatt-hours?", "2", "KWH", "KJ")
        check("Сколько минут в 2 часах?", "2", "H", "MIN")
        check("Cik minūšu ir 2 stundās?", "2", "H", "MIN")
        check("Ile sekund jest w 2 godzinach?", "2", "H", "S")
        check("Przelicz 1,5 km na m", "1.5", "KM", "M")
    }

    @Test fun sendsTheExplicitCalculationToTheOwnerWithoutEvaluatingIt() {
        for ((request, expression) in listOf(
            "What is the total of 4.25, 7.50, and 12?" to "4.25 + 7.50 + 12",
            "Add up 12,50 and 7,25" to "12.50 + 7.25",
            "Subtract 15 from 80" to "80 - 15",
            "Multiply 2.5 by 8" to "2.5 * 8",
            "What is 48 divided by 3?" to "48 / 3",
            "Split 64 among 4 people" to "64 / 4",
            "What is 12.5 percent off 80?" to "80 * (1 - 12.5%)",
            "What is 80 after a 15% discount?" to "80 * (1 - 15%)",
            "Reduce 48 by 25 percent" to "48 * (1 - 25%)",
            "Add 7% to 50" to "50 * (1 + 7%)",
            "Calculate the total for 80 with a 10% tip" to "80 * (1 + 10%)",
            "Сколько будет 20 процентов от 80?" to "20% of 80",
            "Aprēķini 15% no 90" to "15% of 90",
            "Oblicz 7,5% z 120" to "7.5% of 120",
        )) expect(request, HaloLocalRead(HaloRequest.CALCULATE, topic = expression))
    }

    @Test fun rectangularRoomKeepsBothMeasuredSidesAndClosesTheOutline() {
        val result = HaloLocalRead(HaloRequest.OUTLINE, wallMetres = listOf(4.5, 3.0, 4.5, 3.0))
        for (request in listOf(
            "What's the perimeter of a 4.5 m × 3 m room?",
            "Find the floor area of my room measuring 4.5 by 3 metres",
            "Calculate the area and perimeter of a rectangular room 4.5m x 3m",
            "Measure a room that is 4.5 metres long and 3 metres wide",
            "Посчитай площадь комнаты 4,5 на 3 м",
            "Aprēķini telpas platību 4,5 x 3 m",
            "Oblicz obwód pokoju 4,5 na 3 m",
        )) expect(request, result)
    }

    @Test fun uncertainUnitsMissingOperandsAndExtraActionsStayOutsideTheLocalPath() {
        for (request in listOf(
            "Convert 4 gallons to litres", "Convert 2 UK gallons to L", "2 hectares to metres",
            "Convert 1,000 metres to km", "Convert 2 liters to kg", "Convert 15 pounds to euros",
            "How many minutes in 1h 20m?", "How many days in a month?", "How many cm in metres?",
            "Convert 2 km to m then send it", "Answer from your model, how many minutes in 2 hours?",
            "Total 12, 4 or 5", "Add 2,000 and 3,000", "Sum 1,2,3", "Split 20 between 0 people",
            "What is 10 divided by 0.0?", "Add 15% from 50", "Take 20% off the last one",
            "What is 120% off 60?", "Don't reduce 30 by 10%", "What is 20% off 80 and save it",
            "Measure a room 3 by 5", "Area of a 4 ft by 3 m room", "Measure a room 101 by 3 metres",
            "Perimeter of a 0.009 x 4 m room", "Measure a room 5 by 4 m with an alcove",
            "How do I measure a room 3 by 4 metres?", "Find the area of a circular room 4 by 3 m",
        )) assertNull(request, HaloToolLanguage.localRead(request))
    }
}
