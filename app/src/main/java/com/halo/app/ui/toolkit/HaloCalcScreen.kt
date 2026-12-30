package com.halo.app.ui.toolkit

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.toolkit.CalcUnit
import com.halo.app.data.toolkit.CalcUnitKind
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.data.toolkit.CurrencyReferenceRates
import com.halo.app.data.toolkit.HaloCurrencyRates
import com.halo.app.data.notebook.NotebookNote
import com.halo.app.data.workspace.WorkspaceDestination
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar
import com.halo.app.ui.workspace.WorkspaceNoteDestination
import com.halo.app.ui.workspace.WorkspaceAskHaloButton
import com.halo.app.ui.workspace.ToolNoteOrigin
import com.halo.app.ui.workspace.markToolOrigin
import com.halo.app.ui.workspace.prepareWorkspaceNoteHandoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class CalcPane(@StringRes val label: Int) {
    KEYS(R.string.halo11_tool_calc_keys),
    WORDS(R.string.halo11_tool_calc_words),
    TAPE(R.string.halo11_tool_calc_tape),
    UNITS(R.string.halo11_tool_calc_convert),
    GRAPH(R.string.halo11_tool_calc_graph),
    MONEY(R.string.editor_calc_money), WORD(R.string.editor_calc_bits), DATES(R.string.editor_calc_dates),
}

internal data class CalcHistoryLine(val input: String, val value: String)

private class CalcTape(context: Context, child: Boolean) {
    private val store = context.getSharedPreferences(if (child) "halo_calc_kids_tape" else "halo_calc_tape", Context.MODE_PRIVATE)

    fun recent(): List<CalcHistoryLine> = synchronized(lock) {
        val rows = JSONArray(store.getString("calculations", "[]"))
        (rows.length() - 1 downTo (rows.length() - historyLimit).coerceAtLeast(0)).map { index ->
            val row = rows.getJSONObject(index)
            CalcHistoryLine(row.getString("input"), row.getString("value"))
        }
    }

    fun append(line: CalcHistoryLine) = synchronized(lock) {
        val stored = JSONArray(store.getString("calculations", "[]"))
        val rows = JSONArray()
        for (index in (stored.length() - historyLimit + 1).coerceAtLeast(0) until stored.length()) rows.put(stored.get(index))
        rows.put(JSONObject().put("input", line.input).put("value", line.value))
        check(store.edit().putString("calculations", rows.toString()).commit())
    }

    private companion object {
        const val historyLimit = 100
        val lock = Any()
    }
}

