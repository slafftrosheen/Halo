package com.halo.app.cross

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.language.uiText
import com.halo.app.di.ManualDependencyGraph as Graph
import kotlinx.coroutines.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import com.halo.app.ui.toolkit.HaloRecordAuthority
import com.halo.app.data.workspace.WorkspaceCsv
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

internal fun ledgerCsv(rows: List<BookRow>): String {
    fun literal(text: String) = if (text.trimStart().firstOrNull()?.let { it in "=+-@" } == true) "'$text" else text
    require(rows.all { it.kind == BookKind.EXPENSE } && rows.map { it.currency }.distinct().size == 1)
    return WorkspaceCsv(listOf(listOf("Date","Name","Category","Currency","Amount")) +
        rows.map { listOf(it.day.toString(), literal(it.title), literal(it.category), it.currency, it.amount) }).encode()
}

@Composable
internal fun DailyBookButton(initial: BookKind, receipt: String? = null, toSheet: ((String,String) -> Unit)? = null) {
    if (!Graph.crossToolsAvailable) return
    var opened by remember(receipt) { mutableStateOf(false) }
    val family by Graph.kidsPreferences.enabled.collectAsState()
    val ready by Graph.kidsPreferences.loadedState.collectAsState()
    if (!ready || family) return
    OutlinedButton({ opened = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(uiText(when {
            receipt != null -> "Review expense"
            initial == BookKind.EXPENSE -> "Expenses by month"
            else -> "Habits and belongings"
        }))
    }
    if (opened) BookPanel(initial,receipt,toSheet) { opened = false }
}

@Composable
private fun BookPanel(initial: BookKind, receipt: String?, toSheet: ((String,String) -> Unit)?, close: () -> Unit) {
    val context = LocalContext.current
    val owner = Graph.haloPause
    val auth = remember { runCatching { HaloRecordAuthority.current(owner) }.getOrNull() }
    fun verify() { requireNotNull(auth).verify(context,owner) }
    val scope = rememberCoroutineScope()
    val version by DailyBook.changed.collectAsState()
    var state by remember { mutableStateOf<BookState?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var kind by remember { mutableStateOf(initial) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var edit by remember { mutableStateOf(receipt?.let { text ->
        val guess = receiptGuess(text)
        BookEdit(BookAction.EXPENSE,today,amount = guess.amount,currency = guess.currency,receipt = receiptKey(text))
    }) }
    var delete by remember { mutableStateOf<BookRow?>(null) }
    LaunchedEffect(Unit) {
        while (isActive) {
            if (runCatching { verify() }.isFailure) { close(); break }
            today = LocalDate.now()
            delay(600)
        }
    }
    LaunchedEffect(version,reload) {
        if (busy) return@LaunchedEffect
        if (state != null && state?.version != version && (edit != null || delete != null)) {
            edit = null
            delete = null
            state = null
            failed = true
            return@LaunchedEffect
        }
        try {
            state = DailyBook.access(context.noBackupFilesDir,verify = ::verify)
            failed = false
        } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
    }
    fun submit(change: BookEdit) {
        val expected = state?.version ?: return
        if (busy || failed) return
        busy = true
        failed = false
        scope.launch {
            try {
                state = DailyBook.access(context.noBackupFilesDir,expected,change,::verify)
                if (change.action == BookAction.EXPENSE) month = YearMonth.from(change.day)
                edit = null
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    fun title(value: BookKind) = when(value) {
        BookKind.HABIT -> "Habits"
        BookKind.ITEM -> "Belongings"
        BookKind.EXPENSE -> "Expenses"
    }
    val rows = remember(state,kind,month) { state?.rows.orEmpty().filter {
        it.kind == kind && (kind != BookKind.EXPENSE || YearMonth.from(it.day) == month)
    } }
    val totals = remember(state,month,kind) {
        if (kind == BookKind.EXPENSE) state?.breakdown(month).orEmpty() else emptyMap()
    }
    Dialog({ if (!busy) { if (edit != null && receipt == null) edit = null else close() } },
        properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText(title(kind)), Modifier.weight(1f),style = MaterialTheme.typography.headlineSmall)
                    TextButton(close,enabled = !busy) { Text(uiText("Close")) }
                }
                if (state == null || busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) {
                    Text(uiText("Check the fields and reload before retrying."),color = MaterialTheme.colorScheme.error)
                    TextButton({ state = null; delete = null; reload++ }) { Text(uiText("Reload")) }
                }
                val form = edit
                if (form != null) {
                    BookForm(form,today,busy || failed || state == null,form.receipt.isNotEmpty() && state?.rows?.any { it.receipt == form.receipt } == true, { edit = null }, ::submit)
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BookKind.entries.forEach { tab ->
                            FilterChip(tab == kind,{ kind = tab },label = { Text(uiText(title(tab))) })
                        }
                    }
                    if (kind == BookKind.EXPENSE) Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ month = month.minusMonths(1) },enabled = month > YearMonth.of(1900,1)) { Text("‹  " + uiText("Previous")) }
                        Text(month.toString(),Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
                        TextButton({ month = month.plusMonths(1) },enabled = month < YearMonth.from(today)) { Text(uiText("Next") + "  ›") }
                    }
                    LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (rows.isEmpty() && state != null) item {
                            Text(uiText(when(kind) {
                                BookKind.HABIT -> "Add a habit and tap a day to check in or undo."
                                BookKind.ITEM -> "Keep a location history for keys, equipment and other belongings."
                                BookKind.EXPENSE -> "Add a purchase or review a receipt in Scan."
                            }))
                        }
                        if (kind == BookKind.EXPENSE) {
                            totals.forEach { (currency,groups) ->
                                item {
                                    val total = groups.values.sumOf { it }
                                    Surface(shape = MaterialTheme.shapes.large,color = MaterialTheme.colorScheme.surfaceContainer) {
                                        Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("$currency  ${total.toPlainString()}",style = MaterialTheme.typography.headlineMedium)
                                            groups.entries.sortedByDescending { it.value }.forEach { (category,value) ->
                                                Text("$category  ·  ${value.toPlainString()}")
                                                LinearProgressIndicator(progress = { (value.toDouble()/total.toDouble()).toFloat() },modifier = Modifier.fillMaxWidth())
                                            }
                                            if (toSheet != null) {
                                                val batches = remember(rows,currency) { rows.filter { it.currency == currency }.chunked(400) }
                                                batches.forEachIndexed { index, batch ->
                                                    val suffix = if (batches.size == 1) "" else " · ${index+1}/${batches.size}"
                                                    TextButton({
                                                        val expected = state?.version
                                                        busy = true
                                                        scope.launch {
                                                            try {
                                                                requireNotNull(expected)
                                                                DailyBook.access(context.noBackupFilesDir,expected,verify = ::verify)
                                                                val csv = withContext(Dispatchers.Default) { ledgerCsv(batch) }
                                                                verify()
                                                                toSheet("$month $currency$suffix",csv)
                                                                close()
                                                            } catch (e: CancellationException) { throw e }
                                                            catch (_: Exception) { failed = true }
                                                            finally { busy = false }
                                                        }
                                                    },enabled = !busy && !failed) { Text(uiText("Create sheet") + suffix) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        items(rows,key = { it.id }) { row ->
                            BookItem(row,today,!busy && !failed,::submit,{ edit = it },{ delete = row })
                        }
                    }
                    Button({ edit = BookEdit(BookAction.valueOf(kind.name),today) },Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        enabled = !busy && !failed && state != null) { Text(uiText(when(kind) {
                            BookKind.HABIT -> "Add habit"
                            BookKind.ITEM -> "Add item"
                            BookKind.EXPENSE -> "Add expense"
                        })) }
                }
            }
        }
    }
    delete?.let { target ->
        AlertDialog({ delete = null },properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(uiText("Remove") + " · " + target.title) },text = { Text(uiText("This also removes its history.")) },
            confirmButton = { TextButton({ delete = null; submit(BookEdit(BookAction.REMOVE,today,target.id)) }) { Text(uiText("Remove")) } },
            dismissButton = { TextButton({ delete = null }) { Text(uiText("Cancel")) } })
    }
}

@Composable
internal fun BookItem(row: BookRow,today: LocalDate,enabled: Boolean,save: (BookEdit) -> Unit,
    edit: (BookEdit) -> Unit,remove: () -> Unit) {
    var more by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.title,Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
            TextButton({ more = !more },enabled = enabled) { Text(uiText(if (more) "Less" else "Details")) }
        }
        when (row.kind) {
            BookKind.HABIT -> {
                val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
                Text("${days.count { it in row.checks }} / 7  ·  " + uiText("Last seven days"))
                Row(Modifier.horizontalScroll(rememberScrollState(),reverseScrolling = true),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    days.forEach { date ->
                        val checked = date in row.checks
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.getDefault()),style = MaterialTheme.typography.labelSmall)
                            Surface({ save(BookEdit(if (checked) BookAction.UNCHECK else BookAction.CHECK,date,row.id)) },
                                Modifier.size(48.dp).semantics {
                                    contentDescription = "${row.title} · $date"
                                    selected = checked
                                },shape = CircleShape,enabled = enabled && date >= row.day,
                                border = if (date == today) BorderStroke(2.dp,MaterialTheme.colorScheme.primary) else null,
                                color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh) {
                                Box(contentAlignment = Alignment.Center) { Text(if (checked) "✓" else date.dayOfMonth.toString()) }
                            }
                        }
                    }
                }
                if (more) Text(row.checks.sortedDescending().take(31).joinToString(" · "))
            }
            BookKind.ITEM -> {
                Text(row.moves.last().place,style = MaterialTheme.typography.titleLarge)
                TextButton({ edit(BookEdit(BookAction.MOVE,today,row.id,row.title)) },enabled = enabled) { Text(uiText("Move")) }
                if (more) {
                    row.moves.asReversed().take(50).forEach { Text("${it.date}   ${it.place}") }
                    if (row.moves.size > 1) TextButton({ save(BookEdit(BookAction.UNDO_MOVE,today,row.id)) },enabled = enabled) { Text(uiText("Undo move")) }
                }
            }
            BookKind.EXPENSE -> Text("${row.day}  ·  ${row.category}  ·  ${row.amount} ${row.currency}")
        }
        if (more) TextButton(remove,enabled = enabled) { Text(uiText("Remove"),color = MaterialTheme.colorScheme.error) }
        HorizontalDivider()
    }
}

