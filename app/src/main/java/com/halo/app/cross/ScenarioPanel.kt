package com.halo.app.cross

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.toolkit.HaloRecordAuthority
import com.halo.cognition.language.ScenarioKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val ScenarioKind.title get() = when (this) {
    ScenarioKind.DISPLAY -> "Screen check and light"
    ScenarioKind.DICE -> "Dice odds"
    ScenarioKind.MILESTONE -> "Milestones"
    ScenarioKind.PACE -> "Reading time"
    ScenarioKind.ELEMENT -> "Periodic table"
    ScenarioKind.SPLIT -> "Split a bill"
    ScenarioKind.DATES -> "Date calculator"
    ScenarioKind.LOAN -> "Loan estimate"
}

@Composable
internal fun canUseScenarios(): Boolean {
    if (!Graph.crossToolsAvailable) return false
    val ready by Graph.kidsPreferences.loadedState.collectAsState()
    val child by Graph.kidsPreferences.enabled.collectAsState()
    val paused by Graph.haloPause.state.collectAsState()
    return ready && !child && Graph.haloPause.remaining(paused) == 0L
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScenarioButton(receipt: String? = null,day: LocalDate? = null,amount: String? = null,
    toSheet: ((String,String) -> Unit)? = null, onDate: ((LocalDate) -> Unit)? = null,
    toNote: ((String,String) -> Unit)? = null) {
    if (!canUseScenarios()) return
    var open by remember(day,receipt) { mutableStateOf(false) }
    val start = if (day != null) ScenarioKind.DATES else ScenarioKind.SPLIT
    val title = uiText(if (day != null || receipt != null) start.title else "Calculators and study")
    OutlinedButton({ open = true },Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(title) }
    if (!open) return
    val context = LocalContext.current
    val grant = remember { runCatching { HaloRecordAuthority.current(Graph.haloPause) }.getOrNull() }
    var blocked by remember { mutableStateOf(false) }
    fun accept(action: () -> Unit) {
        try {
            requireNotNull(grant).verify(context,Graph.haloPause)
            action()
            open = false
        } catch (_: Exception) { blocked = true }
    }
    val today = remember { LocalDate.now() }
    val guess = remember(receipt) { receipt?.let(::receiptGuess) }
    var mode by remember { mutableStateOf(start) }
    var piano by remember { mutableStateOf(false) }
    val all = day == null && receipt == null
    val states = remember {
        val currency = guess?.currency ?: "EUR"
        val value = guess?.amount ?: amount.orEmpty().takeIf { it.length <= 15 }.orEmpty()
        mutableStateMapOf(
            ScenarioKind.MILESTONE to listOf((day ?: today).toString(),today.toString()),
            ScenarioKind.DICE to listOf("2","6","7"),
            ScenarioKind.PACE to listOf("600","120"),
            ScenarioKind.ELEMENT to listOf("Fe"),
            ScenarioKind.DISPLAY to listOf("FFFFFF"),
            ScenarioKind.SPLIT to listOf(value,currency,"2","0"),
            ScenarioKind.LOAN to listOf(value,currency,"","12","0"),
            ScenarioKind.DATES to listOf(minOf(day ?: today,today).toString(),
                (if (day == null) today.plusDays(7) else maxOf(day,today)).toString(),"false"))
    }
    val scroll = rememberScrollState()
    LaunchedEffect(mode,piano) { scroll.scrollTo(0) }
    Dialog({ open = false },properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText(if (piano) "Piano" else mode.title),Modifier.weight(1f),style = MaterialTheme.typography.titleLarge)
                    TextButton({ open = false }) { Text(uiText("Close")) }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (receipt == null) {
                        val options = if (all) ScenarioKind.entries else listOf(ScenarioKind.DATES,ScenarioKind.MILESTONE)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { option ->
                                FilterChip(!piano && mode == option,{ piano = false; mode = option },label = { Text(uiText(option.title)) })
                            }
                            if (all) FilterChip(piano,{ piano = true },label = { Text(uiText("Piano")) })
                        }
                    }
                    if (receipt != null) Text(uiText("Check the scanned total and currency. No expense has been saved."))
                    if (blocked) Text(uiText("Check access and reopen this calculation."),color = MaterialTheme.colorScheme.error)
                    if (piano) PitchKeys("C4") else key(mode) {
                        ScenarioPanel(mode,states.getValue(mode),{ states[mode] = it },
                            toSheet = toSheet?.let { save -> { name,csv -> accept { save(name,csv) } } },
                            onDate = onDate?.let { visit -> { date -> accept { visit(date) } } },
                            toNote = toNote?.let { save -> { name,body -> accept { save(name,body) } } })
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScenarioCard(kind: ScenarioKind,seed: List<String>) = key(kind,seed) {
    var values by remember { mutableStateOf(seed) }
    Surface(Modifier.fillMaxWidth(),shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiText(kind.title),Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
                TextButton({ values = seed },enabled = values != seed) { Text(uiText("Reset")) }
            }
            ScenarioPanel(kind,values,{ values = it })
        }
    }
}

