package com.halo.app.data.toolkit

import java.math.BigDecimal
import java.math.RoundingMode

internal enum class CalcEverydayMode { SPLIT, DISCOUNT }

internal data class CalcShare(val count: Int, val amount: BigDecimal)
internal data class CalcBill(val adjustment: BigDecimal, val total: BigDecimal, val shares: List<CalcShare>)

private val moneyPattern = Regex("""[0-9]{1,10}([.,][0-9]{1,2})?""")

internal fun calcPrice(raw: String): BigDecimal? = raw.trim().takeIf(moneyPattern::matches)
    ?.replace(',', '.')?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }

internal fun calcPercentage(raw: String): BigDecimal? = raw.trim().takeIf(moneyPattern::matches)
    ?.replace(',', '.')?.toBigDecimalOrNull()?.takeIf { it <= BigDecimal(100) }

/** Reuse a result only when no rounding or truncation would change the amount. */
internal fun calculatorPrice(input: String): String {
    val result = runCatching { HaloCalcEngine.calculate(input).result }.getOrNull() ?: return ""
    val plain = result.stripTrailingZeros().toPlainString()
    return plain.takeIf { calcPrice(it) != null }.orEmpty()
}

/** Round the adjustment once, then distribute whole cents so the shares sum to the receipt. */
internal fun calculateBill(mode: CalcEverydayMode, input: String, percentage: String, people: String): CalcBill? {
    val amount = calcPrice(input) ?: return null
    val split = mode == CalcEverydayMode.SPLIT
    val rate = if (split && percentage.isBlank()) BigDecimal.ZERO else calcPercentage(percentage) ?: return null
    val adjustment = amount.multiply(rate).movePointLeft(2).setScale(2, RoundingMode.HALF_UP)
    if (!split) return CalcBill(adjustment, amount - adjustment, emptyList())
    val count = people.takeIf { it.all { c -> c in '0'..'9' } }?.toIntOrNull()?.takeIf { it in 1..100 } ?: return null
    val total = amount + adjustment
    val cents = total.movePointRight(2).longValueExact()
    val extra = (cents % count).toInt()
    val shares = buildList {
        add(CalcShare(count - extra, BigDecimal.valueOf(cents / count, 2)))
        if (extra != 0) add(CalcShare(extra, BigDecimal.valueOf(cents / count + 1, 2)))
    }
    return CalcBill(adjustment, total, shares)
}
