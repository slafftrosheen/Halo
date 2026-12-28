package com.halo.app.cross

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal enum class DataMode(val label: String) {
    TEXT("Text"), CSV("CSV"), JSON("JSON"), COLORS("Colors"), CUES("Subtitles")
}

internal fun detectData(source: String): DataMode {
    val sample = source.take(EXCERPT_LIMIT).trimStart()
    return when {
        sample.removePrefix("\uFEFF").startsWith("WEBVTT") ||
            sample.lineSequence().take(2).any { " --> " in it && ':' in it } -> DataMode.CUES
        sample.startsWith("{") || sample.startsWith("[") && sample.trimEnd().endsWith("]") -> DataMode.JSON
        paletteValues(sample).size >= 2 && sample.startsWith("#") -> DataMode.COLORS
        ',' in sample.substringBefore('\n') && '\n' in sample -> DataMode.CSV
        else -> DataMode.TEXT
    }
}

@Composable
internal fun DataWorkbench(source: String, uri: Uri? = null, truncated: Boolean = false,
    initial: DataMode? = null) = key(source,uri,truncated,initial) {
    val sample = remember { source.take(EXCERPT_LIMIT).dropLastWhile { it.isHighSurrogate() } }
    var mode by remember { mutableStateOf(initial ?: detectData(sample)) }
    val partial = truncated || source.length > sample.length
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (initial == null) {
            Strip {
                DataMode.entries.forEach { option ->
                    FilterChip(mode == option,{ mode = option },label = { Text(uiText(option.label)) })
                }
            }
        }
        if (partial) Text(uiText("Preview only. Open a shorter selection to export."),color = MaterialTheme.colorScheme.error)
        key(mode) {
            when (mode) {
                DataMode.TEXT -> TextPassPanel(sample, uri, !partial)
                DataMode.CSV -> LoadExcerpt(sample, { DataGrid.csv(it) }) { TablePanel(it, uri, !partial) }
                DataMode.JSON -> LoadExcerpt(sample, ::reviewJson) { JsonPanel(it, uri, !partial) }
                DataMode.CUES -> LoadExcerpt(sample,::readCues) { cues ->
                    Text("${cues.size}  ·  " + cueClock(cues.minOf { it.startMs }) + " – " + cueClock(cues.maxOf { it.endMs }),
                        style = MaterialTheme.typography.labelLarge)
                    TablePanel(remember(cues) { cueGrid(cues) },uri,!partial,headers = false,kind = "Subtitles")
                }
                DataMode.COLORS -> ColorWorkbench(remember { paletteValues(sample) }, uri, !partial)
            }
        }
    }
}

@Composable
internal fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.CenterVertically,content = content)
}

@Composable
private fun <T: Any> LoadExcerpt(source: String, parse: (String) -> T, content: @Composable (T) -> Unit) {
    val result by produceState<Result<T>?>(null,source) {
        value = withContext(Dispatchers.Default) { runCatching { parse(source) } }
    }
    val data = result?.getOrNull()
    if (data != null) content(data)
    else if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Text(uiText("Check the format or try a smaller selection."),color = MaterialTheme.colorScheme.error)
}

@Composable
private fun TextPassPanel(source: String, uri: Uri?, export: Boolean) {
    var history by remember { mutableStateOf(listOf(source)) }
    val input = history.last()
    var pass by remember { mutableStateOf(TextPass.CLEAN) }
    Strip {
        TextPass.entries.forEach { action ->
            FilterChip(action == pass,{ pass = action },label = { Text(uiText(action.label)) })
        }
    }
    key(input,pass) {
        LoadExcerpt(input,{ cleanExcerpt(it,pass) }) { review ->
            Text("${review.words} ${uiText("words")}  ·  ~${review.minutes} min  ·  " +
                "${review.duplicates} ${uiText("duplicate lines")}",style = MaterialTheme.typography.labelLarge)
            if (pass == TextPass.MASK) {
                Text(uiText("Suggested lines") + " · " + review.privateLines.size)
                Text(uiText("Check the result. Automatic masking can miss details."),color = MaterialTheme.colorScheme.error)
            }
            if (review.result.isBlank()) Text(uiText("No matches"))
            else SelectionContainer { Text(review.result,style = MaterialTheme.typography.bodyMedium) }
            Strip {
                FilledTonalButton({ history = (history + review.result).takeLast(10) },
                    enabled = review.result.isNotBlank() && review.result != input && review.result.length <= EXCERPT_LIMIT) {
                    Text(uiText("Use as input"))
                }
                TextButton({ history = history.dropLast(1) },enabled = history.size > 1) { Text(uiText("Undo")) }
                TextButton({ history = listOf(source) },enabled = input != source) { Text(uiText("Reset")) }
            }
            if (export && review.result.isNotBlank()) {
                ExportCopy(remember(review.result) { review.result.encodeToByteArray() },"Halo-text.txt","text/plain",uri)
            }
        }
    }
}