@Composable
private fun ScenarioPanel(kind: ScenarioKind,fields: List<String>,update: (List<String>) -> Unit,
    toSheet: ((String,String) -> Unit)? = null, onDate: ((LocalDate) -> Unit)? = null,
    toNote: ((String,String) -> Unit)? = null) {
    val title = uiText(kind.title)
    fun set(index: Int,value: String) {
        if (value.length <= 18) update(fields.toMutableList().apply { this[index] = value })
    }
    val labels = when (kind) {
        ScenarioKind.MILESTONE -> listOf("Event date","As of")
        ScenarioKind.DICE -> listOf("Dice","Sides","Target sum")
        ScenarioKind.PACE -> listOf("Words","Words per minute")
        ScenarioKind.DISPLAY -> listOf("RRGGBB")
        ScenarioKind.ELEMENT -> listOf("Symbol, name or number")
        ScenarioKind.SPLIT -> listOf("Amount","Currency","People","Tip %")
        ScenarioKind.LOAN -> listOf("Principal","Currency","Annual rate %","Months","Extra per month")
        ScenarioKind.DATES -> listOf("Start","End","Include end date")
    }.map { uiText(it) }
    @Composable fun field(index: Int,modifier: Modifier) {
        val code = kind.fields[index] == "currency"
        val date = kind == ScenarioKind.DATES || kind == ScenarioKind.MILESTONE
        val whole = kind.fields[index] in setOf("months","people","words","wpm","dice","sides","target")
        val type = when {
            code || date || kind == ScenarioKind.DISPLAY || kind == ScenarioKind.ELEMENT -> KeyboardType.Ascii
            whole -> KeyboardType.Number
            else -> KeyboardType.Decimal
        }
        OutlinedTextField(fields[index],{ input ->
            val value = if (code) input.uppercase().take(3) else input
            set(index,value)
        },modifier,singleLine = true,keyboardOptions = KeyboardOptions(keyboardType = type,
            capitalization = if (code) KeyboardCapitalization.Characters else KeyboardCapitalization.None),
            label = { Text(labels[index]) },placeholder = { if (date) Text("YYYY-MM-DD") })
    }
    val large = LocalDensity.current.fontScale > 1.18f
    if (kind == ScenarioKind.DISPLAY) {
        field(0,Modifier.fillMaxWidth())
        ScreenSwatches { set(0,it) }
    } else if (kind == ScenarioKind.ELEMENT) {
        field(0,Modifier.fillMaxWidth())
        PeriodicPicker(fields.single()) { set(0,it) }
    } else if (kind == ScenarioKind.MILESTONE || kind == ScenarioKind.DICE || kind == ScenarioKind.PACE) {
        labels.indices.forEach { field(it,Modifier.fillMaxWidth()) }
        if (kind == ScenarioKind.MILESTONE) {
            Text(uiText("February 29 falls on February 28 in shorter years."),style = MaterialTheme.typography.bodySmall)
        }
    } else if (kind == ScenarioKind.DATES) {
        field(0,Modifier.fillMaxWidth())
        field(1,Modifier.fillMaxWidth())
        FilterChip(fields[2] == "true",{ set(2,(fields[2] != "true").toString()) },label = { Text(labels[2]) })
        Text(uiText("Monday to Friday. Holidays are counted as weekdays."),style = MaterialTheme.typography.bodySmall)
    } else {
        if (large) labels.indices.forEach { field(it,Modifier.fillMaxWidth()) }
        else {
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                field(0,Modifier.weight(1f))
                field(1,Modifier.width(110.dp))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                field(2,Modifier.weight(1f))
                field(3,Modifier.weight(1f))
            }
            if (kind == ScenarioKind.LOAN) field(4,Modifier.fillMaxWidth())
        }
        if (kind == ScenarioKind.LOAN) Text(uiText("Fixed annual rate divided by 12. No fees. Final payment adjusts for rounding."),
            style = MaterialTheme.typography.bodySmall)
    }
    if (fields.any { it.isBlank() }) return
    val result by key(fields) {
        produceState<Result<ScenarioResult>?>(null) {
            delay(100)
            value = withContext(Dispatchers.Default) { runCatching { scenarioResult(kind,fields) } }
        }
    }
    val calculated = result?.getOrNull()
    if (calculated == null) {
        if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else Text(uiText(when (kind) {
            ScenarioKind.DISPLAY -> "Use six digits, for example FFE2B8."
            ScenarioKind.ELEMENT -> "Try Fe, iron or 26."
            ScenarioKind.PACE -> "Use 1–100000 words and 40–400 words per minute."
            ScenarioKind.MILESTONE -> "Use YYYY-MM-DD for both dates."
            ScenarioKind.DICE -> "Use 1–8 dice, 2–20 sides and a possible sum."
            ScenarioKind.LOAN -> "Check currency, payment, rate (0–100%) and term (1–600 months)."
            ScenarioKind.SPLIT -> "Check the amount, currency, people (1–99) and tip (0–100%)."
            ScenarioKind.DATES -> "Use YYYY-MM-DD. Choose up to 3660 days in order."
        }),color = MaterialTheme.colorScheme.error)
        return
    }
    val summary = calculated.values.map { (name,value) -> uiText(name) to value }
    Surface(Modifier.fillMaxWidth(),shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(summary.first().first,style = MaterialTheme.typography.labelLarge)
            Text(summary.first().second,style = MaterialTheme.typography.headlineSmall)
            summary.drop(1).forEach { (name,value) ->
                Text("$name   ·   $value",style = MaterialTheme.typography.bodyMedium)
            }
            val ratio = calculated.ratio
            val parts = calculated.parts
            if (ratio != null && parts != null) {
                val ink = MaterialTheme.colorScheme.primary
                val track = MaterialTheme.colorScheme.tertiaryContainer
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    drawRect(track)
                    drawRect(ink,Offset.Zero,Size(size.width*ratio,size.height))
                }
                Text(uiText(parts.first) + "  " + kotlin.math.round(ratio*100).toInt() + "%   ·   " +
                    uiText(parts.second) + "  " + (100-kotlin.math.round(ratio*100).toInt()) + "%",
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (kind == ScenarioKind.DISPLAY) ShowPatch(fields.single())
    if (kind == ScenarioKind.DICE) key(fields) { DiceTrial(fields) }
    if (kind == ScenarioKind.MILESTONE && onDate != null) {
        FilledTonalButton({ onDate(LocalDate.parse(calculated.table.rows.first().first())) },Modifier.fillMaxWidth()) {
            Text(uiText("Show next date in Planner"))
        }
    }
    if (kind == ScenarioKind.DATES && onDate != null) {
        FilledTonalButton({ onDate(LocalDate.parse(fields[1])) },Modifier.fillMaxWidth()) { Text(uiText("Show end date in Planner")) }
    }
    val note = (labels.zip(fields) + summary).joinToString("\n") { (label,value) -> "$label  ·  $value" }
    if (toNote != null) OutlinedButton({ toNote(title,note) },Modifier.fillMaxWidth()) { Text(uiText("Review as note")) }
    if (calculated.table.rows.isEmpty()) return
    val data = calculated.table
    val localized = data.header.map { uiText(it) }
    val table = remember(data,localized) { data.copy(header = localized) }
    var details by remember { mutableStateOf(false) }
    val action = uiText(when (kind) {
        ScenarioKind.DISPLAY -> "RGB"
        ScenarioKind.ELEMENT -> "Explore this period"
        ScenarioKind.MILESTONE -> "Upcoming dates"
        ScenarioKind.PACE -> "Practice cues"
        ScenarioKind.DICE -> "All totals"
        ScenarioKind.LOAN -> "Payment schedule"
        ScenarioKind.DATES -> "By month"
        ScenarioKind.SPLIT -> "Individual shares"
    })
    OutlinedButton({ details = !details },Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(if (details) uiText("Less") else "$action  ·  ${data.rows.size}")
    }
    if (toSheet != null) {
        Button({ toSheet(title,table.safeCsv()) },Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(uiText("Create full sheet"))
        }
    }
    if (details) key(table) {
        TablePanel(table,null,true,headers = false,kind = "Table",initialColumn = calculated.chartColumn,
            skipTotals = when (kind) {
                ScenarioKind.LOAN -> setOf(0,4)
                ScenarioKind.DISPLAY, ScenarioKind.ELEMENT, ScenarioKind.PACE, ScenarioKind.MILESTONE -> data.header.indices.toSet()
                else -> setOf(0)
            })
    }
}

/** Keep native responses plain text. Reconstruct controls only for an exact, recomputed receipt. */
@Composable
internal fun NativeScenarioCard(question: String?,receipt: String) {
    if (question == null || !canUseScenarios()) return
    val request = remember(question) { com.halo.cognition.language.ScenarioRequest.parse(question) } ?: return
    val kind = request.kind
    val fields = kind.fields.map { request.arguments.getValue(it) }
    key(question,receipt) {
        val matches by produceState(false) {
            value = withContext(Dispatchers.Default) {
                runCatching { scenarioResult(kind,fields).summary(kind) == receipt.trim() }.getOrDefault(false)
            }
        }
        if (matches) ScenarioCard(kind,fields)
    }
}

@Composable
private fun PeriodicPicker(raw: String,choose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selection = elements.find { it.symbol.equals(raw,true) || it.name.equals(raw,true) || it.z.toString() == raw }
    Strip {
        OutlinedButton({ open = !open }) { Text(uiText(if (open) "Hide elements" else "All 118 elements")) }
        TextButton({ choose(elements[requireNotNull(selection).z-2].symbol) },enabled = selection != null && selection.z > 1) { Text(uiText("Previous")) }
        TextButton({ choose(elements[requireNotNull(selection).z].symbol) },enabled = selection != null && selection.z < 118) { Text(uiText("Next")) }
    }
    if (!open) return
    val groups = remember { elements.associateBy { it.row to it.column } }
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        for (row in 1..9) {
            if (row == 8) Spacer(Modifier.height(10.dp))
            Row {
                for (col in 1..18) {
                    val element = groups[row to col]
                    if (element == null) Spacer(Modifier.width(56.dp))
                    else {
                        val active = selection == element
                        val color = when {
                            active -> MaterialTheme.colorScheme.primary
                            row > 7 -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                        Surface(Modifier.width(56.dp).padding(2.dp)
                            .selectable(active) { choose(element.symbol) }
                            .semantics { contentDescription = "${element.z} ${element.name}" },
                            color = color,shape = MaterialTheme.shapes.small) {
                            Column(Modifier.heightIn(min = 50.dp).padding(2.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(element.z.toString(),style = MaterialTheme.typography.labelSmall)
                                Text(element.symbol,style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiceTrial(values: List<String>) {
    var rolls by remember { mutableStateOf(emptyList<List<Int>>()) }
    Strip {
        FilledTonalButton({
            val trial = List(values[0].toInt()) { (1..values[1].toInt()).random() }
            rolls = (listOf(trial)+rolls).take(6)
        }) { Text(uiText("Roll dice")) }
        TextButton({ rolls = emptyList() },enabled = rolls.isNotEmpty()) { Text(uiText("Clear rolls")) }
    }
    rolls.forEachIndexed { index,roll ->
        Text(roll.joinToString(" + ") + " = " + roll.sum(),
            style = if (index == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
            color = if (roll.sum() == values[2].toInt()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}
