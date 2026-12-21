package com.halo.cognition.language

/** A write needs literal user-supplied content. References and generated content use the reviewed model path. */
data class LiteralNote(val title: String?, val body: String) {
    companion object {
        private val request = Regex("""(?:please |could you |can you )?(?:create|save|make|take|write) (?:a |an? new )?(?:notebook |halo )?note(?: (?:called|titled|named) (.{1,120}?))?(?:\s*:\s*| (?:with (?:the )?text|saying|that says) )(.{1,1600})""", RegexOption.IGNORE_CASE)
        private val compound = Regex("""(?:\b(?:and then|then|and (?:send|post|email|read|delete|call|share|open|set|save|create))\b|;)""", RegexOption.IGNORE_CASE)
        fun parse(text: String): LiteralNote? {
            if (text.length !in 10..1850 || text.any(Char::isISOControl) || ConversationSemantics.answerFromModel(text)) return null
            val (_, title, body) = request.matchEntire(text.trim())?.groupValues ?: return null
            if (body.isBlank() || compound.containsMatchIn(text) || title.isNotEmpty() && title.isBlank()) return null
            return LiteralNote(title.trim().ifEmpty { null }, body.trim())
        }
    }
}

enum class PriorQuantity { CONVERSION, ROOM_AREA, ROOM_PERIMETER }
data class ConversionReference(val quantity: PriorQuantity, val target: String)

/** Parsers only identify exact operands. The registered instrument owns arithmetic and geometry. */
object HaloInstrumentLanguage {
    // Commas followed by three digits can indicate thousands. Never silently turn 1,000 into one.
    private const val DECIMAL = """(?:[0-9]{1,10}(?:\.[0-9]{1,6}|,[0-9]{1,2})?|\.[0-9]{1,6})"""
    private const val SIGNED = """-?$DECIMAL"""
    private const val UNIT = """[\p{L}°²³ /^.23-]{1,36}?"""
    private const val PERCENT = """(?:%|percent|per cent|процент(?:а|ов)?|procent(?:i|u|y|ów)?)"""
    private val request = Regex("""^(?:calculate|compute|evaluate|work out|what is|what['’]s|how much is|посчитай|вычисли|сколько будет|aprēķini|cik ir|oblicz|ile to) """)
    private val conversion = Regex("""(?:(?:convert|переведи|перевести|pārvērt|pārrēķini|przelicz|zamień) )?($SIGNED) ?($UNIT) (?:to|in|into|в|uz|na) ($UNIT)""")
    private val quantity = Regex("""(?:how many|how much|сколько|cik|ile) ($UNIT) (?:in|are in|are there in|is in|is there in|в|ir|jest w|w) ($SIGNED) ?($UNIT)""")