@Composable
private fun Filter(query: String, update: (String) -> Unit) {
    OutlinedTextField(query,{ update(it.take(80)) },singleLine = true,modifier = Modifier.fillMaxWidth(),
        label = { Text(uiText("Find")) },
        trailingIcon = { if (query.isNotEmpty()) TextButton({ update("") }) { Text(uiText("Reset")) } })
}

@Composable
private fun Page(count: Int, page: Int, change: (Int) -> Unit) {
    if (count > 6) Strip {
        TextButton({ change(page-1) },enabled = page > 0) { Text(uiText("Previous")) }
        Text("${page*6+1}–${minOf(count,page*6+6)} / $count")
        TextButton({ change(page+1) },enabled = (page+1)*6 < count) { Text(uiText("Next")) }
    }
    if (count == 0) Text(uiText("No matches"))
}

@Composable
private fun JsonPanel(review: JsonReview,uri: Uri?,export: Boolean) {
    val table = review.table
    var useTable by remember { mutableStateOf(false) }
    if (table != null) Strip {
        FilterChip(!useTable,{ useTable = false },label = { Text(uiText("Fields")) })
        FilterChip(useTable,{ useTable = true },label = { Text(uiText("Table")) })
    }
    if (table != null && useTable) {
        TablePanel(table,uri,export,headers = false)
        return
    }
    var query by remember { mutableStateOf("") }
    Filter(query) { query = it }
    val entries = remember(query) { review.entries.filter { it.path.contains(query,true) || it.value.contains(query,true) } }
    var page by remember(query) { mutableIntStateOf(0) }
    Page(entries.size,page) { page = it }
    entries.drop(page*6).take(6).forEach { entry ->
        key(entry.path) {
            SelectionContainer {
                Column(Modifier.fillMaxWidth()) {
                    Text(entry.path.ifEmpty { "/" },style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,fontFamily = FontFamily.Monospace)
                    Text(entry.type + "  ·  " + entry.value,style = MaterialTheme.typography.bodyMedium)
                }
            }
            HorizontalDivider()
        }
    }
    if (export) ExportCopy(remember(review) { review.formatted.encodeToByteArray() },
        "Halo-formatted.json","application/json",uri,label = "Save full JSON")
}

