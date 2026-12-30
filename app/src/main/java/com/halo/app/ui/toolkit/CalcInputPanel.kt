package com.halo.app.ui.toolkit

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloVoiceTextActions
import com.halo.app.ui.icons.HaloIcon

@Composable
internal fun CalcHeader(onBack: () -> Unit, editor: CalcEditor?, update: (CalcEditor) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { HaloIcon(R.drawable.halo_ic_back, stringResource(R.string.halo11_tool_back)) }
        Text(stringResource(R.string.halo11_tool_calc_title), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge)
        if (editor != null) {
            IconButton(onClick = { update(editor.undo()) }, enabled = editor.past.isNotEmpty()) {
                HaloIcon(R.drawable.halo_ic_undo, uiText("Undo"))
            }
            IconButton(onClick = { update(editor.redo()) }, enabled = editor.future.isNotEmpty()) {
                HaloIcon(R.drawable.halo_ic_redo, uiText("Redo"))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalcInputPanel(
    editor: CalcEditor, update: (CalcEditor) -> Unit, words: Boolean, child: Boolean,
    saving: Boolean, error: Int, evaluate: () -> Unit, explain: (() -> Unit)?,
    onReview: ((List<CalcHistoryLine>) -> Unit)? = null,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val retry = error == R.string.halo11_tool_calc_tape_failed
    val repeat = remember(editor.text, editor.answer, retry) {
        if (editor.answer != null && !retry) calcRepeat(editor.text) else null
    }
    val enabled = !saving && editor.text.isNotBlank() && !editor.overLimit &&
        (editor.answer == null || repeat != null || retry)
    val action = when {
        retry -> stringResource(R.string.calc_polish_retry)
        repeat != null -> stringResource(R.string.calc_polish_repeat, repeat.label)
        else -> stringResource(R.string.halo11_tool_recalculate)
    }
    val answer = editor.answer?.toBigDecimalOrNull()?.let(HaloCalcEngine::display)
    val preview = remember(editor.text, editor.answer) {
        if (editor.answer == null) calcPreview(editor.text) else null
    }
    fun submit() {
        keyboard?.hide()
        if (enabled) evaluate()
    }
    fun press(token: String) {
        keyboard?.hide()
        update(editor.key(token))
    }
    val issue = if (editor.overLimit) R.string.calc_too_long else error
    HaloVoiceTextActions(text = editor.text, onText = { update(editor.replace(it)) },
        allowLongDictation = true, maxChars = CALC_LIMIT, appendSeparator = " ",
        readText = answer ?: editor.text, readActionLabel = if (answer != null) stringResource(R.string.calc_polish_read)
            else uiText("Read draft aloud"), compactRead = true,
        compactSpeechSetup = true, speechSetupLabel = uiText("Set up voice"),
        fieldContent = { voiceActions ->
            OutlinedTextField(editor.field, { update(editor.input(it)) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text(stringResource(R.string.halo11_tool_calc_input)) },
                isError = editor.overLimit || error == R.string.halo11_tool_calc_invalid,
                trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) { voiceActions() } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                shape = MaterialTheme.shapes.medium)
        })
    if (issue != 0) Text(stringResource(issue), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    if (answer != null || preview != null) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (answer == null) R.string.calc_preview_value else R.string.calc_final_value),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            key(answer, preview) {
                Text(answer ?: preview.orEmpty(), Modifier.weight(1f).horizontalScroll(rememberScrollState()).semantics {
                    if (answer != null) liveRegion = LiveRegionMode.Polite
                }, style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                    color = if (answer != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            if (answer != null && explain != null)
                IconButton(onClick = explain) {
                    HaloIcon(R.drawable.halo_control_formula, stringResource(R.string.halo11_tool_calc_explain))
                }
        }
    }
    if (!words) {
        if (answer == null && preview == null && issue == 0) {
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                Text(stringResource(R.string.calc_preview_hint), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        CalcNumberPad(enabled, editor.text.isNotEmpty(), editor.canClose, action, ::press, clear = {
            keyboard?.hide()
            update(editor.replace(""))
        }, erase = { keyboard?.hide(); update(editor.erase()) }, calculate = ::submit)
    }
    if (answer != null) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (repeat != null || retry) AssistChip(onClick = ::submit, enabled = enabled,
                leadingIcon = { HaloIcon(R.drawable.halo_ic_repeat, null, Modifier.size(18.dp)) },
                label = { Text(action) })
            AssistChip(onClick = { editor.answer?.let { update(editor.replace(it)) } },
                label = { Text(stringResource(R.string.calc_polish_use)) })
            if (!child && onReview != null) AssistChip(
                onClick = { onReview(listOf(CalcHistoryLine(editor.text, answer))) }, enabled = !saving,
                leadingIcon = { HaloIcon(R.drawable.halo_ic_notebook, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(R.string.calc_polish_save)) })
        }
    }
    if (!words) {
        var showFunctions by rememberSaveable { mutableStateOf(false) }
        CalcShortcuts(if (child) null else editor.answer ?: editor.text, showFunctions,
            { showFunctions = true }, compact = true, onUse = { update(editor.replace(it)) })
        if (showFunctions) CalcFunctions({ showFunctions = false }) {
            showFunctions = false
            press(it)
        }
    } else {
        if (answer == null) Button(onClick = ::submit, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.halo11_tool_recalculate))
        }
        Text(stringResource(R.string.calc_try_example), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (resource in listOf(R.string.calc_part_example, R.string.calc_split_example, R.string.calc_sum_example)) {
                val example = stringResource(resource)
                AssistChip(onClick = { update(editor.replace(example)) }, label = { Text(example) })
            }
        }
        if (editor.text.isNotEmpty()) TextButton(onClick = { update(editor.replace("")) }) {
            Text(stringResource(R.string.halo11_tool_calc_clear))
        }
    }
    if (answer == null && explain != null) TextButton(explain) { Text(stringResource(R.string.halo11_tool_calc_explain)) }
    if (child && explain == null) Text(stringResource(R.string.halo11_tool_calc_explain_child),
        style = MaterialTheme.typography.bodySmall)
}

private val keypad = listOf(
    listOf("7", "8", "9", "÷", "erase"),
    listOf("4", "5", "6", "×", "AC"),
    listOf("1", "2", "3", "−", "%"),
    listOf("0", ".", "(", "+", "=")
)

@Composable
private fun CalcNumberPad(enabled: Boolean, editable: Boolean, canClose: Boolean, action: String, press: (String) -> Unit,
    clear: () -> Unit, erase: () -> Unit, calculate: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        keypad.forEach { keys ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                keys.forEach { raw ->
                    val token = if (raw == "(" && canClose) ")" else raw
                    val digit = token.first().isDigit() || token == "."
                    val label = when (token) {
                        "=" -> action
                        "AC" -> stringResource(R.string.halo11_tool_calc_clear)
                        "erase" -> stringResource(R.string.calc_erase)
                        "(" -> stringResource(R.string.calc_group)
                        ")" -> stringResource(R.string.calc_close_group)
                        else -> null
                    }
                    val allowed = when (token) {
                        "erase", "AC" -> editable
                        "=" -> enabled
                        else -> true
                    }
                    val color = when {
                        token == "=" -> scheme.primary
                        digit -> scheme.surfaceContainerHigh
                        else -> scheme.secondaryContainer
                    }
                    Button(onClick = {
                        when (token) {
                            "=" -> calculate()
                            "AC" -> clear()
                            "erase" -> erase()
                            else -> press(token)
                        }
                    }, enabled = allowed, shape = MaterialTheme.shapes.large,
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp)
                            .semantics { if (label != null) contentDescription = label },
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = when {
                            token == "=" -> scheme.onPrimary
                            digit -> scheme.onSurface
                            else -> scheme.onSecondaryContainer
                        })) {
                        if (token == "erase") HaloIcon(R.drawable.halo_ic_backspace, null, Modifier.size(24.dp))
                        else Text(if (token == "(") "( )" else token, maxLines = 1,
                            style = if (token == "AC" || token == "(") MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalcFunctions(close: () -> Unit, press: (String) -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.calc_science), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = close) { HaloIcon(R.drawable.halo_ic_close, uiText("Close")) }
            }
            Text(stringResource(R.string.calc_function_hint), style = MaterialTheme.typography.bodyMedium)
            listOf(listOf("π", "^", ")"), listOf("sqrt(", "abs(", "exp("), listOf("sin(", "cos(", "tan("),
                listOf("ln(", "log(", "e")).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { token ->
                        FilledTonalButton(onClick = { press(token) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(4.dp)) {
                            Text(token.removeSuffix("("), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}
