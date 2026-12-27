package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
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
import androidx.compose.foundation.lazy.itemsIndexed

internal fun correctCaption(lines: List<HaloRecordCaption>,index: Int,original: HaloRecordCaption,value: String): List<HaloRecordCaption> {
    require(lines.getOrNull(index) == original)
    val clean = value.trim().replace(Regex("\\s+")," ")
    require(clean.length in 1..480 && clean.none { it.isISOControl() })
    return lines.toMutableList().apply { set(index,original.copy(text = clean)) }
}

@Composable
internal fun TranscriptDesk(lines: List<HaloRecordCaption>, window: HaloRecordWindow, enabled: Boolean,
    seek: (Int) -> Unit, update: (List<HaloRecordCaption>) -> Unit, range: (HaloRecordWindow) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<Pair<List<HaloRecordCaption>,List<HaloRecordCaption>>?>(null) }
    OutlinedButton({ open = true },enabled = enabled,modifier = Modifier.fillMaxWidth()) { Text(uiText("Edit transcript and range")) }
    if (open) {
        var query by remember { mutableStateOf("") }
        var selected by remember { mutableIntStateOf(-1) }
        var start by remember { mutableStateOf<Int?>(null) }
        var end by remember { mutableStateOf<Int?>(null) }
        val visible = remember(lines,window,query) {
            lines.withIndex().filter { (_,row) -> row.startMs >= window.startMs && row.endMs <= window.endMs &&
                row.text.contains(query,ignoreCase = true) }
        }
        Dialog({ open = false },properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row {
                        TextButton({ open = false }) { Text(uiText("Close")) }
                        val previous = undo
                        TextButton({ previous?.let { update(it.first); undo = null; selected = -1 } },
                            enabled = enabled && previous != null && previous.second == lines) { Text(uiText("Undo edit")) }
                    }
                    Text(uiText("Changes apply to this transcript draft. Export to keep them."),style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(query,{ query = it.take(100); selected = -1 },Modifier.fillMaxWidth(),
                        singleLine = true,label = { Text(uiText("Find in transcript")) })
                    LazyColumn(Modifier.weight(1f)) {
                        if (enabled && visible.isNotEmpty()) item {
                            val excerpt = remember(visible) {
                                buildString {
                                    for (entry in visible) {
                                        if (isNotEmpty()) append('\n')
                                        append(entry.value.text)
                                        if (length > com.halo.app.cross.EXCERPT_LIMIT) break
                                    }
                                }
                            }
                            com.halo.app.cross.InlineDataButton(excerpt, label = "Tools for matching lines")
                        }
                        itemsIndexed(visible,key = { _,row -> row.index }) { _, indexed ->
                            val (index,row) = indexed
                            Row {
                                TextButton({ seek(row.startMs) },enabled = enabled) { Text("▶  " + haloRecordControlClock(row.startMs)) }
                                TextButton({ start = row.startMs },enabled = enabled) { Text(uiText("From")) }
                                TextButton({ end = row.endMs },enabled = enabled) { Text(uiText("To")) }
                            }
                            if (index == selected) {
                                var draft by remember(row) { mutableStateOf(row.text) }
                                OutlinedTextField(draft,{ draft = it.take(480) },Modifier.fillMaxWidth(),maxLines = 6)
                                Row {
                                    TextButton({ selected = -1 }) { Text(uiText("Cancel")) }
                                    FilledTonalButton({
                                        val after = correctCaption(lines,index,row,draft)
                                        update(after)
                                        undo = lines to after
                                        selected = -1
                                    },enabled = enabled && draft.isNotBlank() && draft != row.text &&
                                        draft.none { it.isISOControl() && !it.isWhitespace() }) { Text(uiText("Apply")) }
                                }
                            } else Surface({ selected = index },Modifier.fillMaxWidth(),enabled = enabled) {
                                Text(row.text,Modifier.padding(vertical = 12.dp))
                            }
                            HorizontalDivider()
                        }
                    }
                    if (start != null || end != null) {
                        val from = start ?: window.startMs
                        val to = end ?: window.endMs
                        Text(haloRecordControlClock(from) + " – " + haloRecordControlClock(to))
                        Button({ range(HaloRecordWindow(from,to)); open = false },Modifier.fillMaxWidth(),
                            enabled = enabled && to - from >= 1000) { Text(uiText("Use this range")) }
                    }
                }
            }
        }
    }
}