@Composable
internal fun TablePanel(table: DataGrid, uri: Uri?, export: Boolean,headers: Boolean = true,kind: String = "Fields",
    initialColumn: Int = 0, skipTotals: Set<Int> = emptySet()) {
    var column by remember { mutableIntStateOf(initialColumn) }
    var order by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var page by remember(query,column,order) { mutableIntStateOf(0) }
    val result by key(table,query,column,order) {
        produceState<Pair<DataGrid,List<String>>?>(null) {
            if (query.isNotEmpty()) delay(100)
            value = withContext(Dispatchers.Default) {
                val filtered = table.view(query,column,order)
                filtered to filtered.summary(column)
            }
        }
    }
    Text(uiText(if (headers) "First row as headers" else kind) + "  ·  ${table.rows.size} × ${table.header.size}",
        style = MaterialTheme.typography.labelLarge)
    Filter(query) { query = it }
    Strip {
        table.header.forEachIndexed { index, title ->
            FilterChip(index == column,{ column = index },label = { Text(title.ifBlank { "#${index+1}" }.take(40),maxLines = 1) })
        }
    }
    Strip {
        listOf("Original order","Ascending","Descending").forEachIndexed { index,label ->
            val sorting = listOf(0,1,-1)[index]
            FilterChip(order == sorting,{ order = sorting },label = { Text(uiText(label)) })
        }
    }
    val (view,stats) = result ?: run { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
    if (stats.isNotEmpty()) {
        val labels = listOf("Total","Average","Min","Max").map { uiText(it) }
        val visibleStats = labels.zip(stats).drop(if (column in skipTotals) 1 else 0)
        Text(visibleStats.joinToString("   ") { (label,value) -> "$label  $value" },
            style = MaterialTheme.typography.titleSmall,color = MaterialTheme.colorScheme.primary)
    }
    Page(view.rows.size,page) { page = it }
    var plot by remember(column) { mutableStateOf(false) }
    var expanded by remember(view,page) { mutableIntStateOf(-1) }
    if (view.rows.isNotEmpty()) {
        val rows = view.rows.drop(page*6).take(6)
        val bars = remember(view,column) { if (stats.isEmpty()) emptyList() else view.bars(column) }
        if (bars.isNotEmpty()) Strip {
            FilterChip(!plot,{ plot = false },label = { Text(uiText("Table")) })
            FilterChip(plot,{ plot = true },label = { Text(uiText("Bar chart")) })
        }
        if (plot && bars.isNotEmpty()) {
            val ink = MaterialTheme.colorScheme.primary
            val zero = MaterialTheme.colorScheme.outline
            rows.forEachIndexed { index, cells ->
                val (axis,end) = bars[page*6+index]
                val title = if (column == 0) "#${page*6+index+1}" else cells.first().take(80)
                Surface({ expanded = if (expanded == index+1) -1 else index+1 },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(8.dp)) {
                        Text(title + "  ·  " + cells[column],style = MaterialTheme.typography.labelLarge)
                        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                            val x = axis*size.width
                            val y = end*size.width
                            drawRect(ink,Offset(minOf(x,y),2f),Size(kotlin.math.abs(y-x),size.height-4f))
                            val origin = x.coerceIn(1f,size.width.coerceAtLeast(2f)-1f)
                            drawLine(zero,Offset(origin,0f),Offset(origin,size.height),2f)
                        }
                    }
                }
            }
        } else Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            (listOf(view.header) + rows).forEachIndexed { index, cells ->
                Row {
                    cells.forEachIndexed { col, value ->
                        val color = when {
                            index == 0 -> MaterialTheme.colorScheme.secondaryContainer
                            col == column -> MaterialTheme.colorScheme.surfaceContainerHigh
                            else -> MaterialTheme.colorScheme.surface
                        }
                        Surface({
                            if (index == 0) column = col else expanded = if (index == expanded) -1 else index
                        },Modifier.width(136.dp).heightIn(min = 48.dp),color = color) {
                            Text(value.take(160),Modifier.padding(10.dp),maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        rows.getOrNull(expanded-1)?.let { row ->
            SelectionContainer { Text(view.header.zip(row).joinToString("\n") { (label,cell) -> "$label  ·  $cell" }) }
        }
    }
    if (export && view.rows.isNotEmpty()) {
        val csv = remember(view) { runCatching { view.safeCsv().encodeToByteArray() }.getOrNull() }
        Text(uiText("Filtered rows only. Formula-like cells are saved as text."),style = MaterialTheme.typography.bodySmall)
        ExportCopy(csv,"Halo-selection.csv","text/csv",uri,label = "Save filtered rows")
    }
}

@Composable
internal fun InlineDataButton(source: String, uri: Uri? = null, truncated: Boolean = false,
    initial: DataMode? = null, label: String = "Text and data") {
    val graph = com.halo.app.di.ManualDependencyGraph
    if (!graph.crossToolsAvailable || source.isBlank()) return
    val ready by graph.kidsPreferences.loadedState.collectAsState()
    val kids by graph.kidsPreferences.enabled.collectAsState()
    if (!ready || kids) return
    key(source,uri,truncated,initial) {
        val palette = remember {
            if (initial == DataMode.COLORS && source.length <= EXCERPT_LIMIT) paletteValues(source) else emptyList()
        }
        var open by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth()) {
            TextButton({ open = !open }) {
                Text(uiText(if (open) "Close" else label) + if (open) "  −" else "  +")
            }
            if (!open && palette.isNotEmpty()) Canvas(Modifier.fillMaxWidth().height(40.dp)) {
                val w = size.width / palette.size
                palette.forEachIndexed { index,color ->
                    drawRect(androidx.compose.ui.graphics.Color(color),Offset(index*w,0f),Size(w+1f,size.height))
                }
            }
            if (open) DataWorkbench(source,uri,truncated,initial)
        }
    }
}
