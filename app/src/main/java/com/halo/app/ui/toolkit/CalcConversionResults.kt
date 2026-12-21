package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.CalcUnit
import com.halo.app.data.toolkit.CalcUnitKind
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.ui.icons.HaloIcon
import java.math.BigDecimal

/** Keep the engine's full precision when continuing a calculation, even when the label is rounded. */
internal fun calcOperand(value: BigDecimal): String {
    val compact = value.stripTrailingZeros()
    return if (compact.precision() - compact.scale() in -6..16) compact.toPlainString() else compact.toString()
}

internal data class CalcEquivalent(val unit: CalcUnit, val operand: String)

internal fun localEquivalents(input: String, from: CalcUnit): List<CalcEquivalent> {
    // Currency requires a separate source for each pair and must never be inferred from a manual rate.
    if (from.kind == CalcUnitKind.CURRENCY) return emptyList()
    val amount = try { calcOperand(HaloCalcEngine.calculate(input).result) }
        catch (_: IllegalArgumentException) { return emptyList() }
        catch (_: ArithmeticException) { return emptyList() }
    return CalcUnit.entries.filter { it.kind == from.kind && it != from }.mapNotNull { target ->
        try { CalcEquivalent(target, calcOperand(HaloCalcEngine.convert(amount, from, target))) }
        catch (_: ArithmeticException) { null } // One equivalent can exceed the engine's magnitude limit.
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConversionAnswer(displayed: String, operand: String, useNumber: (String) -> Unit,
    onReview: (() -> Unit)? = null) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(displayed, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onReview != null) TextButton(onClick = onReview, modifier = Modifier.heightIn(min = 48.dp)) {
                    HaloIcon(R.drawable.halo_ic_notebook, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.calc_polish_save))
                }
                TextButton(onClick = { useNumber(operand) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.calc_use_number))
                }
            }
        }
    }
}

@Composable
internal fun ConversionComparison(input: String, from: CalcUnit, selected: CalcUnit, choose: (CalcEquivalent) -> Unit) {
    val options = remember(input, from) { localEquivalents(input, from) }
    if (options.size < 2) return
    Text(stringResource(R.string.calc_compare_units), Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium)
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        options.forEach { option ->
            val active = option.unit == selected
            val colors = MaterialTheme.colorScheme
            Surface(shape = MaterialTheme.shapes.medium,
                color = if (active) colors.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent) {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .selectable(selected = active, role = Role.RadioButton) { choose(option) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(active, onClick = null)
                    Text(option.unit.symbol, style = MaterialTheme.typography.titleSmall)
                    Text(HaloCalcEngine.display(option.operand.toBigDecimal()), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        }
    }
}