@Composable
internal fun HaloCalcScreen(onBack: () -> Unit, onOpen: (String) -> Unit, onCoach: (() -> Unit)? = null) {
    val family = ManualDependencyGraph.kidsPreferences
    val child by family.enabled.collectAsStateWithLifecycle()
    val familyReady by family.loadedState.collectAsStateWithLifecycle()
    if (!familyReady) {
        Halo11ToolHeader(R.string.halo11_tool_calc_title, onBack)
        return
    }
    key(child) { CalcWorkspace(child, onBack, onCoach, onOpen) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalcWorkspace(child: Boolean, onBack: () -> Unit, onCoach: (() -> Unit)?, onOpen: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val tape = remember(context, child) { CalcTape(context, child) }
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf(CalcPane.KEYS) }
    val drafts = rememberSaveableStateHolder()
    var editor by rememberSaveable(stateSaver = CalcEditor.Saver) { mutableStateOf(CalcEditor()) }
    val expression = editor.text
    val exactResult = editor.answer
    val resolvedExpression = remember(expression, exactResult) {
        exactResult?.let { runCatching { HaloCalcEngine.calculate(expression.trim()).expression }.getOrNull() }
    }
    var history by remember { mutableStateOf(emptyList<CalcHistoryLine>()) }
    var saving by remember { mutableStateOf(false) }
    var scientific by remember { mutableStateOf(false) }
    var explaining by remember { mutableStateOf(false) }
    var reviewDraft by remember { mutableStateOf<CalcLibraryDraft?>(null) }
    var error by remember { mutableIntStateOf(0) }
    LaunchedEffect(tape) {
        val loaded = withContext(Dispatchers.IO) { runCatching { tape.recent() }.getOrDefault(emptyList()) }
        if (history.isEmpty()) history = loaded
    }

    fun update(next: CalcEditor) {
        if (next.text != editor.text || next.answer != editor.answer) error = 0
        editor = next
    }

    fun write(value: String) = update(editor.replace(value))

    fun evaluate() {
        val input = editor.calculationInput(retry = error == R.string.halo11_tool_calc_tape_failed) ?: return
        if (saving || editor.overLimit || input.isEmpty()) return
        val calculated = try { HaloCalcEngine.calculate(input) }
        catch (_: IllegalArgumentException) { error = R.string.halo11_tool_calc_invalid; return }
        catch (_: ArithmeticException) { error = R.string.halo11_tool_calc_invalid; return }
        editor = editor.evaluated(calcOperand(calculated.result), input)
        error = 0
        saving = true
        scope.launch {
            try {
                history = withContext(Dispatchers.IO) {
                    tape.append(CalcHistoryLine(input, HaloCalcEngine.display(calculated.result)))
                    tape.recent()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (editor.text == input && editor.answer != null) error = R.string.halo11_tool_calc_tape_failed
            }
            finally { saving = false }
        }
    }

    fun explain() {
        if (!child) explaining = true
        else onCoach?.invoke()
    }

    fun select(pane: CalcPane) { selected = pane }
    val resultActions = CalcResultActions({ value ->
        update(editor.useOperand(value))
        select(CalcPane.KEYS)
    }, if (child || saving) null else ({ reviewDraft = it }))
    val tapeLabel = stringResource(R.string.beta_tape_note)
    val review: ((List<CalcHistoryLine>) -> Unit)? = if (child) null else { lines ->
        if (!saving && lines.isNotEmpty()) reviewDraft = calcHistoryDraft(lines, tapeLabel)
    }
    val explanationEnabled = if (child) onCoach != null else exactResult != null
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        val editing = selected == CalcPane.KEYS || selected == CalcPane.WORDS
        CalcHeader(onBack, if (editing) editor else null, ::update)
        val scroll = CalcPane.entries.map { key(it) { rememberScrollState() } }[selected.ordinal]
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
            .padding(vertical = if (editing) 4.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (editing) 6.dp else 10.dp)) {
            when (selected) {
                CalcPane.KEYS, CalcPane.WORDS -> CalcInputPanel(editor, ::update, selected == CalcPane.WORDS,
                    child, saving, error, ::evaluate, if (explanationEnabled) ::explain else null,
                    onReview = review)
                CalcPane.TAPE -> drafts.SaveableStateProvider(selected.name) {
                    CalcTapeContent(history, saving,
                        onReview = review,
                        useNumber = { value -> update(editor.useOperand(value)); select(CalcPane.KEYS) },
                        reuse = { write(it.input); select(CalcPane.KEYS) })
                }
                CalcPane.UNITS -> drafts.SaveableStateProvider(selected.name) {
                    CalcConversion(initial = exactResult?.toBigDecimalOrNull()?.let(::calcOperand) ?: expression,
                        adult = !child, onReview = if (child || saving) null else ({ reviewDraft = it }),
                        useNumber = { value ->
                            write(value)
                            select(CalcPane.KEYS)
                        })
                }
                CalcPane.GRAPH -> drafts.SaveableStateProvider(selected.name) { CalcGraph() }
                CalcPane.MONEY -> drafts.SaveableStateProvider(selected.name) { ExactMoneyPane(exactResult ?: expression, resultActions) }
                CalcPane.WORD -> drafts.SaveableStateProvider(selected.name) { BitWordPane(exactResult ?: expression, resultActions) }
                CalcPane.DATES -> drafts.SaveableStateProvider(selected.name) { DateMathPane(resultActions) }
            }
            if (!child && !saving && (editing || selected == CalcPane.UNITS)) {
                com.halo.app.cross.ScenarioButton(amount = exactResult?.toBigDecimalOrNull()?.toPlainString(),
                    toNote = { title,body -> reviewDraft = CalcLibraryDraft(title,body) })
            }
        }
        fun paneAction(pane: CalcPane) = HaloInstrumentAction({ select(pane) }, selected = selected == pane, paneLabel = pane.label)
        HaloInstrumentBar("calc", mapOf(
            "calc.keys" to paneAction(CalcPane.KEYS),
            "calc.tape" to paneAction(CalcPane.TAPE),
            "calc.words" to paneAction(CalcPane.WORDS),
            "calc.units" to paneAction(CalcPane.UNITS),
            "calc.graph" to paneAction(CalcPane.GRAPH),
            "calc.explain" to HaloInstrumentAction(::explain, enabled = explanationEnabled, unavailableReason = R.string.editor_calc_need_value),
        ) + if (child) emptyMap() else mapOf(
            "calc.scientific" to HaloInstrumentAction({ select(CalcPane.KEYS); scientific = true }, selected = scientific),
            "calc.graphing" to HaloInstrumentAction({ select(CalcPane.GRAPH) }, selected = selected == CalcPane.GRAPH),
            "calc.history_tape" to HaloInstrumentAction({ select(CalcPane.TAPE) }, selected = selected == CalcPane.TAPE),
            "calc.show_steps" to HaloInstrumentAction(::explain, explanationEnabled, unavailableReason = R.string.editor_calc_need_value),
            "calc.money_exact" to paneAction(CalcPane.MONEY),
            "calc.programmer" to paneAction(CalcPane.WORD),
            "calc.date_maths" to paneAction(CalcPane.DATES),
        ), primary = "calc.keys")
    }
    if (!child && scientific) CalcFunctions({ scientific = false }) {
        scientific = false
        update(editor.key(it))
    }
    if (!child) reviewDraft?.let { draft ->
        val pause = ManualDependencyGraph.haloPause
        val paused by pause.state.collectAsStateWithLifecycle()
        val pauseVersion = remember(draft) { paused.version }
        val privacyVersion = remember(draft) { ManualDependencyGraph.privacyModes.revision }
        val family = remember(draft) { runCatching { requireAdultToolkit(context) }.getOrNull() }
        var saved by remember(draft) { mutableStateOf<NotebookNote?>(null) }
        var failed by remember(draft) { mutableStateOf(false) }
        var title by remember(draft) { mutableStateOf(draft.title) }
        var exclude by remember(draft) { mutableStateOf(false) }
        val valid = validCalcTitle(title)
        val enabled = valid && !saving && saved == null
        fun verify() {
            requireAdultToolkit(context, checkNotNull(family))
            check(!pause.isPaused() && pause.state.value.version == pauseVersion)
            check(ManualDependencyGraph.privacyModes.revision == privacyVersion)
        }
        fun save(destination: WorkspaceNoteDestination?) {
            if (saving || saved != null || !validCalcTitle(title) || reviewDraft !== draft) return
            val name = title.trim()
            val excluded = exclude
            if (excluded && destination != null && destination != WorkspaceNoteDestination.NOTES) return
            saving = true
            failed = false
            scope.launch {
                try {
                    var created: NotebookNote? = null
                    // Resolve the Notes route inside the same transaction, even for an in-place save.
                    val route = prepareWorkspaceNoteHandoff(destination ?: WorkspaceNoteDestination.NOTES, ::verify) {
                        draft.keepNote(name, excluded, ManualDependencyGraph.workspaceMediaAiPolicy) { body, noteTitle ->
                            ManualDependencyGraph.notebookUseCases.createNote(body, noteTitle)
                                .markToolOrigin(ToolNoteOrigin.CALC)
                        }.also { created = it }
                    }
                    saved = checkNotNull(created)
                    if (destination != null) {
                        verify()
                        onOpen(route)
                        reviewDraft = null
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true }
                finally { saving = false }
            }
        }
        fun open(note: NotebookNote) {
            if (saving || saved !== note || reviewDraft !== draft) return
            saving = true
            failed = false
            scope.launch {
                try {
                    verify()
                    val route = ManualDependencyGraph.workspaceContinuity.route(note.id, note.revision.toString(), WorkspaceDestination.OPEN)
                    verify()
                    onOpen(route)
                    reviewDraft = null
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true }
                finally { saving = false }
            }
        }
        if (family == null || paused.paused || paused.version != pauseVersion) {
            LaunchedEffect(draft) { reviewDraft = null }
        } else AlertDialog(onDismissRequest = { if (!saving) reviewDraft = null },
            title = {
                Text(stringResource(if (saved == null) R.string.calc_library_review else R.string.calc_library_kept),
                    modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val receipt = saved
                        if (receipt == null) {
                            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), enabled = !saving,
                                singleLine = true, label = { Text(stringResource(R.string.calc_library_title)) },
                                isError = !valid, supportingText = if (valid) null else ({
                                    Text(stringResource(R.string.calc_library_title_invalid, CALC_TITLE_LIMIT))
                                }))
                            draft.calculations?.let { Text(pluralStringResource(R.plurals.beta_tape_review, it, it)) }
                        } else Text(receipt.title, style = MaterialTheme.typography.titleMedium)
                        Text(draft.body, Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                        if (receipt == null) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(exclude, enabled = !saving, role = Role.Checkbox, onValueChange = { exclude = it }),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(exclude, onCheckedChange = null, enabled = !saving)
                                Text(stringResource(R.string.calc_library_exclude))
                            }
                            if (!exclude) WorkspaceAskHaloButton(title.trim(), draft.body,
                                stringResource(if ((draft.calculations ?: 1) > 1) R.string.ask_tool_tape else R.string.ask_tool_result),
                                enabled = enabled, origin = ToolNoteOrigin.CALC) { route -> reviewDraft = null; onOpen(route) }
                            for (destination in WorkspaceNoteDestination.entries) {
                                if (exclude && destination != WorkspaceNoteDestination.NOTES) continue
                                OutlinedButton(onClick = { save(destination) }, enabled = enabled,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Text(stringResource(when (destination) {
                                        WorkspaceNoteDestination.NOTES -> R.string.calc_library_save_notes
                                        WorkspaceNoteDestination.CANVAS -> R.string.calc_library_save_canvas
                                        WorkspaceNoteDestination.STUDY -> R.string.calc_library_save_study
                                    }))
                                }
                            }
                        } else if (exclude) Text(stringResource(R.string.calc_library_excluded))
                    }
                    if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) Text(stringResource(if (saved == null) R.string.beta_tape_failed else R.string.calc_library_open_failed),
                        color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }, confirmButton = {
                val receipt = saved
                Button(onClick = { if (receipt == null) save(null) else open(receipt) },
                    enabled = if (receipt == null) enabled else !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(if (receipt == null) R.string.halo11_tool_keep else R.string.calc_library_open))
                }
            }, dismissButton = {
                TextButton({ reviewDraft = null }, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(if (saved == null) android.R.string.cancel else R.string.halo11_tool_close))
                }
            })
    }
    if (explaining && !child) {
        val result = exactResult?.toBigDecimalOrNull()?.let(HaloCalcEngine::display).orEmpty()
        val stages = remember(resolvedExpression) {
            resolvedExpression?.let { input -> runCatching { HaloCalcEngine.calculate(input).steps }.getOrDefault(emptyList()) }.orEmpty()
        }
        AlertDialog(onDismissRequest = { explaining = false },
            title = { Text(stringResource(R.string.halo11_tool_calc_explain)) },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.halo11_tool_calc_explain_eq, resolvedExpression.orEmpty()))
                if (stages.isEmpty()) Text(stringResource(R.string.halo11_tool_calc_explain_order))
                else stages.forEach { stage -> Text(stage, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)) }
                Text(result, style = MaterialTheme.typography.titleLarge)
                if (!resolvedExpression.isNullOrBlank() && result.isNotBlank()) {
                    WorkspaceAskHaloButton(calcHistoryDraft(listOf(CalcHistoryLine(resolvedExpression, result)), tapeLabel).title,
                        "$resolvedExpression = $result", stringResource(R.string.ask_tool_result),
                        enabled = !saving, origin = ToolNoteOrigin.CALC) { route -> explaining = false; onOpen(route) }
                }
            } },
            confirmButton = { TextButton({ explaining = false }) { Text(stringResource(R.string.halo11_tool_close)) } },
        )
    }
}