@Composable
private fun BookForm(initial: BookEdit,today: LocalDate,disabled: Boolean,duplicate: Boolean,cancel: () -> Unit,save: (BookEdit) -> Unit) {
    var draft by remember(initial) { mutableStateOf(initial) }
    var date by remember(initial) { mutableStateOf(initial.day.toString()) }
    val parsed = runCatching { LocalDate.parse(date) }.getOrNull()
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (initial.action == BookAction.MOVE) Text(initial.title)
        else OutlinedTextField(draft.title,{ draft = draft.copy(title = it.take(96)) },Modifier.fillMaxWidth(),
            label = { Text(uiText("Name")) },singleLine = true)
        OutlinedTextField(date,{ date = it.take(10) },Modifier.fillMaxWidth(),label = { Text("YYYY-MM-DD") },
            singleLine = true,isError = parsed == null || parsed > today)
        if (initial.action == BookAction.EXPENSE) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(draft.amount,{ draft = draft.copy(amount = it.take(15)) },Modifier.weight(1f),label = { Text(uiText("Amount")) },singleLine = true)
                OutlinedTextField(draft.currency,{ draft = draft.copy(currency = it.uppercase().take(3)) },Modifier.width(116.dp),label = { Text(uiText("Currency")) },singleLine = true)
            }
            OutlinedTextField(draft.category,{ draft = draft.copy(category = it.take(96)) },Modifier.fillMaxWidth(),label = { Text(uiText("Category")) },singleLine = true)
        } else if (initial.action != BookAction.HABIT) {
            OutlinedTextField(draft.place,{ draft = draft.copy(place = it.take(96)) },Modifier.fillMaxWidth(),label = { Text(uiText("Location")) },singleLine = true)
        }
        if (duplicate) {
            Text(uiText("A receipt with this text is already saved."),color = MaterialTheme.colorScheme.error)
            FilterChip(draft.allowDuplicate,{ draft = draft.copy(allowDuplicate = !draft.allowDuplicate) },
                label = { Text(uiText("Record another purchase")) })
        }
        Button({ if (parsed != null) save(draft.copy(day = parsed)) },Modifier.fillMaxWidth().heightIn(min = 52.dp),
            enabled = !disabled && (!duplicate || draft.allowDuplicate) && parsed != null && parsed <= today && draft.title.isNotBlank() &&
                when (initial.action) {
                    BookAction.HABIT -> true
                    BookAction.EXPENSE -> draft.category.isNotBlank() && draft.amount.isNotBlank() && draft.currency.length == 3
                    else -> draft.place.isNotBlank()
                }) { Text(uiText("Save")) }
        TextButton(cancel,enabled = !disabled) { Text(uiText("Cancel")) }
    }
}
