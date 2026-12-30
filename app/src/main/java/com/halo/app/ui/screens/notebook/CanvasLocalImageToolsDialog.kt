package com.halo.app.ui.screens.notebook

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import com.halo.app.data.workspace.CanvasImageRecipe
import com.halo.app.data.workspace.CanvasImageTools
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.PhotoRecipeEditor

@Composable
internal fun CanvasLocalImageToolsDialog(
    file: WorkspaceFile,
    busy: Boolean,
    onSave: (CanvasImageRecipe) -> Unit,
    onDismiss: () -> Unit,
    scopeLabel: String? = null,
    saveLabel: String? = null,
    retained: com.halo.app.ui.instruments.PhotoSession? = null, failed: Boolean = false,
) {
    val context = LocalContext.current
    key(file.objectId, file.version, file.uri) {
        PhotoRecipeEditor(uiText("Image tools"), scopeLabel ?: file.displayName,
            saveLabel ?: uiText("Save new image"), CanvasImageRecipe(), busy,
            retained = retained, failed = failed, load = { CanvasImageTools.preview(context, file, CanvasImageRecipe()) }, close = onDismiss, save = onSave)
    }
}

internal data class CanvasCopyReceipt(val noteId: String, val pages: List<Int> = emptyList())

internal class CanvasFileEdit(val nodeId: String, val file: WorkspaceFile) {
    val session by lazy { com.halo.app.ui.instruments.PhotoSession(CanvasImageRecipe()) }
    val failed = androidx.compose.runtime.mutableStateOf(false)

    fun currentIn(state: CanvasEditorUiState): Boolean {
        val link = state.nodes.firstOrNull { it.id == nodeId }?.refObjectId ?: return false
        val current = state.files[link] ?: return false
        return file.objectId == current.objectId && file.version == current.version && file.uri == current.uri
    }
}

@Composable
internal fun CanvasPhotoDesk(viewModel: CanvasEditorViewModel, state: CanvasEditorUiState) {
    val edit = viewModel.photoEdit.value
    val pdf = viewModel.pdfEdit.value
    val kept = viewModel.keptImage.value
    val current = edit?.currentIn(state) == true
    if (kept != null) {
        com.halo.app.ui.instruments.EditorReview(
            uiText(if (kept.pages.isEmpty()) "Image tools" else "Extract PDF pages"), { viewModel.keptImage.value = null },
            confirm = androidx.compose.ui.res.stringResource(com.halo.app.R.string.editor_copy_open),
            onApply = { viewModel.openKeptImage(kept) }
        ) {
            androidx.compose.material3.Text(if (kept.pages.isEmpty())
                androidx.compose.ui.res.stringResource(com.halo.app.R.string.editor_copy_placement)
                else androidx.compose.ui.res.stringResource(com.halo.app.R.string.editor_copy_placement_pdf, kept.pages.joinToString(", ")))
        }
    } else if (pdf != null && !state.loading) {
        if (pdf.currentIn(state) || state.imageToolBusy) CanvasPdfPageDialog(pdf.file, state.imageToolBusy,
            onSave = { pages ->
                if (pdf.currentIn(viewModel.uiState.value)) viewModel.saveExtractedPdfPages(pdf.nodeId, pdf.file, pages)
            }, onDismiss = { if (!state.imageToolBusy) viewModel.pdfEdit.value = null }, saveFailed = pdf.failed.value)
        else com.halo.app.ui.instruments.EditorReview(uiText("Extract PDF pages"), { viewModel.pdfEdit.value = null }) {
            androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.editor_pdf_changed))
        }
    } else if (edit != null && !state.loading) {
        if (current || state.imageToolBusy) CanvasLocalImageToolsDialog(
            file = edit.file, busy = state.imageToolBusy, retained = edit.session, failed = edit.failed.value,
            onSave = { recipe ->
                if (edit.currentIn(viewModel.uiState.value))
                    viewModel.saveEditedImage(edit.nodeId, edit.file.version, recipe)
            },
            onDismiss = { if (!state.imageToolBusy) viewModel.photoEdit.value = null },
        ) else com.halo.app.ui.instruments.EditorReview(uiText("Image tools"), { viewModel.photoEdit.value = null }) {
            androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.editor_changed))
        }
    }
}