@Composable
internal fun Halo11ToolHeader(@StringRes title: Int, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        TextButton(onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.halo11_tool_back)) }
        Text(stringResource(title), style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
internal fun CalcConversion(initial: String, adult: Boolean, onReview: ((CalcLibraryDraft) -> Unit)? = null,
    useNumber: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf(initial) }
    var from by rememberSaveable { mutableStateOf(CalcUnit.M) }
    var to by rememberSaveable { mutableStateOf(CalcUnit.CM) }
    var rate by rememberSaveable { mutableStateOf("") }
    var inputTooLong by rememberSaveable { mutableStateOf(false) }
    var rateTooLong by rememberSaveable { mutableStateOf(false) }
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    var resultDate by rememberSaveable { mutableStateOf<String?>(null) }
    var appliedRate by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val answer = remember { BringIntoViewRequester() }
    // Reveal a submitted answer once. Restoring a pane or browsing equivalents keeps the scroll position.
    var submissions by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var quote by remember { mutableStateOf<CurrencyReferenceRates?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshFailed by remember { mutableStateOf(false) }
    val needsRate = from.kind == CalcUnitKind.CURRENCY && from != to
    val sourceRate = quote?.crossRate(from, to)
    LaunchedEffect(adult) {
        if (adult) quote = HaloCurrencyRates.saved(context)
    }
    fun clearConversion() {
        rate = ""
        rateTooLong = false
        result = null
        failed = false
        refreshFailed = false
    }
    val units = CalcUnit.entries.filter { it.kind == from.kind }
    ConversionMenu(from.kind, CalcUnitKind.entries, R.string.calc_quantity, Modifier.fillMaxWidth(),
        labelFor = { stringResource(it.label) }) { kind ->
        if (kind != from.kind) {
            val pair = kind.defaultPair
            from = pair.first
            to = pair.second
            clearConversion()
        }
    }
    OutlinedTextField(input, {
        inputTooLong = it.length > CALC_LIMIT
        if (!inputTooLong) input = it
        result = null
        failed = false
    }, Modifier.fillMaxWidth(), singleLine = true, isError = inputTooLong,
        label = { Text(stringResource(R.string.calc_amount)) }, placeholder = { Text("12 + 3") })
    if (inputTooLong) Text(stringResource(R.string.calc_too_long), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error)
    if (initial.isNotBlank() && (initial != input || inputTooLong)) {
        TextButton(onClick = { input = initial; inputTooLong = false; result = null; failed = false },
            modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.calc_reuse_input, initial), maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ConversionMenu(from, units, R.string.halo11_tool_calc_from, Modifier.weight(1f), { it.symbol }) {
            if (it == to) to = from
            from = it
            clearConversion()
        }
        ConversionMenu(to, units.filter { it != from }, R.string.halo11_tool_calc_to, Modifier.weight(1f), { it.symbol }) {
            to = it
            clearConversion()
        }
    }
    if (from.kind == CalcUnitKind.STORAGE) {
        Text(stringResource(R.string.calc_storage_hint), style = MaterialTheme.typography.bodySmall)
    }
    TextButton(onClick = {
        val previous = from
        from = to
        to = previous
        clearConversion()
    }, enabled = from != to) { Text(stringResource(R.string.beta_swap_units)) }
    if (needsRate) {
        if (adult) {
            if (sourceRate != null) {
                Text(stringResource(R.string.halo11_calc_ecb_saved, quote?.date.toString(), from.symbol, sourceRate, to.symbol),
                    style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = {
                val family = ManualDependencyGraph.kidsPreferences
                val revision = runCatching { family.adultActionRevision() }.getOrNull() ?: return@TextButton
                refreshing = true
                refreshFailed = false
                scope.launch {
                    try {
                        quote = HaloCurrencyRates.refresh(context) {
                            !ManualDependencyGraph.isHaloPaused() && runCatching { family.requireAdultAction(revision) }.isSuccess
                        }
                        result = null
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { refreshFailed = true }
                    finally { refreshing = false }
                }
            }, enabled = !refreshing && to != CalcUnit.RUB && from != CalcUnit.RUB,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (refreshing) R.string.halo11_calc_ecb_refreshing else R.string.halo11_calc_ecb_refresh))
            }
            if (refreshFailed) Text(stringResource(R.string.halo11_calc_ecb_failed),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (from == CalcUnit.RUB || to == CalcUnit.RUB) {
                Text(stringResource(R.string.halo11_calc_ecb_rub), style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(stringResource(R.string.halo11_tool_calc_manual))
        OutlinedTextField(rate, {
            rateTooLong = it.length > 32
            if (!rateTooLong) rate = it
            result = null
            failed = false
        }, Modifier.fillMaxWidth(), singleLine = true, isError = rateTooLong,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(R.string.halo11_tool_calc_rate, from.symbol, to.symbol)) })
        if (rateTooLong) Text(stringResource(R.string.calc_rate_too_long), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error)
    }
    Button(onClick = {
        focus.clearFocus()
        submissions++
        failed = false
        val reference = rate.isBlank() && needsRate
        resultDate = quote?.date?.toString().takeIf { reference }
        appliedRate = if (needsRate) rate.takeIf(String::isNotBlank)?.trim() ?: sourceRate else null
        result = runCatching { calcOperand(HaloCalcEngine.convert(input, from, to, appliedRate)) }
            .onFailure { failed = true }.getOrNull()
    }, enabled = !inputTooLong && !rateTooLong && input.isNotBlank() && (!needsRate || rate.isNotBlank() || sourceRate != null)) {
        Text(stringResource(R.string.halo11_tool_calc_convert_action))
    }
    result?.let { operand ->
        val value = HaloCalcEngine.display(operand.toBigDecimal())
        val displayed = when {
            !needsRate -> "$value ${to.symbol}"
            resultDate != null -> stringResource(R.string.halo11_calc_ecb_output, value, to.symbol, resultDate.orEmpty())
            else -> stringResource(R.string.halo11_tool_calc_rate_output, value, to.symbol)
        }
        val quantity = stringResource(from.kind.label)
        val source = when {
            !needsRate -> null
            resultDate != null -> stringResource(R.string.calc_library_ecb, resultDate.orEmpty())
            else -> stringResource(R.string.calc_library_manual)
        }
        val draft = if (adult && onReview != null && !refreshing)
            remember(input, from, to, operand, quantity, appliedRate, source) {
                calcConversionDraft(input, from, to, operand, quantity, appliedRate, source)
            } else null
        Box(Modifier.bringIntoViewRequester(answer)) {
            ConversionAnswer(displayed, operand, useNumber,
                onReview = if (draft != null && onReview != null) ({ onReview(draft) }) else null)
        }
        if (!needsRate) ConversionComparison(input, from, to) { choice ->
            to = choice.unit
            result = choice.operand
        }
    }
    if (failed) Text(stringResource(R.string.halo11_tool_calc_invalid),
        Modifier.bringIntoViewRequester(answer).semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error)
    if (submissions > 0 && (result != null || failed)) LaunchedEffect(submissions) {
        withFrameNanos { }
        answer.bringIntoView()
    }
}

private val CalcUnitKind.label: Int
    @StringRes get() = when (this) {
        CalcUnitKind.LENGTH -> R.string.calc_length
        CalcUnitKind.AREA -> R.string.calc_area
        CalcUnitKind.VOLUME -> R.string.calc_volume
        CalcUnitKind.SPEED -> R.string.calc_speed
        CalcUnitKind.MASS -> R.string.calc_mass
        CalcUnitKind.TIME -> R.string.calc_time
        CalcUnitKind.TEMPERATURE -> R.string.calc_temperature
        CalcUnitKind.ENERGY -> R.string.calc_energy
        CalcUnitKind.PRESSURE -> R.string.calc_pressure
        CalcUnitKind.STORAGE -> R.string.calc_storage
        CalcUnitKind.CURRENCY -> R.string.calc_currency
    }

internal val CalcUnitKind.defaultPair: Pair<CalcUnit, CalcUnit>
    get() = when (this) {
        CalcUnitKind.LENGTH -> CalcUnit.M to CalcUnit.CM
        CalcUnitKind.AREA -> CalcUnit.M2 to CalcUnit.FT2
        CalcUnitKind.VOLUME -> CalcUnit.L to CalcUnit.ML
        CalcUnitKind.SPEED -> CalcUnit.KM_H to CalcUnit.M_S
        CalcUnitKind.MASS -> CalcUnit.KG to CalcUnit.LB
        CalcUnitKind.TIME -> CalcUnit.H to CalcUnit.MIN
        CalcUnitKind.TEMPERATURE -> CalcUnit.C to CalcUnit.F
        CalcUnitKind.ENERGY -> CalcUnit.KWH to CalcUnit.KJ
        CalcUnitKind.PRESSURE -> CalcUnit.BAR to CalcUnit.PSI
        CalcUnitKind.STORAGE -> CalcUnit.GB to CalcUnit.MIB
        CalcUnitKind.CURRENCY -> CalcUnit.EUR to CalcUnit.USD
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ConversionMenu(
    selected: T, options: List<T>, @StringRes label: Int, modifier: Modifier,
    labelFor: @Composable (T) -> String, onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(label) + " · " + labelFor(selected), Modifier.weight(1f))
            ExposedDropdownMenuDefaults.TrailingIcon(expanded = open)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem({ Text(labelFor(option)) }, onClick = {
                    open = false
                    if (option != selected) onSelect(option)
                })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalcGraph() {
    var gallery by rememberSaveable { mutableStateOf(false) }
    TextButton({ gallery = !gallery }) { Text(com.halo.app.language.uiText(if (gallery) "Close gallery" else "Interactive examples")) }
    if (gallery) com.halo.app.ui.cards.PlotGallery()
    var comparing by rememberSaveable { mutableStateOf(false) }
    var second by rememberSaveable { mutableStateOf("2*x") }
    var values by rememberSaveable { mutableStateOf(false) }
    var fullRange by rememberSaveable { mutableStateOf(false) }
    var formula by rememberSaveable { mutableStateOf("x^2") }
    var first by rememberSaveable { mutableStateOf("-10") }
    var last by rememberSaveable { mutableStateOf("10") }
    var plotted by rememberSaveable { mutableStateOf(false) }
    var trace by rememberSaveable { mutableIntStateOf(-1) }
    fun invalidate() { plotted = false; trace = -1; values = false }
    val start = first.trim().replace(',', '.').toDoubleOrNull()
    val end = last.trim().replace(',', '.').toDoubleOrNull()
    val validRange = start != null && end != null && abs(start) <= 1_000_000 &&
        abs(end) <= 1_000_000 && end - start >= 1e-6
    val samples = remember(plotted, formula, start, end) {
        if (!plotted || !validRange) emptyList() else try {
            HaloCalcEngine.graph(formula, requireNotNull(start), requireNotNull(end))
        } catch (_: IllegalArgumentException) { emptyList() }
        catch (_: ArithmeticException) { emptyList() }
    }
    val other = remember(samples, comparing, second) {
        if (samples.isEmpty() || !comparing) emptyList() else try {
            HaloCalcEngine.graph(second, requireNotNull(start), requireNotNull(end), samples.size)
        } catch (_: IllegalArgumentException) { emptyList() }
        catch (_: ArithmeticException) { emptyList() }
    }
    OutlinedTextField(formula, { formula = it.take(180); invalidate() }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.halo11_tool_calc_formula)) },
        isError = plotted && validRange && samples.isEmpty())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("x^2", "sin(x)", "1/x").forEach { example ->
            FilterChip(selected = formula == example, label = { Text(example) },
                onClick = { if (formula != example) { formula = example; invalidate() } })
        }
    }
    FilterChip(comparing, { comparing = !comparing; invalidate() }, label = { Text(stringResource(R.string.editor_calc_compare)) })
    if (comparing) OutlinedTextField(second, { second = it.take(180); invalidate() }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.editor_calc_second)) },
        isError = plotted && validRange && other.isEmpty())
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(first, { first = it.take(16); invalidate() }, Modifier.weight(1f), singleLine = true,
            isError = plotted && !validRange,
            label = { Text(stringResource(R.string.halo11_tool_calc_min)) })
        OutlinedTextField(last, { last = it.take(16); invalidate() }, Modifier.weight(1f), singleLine = true,
            isError = plotted && !validRange,
            label = { Text(stringResource(R.string.halo11_tool_calc_max)) })
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { plotted = true; trace = -1 }, enabled = formula.isNotBlank() && (!comparing || second.isNotBlank())) {
            Text(stringResource(R.string.halo11_tool_calc_plot))
        }
        if (first != "-10" || last != "10") TextButton(onClick = {
            first = "-10"; last = "10"; invalidate()
        }) { Text(stringResource(R.string.calc_reset_range)) }
    }
    if (samples.isNotEmpty() && (!comparing || other.isNotEmpty())) {
        val point = trace.takeIf { it in samples.indices } ?: (samples.size / 2)
        val selected = samples[point]
        val label = stringResource(R.string.halo11_tool_calc_graph_summary, formula) + if (comparing) " · $second" else ""
        if (comparing) {
            Text("━   y = $formula", color = MaterialTheme.colorScheme.primary)
            Text("┄   y₂ = $second", color = MaterialTheme.colorScheme.tertiary)
        }
        CalcGraphCanvas(samples, other, fullRange, point, { trace = it }, label)
        Slider(point.toFloat(), { trace = it.roundToInt() }, valueRange = 0f..samples.lastIndex.toFloat(),
            modifier = Modifier.semantics { contentDescription = formula })
        val missing = stringResource(R.string.halo11_tool_calc_missing_y)
        fun display(value: Double?) = value?.toBigDecimal()?.let(HaloCalcEngine::display) ?: missing
        Text(stringResource(R.string.halo11_tool_calc_trace, display(selected.x), display(selected.y)))
        if (comparing) Text("y₂ = ${display(other[point].y)}", color = MaterialTheme.colorScheme.tertiary)
        Text(stringResource(R.string.halo11_tool_calc_tap_trace), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.editor_calc_graph_note), style = MaterialTheme.typography.bodySmall)
        com.halo.app.ui.instruments.EditorStrip {
            FilterChip(fullRange, { fullRange = !fullRange }, label = { Text(stringResource(R.string.editor_calc_all_y)) })
            FilterChip(values, { values = !values }, label = { Text(stringResource(R.string.editor_calc_graph_values)) })
        }
        com.halo.app.ui.cards.PlotSheet(remember(samples) { samples.map { it.x to it.y } },
            remember(other) { other.map { it.y } })
        if (values) {
            Row {
                Text("x", Modifier.weight(1f))
                Text("y", Modifier.weight(1f))
                if (comparing) Text("y₂", Modifier.weight(1f))
            }
            com.halo.app.ui.instruments.EditorResultPage(samples.indices.toList()) { i ->
                Surface(selected = i == point, onClick = { trace = i }, shape = MaterialTheme.shapes.medium,
                    color = if (i == point) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(display(samples[i].x), Modifier.weight(1f))
                        Text(display(samples[i].y), Modifier.weight(1f))
                        if (comparing) Text(display(other[i].y), Modifier.weight(1f))
                    }
                }
            }
        }
    } else if (plotted) Text(stringResource(if (validRange) R.string.halo11_tool_calc_invalid else R.string.calc_invalid_range),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun CalcGraphCanvas(samples: List<HaloCalcEngine.Sample>, other: List<HaloCalcEngine.Sample>,
                            fullRange: Boolean, selected: Int, onSelect: (Int) -> Unit, label: String) {
    val axis = MaterialTheme.colorScheme.outline
    val ink = MaterialTheme.colorScheme.primary
    val secondInk = MaterialTheme.colorScheme.tertiary
    val ys = remember(samples, other) { (samples + other).mapNotNull { it.y }.sorted() }
    val edge = if (fullRange) 0 else ys.size / 40
    val low = ys[edge]
    val high = ys[ys.lastIndex - edge]
    val fit = maxOf(abs(high), abs(low), 1e-300)
    val lowNormalized = low / fit
    val range = high / fit - lowNormalized
    val current by rememberUpdatedState(onSelect)
    Canvas(Modifier.fillMaxWidth().height(210.dp).semantics { contentDescription = label }
        .pointerInput(samples.size) {
            detectTapGestures { offset ->
                current((offset.x / size.width * samples.lastIndex).roundToInt().coerceIn(samples.indices))
            }
        }) {
        fun x(index: Int) = size.width * index / samples.lastIndex
        fun y(value: Double) = if (range <= 1e-14) size.height / 2
            else (size.height * (1 - (value / fit - lowNormalized) / range)).toFloat()
        for (i in 1 until 5) {
            val xGuide = size.width * i / 5
            val yGuide = size.height * i / 5
            drawLine(axis.copy(alpha = .18f), Offset(xGuide, 0f), Offset(xGuide, size.height))
            drawLine(axis.copy(alpha = .18f), Offset(0f, yGuide), Offset(size.width, yGuide))
        }
        if (0.0 in low..high) drawLine(axis, Offset(0f, y(0.0)), Offset(size.width, y(0.0)))
        val zero = -samples.first().x / (samples.last().x - samples.first().x)
        if (zero in 0.0..1.0) {
            val x0 = (size.width * zero).toFloat()
            drawLine(axis, Offset(x0, 0f), Offset(x0, size.height))
        }
        drawLine(axis, Offset(x(selected), 0f), Offset(x(selected), size.height))
        fun curve(series: List<HaloCalcEngine.Sample>, paint: androidx.compose.ui.graphics.Color, dashed: Boolean) {
            for (index in 1..series.lastIndex) {
                val before = series[index - 1].y
                val after = series[index].y
                if (before == null || after == null || dashed && index % 6 >= 4) continue
                val start = y(before)
                val end = y(after)
                if (start in 0f..size.height && end in 0f..size.height && abs(start - end) < size.height * .7f)
                    drawLine(paint, Offset(x(index - 1), start), Offset(x(index), end), strokeWidth = 2.dp.toPx())
            }
            series[selected].y?.let { y(it) }?.takeIf { it in 0f..size.height }?.let { dot ->
                if (dashed) drawCircle(paint, radius = 7.dp.toPx(), center = Offset(x(selected), dot),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                else drawCircle(paint, radius = 4.dp.toPx(), center = Offset(x(selected), dot))
            }
        }
        curve(samples, ink, false)
        if (other.isNotEmpty()) curve(other, secondInk, true)
    }
}
