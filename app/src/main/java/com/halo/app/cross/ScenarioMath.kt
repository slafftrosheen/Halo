package com.halo.app.cross

import com.halo.cognition.language.ScenarioKind
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Currency

internal data class ScenarioResult(
    val values: List<Pair<String,String>>,
    val table: DataGrid,
    val chartColumn: Int,
    val ratio: Float? = null,
    val parts: Pair<String,String>? = null
)

private val mc = MathContext(34,RoundingMode.HALF_UP)
private val decimal = Regex("""[0-9]{1,10}(?:[.,][0-9]{1,4})?""")
private fun String.amount(max: Int? = null): BigDecimal {
    require(decimal.matches(this))
    return replace(',','.').toBigDecimal().also { if (max != null) require(it <= max.toBigDecimal()) }
}
private fun String.count(max: Int): Int {
    require(length in 1..3 && all { it in '0'..'9' })
    return toInt().also { require(it in 1..max) }
}

internal fun scenarioResult(kind: ScenarioKind,values: List<String>): ScenarioResult {
    kind.arguments(values)
    when (kind) {
        ScenarioKind.DATES -> return dateSpan(values)
        ScenarioKind.MILESTONE -> return milestone(values)
        ScenarioKind.DISPLAY -> return patchReport(values.single())
        ScenarioKind.ELEMENT -> return elementReport(values.single())
        ScenarioKind.DICE -> return diceOdds(values)
        ScenarioKind.PACE -> return rehearsal(values)
        ScenarioKind.LOAN, ScenarioKind.SPLIT -> Unit
    }
    val code = values[1].uppercase()
    val scale = Currency.getInstance(code).defaultFractionDigits
    require(code.matches(Regex("[A-Z]{3}")) && scale in 0..4)
    val amount = moneyValue(values[0],code)
    fun money(value: BigDecimal) = value.toPlainString() + " " + code
    if (kind == ScenarioKind.SPLIT) {
        val people = values[2].count(99)
        val tip = (amount * values[3].amount(100)).movePointLeft(2).setScale(scale,RoundingMode.HALF_UP)
        val total = amount + tip
        val minor = total.unscaledValue().longValueExact()
        val left = (minor % people).toInt()
        fun share(i: Int) = BigDecimal.valueOf(minor/people + if (i < left) 1L else 0L,scale)
        val rows = List(people) { i -> listOf((i+1).toString(),share(i).toPlainString(),code) }
        val fields = buildList {
            add("Total" to money(total))
            add("Tip" to money(tip))
            if (left == 0) add("Each" to money(share(0)))
            else {
                add("First shares" to "$left × ${money(share(0))}")
                add("Other shares" to "${people-left} × ${money(share(left))}")
            }
        }
        return ScenarioResult(fields,DataGrid(listOf("Person","Share amount","Currency"),rows),1)
    }
    val months = values[3].count(600)
    val rate = values[2].amount(100).divide(BigDecimal(1200),mc)
    val extra = values[4].amount().setScale(scale,RoundingMode.UNNECESSARY)
    val payment = if (rate.signum() == 0) amount.divide(months.toBigDecimal(),mc)
        else {
            val growth = (BigDecimal.ONE + rate).pow(months,mc)
            amount.multiply(rate,mc).multiply(growth,mc).divide(growth - BigDecimal.ONE,mc)
        }
    val scheduled = payment.setScale(scale,RoundingMode.HALF_UP)
    require(scheduled.signum() > 0)
    val rows = mutableListOf<List<String>>()
    fun schedule(additional: BigDecimal,record: Boolean): Pair<Int,BigDecimal> {
        var balance = amount
        var interest = BigDecimal.ZERO.setScale(scale)
        var paidMonths = 0
        while (balance.signum() > 0) {
            paidMonths++
            val cost = balance.multiply(rate,mc).setScale(scale,RoundingMode.HALF_UP)
            val principal = if (paidMonths == months) balance else minOf(balance,scheduled + additional - cost)
            require(principal.signum() > 0)
            balance -= principal
            interest += cost
            if (record) rows.add(listOf(paidMonths.toString(),(principal+cost).toPlainString(),principal.toPlainString(),
                cost.toPlainString(),balance.toPlainString(),code))
        }
        return paidMonths to interest
    }
    val (duration,interest) = schedule(extra,true)
    val total = amount + interest
    val summary = buildList {
        add("First payment" to money(rows.first()[1].toBigDecimal()))
        add("Months to repay" to duration.toString())
        add("Total interest" to money(interest))
        add("Total paid" to money(total))
        if (extra.signum() > 0) {
            val base = schedule(BigDecimal.ZERO.setScale(scale),false)
            add("Interest saved" to money(base.second-interest))
            add("Months saved" to (base.first-duration).toString())
        }
    }
    return ScenarioResult(summary,DataGrid(listOf("Month","Payment","Principal","Interest","Balance","Currency"),rows),
        4, amount.divide(total,mc).toFloat(),"Principal" to "Interest")
}

