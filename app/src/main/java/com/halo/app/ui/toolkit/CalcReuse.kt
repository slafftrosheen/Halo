package com.halo.app.ui.toolkit

import com.halo.app.data.toolkit.HaloCalcEngine
import java.math.BigDecimal

/** Reuse the engine operand, never the shorter value printed on the tape. */
internal fun CalcHistoryLine.operand(): String? {
    val result = evaluateOperand(input) ?: return null
    return calcOperand(result).takeIf { HaloCalcEngine.display(result) == value }
}

private fun evaluateOperand(input: String): BigDecimal? = try {
    HaloCalcEngine.calculate(input).result
} catch (_: IllegalArgumentException) {
    null
} catch (_: ArithmeticException) {
    null
}

internal data class CalcRepeat(val operator: Char, val operand: String) {
    private fun grouped(number: String) = if (number.startsWith('-')) "($number)" else number
    val label: String get() = "$operator " + grouped(HaloCalcEngine.display(operand.toBigDecimal()))
    fun applyTo(value: String): String = value + operator + grouped(operand)
}

/** Repeat the last top-level arithmetic operation. The engine resolves the right-hand expression.
 * Parenthesized operations, unary signs and exponent signs are not binary operators. */
internal fun calcRepeat(expression: String): CalcRepeat? {
    val source = expression.filterNot { it.isWhitespace() }
    if (source.length !in 3..CALC_LIMIT || source.any { it.isLetter() && it !in "eE" }) return null
    var depth = 0
    var sum = -1
    var product = -1
    source.forEachIndexed { index, char ->
        when (char) {
            '(' -> depth++
            ')' -> depth--
            '+', '-', '−', '*', '×', '/', '÷' -> if (depth == 0 && index > 0) {
                val before = source[index - 1]
                if (before in "+-−*×/÷(^" ||
                    before in "eE" && source.getOrNull(index - 2)?.let { it.isDigit() || it in ".," } == true)
                    return@forEachIndexed
                if (char in "+-−") sum = index else product = index
            }
        }
    }
    if (depth != 0) return null
    val split = if (sum >= 0) sum else product
    if (split < 0) return null
    val right = evaluateOperand(source.substring(split + 1)) ?: return null
    val operator = when (source[split]) {
        '*' -> '×'
        '/' -> '÷'
        '-' -> '−'
        else -> source[split]
    }
    return CalcRepeat(operator, calcOperand(right))
}

/** Each selected index counts once, including identical lines. Use the same arithmetic as the keypad. */
internal fun selectedTapeSum(lines: List<CalcHistoryLine>): String? {
    if (lines.isEmpty()) return null
    var total = "0"
    for (line in lines.asReversed()) {
        val number = line.operand() ?: return null
        total = calcOperand(evaluateOperand("$total+($number)") ?: return null)
    }
    return total
}
