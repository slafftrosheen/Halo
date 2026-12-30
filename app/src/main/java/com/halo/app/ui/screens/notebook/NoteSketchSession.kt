package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.canvas.v13.InkSheets
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.sdk.runtime.ink.InkCodec
import kotlinx.coroutines.launch

/** Closing a nonempty drawing always leaves a way back to the pen before any destructive choice. */
@Composable
internal fun NoteSketchSession(model: NoteEditorViewModel, label: String, onOpenCanvas: (String, String) -> Unit) {
    val session = model.inserts
    val saving by session.saving
    val failed by session.failed
    var review by session.review
    var saved by session.saved
    saved?.let { receipt ->
        val scope = rememberCoroutineScope()
        var opening by remember { mutableStateOf(false) }
        var blocked by remember { mutableStateOf(false) }
        EditorReview(label, { saved = null }, confirm = stringResource(R.string.editor_draw_open), busy = opening, onApply = {
            if (!opening && session.saved.value == receipt) {
                opening = true
                scope.launch {
                    try {
                        if (model.keepBeforeLeaving() && session.saved.value == receipt) {
                            saved = null
                            onOpenCanvas(receipt.first, receipt.second)
                        } else blocked = true
                    } finally { opening = false }
                }
            }
        }) {
            Text(stringResource(R.string.editor_draw_saved))
            if (blocked) Text(stringResource(R.string.note_save_failed_unkept), color = MaterialTheme.colorScheme.error)
        }
    }
    val target = session.drawing.value ?: return
    LaunchedEffect(target, failed, saving) {
        if (failed && !saving && session.sheets.isNotEmpty()) review = true
    }
    CanvasSketchPadDialog(
        onSave = {}, sheetLimit = InkSheets.MAX_SHEETS, recovery = session.sheets.firstOrNull(),
        recoveredSheets = session.sheets.drop(1), onSheetDraft = { session.sheets = it },
        saving = saving, problem = R.string.editor_draw_no_attach.takeIf { failed },
        onDismiss = {
            if (!session.saving.value) {
                if (session.sheets.isEmpty()) session.clearDrawing() else review = true
            }
        },
        onSaveSheets = { model.saveDrawing(target, label, it) },
    )
    if (!review) return
    val sheets = session.sheets
    val marked = remember(sheets) { sheets.mapIndexedNotNull { i, ink ->
        i.takeIf { InkCodec.decode(ink)?.strokes?.isNotEmpty() == true }
    } }
    var discard by remember(target) { mutableStateOf(false) }
    EditorReview(
        stringResource(R.string.editor_draft_close), onClose = { if (discard) discard = false else review = false },
        confirm = when {
            discard -> stringResource(R.string.editor_draw_discard)
            marked.isNotEmpty() -> stringResource(R.string.editor_draw_separate)
            else -> null
        }, busy = saving,
        onApply = {
            if (discard) session.clearDrawing()
            else model.keepDrawingSeparate(target, label, sheets)
        },
    ) {
        if (discard) Text(stringResource(R.string.editor_draft_discard_ask), color = MaterialTheme.colorScheme.error)
        else {
            if (failed) Text(stringResource(R.string.editor_draw_no_attach), color = MaterialTheme.colorScheme.error)
            if (session.separateFailed.value) Text(stringResource(R.string.editor_draw_unsaved), color = MaterialTheme.colorScheme.error)
            if (marked.isNotEmpty()) {
                Text(stringResource(R.string.editor_draw_separate_help))
                EditorResultPage(marked) { i ->
                    Text(stringResource(R.string.mk13_sheet_n, i + 1), style = MaterialTheme.typography.labelLarge)
                    CanvasSketchPreview(sheets[i], Modifier.fillMaxWidth().height(132.dp))
                }
            }
            TextButton({ discard = true }, Modifier.heightIn(min = 48.dp), enabled = !saving) {
                Text(stringResource(R.string.editor_draw_discard), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
