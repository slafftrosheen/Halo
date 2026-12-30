package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.*
import com.halo.app.ui.instruments.EditorStrip
import java.time.LocalDate

internal class CalcResultActions(val use: (String) -> Unit, val review: ((CalcLibraryDraft) -> Unit)?)

@Composable
private fun ResultLines(title: String, notes: List<String>, rows: List<Pair<String, String>>,
                        actions: CalcResultActions, primary: Int = 0) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            notes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            rows.forEachIndexed { index, (label, value) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.labelLarge)
                        Text(value, fontFamily = FontFamily.Monospace,
                            style = if (index == primary) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge,
                            color = if (index == primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                    val use = stringResource(R.string.calc_polish_use)
                    TextButton({ actions.use(value) }, modifier = Modifier.semantics { contentDescription = "$use · $label · $value" }) {
                        Text(use)
                    }
                }
            }
            actions.review?.let { save ->
                FilledTonalButton({
                    val body = notes.joinToString("\n") + "\n\n" + rows.joinToString("\n") { "${it.first}  ${it.second}" }
                    save(CalcLibraryDraft(title, body))
                }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.calc_polish_save)) }
            }
        }
    }
}

@Composable
private fun CalcLine(value: String, label: String, keyboard: KeyboardType = KeyboardType.Text,
                     modifier: Modifier = Modifier.fillMaxWidth(), change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 180) change(it) }, modifier, singleLine = true,
        label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}

