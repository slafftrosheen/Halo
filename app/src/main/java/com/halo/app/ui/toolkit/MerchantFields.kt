package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import java.net.URI

@Composable
internal fun MerchantDestination(destination: URI) {
    Text(destination.host, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Text(destination.toASCIIString(), style = MaterialTheme.typography.bodySmall)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MerchantFields(
    address: String, price: String, code: String, enabled: Boolean,
    onChange: (String, String, String) -> Unit, onReview: (MerchantQuote) -> Unit,
) {
    val focus = LocalFocusManager.current
    val link = remember(address) { runCatching { MerchantQuote.storefront(address) }.getOrNull() }
    val unit = remember(code) { runCatching { MerchantQuote.currencyUnit(code) }.getOrNull() }
    val amount = remember(unit, price) {
        unit?.let { runCatching { MerchantQuote.quotedAmount(price, it) }.getOrNull() }
    }
    val linkError = address.isNotEmpty() && link == null
    val amountError = price.isNotEmpty() && unit != null && amount == null
    Text(stringResource(R.string.halo11_checkout_how), style = MaterialTheme.typography.bodyMedium)
    // Keep an extra character for validation. A long pasted URL must never turn into a different valid link.
    OutlinedTextField(address, { onChange(it.take(1001), price, code) }, Modifier.fillMaxWidth(),
        enabled = enabled, singleLine = true, isError = linkError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        label = { Text(stringResource(R.string.halo11_checkout_link)) },
        placeholder = { Text("https://shop.example") },
        supportingText = {
            Text(link?.host ?: stringResource(if (linkError) R.string.toolbox_link_error else R.string.toolbox_link_hint))
        })
    OutlinedTextField(price, { onChange(address, it.take(17), code) }, Modifier.fillMaxWidth(),
        enabled = enabled, singleLine = true, isError = amountError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        label = { Text(stringResource(R.string.halo11_checkout_total)) },
        suffix = { unit?.let { Text(it.currencyCode) } },
        supportingText = if (amountError) {{ Text(stringResource(R.string.toolbox_amount_error,
            requireNotNull(unit).defaultFractionDigits)) }} else null)
    OutlinedTextField(code, { onChange(address, price, it.take(4)) }, Modifier.fillMaxWidth(),
        enabled = enabled, singleLine = true, isError = unit == null,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
        label = { Text(stringResource(R.string.halo11_checkout_currency)) },
        supportingText = if (unit == null) {{ Text(stringResource(R.string.toolbox_currency_error)) }} else null)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("EUR", "USD", "GBP").forEach { currency ->
            FilterChip(selected = unit?.currencyCode == currency, enabled = enabled,
                onClick = { onChange(address, price, currency) }, label = { Text(currency) })
        }
    }
    Button(onClick = {
        focus.clearFocus()
        onReview(MerchantQuote.parse(address, price, code))
    }, enabled = enabled && link != null && amount != null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(stringResource(R.string.halo11_checkout_review))
    }
}
