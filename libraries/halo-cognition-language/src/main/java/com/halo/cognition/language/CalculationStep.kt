package com.halo.cognition.language

/** An operand from the person. The previous value is never inferred from chat text. */
enum class CalculationStep(private val en: String, private val lv: String, private val pl: String, private val ru: String) {
    ADD("Add # to that", "Pieskaiti rezultātam #", "Dodaj # do wyniku", "Прибавь к результату #"),
    SUBTRACT("Subtract # from that", "Atņem no rezultāta #", "Odejmij # od wyniku", "Вычти из результата #"),
    MULTIPLY("Multiply that by #", "Reizini rezultātu ar #", "Pomnóż wynik przez #", "Умножь результат на #"),
    DIVIDE("Divide that by #", "Dali rezultātu ar #", "Podziel wynik przez #", "Раздели результат на #"),
    PORTION("What is #% of that", "Cik ir #% no rezultāta", "Ile to #% wyniku", "Сколько будет #% от результата"),
    INCREASE("Add #% to that", "Palielini rezultātu par #%", "Zwiększ wynik o #%", "Увеличь результат на #%"),
    DISCOUNT("Take #% off that", "Samazini rezultātu par #%", "Zmniejsz wynik o #%", "Уменьши результат на #%");

    fun draft(input: String, language: String): String? {
        val number = operand(input.trim()) ?: return null
        val phrase = when (language) { "lv" -> lv; "pl" -> pl; "ru" -> ru; else -> en }
        return phrase.replace("#", if (language in setOf("lv", "pl", "ru")) number.replace('.', ',') else number)
    }

    fun expression(source: String, input: String): String? {
        val rhs = operand(input.trim()) ?: return null
        val number = source.takeIf { it.length <= 160 }?.toBigDecimalOrNull()?.takeIf { it.scale() in -160..160 } ?: return null
        val lhs = number.stripTrailingZeros().toPlainString().let { if (it.startsWith('-')) "($it)" else it }
        val expression = when (this) {
            CalculationStep.ADD -> "$lhs + $rhs"
            CalculationStep.SUBTRACT -> "$lhs - $rhs"
            CalculationStep.MULTIPLY -> "$lhs * $rhs"
            CalculationStep.DIVIDE -> "$lhs / $rhs"
            CalculationStep.PORTION -> "$lhs * ($rhs / 100)"
            CalculationStep.INCREASE -> "$lhs * (1 + $rhs / 100)"
            CalculationStep.DISCOUNT -> "$lhs * (1 - $rhs / 100)"
        }
        if (expression.length > 140) return null
        return expression
    }

    private fun operand(raw: String): String? {
        if (!number.matches(raw)) return null
        val value = raw.replace(',', '.')
        if (this == DIVIDE && value.none { it in '1'..'9' }) return null
        return value
    }

    companion object {
        private const val N = """[0-9]{1,12}(?:[.,][0-9]{1,8})?"""
        private const val REF = """(?:it|that|this|the (?:last |previous )?(?:result|answer|total))"""
        private const val PC = """ ?(?:%|percent|per cent)"""
        private val number = Regex(N)
        private val patterns = buildList {
            add(Regex("""[+] ?($N) ?%""") to INCREASE)
            add(Regex("""[-−] ?($N) ?%""") to DISCOUNT)
            add(Regex("""[÷/] ?($N)""") to DIVIDE)
            add(Regex("""[×*] ?($N)""") to MULTIPLY)
            for (step in entries) for (template in listOf(step.lv, step.pl, step.ru)) {
                add(Regex(template.lowercase().replace("#", "($N)").replace("%", " ?%")) to step)
            }
            add(Regex("""add ($N) to $REF|$REF plus ($N)""") to ADD)
            add(Regex("""subtract ($N) from $REF|$REF minus ($N)""") to SUBTRACT)
            add(Regex("""multiply $REF by ($N)|$REF times ($N)""") to MULTIPLY)
            add(Regex("""(?:divide|split) $REF (?:by|between|among|into) ($N)(?: people| ways)?|$REF divided by ($N)""") to DIVIDE)
            add(Regex("""(?:(?:what is|what['’]s|calculate|find) )?($N)$PC of $REF""") to PORTION)
            add(Regex("""add (?:a )?($N)$PC(?: tip)? to $REF|increase $REF by ($N)$PC""") to INCREASE)
            add(Regex("""(?:take|knock) ($N)$PC off $REF|subtract ($N)$PC from $REF|(?:reduce|decrease) $REF by ($N)$PC""") to DISCOUNT)
        }

        internal fun parse(command: String): HaloLocalRead? {
            fun read(step: CalculationStep, value: String) =
                HaloLocalRead(HaloRequest.CALCULATE, calculation = step, topic = value)
            when (command) {
                "double that", "double the result" -> return read(MULTIPLY, "2")
                "halve that", "halve the result", "split that in half" -> return read(DIVIDE, "2")
            }
            for ((pattern, step) in patterns) {
                val match = pattern.matchEntire(command) ?: continue
                val raw = match.groupValues.drop(1).single { it.isNotEmpty() }
                return read(step, step.operand(raw) ?: return null)
            }
            return null
        }
    }
}
