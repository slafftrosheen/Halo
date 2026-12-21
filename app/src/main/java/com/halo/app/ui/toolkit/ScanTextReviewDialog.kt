package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.launch

internal const val SCAN_NOTE_SAVE_ERROR = "Could not save the reviewed text. Try again."

internal class ScanReviewEdits(source: String, suggestion: String) {
    val original = source.take(MAX_REVIEWED_SCAN_TEXT).trimEnd { it.isHighSurrogate() }
    val originalTitle = suggestion
    var text by mutableStateOf(TextFieldValue(original))
    var title by mutableStateOf(originalTitle)
    private var previous by mutableStateOf<TextFieldValue?>(null)
    val canUndo get() = previous != null

    fun edit(value: TextFieldValue) {
        if (value.text != text.text) previous = text.copy(composition = null)
        text = value
    }

    fun undo() {
        text = previous ?: return
        previous = null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanTextReviewDialog(source: String, paper: ScanPaperText?, edits: ScanReviewEdits, saving: Boolean, saveError: Boolean,
    canAsk: Boolean, verifyAsk: () -> Boolean, onAskOpen: (String) -> Unit,
    onDismiss: () -> Unit, onSave: (String, String?) -> Unit) {
    var showSearch by remember(source) { mutableStateOf(false) }
    var query by remember(source) { mutableStateOf("") }
    val editorFocus = remember { FocusRequester() }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(uiText("Review scan text")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (paper?.unreadablePages?.let { it > 0 } == true)
                    Text(uiText("Unreadable pages · %d", paper.unreadablePages), style = MaterialTheme.typography.bodySmall)
                if (paper?.truncated == true || source.length > MAX_REVIEWED_SCAN_TEXT)
                    Text(uiText("Only the first 16,000 characters are shown here."), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(edits.title, { edits.title = it.take(MAX_SCAN_NOTE_TITLE).trimEnd { char -> char.isHighSurrogate() } }, singleLine = true, enabled = !saving,
                    modifier = Modifier.fillMaxWidth(), label = { Text(uiText("Note title")) })
                if (showSearch) {
                    val matches = remember(edits.text.text, query) { scanReviewMatches(edits.text.text, query) }
                    OutlinedTextField(query, { query = it.take(150) }, label = { Text(uiText("Find in scan")) },
                        modifier = Modifier.fillMaxWidth(), enabled = !saving, singleLine = true,
                        supportingText = if (query.isNotBlank() && matches.isEmpty()) ({ Text(uiText("No matches")) }) else null)
                    if (matches.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (previous in listOf(true, false)) {
                                IconButton(enabled = !saving, onClick = {
                                    val range = scanReviewMove(matches, edits.text.selection, previous) ?: return@IconButton
                                    editorFocus.requestFocus()
                                    edits.text = edits.text.copy(selection = range, composition = null)
                                }) {
                                    HaloIcon(if (previous) HaloGlyph.PREVIOUS else HaloGlyph.NEXT,
                                        if (previous) stringResource(R.string.scan_review_previous) else uiText("Next match"))
                                }
                            }
                            val current = matches.indexOf(edits.text.selection) + 1
                            Text(if (current > 0) "$current / ${matches.size}" else stringResource(R.string.scan_review_matches, matches.size),
                                modifier = Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                val tooLong = edits.text.text.length > MAX_REVIEWED_SCAN_TEXT
                OutlinedTextField(edits.text, edits::edit,
                    modifier = Modifier.fillMaxWidth().focusRequester(editorFocus),
                    isError = tooLong,
                    supportingText = if (tooLong) ({ Text(stringResource(R.string.scan_review_limit, MAX_REVIEWED_SCAN_TEXT)) }) else null,
                    label = { Text(uiText("Recognized text")) }, minLines = 3, maxLines = if (showSearch) 5 else 7, enabled = !saving)
                if (saveError) Text(uiText(SCAN_NOTE_SAVE_ERROR), color = MaterialTheme.colorScheme.error)
                if (canAsk) {
                    val range = edits.text.selection
                    val text = scanAskText(edits.text.text, range)
                    val title = edits.title.trim().ifBlank { stringResource(R.string.toolkit_scan) }
                    com.halo.app.ui.workspace.WorkspaceAskHaloButton(
                        title, text, stringResource(if (range.collapsed) R.string.ask_tool_scan else R.string.ask_tool_selection),
                        enabled = !saving && text.length <= MAX_REVIEWED_SCAN_TEXT,
                        sourceKind = com.halo.app.data.notebook.WorkspaceSource.DEVICE_CAPTURE,
                        origin = com.halo.app.ui.workspace.ToolNoteOrigin.SCAN,
                        verifySource = { verifyAsk() && scanAskText(edits.text.text, edits.text.selection) == text },
                        onOpen = onAskOpen)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val text = edits.text.text
                        scope.launch { clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("Scan text", text))) }
                    }, enabled = !saving && edits.text.text.isNotBlank()) { Text(uiText("Copy text")) }
                    TextButton(onClick = { showSearch = !showSearch }, enabled = !saving) {
                        Text(uiText(if (showSearch) "Hide search" else "Find text"))
                    }
                    if (edits.canUndo) TextButton(onClick = edits::undo, enabled = !saving) { Text(uiText("Undo")) }
                    if (edits.text.text != edits.original) TextButton(onClick = { edits.edit(TextFieldValue(edits.original)) },
                        enabled = !saving) { Text(uiText("Reset text")) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(edits.text.text, edits.title.trim().ifBlank { null }) },
                enabled = !saving && edits.text.text.isNotBlank() && edits.text.text.length <= MAX_REVIEWED_SCAN_TEXT) {
                Text(uiText(if (saving) "Saving…" else "Save as a note"))
            }
        },
        dismissButton = { TextButton(onDismiss, enabled = !saving) { Text(uiText("Close")) } }
    )
}

/** A non-empty selection must never silently expand to the full scanned document. */
internal fun scanAskText(text: String, selection: TextRange): String {
    if (selection.min < 0 || selection.max > text.length) return ""
    if (selection.collapsed) return text
    val selected = text.substring(selection.min, selection.max)
    return if (selected.first().isLowSurrogate() || selected.last().isHighSurrogate()) "" else selected
}

internal fun findScanText(text: String, query: String, after: Int): TextRange? {
    if (query.isBlank()) return null
    val match = text.indexOf(query, startIndex = after, ignoreCase = true)
        .takeIf { it >= 0 } ?: text.indexOf(query, ignoreCase = true)
    return if (match >= 0) TextRange(match, match + query.length) else null
}

internal fun scanReviewMatches(text: String, query: String): List<TextRange> = buildList {
    if (query.isBlank()) return@buildList
    var offset = 0
    while (offset < text.length) {
        val index = text.indexOf(query, offset, ignoreCase = true)
        if (index < 0) break
        offset = index + query.length
        add(TextRange(index, offset))
    }
}

internal fun scanReviewMove(matches: List<TextRange>, selection: TextRange, previous: Boolean): TextRange? =
    if (previous) matches.lastOrNull { it.end <= selection.min } ?: matches.lastOrNull()
    else matches.firstOrNull { it.start >= selection.max } ?: matches.firstOrNull()
