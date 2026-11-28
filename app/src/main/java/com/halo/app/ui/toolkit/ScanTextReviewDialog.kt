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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText
import kotlinx.coroutines.launch

internal const val SCAN_NOTE_SAVE_ERROR = "Could not save the reviewed text. Try again."

internal class ScanReviewEdits(source: String, suggestion: String) {
    val original = source.take(MAX_REVIEWED_SCAN_TEXT).trimEnd { it.isHighSurrogate() }
    val originalTitle = suggestion
    var text by mutableStateOf(TextFieldValue(original))
    var title by mutableStateOf(originalTitle)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanTextReviewDialog(source: String, paper: ScanPaperText?, edits: ScanReviewEdits, saving: Boolean, saveError: Boolean,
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
                OutlinedTextField(edits.title, { edits.title = it.take(MAX_SCAN_NOTE_TITLE) }, singleLine = true, enabled = !saving,
                    modifier = Modifier.fillMaxWidth(), label = { Text(uiText("Note title")) })
                if (showSearch) {
                    val match = findScanText(edits.text.text, query, edits.text.selection.max)
                    OutlinedTextField(query, { query = it.take(150) }, label = { Text(uiText("Find in scan")) },
                        modifier = Modifier.fillMaxWidth(), enabled = !saving, singleLine = true,
                        supportingText = if (query.isNotBlank() && match == null) ({ Text(uiText("No matches")) }) else null,
                        trailingIcon = {
                            TextButton(enabled = match != null && !saving, onClick = {
                                if (match != null) {
                                    editorFocus.requestFocus()
                                    edits.text = edits.text.copy(selection = match)
                                }
                            }) { Text(uiText("Next match")) }
                        })
                }
                OutlinedTextField(edits.text, { if (it.text.length <= MAX_REVIEWED_SCAN_TEXT) edits.text = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(editorFocus),
                    label = { Text(uiText("Recognized text")) }, minLines = 3, maxLines = if (showSearch) 5 else 7, enabled = !saving)
                if (saveError) Text(uiText(SCAN_NOTE_SAVE_ERROR), color = MaterialTheme.colorScheme.error)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val text = edits.text.text
                        scope.launch { clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("Scan text", text))) }
                    }, enabled = !saving && edits.text.text.isNotBlank()) { Text(uiText("Copy text")) }
                    TextButton(onClick = { showSearch = !showSearch }, enabled = !saving) {
                        Text(uiText(if (showSearch) "Hide search" else "Find text"))
                    }
                    if (edits.text.text != edits.original) TextButton(onClick = { edits.text = TextFieldValue(edits.original) },
                        enabled = !saving) { Text(uiText("Reset text")) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(edits.text.text, edits.title.trim().ifBlank { null }) },
                enabled = !saving && edits.text.text.isNotBlank()) {
                Text(uiText(if (saving) "Saving…" else "Save as a note"))
            }
        },
        dismissButton = { TextButton(onDismiss, enabled = !saving) { Text(uiText("Close")) } }
    )
}

internal fun findScanText(text: String, query: String, after: Int): TextRange? {
    if (query.isBlank()) return null
    val match = text.indexOf(query, startIndex = after, ignoreCase = true)
        .takeIf { it >= 0 } ?: text.indexOf(query, ignoreCase = true)
    return if (match >= 0) TextRange(match, match + query.length) else null
}
