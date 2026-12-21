package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import com.halo.cognition.language.CalculationStep

private val CalculationStep.label: Int get() = when (this) {
    CalculationStep.ADD -> R.string.home_step_add
    CalculationStep.SUBTRACT -> R.string.home_step_subtract
    CalculationStep.MULTIPLY -> R.string.home_step_multiply
    CalculationStep.DIVIDE -> R.string.home_step_divide
    CalculationStep.PORTION -> R.string.home_step_portion
    CalculationStep.INCREASE -> R.string.home_step_increase
    CalculationStep.DISCOUNT -> R.string.home_step_discount
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HomeCalculationSheet(source: com.halo.runtime.cognition.native.NativeCalculationCard, onDismiss: () -> Unit, onDraft: (String) -> Unit) {
    val language = LocalConfiguration.current.locales[0].language
    val focus = LocalFocusManager.current
    val title = stringResource(R.string.home_calculate_next)
    var step by remember { mutableStateOf(CalculationStep.DIVIDE) }
    var input by remember { mutableStateOf("") }
    val calculation = remember(source, step, input) {
        com.halo.app.data.toolkit.HaloCalcEngine.continueFrom(source.decimal, step, input)
    }
    fun local(value: String) = if (language in listOf("lv", "pl", "ru")) value.replace('.', ',') else value
    val draft = calculation?.expression?.takeIf { it.length <= 120 }?.let {
        when (language) { "ru" -> "Посчитай"; "lv" -> "Aprēķini"; "pl" -> "Oblicz"; else -> "Calculate" } + " " + it
    }
    val percentage = step in setOf(CalculationStep.PORTION, CalculationStep.INCREASE, CalculationStep.DISCOUNT)
    val invalid = input.isNotEmpty() && draft == null
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .semantics { paneTitle = title }.padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(local(source.expression + " = " + source.decimal), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.home_step_hint), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(modifier = Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (choice in CalculationStep.entries) {
                    FilterChip(selected = step == choice, onClick = { step = choice },
                        modifier = Modifier.heightIn(min = 48.dp), label = { Text(stringResource(choice.label)) })
                }
            }
            OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(if (percentage) R.string.home_step_percent else R.string.home_step_number)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                isError = invalid,
                supportingText = if (invalid) {
                    { Text(stringResource(if (step == CalculationStep.DIVIDE && input.replace(',', '.').toDoubleOrNull() == 0.0)
                        R.string.home_step_zero else R.string.home_step_invalid)) }
                } else null)
            if (draft != null) {
                Text(stringResource(R.string.home_search_preview), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Text(local(draft + " = " + requireNotNull(calculation).result.stripTrailingZeros().toPlainString()),
                    style = MaterialTheme.typography.bodyLarge)
            }
            Button(onClick = { draft?.let { focus.clearFocus(); onDraft(it) } }, enabled = draft != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                HaloIcon(R.drawable.ic_workspace_calc, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.home_read_draft_action))
            }
        }
    }
}