    private data class UnitName(val kind: String, val code: String)
    private val units = buildMap<String, UnitName> {
        fun unit(kind: String, code: String, names: String) {
            val value = UnitName(kind, code)
            put(code.lowercase(), value)
            names.split('|').forEach { put(it, value) }
        }
        unit("length", "MM", "millimeter|millimeters|millimetre|millimetres|мм")
        unit("length", "CM", "centimeter|centimeters|centimetre|centimetres|см|сантиметров|centimetru|centymetrów")
        unit("length", "M", "meter|meters|metre|metres|м|метр|метра|метров|metri|metru|metros|metry|metrów")
        unit("length", "KM", "kilometer|kilometers|kilometre|kilometres|км|километра|километров|kilometri|kilometru|kilometry|kilometrów")
        unit("length", "IN", "inch|inches|дюйма|дюймов")
        unit("length", "FT", "foot|feet|фута|футов|футы|pēdās|pēdām|stopy")
        unit("length", "MI", "mile|miles|мили|миль")
        unit("area", "CM2", "cm²|cm^2|sqcm|square cm|square centimeter|square centimeters|square centimetre|square centimetres|см²|см2")
        unit("area", "M2", "m²|m^2|sqm|square m|square meter|square meters|square metre|square metres|meters squared|metres squared|м²|м2|кв м|квадратных метров|kvadrātmetru|metrów kwadratowych")
        unit("area", "FT2", "ft²|ft^2|sqft|square ft|square foot|square feet|квадратные футы|квадратных футов|kvadrātpēdām|stopy kwadratowe")
        unit("area", "HA", "hectare|hectares|га|гектаров")
        unit("volume", "L", "liter|liters|litre|litres|л|литр|литра|литров|litri|litru|litry|litrów")
        unit("volume", "ML", "milliliter|milliliters|millilitre|millilitres|мл|миллилитров|mililitru|mililitrów")
        unit("volume", "M3", "m³|m^3|cubic m|cubic meter|cubic meters|cubic metre|cubic metres|meters cubed|metres cubed|м³|м3|куб м|кубометров")
        // A bare gallon may be imperial. Only the US liquid gallon has a registered factor.
        unit("volume", "US_GAL", "us gallon|us gallons|us gal|us liquid gallon|us liquid gallons|u.s. gallon|u.s. gallons")
        unit("speed", "KM_H", "km/h|km/hr|kph|kmh|km per hour|kilometers per hour|kilometres per hour|км/ч")
        unit("speed", "M_S", "m/s|m/sec|meters per second|metres per second|м/с")
        unit("speed", "MPH", "mi/h|miles per hour|mile per hour")
        unit("mass", "G", "gram|grams|г|граммов|gramu|gramów")
        unit("mass", "KG", "kilogram|kilograms|kilo|kilos|кг|килограмма|килограммов|kilogrami|kilogramy")
        unit("mass", "LB", "lbs|pound|pounds|фунтов")
        unit("time", "S", "second|seconds|sec|secs|с|сек|секунд|секунды|sekundes|sekunžu|sekundy|sekund")
        unit("time", "MIN", "minute|minutes|mins|мин|минут|минуты|минуте|minūtes|minūšu|minuty|minut")
        unit("time", "H", "hour|hours|hr|hrs|ч|час|часа|часов|часе|часах|stunda|stundas|stundās|stundu|godzina|godziny|godzin|godzinach")
        unit("temperature", "C", "°c|° c|celsius|degree celsius|degrees celsius|degree c|degrees c")
        unit("temperature", "F", "°f|° f|fahrenheit|degree fahrenheit|degrees fahrenheit|degree f|degrees f")
        unit("temperature", "K", "kelvin|kelvins")
        unit("energy", "J", "joule|joules")
        unit("energy", "KJ", "kilojoule|kilojoules")
        unit("energy", "WH", "watt hour|watt hours|watt-hour|watt-hours")
        unit("energy", "KWH", "kilowatt hour|kilowatt hours|kilowatt-hour|kilowatt-hours")
        unit("energy", "KCAL", "kilocalorie|kilocalories")
        unit("pressure", "PA", "pascal|pascals")
        unit("pressure", "KPA", "kilopascal|kilopascals")
        unit("pressure", "BAR", "bars")
        unit("pressure", "PSI", "pounds per square inch")
    }

    private val square = Regex("""^sq\.? """)
    private val cubic = Regex("""^cu\.? """)
    private fun unitName(value: String) = units[value.replaceFirst(square, "square ").replaceFirst(cubic, "cubic ")]

    private val reference = Regex(
        """(?:(?:convert|show|give me) (?:that|it|this result|the result) (?:in|to|into)|what(?:'s| is) that in|переведи это в|pārvērt to uz|przelicz to na) ($UNIT)"""
    )
    private val roomArea = Regex(
        """(?:(?:convert|show|give me) (?:the |that )?(?:room |floor )?area (?:in|to|into)|переведи площадь в|pārvērt platību uz|przelicz pole na) ($UNIT)"""
    )
    private val perimeter = Regex(
        """(?:(?:convert|show|give me) (?:the |that )?(?:room )?perimeter (?:in|to|into)|переведи периметр в|pārvērt perimetru uz|przelicz obwód na) ($UNIT)"""
    )

