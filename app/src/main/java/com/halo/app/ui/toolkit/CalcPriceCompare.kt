package com.halo.app.ui.toolkit

import com.halo.app.ui.icons.HaloIcon
import android.content.ClipData
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.CalcUnit
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.data.toolkit.calcPrice
import com.halo.app.data.toolkit.calculatorPrice
import com.halo.app.language.uiText
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

internal enum class PackBasis(@StringRes val title: Int, val base: CalcUnit?, vararg options: CalcUnit) {
    ITEMS(R.string.calc_compare_items, null),
    WEIGHT(R.string.calc_mass, CalcUnit.KG, CalcUnit.G, CalcUnit.KG, CalcUnit.LB),
    VOLUME(R.string.calc_volume, CalcUnit.L, CalcUnit.ML, CalcUnit.L, CalcUnit.US_GAL),
    LENGTH(R.string.calc_length, CalcUnit.M, CalcUnit.CM, CalcUnit.M, CalcUnit.FT);

    val units = options.toList()
}

private val packageCount = Regex("[0-9]{1,8}")
private val packageSize = Regex("[0-9]{1,8}([.,][0-9]{1,4})?")

internal fun packQuantity(text: String, basis: PackBasis): BigDecimal? =
    text.trim().takeIf { (if (basis == PackBasis.ITEMS) packageCount else packageSize).matches(it) }
        ?.replace(',', '.')?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }

/** Reuse the same conversion and arithmetic operations exposed to Halo's tool registry. */
internal fun packUnitPrice(price: String, quantity: String, basis: PackBasis, unit: CalcUnit?): BigDecimal? {
    val total = calcPrice(price) ?: return null
    val size = packQuantity(quantity, basis) ?: return null
    val normalized = if (basis.base == null) {
        if (unit != null) return null
        size
    } else {
        if (unit == null || unit !in basis.units) return null
        HaloCalcEngine.convert(size.toPlainString(), unit, basis.base)
    }
    return HaloCalcEngine.calculate("${total.toPlainString()} / ${normalized.toPlainString()}").result
}

internal data class PriceComparison(val a: BigDecimal, val b: BigDecimal) {
    val cheaper: String? = when {
        a < b -> "A"
        b < a -> "B"
        else -> null
    }

    fun saving(locale: Locale): String {
        val ratio = HaloCalcEngine.calculate("1 - ${calcOperand(minOf(a, b))} / ${calcOperand(maxOf(a, b))}").result
        val format = NumberFormat.getPercentInstance(locale).apply {
            maximumFractionDigits = 2
            roundingMode = RoundingMode.HALF_UP
        }
        return when {
            ratio.signum() > 0 && ratio < BigDecimal("0.0001") -> "<" + format.format(BigDecimal("0.0001"))
            ratio > BigDecimal("0.9999") -> ">" + format.format(BigDecimal("0.9999"))
            else -> format.format(ratio)
        }
    }

