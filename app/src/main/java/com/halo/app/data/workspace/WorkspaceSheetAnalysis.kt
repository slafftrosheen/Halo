package com.halo.app.data.workspace

import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale

/** Legacy callers read literals. Explicit display mode uses the bounded spreadsheet evaluator. */
internal enum class SheetCalculation { TOTAL, HIGHEST, LOWEST, AVERAGE }

internal fun sheetAverage(sum: BigDecimal, count: Int): BigDecimal? =
    if (count <= 0) null else sum.divide(count.toBigDecimal(), MathContext.DECIMAL64).stripTrailingZeros()

internal data class SheetNumber(val row: Int, val value: BigDecimal)
internal data class SheetAnswer(
    val operation: SheetCalculation,
    val value: BigDecimal?,
    val matchingRows: List<Int>,
    val numbers: List<SheetNumber>,
    val skipped: Map<String, String> = emptyMap(),
)

private val decimal = Regex("[+-]?(?:[0-9]{1,36}(?:[.,][0-9]{1,12})?|[.,][0-9]{1,12})")

internal fun sheetNumber(text: String?): BigDecimal? {
    val value = text?.trim() ?: return null
    return value.takeIf { it.length <= 50 && decimal.matches(it) }
        ?.replace(',', '.')?.toBigDecimalOrNull()
}

internal fun WorkspaceCsv.calculate(
    column: Int, header: Boolean, operation: SheetCalculation, rowText: String = "",
    displayed: Boolean = false, selected: Set<Int>? = null,
): SheetAnswer {
    require(column in 0 until rows.maxOf { it.size })
    require(rowText.length <= 120)
    val normalized = rowText.lowercase(Locale.ROOT).trim()
    require(selected == null || selected.all { it in rows.indices })
    val grid = if (displayed) HaloSheetFormulas(this) else null
    val skipped = linkedMapOf<String, String>()
    val numbers = rows.mapIndexedNotNull { index, row ->
        if ((header && index == 0) || (selected != null && index !in selected) || (normalized.isNotEmpty() &&
                row.none { it.lowercase(Locale.ROOT).contains(normalized) })) return@mapIndexedNotNull null
        val raw = row.getOrNull(column).orEmpty()
        val shown = grid?.display(index, column) ?: raw
        val amount = sheetNumber(shown)
        if (amount == null) skipped[HaloSheetCell(index, column).address] = when {
            raw.isBlank() -> "EMPTY"
            raw.startsWith('=') && !displayed -> "FORMULA"
            shown == "#ERROR" -> "#ERROR"
            raw.startsWith('=') -> "PRECISION"
            else -> "TEXT"
        }
        amount?.let { SheetNumber(index, it) }
    }
    val value = when (operation) {
        SheetCalculation.TOTAL -> numbers.takeIf { it.isNotEmpty() }?.fold(BigDecimal.ZERO) { sum, item -> sum + item.value }
        SheetCalculation.HIGHEST -> numbers.maxOfOrNull { it.value }
        SheetCalculation.LOWEST -> numbers.minOfOrNull { it.value }
        SheetCalculation.AVERAGE -> sheetAverage(numbers.sumOf { it.value }, numbers.size)
    }
    val matches = if (operation == SheetCalculation.TOTAL || operation == SheetCalculation.AVERAGE || value == null) emptyList()
        else numbers.filter { it.value.compareTo(value) == 0 }.map { it.row }
    return SheetAnswer(operation, value, matches, numbers, skipped)
}

internal fun WorkspaceCsv.sortRows(column: Int, header: Boolean, descending: Boolean): WorkspaceCsv {
    require(column in 0 until rows.maxOf { it.size })
    val data = if (header) rows.drop(1) else rows
    val nonempty = data.filter { !it.getOrNull(column).isNullOrBlank() }
    val empty = data.filter { it.getOrNull(column).isNullOrBlank() }
    val allNumbers = nonempty.all { sheetNumber(it.getOrNull(column)) != null }
    val ordered = if (allNumbers) nonempty.sortedWith(
        if (descending) compareByDescending { sheetNumber(it.getOrNull(column)) }
        else compareBy { sheetNumber(it.getOrNull(column)) },
    ) else nonempty.sortedWith(
        if (descending) compareByDescending { it.getOrNull(column).orEmpty().lowercase(Locale.ROOT) }
        else compareBy { it.getOrNull(column).orEmpty().lowercase(Locale.ROOT) },
    )
    return WorkspaceCsv((if (header) rows.take(1) else emptyList()) + ordered + empty)
        .also(WorkspaceCsv::requireValid)
}
