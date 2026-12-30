package com.halo.app.data.workspace

import java.math.BigDecimal
import java.math.BigInteger

internal enum class SheetInsight { PIVOT, SERIES, EQUAL_SHARES }
internal data class SheetGroup(val name: String, val values: List<SheetNumber>, val value: BigDecimal) {
    val total: BigDecimal get() = values.sumOf { it.value }
}
internal data class SheetSettlement(val from: String, val to: String, val amount: BigDecimal)
internal data class SheetInsightResult(
    val answer: SheetAnswer,
    val groups: List<SheetGroup> = emptyList(),
    val transfers: List<SheetSettlement> = emptyList(),
    val shares: Map<String, BigDecimal> = emptyMap(),
)

/** Exact decimal values only. Treat zero contributions as participants and reject ambiguous amounts. */
internal fun WorkspaceCsv.insight(
    kind: SheetInsight, column: Int, groupColumn: Int?, header: Boolean, operation: SheetCalculation,
    selected: Set<Int>?, displayed: Boolean = true, rowText: String = "",
): SheetInsightResult {
    val answer = calculate(column, header, operation, rowText, displayed, selected)
    if (kind == SheetInsight.SERIES) {
        require(groupColumn == null)
        return SheetInsightResult(answer)
    }
    val group = requireNotNull(groupColumn)
    require(group != column && group in 0 until rows.maxOf { it.size })
    val split = kind == SheetInsight.EQUAL_SHARES
    if (split) require(operation == SheetCalculation.TOTAL && answer.skipped.isEmpty())
    val grid = if (displayed) HaloSheetFormulas(this) else null
    val buckets = linkedMapOf<String, MutableList<SheetNumber>>()
    for (number in answer.numbers) {
        val raw = rows[number.row].getOrNull(group).orEmpty()
        val key = (grid?.display(number.row, group) ?: raw).trim()
        require(key.isNotBlank() && key.length <= 80 && key != "#ERROR" && !key.any(Char::isISOControl))
        if (split) require(number.value.signum() >= 0 && number.value.stripTrailingZeros().scale() <= 2)
        buckets.getOrPut(key) { mutableListOf() }.add(number)
    }
    val groups = buckets.map { (name, values) ->
        val total = values.sumOf { it.value }
        SheetGroup(name, values, when (operation) {
            SheetCalculation.TOTAL -> total
            SheetCalculation.AVERAGE -> requireNotNull(sheetAverage(total, values.size))
            SheetCalculation.LOWEST -> values.minOf { it.value }
            SheetCalculation.HIGHEST -> values.maxOf { it.value }
        })
    }
    if (!split) return SheetInsightResult(answer, groups)
    require(groups.size >= 2)
    val cents = groups.map { it.total.movePointRight(2).toBigIntegerExact() }
    val (quotient, extra) = cents.fold(BigInteger.ZERO, BigInteger::add)
        .divideAndRemainder(BigInteger.valueOf(groups.size.toLong()))
    val shares = groups.mapIndexed { i, item ->
        item.name to BigDecimal(if (i < extra.toInt()) quotient + BigInteger.ONE else quotient, 2)
    }.toMap()
    val balance = groups.map { it.total - shares.getValue(it.name) }.toMutableList()
    val transfers = mutableListOf<SheetSettlement>()
    var payee = 0
    for (payer in groups.indices) {
        while (balance[payer].signum() < 0) {
            while (payee < balance.size && balance[payee].signum() <= 0) payee++
            check(payee in balance.indices)
            val amount = (-balance[payer]).min(balance[payee])
            transfers.add(SheetSettlement(groups[payer].name, groups[payee].name, amount))
            balance[payer] += amount
            balance[payee] -= amount
        }
    }
    check(balance.all { it.signum() == 0 })
    return SheetInsightResult(answer, groups, transfers, shares)
}

internal data class SheetSplitPreview(
    val appendedAt: Int, val parts: Map<Int, List<String>>, val output: WorkspaceCsv,
)

/** Append instead of shifting referenced columns. Neither the source nor a split part may become a formula. */
internal fun WorkspaceCsv.splitText(command: WorkspaceCsvCommand.SplitText): SheetSplitPreview {
    val column = command.column
    val sourceWidth = rows.maxOf { it.size }
    require(column in 0 until sourceWidth && command.rows.isNotEmpty() && command.rows.all { it in rows.indices })
    require(command.delimiter in listOf(",", ";", "|", "\t", " ", ":", "/", "-"))
    val parts = linkedMapOf<Int, List<String>>()
    for (index in command.rows.sorted()) {
        val value = rows[index].getOrNull(column).orEmpty()
        if (value.isBlank()) continue
        require(!value.trimStart().startsWith('='))
        val segments = value.split(command.delimiter, limit = MAX_SPLIT + 1).map { it.trim() }
        require(segments.size <= MAX_SPLIT && segments.none { it.startsWith('=') || it.startsWith('@') ||
            (it.startsWith('+') || it.startsWith('-')) && sheetNumber(it) == null })
        parts[index] = segments
    }
    val width = parts.values.maxOfOrNull { it.size } ?: 0
    require(width >= 2 && sourceWidth + width <= WorkspaceCsv.MAX_COLUMNS)
    val updated = WorkspaceCsv(rows.mapIndexed { i, row ->
        val add = parts[i]
        if (add == null) row else row + List(sourceWidth - row.size) { "" } + add
    })
    updated.encode()
    val existing = HaloSheetFormulas(this)
    val after = HaloSheetFormulas(updated)
    rows.forEachIndexed { row, cells ->
        cells.forEachIndexed { col, value ->
            if (value.startsWith('=')) require(existing.display(row, col) == after.display(row, col))
        }
    }
    return SheetSplitPreview(sourceWidth, parts, updated)
}

private const val MAX_SPLIT = 16

internal data class SheetBookmark(
    val name: String, val firstRow: Int, val lastRow: Int, val firstColumn: Int, val lastColumn: Int,
) {
    fun json() = org.json.JSONObject().put("name", name).put("firstRow", firstRow).put("lastRow", lastRow)
        .put("firstColumn", firstColumn).put("lastColumn", lastColumn)
    val address get() = HaloSheetCell(firstRow, firstColumn).address + ":" + HaloSheetCell(lastRow, lastColumn).address
    fun fits(table: WorkspaceCsv) = firstRow in table.rows.indices && lastRow in firstRow until table.rows.size &&
        firstColumn >= 0 && lastColumn in firstColumn until table.rows.maxOf { it.size }
    init {
        require(name.isNotBlank() && name == name.trim() && name.length <= 48 && !name.any(Char::isISOControl))
        require(firstRow in 0 until WorkspaceCsv.MAX_ROWS && lastRow in firstRow until WorkspaceCsv.MAX_ROWS)
        require(firstColumn in 0 until WorkspaceCsv.MAX_COLUMNS && lastColumn in firstColumn until WorkspaceCsv.MAX_COLUMNS)
    }
}