    // Keep close prices distinguishable and never show a positive cost as zero.
    fun displayedPrices(locale: Locale): Pair<String, String> {
        val format = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 2
            isGroupingUsed = false
            roundingMode = RoundingMode.HALF_UP
        }
        for (scale in 4..34) {
            if (minOf(a, b).setScale(scale, RoundingMode.HALF_UP).signum() == 0) continue
            format.maximumFractionDigits = scale
            val first = format.format(a)
            val second = format.format(b)
            if (first != second || cheaper == null) return first to second
        }
        return calcOperand(a) to calcOperand(b)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalcPriceSheet(input: String, onClose: () -> Unit, onUse: (String) -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        CalcPriceContent(input, onClose, onUse)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalcPriceContent(input: String, onClose: () -> Unit, onUse: (String) -> Unit) {
    var basis by rememberSaveable { mutableStateOf(PackBasis.ITEMS) }
    var first by rememberSaveable { mutableStateOf(calculatorPrice(input)) }
    var second by rememberSaveable { mutableStateOf("") }
    var sizeA by rememberSaveable(basis) { mutableStateOf("") }
    var sizeB by rememberSaveable(basis) { mutableStateOf("") }
    var unitA by rememberSaveable(basis) { mutableStateOf(basis.units.firstOrNull()) }
    var unitB by rememberSaveable(basis) { mutableStateOf(basis.units.firstOrNull()) }
    val result = remember(first, second, sizeA, sizeB, basis, unitA, unitB) {
        val a = packUnitPrice(first, sizeA, basis, unitA)
        val b = packUnitPrice(second, sizeB, basis, unitB)
        if (a != null && b != null) PriceComparison(a, b) else null
    }
    val title = stringResource(R.string.calc_compare_prices)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = onClose) { HaloIcon(R.drawable.halo_ic_close, uiText("Close")) }
        }
        Text(stringResource(R.string.calc_compare_hint), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PackBasis.entries.forEach { option ->
                FilterChip(basis == option, { basis = option }, { Text(stringResource(option.title)) })
            }
        }
        PackFields("A", first, { first = it }, sizeA, { sizeA = it }, basis, unitA) { unitA = it }
        PackFields("B", second, { second = it }, sizeB, { sizeB = it }, basis, unitB) { unitB = it }
        if (result != null) {
            val locale = LocalConfiguration.current.locales[0]
            val (a, b) = remember(locale, result) { result.displayedPrices(locale) }
            val verdict = result.cheaper?.let { stringResource(R.string.calc_compare_less, it, result.saving(locale)) }
                ?: stringResource(R.string.calc_compare_equal)
            val unit = basis.base?.symbol ?: stringResource(R.string.calc_compare_item)
            val perUnit = stringResource(R.string.calc_compare_per, unit)
            val clipboard = LocalClipboard.current
            val scope = rememberCoroutineScope()
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text(verdict, style = MaterialTheme.typography.titleLarge)
                        Text(perUnit, style = MaterialTheme.typography.bodyMedium)
                    }
                    for ((key, price, number) in listOf(Triple("A", a, result.a), Triple("B", b, result.b))) {
                        FilledTonalButton(onClick = { onUse(calcOperand(number)) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.calc_compare_use, key, price))
                        }
                    }
                    TextButton(onClick = {
                        val summary = "$verdict\n$perUnit\nA · $a\nB · $b"
                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(title, summary))) }
                    }) { Text(stringResource(R.string.calc_compare_copy)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PackFields(pack: String, price: String, onPrice: (String) -> Unit, size: String, onSize: (String) -> Unit,
    basis: PackBasis, unit: CalcUnit?, onUnit: (CalcUnit) -> Unit) {
    val invalidPrice = price.isNotBlank() && calcPrice(price) == null
    val invalidSize = size.isNotBlank() && packQuantity(size, basis) == null
    val items = basis == PackBasis.ITEMS
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 240.dp || LocalConfiguration.current.fontScale > 1.25f
                @Composable fun PriceField(modifier: Modifier) {
                    OutlinedTextField(price, onPrice, modifier, singleLine = true, isError = invalidPrice,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        label = { Text(stringResource(R.string.calc_compare_price, pack)) })
                }
                @Composable fun QuantityField(modifier: Modifier) {
                    OutlinedTextField(size, onSize, modifier, singleLine = true, isError = invalidSize,
                        keyboardOptions = KeyboardOptions(keyboardType = if (items) KeyboardType.Number else KeyboardType.Decimal),
                        label = { Text(stringResource(R.string.calc_compare_qty, pack)) })
                }
                if (compact) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PriceField(Modifier.fillMaxWidth())
                    QuantityField(Modifier.fillMaxWidth())
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PriceField(Modifier.weight(1f))
                    QuantityField(Modifier.weight(1f))
                }
            }
            if (basis.units.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                basis.units.forEach { option ->
                    FilterChip(unit == option, { onUnit(option) }, { Text(option.symbol) })
                }
            }
            if (invalidPrice) Text(stringResource(R.string.calc_bill_amount_error), color = MaterialTheme.colorScheme.error)
            if (invalidSize) Text(stringResource(if (items) R.string.calc_compare_count_error else R.string.calc_compare_qty_error),
                color = MaterialTheme.colorScheme.error)
        }
    }
}
