package com.halo.app.data.toolkit

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

internal enum class AmountOperation { ADD_PERCENT, DISCOUNT, INCLUDED_TAX }
internal data class ExactAmounts(val base: BigDecimal, val adjustment: BigDecimal,
                                 val total: BigDecimal, val shares: List<CalcShare>)

internal enum class DateOperation { BETWEEN, ADD_DAYS, ADD_WEEKDAYS }
internal data class DaySpan(val start: LocalDate, val end: LocalDate, val days: Long, val weekdays: Long)

internal enum class WordOperation(val glyph: String) {
    CONVERT("A"), AND("AND"), OR("OR"), XOR("XOR"), NOT("NOT"), SHL("<<"), SHR(">>>"), ASR(">>"), ADD("+"), SUBTRACT("−");
    val usesRight get() = this != CONVERT && this != NOT
    val isShift get() = this == SHL || this == SHR || this == ASR
}

internal data class BitWord(val width: Int, val unsigned: BigInteger, val wrapped: Boolean) {
    val signed: BigInteger get() = if (unsigned.testBit(width - 1)) unsigned - BigInteger.ONE.shiftLeft(width) else unsigned
    fun digits(radix: Int): String {
        val places = when (radix) { 2 -> width; 8 -> (width + 2) / 3; 10 -> 1; 16 -> width / 4; else -> error("Unsupported radix") }
        return unsigned.toString(radix).uppercase().padStart(places, '0')
    }
}

/** Plain decimal arithmetic with one rounding boundary, independent of the display locale. */
internal fun HaloCalcEngine.amounts(operation: AmountOperation, price: String, rate: String, people: Int): ExactAmounts {
    require(people in 1..100)
    val amount = requireNotNull(calcPrice(price)).setScale(2)
    val percent = requireNotNull(calcPercentage(rate.ifBlank { "0" }))
    val adjustment = if (operation == AmountOperation.INCLUDED_TAX)
        amount - amount.multiply(BigDecimal(100)).divide(BigDecimal(100) + percent, 2, RoundingMode.HALF_UP)
    else (amount * percent).movePointLeft(2).setScale(2, RoundingMode.HALF_UP)
    val total = when (operation) {
        AmountOperation.DISCOUNT -> amount - adjustment
        AmountOperation.ADD_PERCENT -> amount + adjustment
        AmountOperation.INCLUDED_TAX -> amount
    }
    val base = if (operation == AmountOperation.INCLUDED_TAX) amount - adjustment else amount
    return ExactAmounts(base, adjustment, total, splitReceipt(total, people))
}

internal fun splitReceipt(total: BigDecimal, count: Int): List<CalcShare> {
    require(count in 1..100 && total.signum() >= 0)
    val cents = total.movePointRight(2).longValueExact()
    val extra = (cents % count).toInt()
    return buildList {
        add(CalcShare(count - extra, BigDecimal.valueOf(cents / count, 2)))
        if (extra != 0) add(CalcShare(extra, BigDecimal.valueOf(cents / count + 1, 2)))
    }
}

/** Count dates crossed in the direction of travel. Exclude the start and include the destination. */
internal fun HaloCalcEngine.days(operation: DateOperation, from: String, through: String?, offset: Int?): DaySpan {
    fun date(raw: String) = LocalDate.parse(raw.trim()).also { require(it.year in 1..9999) }
    val start = date(from)
    val end = if (operation == DateOperation.BETWEEN) {
        require(offset == null)
        date(requireNotNull(through))
    } else {
        require(through == null && offset != null && offset in -1_000_000..1_000_000)
        if (operation == DateOperation.ADD_DAYS) start.plusDays(offset.toLong()) else {
            var day = start
            val step = if (offset >= 0) 1L else -1L
            var remaining = abs(offset)
            while (remaining > 0 && day.dayOfWeek.value > 5) {
                day = day.plusDays(step)
                if (day.dayOfWeek.value <= 5) remaining--
            }
            day = day.plusWeeks(step * (remaining / 5))
            remaining %= 5
            while (remaining > 0) {
                day = day.plusDays(step)
                if (day.dayOfWeek.value <= 5) remaining--
            }
            day
        }
    }
    require(end.year in 1..9999)
    val days = ChronoUnit.DAYS.between(start, end)
    val step = if (days >= 0) 1L else -1L
    val tail = (1L..(abs(days) % 7)).count { start.plusDays(step * it).dayOfWeek.value <= 5 }
    return DaySpan(start, end, days, step * (abs(days) / 7 * 5 + tail))
}

internal fun HaloCalcEngine.bits(operation: WordOperation, width: Int, radix: Int, left: String, right: String?): BitWord {
    require(width in setOf(8, 16, 32, 64) && radix in setOf(2, 8, 10, 16))
    val limit = BigInteger.ONE.shiftLeft(width)
    val mask = limit - BigInteger.ONE
    fun parse(text: String): BigInteger {
        val raw = text.trim()
        require(raw.length in 1..65 && raw.matches(Regex("-?[0-9a-fA-F]+")))
        val value = BigInteger(raw, radix)
        require(value >= -limit.shiftRight(1) && value < limit)
        return value.and(mask)
    }
    val a = parse(left)
    require(operation.usesRight == (right != null))
    val b = if (right == null || operation.isShift) BigInteger.ZERO else parse(right)
    val shift = if (operation.isShift) {
        val count = requireNotNull(right?.trim()?.toIntOrNull())
        require(count in 0..width)
        count
    } else 0
    val raw = when (operation) {
        WordOperation.CONVERT -> a
        WordOperation.AND -> a.and(b)
        WordOperation.OR -> a.or(b)
        WordOperation.XOR -> a.xor(b)
        WordOperation.NOT -> a.xor(mask)
        WordOperation.SHL -> a.shiftLeft(shift)
        WordOperation.SHR -> a.shiftRight(shift)
        WordOperation.ASR -> BitWord(width, a, false).signed.shiftRight(shift).and(mask)
        WordOperation.ADD -> a + b
        WordOperation.SUBTRACT -> a - b
    }
    return BitWord(width, raw.and(mask), raw.signum() < 0 || raw >= limit)
}