    internal fun continuation(s: String): HaloLocalRead? {
        fun match(pattern: Regex, quantity: PriorQuantity, kind: String? = null): HaloLocalRead? {
            val name = pattern.matchEntire(s)?.groupValues?.get(1) ?: return null
            val target = unitName(name) ?: return null
            if (kind != null && kind != target.kind) return null
            return HaloLocalRead(HaloRequest.CONVERT, conversion = ConversionReference(quantity, target.code))
        }
        return match(reference, PriorQuantity.CONVERSION) ?: match(roomArea, PriorQuantity.ROOM_AREA, "area")
            ?: match(perimeter, PriorQuantity.ROOM_PERIMETER, "length")
    }

    fun compatibleUnits(first: String, second: String): Boolean {
        val source = units[first.lowercase()]?.takeIf { it.code == first } ?: return false
        val target = units[second.lowercase()]?.takeIf { it.code == second } ?: return false
        return source.kind == target.kind
    }

    private fun convert(value: String, first: String, second: String): HaloLocalRead? {
        val from = unitName(first) ?: return null
        val to = unitName(second) ?: return null
        if (from.kind != to.kind) return null
        return HaloLocalRead(HaloRequest.CONVERT, topic = value.replace(',', '.'), units = from.code to to.code)
    }

    private const val METRES = """(?:m|metres?|meters?|м|метра|метров|metri|metrus|metry|metrów)"""
    private const val SIDES = """($DECIMAL)(?: ?$METRES)?(?: ?[x×] ?| (?:by|na|на) )($DECIMAL) ?$METRES"""
    private const val ROOM = """(?:(?:a|the|my) )?(?:rectangular )?room"""
    private const val PROPERTY = """(?:floor area|area(?: and perimeter)?|perimeter(?: and area)?)"""
    private val roomPatterns = listOf(
        Regex("""(?:(?:measure|find) )?(?:the )?(?:$PROPERTY (?:of|for) )?$ROOM (?:of |measuring |that is |with dimensions )?$SIDES"""),
        Regex("""(?:(?:measure|find) )?(?:the )?$PROPERTY (?:of|for) (?:(?:a|the|my) )?(?:rectangular )?$SIDES(?: (?:rectangular )?room)?"""),
        Regex("""(?:(?:measure|find) )?(?:the )?(?:room |room's )?$PROPERTY (?:of|for) $SIDES"""),
        Regex("""(?:measure |find )?(?:(?:a|the|my) )?$SIDES (?:rectangular )?room"""),
        Regex("""(?:(?:find|measure) )?(?:the )?(?:$PROPERTY (?:of|for) )?$ROOM (?:that is |measuring )?($DECIMAL) ?$METRES long and ($DECIMAL) ?$METRES wide"""),
        Regex("""(?:площадь комнаты|периметр комнаты|telpas platību|telpas perimetru|pole pokoju|obwód pokoju) $SIDES"""),
    )

    private val portion = Regex("""($DECIMAL) ?$PERCENT (?:of|от|no|z) ($SIGNED)""")
    private val off = Regex("""(?:the price after )?($DECIMAL) ?$PERCENT off ($DECIMAL)""")
    private val discount = Regex("""(?:the price of )?($DECIMAL) (?:with|after) (?:a )?($DECIMAL) ?$PERCENT (?:discount|off)""")
    private val change = Regex("""(increase|reduce|decrease) ($DECIMAL) by ($DECIMAL) ?$PERCENT""")
    private val adjust = Regex("""(add|subtract) ($DECIMAL) ?$PERCENT (to|from) ($DECIMAL)""")
    private val totalWith = Regex("""(?:the )?(?:total (?:of|for) )?($DECIMAL) with (?:a )?($DECIMAL) ?$PERCENT (?:tip|tax|surcharge)""")
    private val split = Regex("""(?:split|divide) ($DECIMAL) (?:among|between) ([1-9][0-9]{0,5})(?: (?:people|persons|ways))?""")
    private val binary = Regex("""($SIGNED) (plus|minus|times|multiplied by|divided by) ($SIGNED)""")
    private val operation = Regex("""(multiply|divide|add|subtract) ($SIGNED) (by|to|from) ($SIGNED)""")
    private val total = Regex("""(?:the )?(?:sum(?: of)?|total(?: of)?|add(?: up)?|сложи|saskaiti|zsumuj) (.+)""")
    private val separator = Regex("""(?:, (?:and )?| (?:and|plus|и|un|i) | ?\+ ?)""")
    private val operand = Regex(SIGNED)

