package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.CanvasPdfPageSelection
import com.halo.app.data.workspace.CanvasPdfPageTools
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlinx.coroutines.CancellationException

/** Page extraction is a separate action from arranging a new PDF or editing annotation notes. */
@Composable
internal fun CanvasPdfPageDialog(
    file: WorkspaceFile,
    busy: Boolean,
    onSave: (List<Int>) -> Unit,
    onDismiss: () -> Unit,
    singlePage: Boolean = false,
    saveFailed: Boolean = false,
) = key(file.objectId, file.version) {
    val context = LocalContext.current
    var pageInput by rememberSaveable { mutableStateOf("1") }
    var focused by rememberSaveable { mutableIntStateOf(1) }
    var countError by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(emptySet<Int>()) }
    val pages by produceState<Int?>(null) {
        try { value = CanvasPdfPageTools.pageCount(context, file).also { require(it in 1..1_000_000) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { countError = true }
    }
    fun parse(text: String) = pages?.let { CanvasPdfPageSelection.parse(text, it) }?.takeIf { !singlePage || it.size == 1 }
    val selection = parse(pageInput).orEmpty()
    val next = selection.firstOrNull { it !in checked }
    EditorReview(uiText("Extract PDF pages"), onDismiss, uiText("Save pages as images"),
        enabled = selection.isNotEmpty() && next == null, busy = busy,
        onApply = { if (selection.isNotEmpty() && next == null) onSave(selection) }) {
        if (saveFailed) Text(stringResource(R.string.editor_pdf_extract_error), color = MaterialTheme.colorScheme.error)
        Text(file.displayName.take(100), style = MaterialTheme.typography.labelLarge)
        Text(if (singlePage) stringResource(R.string.file52_pdf_extract_help)
            else uiText("Select up to six PDF pages to save in one Notebook note. Original unchanged."),
            style = MaterialTheme.typography.bodySmall)
        val count = pages
        if (count == null) {
            if (countError) Text(uiText("PDF preview unavailable"), color = MaterialTheme.colorScheme.error)
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            PdfPageShelf(file, count, focused, selection, !busy) {
                focused = it
                if (singlePage) pageInput = it.toString()
            }
            HaloTextField(pageInput, { value ->
                pageInput = value.filter { it.isDigit() || !singlePage && it in ",-– " }.take(90)
                parse(pageInput)?.firstOrNull()?.let { focused = it }
            }, kind = if (singlePage) VoiceFieldKind.NUMBER else VoiceFieldKind.STRUCTURED,
                label = { Text(if (singlePage) stringResource(R.string.file52_page) else stringResource(R.string.editor_pdf_range)) },
                singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(
                    keyboardType = if (singlePage) KeyboardType.Number else KeyboardType.Text),
                modifier = Modifier.fillMaxWidth(), isError = selection.isEmpty() && pageInput.isNotEmpty())
            Text(stringResource(R.string.capture_page_count, focused, count), style = MaterialTheme.typography.labelLarge)
            val shown = focused
            PdfPagePicture(file, shown, Modifier.fillMaxWidth().height(238.dp), onLoaded = { success ->
                checked = if (success) checked + shown else checked - shown
            })
            if (!singlePage) EditorStrip {
                val included = focused in selection
                OutlinedButton({
                    pageInput = (if (included) selection - focused else selection + focused).joinToString(", ")
                }, enabled = !busy && (included || selection.size < CanvasPdfPageSelection.MAX_PAGES)) {
                    Text(stringResource(if (included) R.string.editor_pdf_exclude else R.string.editor_pdf_select, focused))
                }
                if (next != null && next != focused) Button({ focused = next }, enabled = !busy) {
                    Text(stringResource(R.string.editor_pdf_next))
                }
            }
            if (selection.isEmpty()) Text(stringResource(R.string.editor_pdf_pick_error), style = MaterialTheme.typography.bodySmall)
            else if (!singlePage) EditorStrip {
                selection.forEach { page ->
                    FilterChip(page == focused, { focused = page }, enabled = !busy, label = {
                        Text(stringResource(R.string.editor_pdf_source, page) + if (page in checked) " ✓" else "")
                    })
                }
            }
        }
    }
}
