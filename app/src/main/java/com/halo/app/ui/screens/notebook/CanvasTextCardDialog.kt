package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind

internal data class CanvasTextCardDraft(
    val original: CanvasNode?,
    val text: String = original?.text.orEmpty(),
    val saving: Boolean = false,
    val failed: Boolean = false,
) {
    val changed: Boolean get() = if (original == null) text.isNotBlank() else text != original.text
    val maxChars: Int get() = when (original?.type) {
        CanvasNodeType.GROUP, CanvasNodeType.FRAME -> 80
        CanvasNodeType.TAG -> 50
        else -> Int.MAX_VALUE
    }

    fun isCurrent(state: CanvasEditorUiState): Boolean {
        val source = original ?: return true
        val current = state.nodes.firstOrNull { it.id == source.id } ?: return false
        return current.type == source.type && current.revision == source.revision &&
            current.text == source.text && current.canEditListText()
    }
}

@Composable
internal fun CanvasTextCardDialog(
    draft: CanvasTextCardDraft,
    state: CanvasEditorUiState,
    onChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    val current = draft.isCurrent(state)
    val editable = current && state.canEditBoard() && !draft.saving
    AlertDialog(
        onDismissRequest = { if (!draft.saving) onCancel() },
        title = { Text(uiText(if (draft.original == null) "Add text card" else "Edit card")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val focus = remember { FocusRequester() }
                HaloTextField(draft.text, onChange, modifier = Modifier.focusRequester(focus),
                    enabled = !draft.saving, readOnly = !editable, kind = VoiceFieldKind.TEXT, maxChars = draft.maxChars,
                    compactSpeechSetup = true, readText = null, label = { Text(uiText("Text")) },
                    minLines = 2, maxLines = 6)
                LaunchedEffect(Unit) { if (editable) focus.requestFocus() }
                when {
                    draft.saving -> LinearProgressIndicator()
                    !current -> Text(stringResource(R.string.canvas_presentation_card_changed), color = MaterialTheme.colorScheme.error)
                    draft.failed -> Text(uiText("Could not save that change. Try again."), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { Button(onClick = onSave, enabled = editable && draft.changed) { Text(uiText("Save")) } },
        dismissButton = { TextButton(onClick = onCancel, enabled = !draft.saving) { Text(uiText("Cancel")) } },
    )
}
