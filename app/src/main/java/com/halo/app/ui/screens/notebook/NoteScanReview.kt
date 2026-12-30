package com.halo.app.ui.screens.notebook

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlinx.coroutines.CancellationException

internal class NoteScanDraft(val target: NoteInsertTarget, val source: WorkspaceFile, text: String) {
    companion object {
        const val MAX_CHARS = 96_000
        const val FIELD = 12_000

        /** Split near a line boundary. Never drop whitespace, split a Unicode pair or break CRLF. */
        fun parts(value: String): List<String> {
            require(value.length <= MAX_CHARS)
            if (value.isEmpty()) return listOf("")
            return buildList {
                var from = 0
                while (from < value.length) {
                    var to = minOf(from + 8_000, value.length)
                    if (to < value.length) {
                        val line = value.lastIndexOf('\n', to - 1)
                        if (line >= from + 4_000) to = line + 1
                        if (value[to - 1].isHighSurrogate() || value[to - 1] == '\r' && value[to] == '\n') to--
                    }
                    add(value.substring(from, to))
                    from = to
                }
            }
        }
    }

    val original = parts(text)
    val edits = original.map { mutableStateOf(it) }
    val included = original.map { mutableStateOf(true) }
    val index = mutableIntStateOf(0)
    val link = mutableStateOf(false)
    val busy = mutableStateOf(false)
    val failed = mutableStateOf(false)
    fun includedText() = edits.indices.filter { included[it].value }.map { edits[it].value }.filter { it.isNotBlank() }
    fun ready(): Boolean = includedText().let { parts ->
        (parts.isNotEmpty() || link.value) && parts.all { it.length <= FIELD } && parts.sumOf { it.length } <= MAX_CHARS
    }
}

/** Text pieces and the optional reference are a single undo step on the original note. */
internal fun scannedNoteInsert(blocks: List<NoteBlock>, after: String?, parts: List<String>,
    image: Pair<String, String>?, id: () -> String): DocumentCommand.ReplaceAll {
    require(after == null || blocks.any { it.id == after && !it.isPendingDeletion() })
    val required = parts.size + if (image != null) 1 else 0
    require(required in 1..(DocumentReducer.MAX_BLOCKS - blocks.size))
    require(parts.all { it.isNotBlank() && it.length <= NoteScanDraft.FIELD } &&
        parts.sumOf { it.length } <= NoteScanDraft.MAX_CHARS)
    var next = blocks
    var anchor = after
    fun append(command: DocumentCommand) {
        val change = DocumentReducer.apply(next, command, id)
        check(change.blocks.size == next.size + 1)
        next = change.blocks
        anchor = checkNotNull(change.focusBlockId)
    }
    parts.forEach { append(DocumentCommand.InsertBlock(anchor, NoteBlockType.PARAGRAPH, text = it)) }
    if (image != null) append(DocumentCommand.InsertReference(anchor, image.first, image.second))
    return DocumentCommand.ReplaceAll(next)
}

@Composable
internal fun NoteScanReview(review: NoteScanDraft, state: NoteEditorUiState, model: NoteEditorViewModel) {
    val context = LocalContext.current
    val image by produceState<Bitmap?>(null, review.source) {
        value = try { renderInkPage(context, review.source, 1)?.bitmap }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }
    val busy by review.busy
    val failed by review.failed
    var index by review.index
    var linked by review.link
    val parts = review.includedText()
    val required = parts.size + if (linked) 1 else 0
    val valid = model.accepts(review.target)
    val available = state.blocks.size + required <= DocumentReducer.MAX_BLOCKS
    val field = review.edits[index]
    val included = review.included[index]
    EditorReview(stringResource(R.string.editor_ocr_review),
        onClose = { if (!review.busy.value) model.inserts.scanReview.value = null },
        confirm = stringResource(R.string.editor_ocr_insert),
        enabled = available && valid && review.ready(), busy = busy,
        onApply = { model.applyScannedText(review) }) {
        image?.let { bitmap ->
            Image(bitmap.asImageBitmap(), review.source.displayName, Modifier.fillMaxWidth().heightIn(max = 240.dp))
        }
        Text(stringResource(R.string.editor_ocr_guide), style = MaterialTheme.typography.bodyMedium)
        if (!valid || failed) Text(stringResource(R.string.editor_ocr_source_changed), color = MaterialTheme.colorScheme.error)
        if (!available) Text(stringResource(R.string.editor_insert_limit), color = MaterialTheme.colorScheme.error)
        if (parts.sumOf { it.length } > NoteScanDraft.MAX_CHARS)
            Text(stringResource(R.string.editor_ocr_large), color = MaterialTheme.colorScheme.error)
        if (review.original.size > 1) {
            EditorStrip {
                OutlinedButton({ index-- }, enabled = !busy && index > 0) { Text(uiText("Previous")) }
                Text(stringResource(R.string.editor_ocr_numbers, index + 1, review.original.size))
                OutlinedButton({ index++ }, enabled = !busy && index < review.original.lastIndex) { Text(uiText("Next")) }
            }
            ScanOption(stringResource(R.string.editor_ocr_include), included.value, !busy) { included.value = it }
        }
        key(index) {
            HaloTextField(field.value, { field.value = it }, VoiceFieldKind.TEXT, Modifier.fillMaxWidth(),
                enabled = !busy && included.value, minLines = 4, maxLines = 9,
                maxChars = NoteScanDraft.FIELD, isError = field.value.length > NoteScanDraft.FIELD,
                supportingText = { Text(stringResource(R.string.editor_ocr_chars, field.value.length, NoteScanDraft.FIELD)) })
        }
        if (field.value != review.original[index]) {
            TextButton({ field.value = review.original[index] }, enabled = !busy) { Text(stringResource(R.string.editor_ocr_undo)) }
        }
        ScanOption(stringResource(R.string.editor_ocr_link), linked, !busy) { linked = it }
    }
}

@Composable
private fun ScanOption(label: String, selected: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(selected, onCheckedChange = null, enabled = enabled)
        Text(label, Modifier.padding(start = 12.dp).weight(1f))
    }
}