private fun dateSpan(values: List<String>): ScenarioResult {
    val start = LocalDate.parse(values[0])
    val end = LocalDate.parse(values[1])
    val include = values[2].toBooleanStrict()
    require(start.year in 1900..9999 && end.year in 1900..9999 && start <= end)
    val stop = if (include) end.plusDays(1) else end
    val days = ChronoUnit.DAYS.between(start,stop).toInt()
    require(days <= 3660)
    var date = start
    var work = 0
    val rows = mutableListOf<List<String>>()
    while (date < stop) {
        val next = minOf(date.withDayOfMonth(1).plusMonths(1), stop)
        val count = ChronoUnit.DAYS.between(date,next).toInt()
        val weekdays = count/7*5 + (0 until count%7).count { date.plusDays(it.toLong()).dayOfWeek.value <= 5 }
        work += weekdays
        rows.add(listOf(date.toString(),next.minusDays(1).toString(),count.toString(),weekdays.toString(),(count-weekdays).toString()))
        date = next
    }
    return ScenarioResult(listOf("Days" to days.toString(),"Weekdays" to work.toString(),"Weekend days" to (days-work).toString()),
        DataGrid(listOf("First day","Last day","Days","Weekdays","Weekend days"),rows),3,
        if (days > 0) work.toFloat()/days else null,"Weekdays" to "Weekend days")
}

internal fun scenarioSeed(kind: ScenarioKind, source: String): List<String>? = runCatching {
    require(source.length in 1..96 && '\n' !in source && '\r' !in source)
    source.trim().split('|').also { values ->
        kind.arguments(values)
        when (kind) {
            ScenarioKind.DISPLAY, ScenarioKind.MILESTONE, ScenarioKind.PACE, ScenarioKind.ELEMENT, ScenarioKind.DICE -> scenarioResult(kind,values)
            ScenarioKind.DATES -> {
                values[2].toBooleanStrict()
                LocalDate.parse(values[0])
                LocalDate.parse(values[1])
            }
            else -> {
                require(values[1].matches(Regex("[a-zA-Z]{3}")))
                values.forEachIndexed { index, value -> if (index != 1) value.amount() }
            }
        }
    }
}.getOrNull()

internal fun ScenarioResult.summary(kind: ScenarioKind): String {
    val context = when (kind) {
        ScenarioKind.MILESTONE -> "Milestone"
        ScenarioKind.DISPLAY -> "Screen color preview"
        ScenarioKind.ELEMENT -> "Periodic table"
        ScenarioKind.DICE -> "Fair dice"
        ScenarioKind.PACE -> "Reading time estimate"
        ScenarioKind.SPLIT -> "Bill split"
        ScenarioKind.DATES -> "Date range (Monday to Friday, no holiday adjustment)"
        ScenarioKind.LOAN -> "Fixed-rate estimate (monthly, no fees)"
    }
    return context + " · " + values.joinToString(" · ") { (name,value) -> "$name $value" }
}
