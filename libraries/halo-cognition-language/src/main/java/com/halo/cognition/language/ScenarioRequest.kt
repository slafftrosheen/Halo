package com.halo.cognition.language

/** An explicit numeric request only. No account, calendar, receipt or previous-turn lookup. */
enum class ScenarioKind(val tool: String,val fence: String,val fields: List<String>) {
    SPLIT("halo_split_bill","halo-split",listOf("amount","currency","people","tipPercent")),
    LOAN("halo_loan_estimate","halo-loan",listOf("principal","currency","annualPercent","months","extra")),
    DATES("halo_date_span","halo-dates",listOf("start","end","includeEnd")),
    MILESTONE("halo_milestone","halo-milestone",listOf("eventDate","asOf")),
    DICE("halo_dice_odds","halo-dice",listOf("dice","sides","target")),
    ELEMENT("halo_element","halo-element",listOf("element")),
    DISPLAY("halo_screen_color","halo-screen",listOf("hex")),
    PACE("halo_reading_time","halo-pace",listOf("words","wpm"));

    fun arguments(values: List<String>): Map<String,String> {
        require(values.size == fields.size && values.all { it.length in 1..18 && literal.matches(it) })
        return fields.zip(values).toMap()
    }

    companion object {
        private val literal = Regex("[0-9A-Za-z.,-]+")
        fun forTool(name: String) = entries.firstOrNull { it.tool == name }
        fun forFence(name: String) = entries.firstOrNull { it.fence == name.lowercase() }
    }
}

data class ScenarioRequest(val kind: ScenarioKind,val arguments: Map<String,String>) {
    companion object {
        private const val MONEY = """([0-9]{1,10}(?:[.,][0-9]{1,4})?)"""
        private const val CODE = """([a-z]{3}|euros?|dollars?|pounds?|евро|долларов|eiro|złotych)"""
        private const val PERCENT = """([0-9]{1,3}(?:[.,][0-9]{1,4})?) *(?:%|percent|процентов|procenti|procent)"""
        private val split = Regex("""(?:split|divide|раздели|sadali|podziel) (?:a bill of |the bill of |the bill |счёт )?$MONEY $CODE (?:among|between|for|by|на|starp|uz|na) ([0-9]{1,2})(?: people| friends| человек| cilvēkiem| osoby| osób)?(?: (?:with|plus|с|ar|z) (?:a )?$PERCENT(?: tip| чаевых| dzeramnaudu| napiwku)?)?""")
        private val loan = Regex("""(?:(?:calculate|estimate|compare) (?:a |the )?)?(?:loan|mortgage|кредит|aizdevums|kredyt) (?:of )?$MONEY $CODE (?:at|под|ar|na) $PERCENT (?:for|over|на|uz|na) ([0-9]{1,3}) (months?|years?|месяцев|лет|mēneši|gadi|miesięcy|lat)(?: (?:with|plus) $MONEY extra(?: per month)?)?""")
        private const val DATE = """([0-9]{4}-[0-9]{2}-[0-9]{2})"""
        private val dates = Regex("""(?:(?:how many |count )?(?:weekdays|days|working days) (?:between|from)|сколько дней (?:между|с)|dienas no|ile dni od) $DATE (?:and|to|и|до|līdz|do) $DATE( including the end| inclusive| включительно| ieskaitot| włącznie)?""")
        private val milestone = Regex("""(?:milestone|anniversary|countdown|годовщина|юбилей|gadadiena|rocznica) (?:on |from )?$DATE (?:as of|on|to|на|uz|na) $DATE""")
        private val dice = Regex("""(?:dice odds|probability|odds|вероятность|varbūtība|szanse) (?:of |for )?([0-9]{1,3}) (?:with|on|using|на|ar|na) ([1-8]) *(?:d|dice with |кубика по |kauliņi ar |kości po ) *([0-9]{1,2})(?: sides)?""")
        private val element = Regex("""(?:periodic table|chemical element|element|элемент|elements|pierwiastek) (?:number |#)?([a-z]{1,16}|[0-9]{1,3})""")
        private val display = Regex("""(?:screen colou?r|screen check|цвет экрана|ekrāna krāsa|kolor ekranu) #?([a-f0-9]{6}|white|black|red|green|blue|warm|cool)""")
        private val pace = Regex("""(?:(?:time|read|reading time for|прочитай|lasīt|czytaj) )?([0-9]{1,6}) (?:words|слов|vārdi|słów) (?:at|по|ar|przy) ([0-9]{2,3}) (?:words per minute|wpm|слов в минуту|vārdi minūtē|słów na minutę)""")
        private val spaces = Regex("""\s+""")
        private fun currency(name: String) = when (name) {
            "euro","euros","евро","eiro" -> "EUR"
            "pound","pounds" -> "GBP"
            "dollar","dollars","долларов" -> "USD"
            "złotych" -> "PLN"
            else -> name.uppercase()
        }
        fun parse(text: String): ScenarioRequest? {
            if (text.length !in 8..220) return null
            val line = text.trim().trimEnd('.','?','!').lowercase().replace(spaces," ")
                .removePrefix("please ").removePrefix("halo ")
            fun make(kind: ScenarioKind,vararg values: String) = ScenarioRequest(kind,kind.arguments(values.toList()))
            display.matchEntire(line)?.groupValues?.let {
                val hex = when (it[1]) {
                    "white" -> "FFFFFF"; "black" -> "000000"; "red" -> "FF0000"
                    "green" -> "00FF00"; "blue" -> "0000FF"; "warm" -> "FFE2B8"; "cool" -> "D5EEFF"
                    else -> it[1].uppercase()
                }
                return make(ScenarioKind.DISPLAY,hex)
            }
            dice.matchEntire(line)?.groupValues?.let { return make(ScenarioKind.DICE,it[2],it[3],it[1]) }
            element.matchEntire(line)?.groupValues?.let { return make(ScenarioKind.ELEMENT,it[1]) }
            milestone.matchEntire(line)?.groupValues?.let { return make(ScenarioKind.MILESTONE,it[1],it[2]) }
            pace.matchEntire(line)?.groupValues?.let { return make(ScenarioKind.PACE,it[1],it[2]) }
            split.matchEntire(line)?.groupValues?.let { g ->
                return make(ScenarioKind.SPLIT,g[1],currency(g[2]),g[3],g[4].ifEmpty { "0" })
            }
            loan.matchEntire(line)?.groupValues?.let { g ->
                val months = g[4].toInt() * if (g[5] in setOf("year","years","лет","gadi","lat")) 12 else 1
                return make(ScenarioKind.LOAN,g[1],currency(g[2]),g[3],months.toString(),g[6].ifEmpty { "0" })
            }
            dates.matchEntire(line)?.groupValues?.let { g ->
                return make(ScenarioKind.DATES,g[1],g[2],g[3].isNotEmpty().toString())
            }
            return null
        }
    }
}
