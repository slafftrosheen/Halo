package com.halo.app.ui.toolkit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.ui.icons.HaloIcon

private const val TAPE_PAGE_SIZE = 12

@Composable
internal fun CalcTapeContent(
    lines: List<CalcHistoryLine>,
    saving: Boolean,
    onReview: ((List<CalcHistoryLine>) -> Unit)?,
    useNumber: ((String) -> Unit)? = null,
    reuse: (CalcHistoryLine) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(lines, query) { matchingCalculations(lines, query) }
    var visible by rememberSaveable(query) { mutableIntStateOf(TAPE_PAGE_SIZE) }
    // Tape lines have no durable ID. A changed query or a new calculation invalidates selected positions.
    var checked by remember(lines, query) { mutableStateOf(emptySet<Int>()) }
    val chosen = remember(matches, checked) { matches.filterIndexed { index, _ -> index in checked } }
    val sum = remember(chosen) { selectedTapeSum(chosen) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.halo11_tool_calc_tape), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge)
        if (lines.isNotEmpty()) Text("${matches.size} / ${lines.size}",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
    }
    if (lines.isEmpty()) {
        Text(stringResource(R.string.halo11_tool_calc_empty))
        return
    }
    InstrumentLibrarySearch(query, { query = it }, R.string.instrument_tape_find,
        if (matches.isEmpty()) R.string.instrument_tape_none else null)
    if (matches.isEmpty()) return

    @Composable fun selection() {
        TapeSelection(chosen, sum, saving, useNumber, onReview, clear = { checked = emptySet() })
    }
    if (checked.isNotEmpty()) selection()
    else {
        if (onReview != null) {
            OutlinedButton(onClick = { onReview(matches) }, enabled = !saving,
                modifier = Modifier.heightIn(min = 48.dp)) {
                HaloIcon(R.drawable.halo_ic_notebook, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (query.isBlank()) stringResource(R.string.beta_keep_tape)
                    else stringResource(R.string.instrument_tape_save, matches.size))
            }
        }
        Text(stringResource(if (useNumber == null) R.string.instrument_tape_hint else R.string.calc_polish_hint),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    matches.take(visible).forEachIndexed { index, line ->
        key(index, line) {
            TapeLine(line, index, checked = index in checked, edit = { reuse(line) }, useNumber = useNumber,
                toggle = { selected -> checked = if (selected) checked + index else checked - index })
        }
    }
    if (checked.isNotEmpty() && minOf(matches.size, visible) > 5) selection()
    if (matches.size > visible) {
        TextButton(onClick = { visible += TAPE_PAGE_SIZE }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.halo_ic_chevron_down, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.calc_polish_more, minOf(TAPE_PAGE_SIZE, matches.size - visible)))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TapeSelection(
    lines: List<CalcHistoryLine>,
    sum: String?,
    saving: Boolean,
    useNumber: ((String) -> Unit)?,
    onReview: ((List<CalcHistoryLine>) -> Unit)?,
    clear: () -> Unit,
) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.calc_polish_selected, lines.size), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = clear) {
                    HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.calc_polish_unselect))
                }
            }
            Text(if (sum == null) stringResource(R.string.calc_polish_no_sum)
                else stringResource(R.string.calc_polish_sum, HaloCalcEngine.display(sum.toBigDecimal())),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (useNumber != null && sum != null) {
                    FilledTonalButton(onClick = { useNumber(sum) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.calc_polish_use_sum))
                    }
                }
                if (onReview != null) {
                    TextButton(onClick = { onReview(lines) }, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(R.drawable.halo_ic_notebook, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.calc_polish_keep_selected))
                    }
                }
            }
        }
    }
}

@Composable
private fun TapeLine(
    line: CalcHistoryLine,
    index: Int,
    checked: Boolean,
    edit: () -> Unit,
    useNumber: ((String) -> Unit)?,
    toggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val operand = remember(line) { line.operand() }
    val selectLabel = stringResource(R.string.calc_polish_check, index + 1)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = if (checked) colors.secondaryContainer else colors.surfaceContainer) {
        Column(Modifier.padding(vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (useNumber != null) Checkbox(checked, onCheckedChange = toggle,
                    modifier = Modifier.semantics { contentDescription = selectLabel })
                Row(Modifier.weight(1f).clickable(onClickLabel = stringResource(R.string.calc_polish_edit),
                    onClick = edit).heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(line.input, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    HaloIcon(R.drawable.halo_control_edit, null, Modifier.size(18.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(line.value, Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                    color = colors.primary)
                if (useNumber != null && operand != null) {
                    TextButton(onClick = { useNumber(operand) },
                        modifier = Modifier.widthIn(max = 146.dp).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.calc_polish_use))
                    }
                }
            }
        }
    }
}