@Composable
internal fun ExactMoneyPane(seed: String, actions: CalcResultActions) {
    var price by rememberSaveable { mutableStateOf(calculatorPrice(seed)) }
    var mode by rememberSaveable { mutableStateOf(AmountOperation.ADD_PERCENT) }
    var rate by rememberSaveable { mutableStateOf("0") }
    var people by rememberSaveable { mutableStateOf("2") }
    val titles = mapOf(AmountOperation.ADD_PERCENT to stringResource(R.string.editor_calc_add),
        AmountOperation.DISCOUNT to stringResource(R.string.calc_bill_discount),
        AmountOperation.INCLUDED_TAX to stringResource(R.string.editor_calc_included))
    val answer = remember(price, rate, people, mode) {
        runCatching { HaloCalcEngine.amounts(mode, price, rate, people.toInt()) }.getOrNull()
    }
    EditorStrip {
        titles.forEach { (type, title) ->
            FilterChip(mode == type, { mode = type }, label = { Text(title) })
        }
    }
    CalcLine(price, stringResource(R.string.calc_bill_amount), KeyboardType.Decimal) { price = it }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CalcLine(rate, stringResource(R.string.editor_calc_rate), KeyboardType.Decimal, Modifier.weight(1f)) { rate = it }
        CalcLine(people, stringResource(R.string.calc_bill_people), KeyboardType.Number, Modifier.weight(1f)) { people = it }
    }
    EditorStrip {
        listOf("0", "5", "10", "15", "20", "21", "23").forEach { percent ->
            FilterChip(percent == rate, { rate = percent }, label = { Text("$percent%") })
        }
    }
    if (answer != null) {
        val heading = titles.getValue(mode) + " · ${rate.ifBlank { "0" }}%"
        val adjusted = when (mode) {
            AmountOperation.ADD_PERCENT -> stringResource(R.string.calc_bill_added, answer.adjustment.toPlainString())
            AmountOperation.DISCOUNT -> stringResource(R.string.calc_bill_saved, answer.adjustment.toPlainString())
            AmountOperation.INCLUDED_TAX -> stringResource(R.string.editor_calc_tax) + "  " + answer.adjustment.toPlainString()
        }
        val rows = listOf(stringResource(R.string.editor_calc_total) to answer.total.toPlainString(),
            stringResource(R.string.editor_calc_base) to answer.base.toPlainString()) + answer.shares.map { (count, value) ->
                "$count ×" to value.toPlainString()
            }
        ResultLines(stringResource(R.string.editor_calc_money), listOf(heading, adjusted), rows, actions)
        Text(stringResource(R.string.editor_calc_exact_note), style = MaterialTheme.typography.bodySmall)
    } else if (price.isNotEmpty()) Text(stringResource(when {
        calcPrice(price) == null -> R.string.calc_bill_amount_error
        calcPercentage(rate.ifBlank { "0" }) == null -> R.string.calc_bill_rate_error
        else -> R.string.editor_calc_people_bad
    }), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun DateMathPane(actions: CalcResultActions) {
    var operation by rememberSaveable { mutableStateOf(DateOperation.BETWEEN) }
    var start by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var end by rememberSaveable { mutableStateOf(LocalDate.now().plusDays(7).toString()) }
    var count by rememberSaveable { mutableStateOf("7") }
    val between = operation == DateOperation.BETWEEN
    val choices = mapOf(DateOperation.BETWEEN to stringResource(R.string.editor_calc_between),
        DateOperation.ADD_DAYS to stringResource(R.string.editor_calc_add_days),
        DateOperation.ADD_WEEKDAYS to stringResource(R.string.editor_calc_add_workdays))
    val result = remember(operation, start, end, count) {
        runCatching { HaloCalcEngine.days(operation, start, if (between) end else null,
            if (between) null else count.trim().replace('−', '-').toInt()) }.getOrNull()
    }
    EditorStrip {
        choices.forEach { (type, title) -> FilterChip(operation == type, { operation = type }, label = { Text(title) }) }
    }
    CalcLine(start, stringResource(R.string.editor_calc_from_date)) { start = it }
    if (between) CalcLine(end, stringResource(R.string.editor_calc_to_date)) { end = it }
    else CalcLine(count, stringResource(R.string.editor_calc_offset)) { count = it }
    EditorStrip {
        OutlinedButton({ start = LocalDate.now().toString() }) { Text(stringResource(R.string.editor_calc_today)) }
        if (between) OutlinedButton({ val old = end; end = start; start = old }) { Text(stringResource(R.string.beta_reverse)) }
        else listOf(-7, 7, 30, 90).forEach { n ->
            FilterChip(count == n.toString(), { count = n.toString() }, label = { Text(n.toString()) })
        }
    }
    if (result != null) {
        val heading = choices.getValue(operation) + if (between) "" else " · $count"
        val rule = stringResource(R.string.editor_calc_dates_rule)
        ResultLines(stringResource(R.string.editor_calc_dates),
            listOf(heading, "${result.start} → ${result.end}", rule),
            listOf(stringResource(R.string.editor_calc_days) to result.days.toString(),
                stringResource(R.string.editor_calc_weekdays) to result.weekdays.toString()), actions,
            primary = if (operation == DateOperation.ADD_WEEKDAYS) 1 else 0)
    } else Text(stringResource(R.string.editor_calc_dates_bad), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun BitWordPane(seed: String, actions: CalcResultActions) {
    var width by rememberSaveable { mutableIntStateOf(32) }
    var radix by rememberSaveable { mutableIntStateOf(10) }
    var op by rememberSaveable { mutableStateOf(WordOperation.CONVERT) }
    var left by rememberSaveable { mutableStateOf(seed.takeIf { it.toIntOrNull() != null } ?: "0") }
    var right by rememberSaveable { mutableStateOf("1") }
    var shift by rememberSaveable { mutableStateOf("1") }
    val rightValue = if (op.isShift) shift else right
    fun parse(value: String) = runCatching { HaloCalcEngine.bits(WordOperation.CONVERT, width, radix, value, null) }.getOrNull()
    val a = remember(left, width, radix) { parse(left) }
    val b = remember(right, width, radix) { parse(right) }
    val result = remember(left, rightValue, width, radix, op) {
        runCatching { HaloCalcEngine.bits(op, width, radix, left, rightValue.takeIf { op.usesRight }) }.getOrNull()
    }
    val names = mapOf(10 to "DEC", 16 to "HEX", 2 to "BIN", 8 to "OCT")
    EditorStrip {
        names.forEach { (base, title) ->
            FilterChip(base == radix, {
                if (base != radix) {
                    if (a != null) left = a.digits(base)
                    if (b != null) right = b.digits(base)
                    radix = base
                }
            }, label = { Text(title) })
        }
    }
    EditorStrip {
        listOf(8, 16, 32, 64).forEach { size ->
            FilterChip(size == width, { width = size }, label = { Text(stringResource(R.string.editor_calc_width, size)) })
        }
    }
    CalcLine(left, "A · ${names[radix]}") { left = it }
    EditorStrip {
        WordOperation.entries.forEach { kind ->
            FilterChip(op == kind, { op = kind }, label = { Text(kind.glyph, fontFamily = FontFamily.Monospace) })
        }
    }
    if (op.isShift) {
        CalcLine(shift, stringResource(R.string.editor_calc_shift), KeyboardType.Number) { shift = it }
        Text(stringResource(R.string.editor_calc_asr), style = MaterialTheme.typography.bodySmall)
    } else if (op.usesRight) CalcLine(right, "B · ${names[radix]}") { right = it }
    if (result != null) {
        val widthLabel = stringResource(R.string.editor_calc_width, width)
        val operation = when (op) {
            WordOperation.CONVERT -> left
            WordOperation.NOT -> "NOT $left"
            else -> "$left ${op.glyph} $rightValue"
        }
        val notes = mutableListOf("$widthLabel  ·  ${names[radix]}  ·  $operation")
        if (result.wrapped) notes.add(stringResource(R.string.editor_calc_wrapped))
        listOf(16, 8, 2).forEach { base ->
            notes.add("${names[base]}  " + result.digits(base).chunked(if (base == 8) 2 else 4).joinToString(" "))
        }
        ResultLines(stringResource(R.string.editor_calc_bits), notes, listOf(
            stringResource(R.string.editor_calc_unsigned) to result.unsigned.toString(),
            stringResource(R.string.editor_calc_signed) to result.signed.toString()), actions)
        if (op != WordOperation.CONVERT) OutlinedButton({ left = result.digits(radix); op = WordOperation.CONVERT }) {
            Text(stringResource(R.string.editor_calc_word_left))
        }
    } else Text(stringResource(R.string.editor_calc_word_bad), color = MaterialTheme.colorScheme.error)

    if (a != null) {
        Text("A · BIN", style = MaterialTheme.typography.titleMedium)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val perRow = if (maxWidth >= 400.dp) 8 else 4
            Column {
                (width - 1 downTo 0).chunked(perRow).forEach { indexes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        indexes.forEach { index ->
                            val label = stringResource(R.string.editor_calc_bit_label, index)
                            val on = a.unsigned.testBit(index)
                            Surface(selected = on, onClick = {
                                left = BitWord(width, a.unsigned.flipBit(index), false).digits(radix)
                            }, modifier = Modifier.weight(1f).heightIn(min = 52.dp).semantics { contentDescription = label },
                                color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.medium) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    Text(index.toString(), style = MaterialTheme.typography.labelSmall)
                                    Text(if (on) "1" else "0", fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                }
            }
        }
    }
}