    private fun evaluate(expression: String) = HaloLocalRead(HaloRequest.CALCULATE, topic = expression.replace(',', '.'))

    private fun adjusted(value: String, percent: String, add: Boolean): HaloLocalRead? {
        if (!add && percent.replace(',', '.').toBigDecimal() > 100.toBigDecimal()) return null
        val sign = if (add) "+" else "-"
        return evaluate("$value * (1 $sign $percent%)")
    }

    private fun arithmetic(s: String): HaloLocalRead? {
        portion.matchEntire(s)?.groupValues?.let { return evaluate(it[1] + "% of " + it[2]) }
        off.matchEntire(s)?.groupValues?.let { return adjusted(it[2], it[1], false) }
        discount.matchEntire(s)?.groupValues?.let { return adjusted(it[1], it[2], false) }
        totalWith.matchEntire(s)?.groupValues?.let { return adjusted(it[1], it[2], true) }
        change.matchEntire(s)?.groupValues?.let { return adjusted(it[2], it[3], it[1] == "increase") }
        adjust.matchEntire(s)?.groupValues?.let { (_, verb, percent, preposition, value) ->
            if ((verb == "add") != (preposition == "to")) return null
            return adjusted(value, percent, verb == "add")
        }
        split.matchEntire(s)?.groupValues?.let { return evaluate(it[1] + " / " + it[2]) }
        operation.matchEntire(s)?.groupValues?.let { (_, verb, a, join, b) ->
            return when ("$verb $join") {
                "subtract from" -> evaluate("$b - $a")
                "add to" -> evaluate("$a + $b")
                "multiply by" -> evaluate("$a * $b")
                "divide by" -> if (b.replace(',', '.').toDouble() != 0.0) evaluate("$a / $b") else null
                else -> null
            }
        }
        binary.matchEntire(s)?.groupValues?.let { (_, a, verb, b) ->
            return when (verb) {
                "plus" -> evaluate("$a + $b")
                "minus" -> evaluate("$a - $b")
                "times", "multiplied by" -> evaluate("$a * $b")
                "divided by" -> if (b.replace(',', '.').toDouble() != 0.0) evaluate("$a / $b") else null
                else -> null
            }
        }
        val values = total.matchEntire(s)?.groupValues?.get(1)?.split(separator) ?: return null
        if (values.size !in 2..12 || values.any { !operand.matches(it) }) return null
        return values.joinToString(" + ").takeIf { it.length <= 120 }?.let(::evaluate)
    }

    fun lookup(s: String): HaloLocalRead? {
        if (s.length !in 3..384 || !s.any(Char::isDigit)) return null
        val command = s.replace('−', '-').replaceFirst(request, "")
        conversion.matchEntire(command)?.groupValues?.let { return convert(it[1], it[2], it[3]) }
        quantity.matchEntire(command)?.groupValues?.let { return convert(it[2], it[3], it[1]) }
        for (pattern in roomPatterns) {
            val (_, width, length) = pattern.matchEntire(command)?.groupValues ?: continue
            val walls = listOf(width, length).map { it.replace(',', '.').toDouble() }
            if (walls.any { it !in 0.01..100.0 }) return null
            return HaloLocalRead(HaloRequest.OUTLINE, wallMetres = walls + walls)
        }
        return arithmetic(command)
    }
}
