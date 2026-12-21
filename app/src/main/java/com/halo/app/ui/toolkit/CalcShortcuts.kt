package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.data.toolkit.CalcEverydayMode
import com.halo.app.data.toolkit.calcPercentage
import com.halo.app.data.toolkit.calcPrice
import com.halo.app.data.toolkit.calculateBill
import com.halo.app.data.toolkit.calculatorPrice
import java.math.BigDecimal

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalcShortcuts(amount: String?, scientific: Boolean, toggle: () -> Unit, compact: Boolean = false, onUse: (String) -> Unit) {
    var active by rememberSaveable { mutableStateOf<CalcEverydayMode?>(null) }
    var comparing by rememberSaveable { mutableStateOf(false) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (amount != null && compact) {
            var choosing by remember { mutableStateOf(false) }
            Box {
                AssistChip(onClick = { choosing = true }, label = { Text(stringResource(R.string.calc_quick_menu)) },
                    trailingIcon = { HaloIcon(R.drawable.halo_ic_chevron_down, null, Modifier.size(18.dp)) })
                DropdownMenu(choosing, onDismissRequest = { choosing = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.calc_bill_split)) },
                        onClick = { choosing = false; active = CalcEverydayMode.SPLIT })
                    DropdownMenuItem(text = { Text(stringResource(R.string.calc_bill_discount)) },
                        onClick = { choosing = false; active = CalcEverydayMode.DISCOUNT })
                    DropdownMenuItem(text = { Text(stringResource(R.string.calc_compare_prices)) },
                        onClick = { choosing = false; comparing = true })
                }
            }
        } else if (amount != null) {
            AssistChip({ active = CalcEverydayMode.SPLIT }, { Text(stringResource(R.string.calc_bill_split)) })
            AssistChip({ active = CalcEverydayMode.DISCOUNT }, { Text(stringResource(R.string.calc_bill_discount)) })
            AssistChip({ comparing = true }, { Text(stringResource(R.string.calc_compare_prices)) })
        }
        FilterChip(scientific, toggle, { Text(stringResource(R.string.calc_science)) },
            leadingIcon = { HaloIcon(R.drawable.halo_control_formula, null, Modifier.size(18.dp)) })
    }
    if (amount != null && comparing) CalcPriceSheet(amount, { comparing = false }) {
        comparing = false
        onUse(it)
    }
    if (amount != null) active?.let { mode ->
        CalcBillDialog(mode, amount, onCancel = { active = null }, onUse = {
            active = null
            onUse(it)
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalcBillDialog(mode: CalcEverydayMode, input: String, onCancel: () -> Unit, onUse: (String) -> Unit) {
    val split = mode == CalcEverydayMode.SPLIT
    val locale = LocalConfiguration.current.locales[0]
    fun display(number: BigDecimal) = String.format(locale, "%.2f", number)
    var price by rememberSaveable { mutableStateOf(calculatorPrice(input)) }
    var percent by rememberSaveable { mutableStateOf(if (split) "" else "20") }
    var people by rememberSaveable { mutableStateOf("2") }
    val bill = calculateBill(mode, price, percent, people)
    val wrongPrice = price.isNotBlank() && calcPrice(price) == null
    val wrongRate = percent.isNotBlank() && calcPercentage(percent) == null
    val wrongPeople = split && people.isNotBlank() && ((people.toIntOrNull() ?: 0) !in 1..100 || !people.all { it in '0'..'9' })
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(if (split) R.string.calc_bill_split else R.string.calc_bill_discount)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(price, { price = it }, Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = wrongPrice,
                    label = { Text(stringResource(if (split) R.string.calc_bill_amount else R.string.calc_bill_original)) })
                if (wrongPrice) Text(stringResource(R.string.calc_bill_amount_error), color = MaterialTheme.colorScheme.error)
                if (split) {
                    OutlinedTextField(people, { people = it }, Modifier.fillMaxWidth(), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = wrongPeople,
                        label = { Text(stringResource(R.string.calc_bill_people)) })
                }
                OutlinedTextField(percent, { percent = it }, Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = wrongRate,
                    label = { Text(stringResource(if (split) R.string.calc_bill_tip else R.string.calc_bill_off)) })
                if (wrongRate) Text(stringResource(R.string.calc_bill_rate_error), color = MaterialTheme.colorScheme.error)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val presets = if (split) listOf(0, 5, 10, 15, 20) else listOf(10, 20, 25, 30, 50)
                    presets.forEach { value ->
                        FilterChip(percent == value.toString() || (split && value == 0 && percent.isBlank()),
                            { percent = value.toString() }, label = { Text("$value%") })
                    }
                }
                if (bill != null) {
                    HorizontalDivider()
                    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text(stringResource(if (split) R.string.calc_bill_added else R.string.calc_bill_saved,
                            display(bill.adjustment)))
                        Text(stringResource(R.string.calc_bill_total, display(bill.total)), style = MaterialTheme.typography.titleLarge)
                    }
                    if (split) {
                        Text(stringResource(R.string.calc_bill_use_share), style = MaterialTheme.typography.bodySmall)
                        bill.shares.forEach { share ->
                            FilledTonalButton({ onUse(share.amount.toPlainString()) }, Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.calc_bill_share, share.count, display(share.amount)))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button({ bill?.let { onUse(it.total.toPlainString()) } }, enabled = bill != null) {
                Text(stringResource(R.string.calc_bill_use_total))
            }
        },
        dismissButton = { TextButton(onCancel) { Text(stringResource(android.R.string.cancel)) } },
    )
}
