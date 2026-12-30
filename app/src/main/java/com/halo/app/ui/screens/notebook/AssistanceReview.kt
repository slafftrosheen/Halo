package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.ProposalPlacement
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.EditorCompare
import com.halo.app.ui.instruments.EditorReview

@Composable
internal fun DraftComparison(
    original: String?, label: String, text: String, busy: Boolean, edit: (String) -> Unit,
) {
    val field: @Composable () -> Unit = {
        HaloTextField(text, edit, VoiceFieldKind.TEXT, Modifier.fillMaxWidth(), enabled = !busy,
            minLines = 4, maxLines = 10, maxChars = 40_000, supportingText = {
                Text(stringResource(R.string.editor_ocr_chars, text.length, 40_000))
            })
    }
    if (original == null) field() else EditorCompare(label, stringResource(R.string.editor_ai_result)) { after ->
        if (after) field() else SelectionContainer {
            Text(original, Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun DraftDecision(
    busy: Boolean, canRegenerate: Boolean, regenerate: () -> Unit, discard: () -> Unit,
) {
    var ask by remember { mutableStateOf<Boolean?>(null) }
    val replacing = ask
    if (replacing == null) {
        Column(Modifier.fillMaxWidth()) {
            TextButton({ ask = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy && canRegenerate) {
                Text(uiText("Write it again"))
            }
            TextButton({ ask = false }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                Text(uiText("Discard"), color = if (busy) LocalContentColor.current else MaterialTheme.colorScheme.error)
            }
        }
    } else {
        Text(stringResource(if (replacing) R.string.editor_ai_replace_ask else R.string.editor_ai_discard_ask),
            style = MaterialTheme.typography.bodyMedium)
        OutlinedButton({
            ask = null
            if (replacing) regenerate() else discard()
        }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy && (!replacing || canRegenerate)) {
            Text(uiText(if (replacing) "Write it again" else "Discard"))
        }
        TextButton({ ask = null }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
            Text(uiText("Cancel"))
        }
    }
}

@Composable
internal fun NoteDraftControl(state: NoteEditorUiState, model: NoteEditorViewModel) {
    val session = model.assistance
    val draft = state.proposal
    val input = session.source
    val busy = state.isGenerating || session.saving
    if (draft != null && input != null && session.visible) {
        val current = model.draftIsCurrent(state)
        val ready = current && input.command(draft.content) != null
        key(draft.id) {
            EditorReview(stringResource(R.string.editor_ai_draft), { session.visible = false },
                confirm = uiText("Apply to note"), enabled = ready && !busy, busy = session.saving,
                onApply = model::applyProposal) {
                Text(uiText(draft.operation.label), style = MaterialTheme.typography.titleMedium)
                session.credit?.let { CreditLine(it) }
                Text(stringResource(when (input.placement) {
                    ProposalPlacement.REPLACE_SELECTION -> R.string.editor_ai_replacing
                    ProposalPlacement.INSERT_BELOW -> R.string.editor_ai_insert
                    ProposalPlacement.APPEND_AT_END -> R.string.editor_ai_append
                }), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                if (state.isGenerating) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(model::cancelAssistance) { Text(stringResource(R.string.editor_ai_cancel)) }
                }
                DraftComparison(input.text, stringResource(if (input.range == null) R.string.editor_ai_whole
                    else R.string.editor_ai_selection), draft.content, busy, model::editProposal)
                val issue = session.error ?: when {
                    !current -> R.string.editor_ai_changed
                    !ready && draft.content.isNotBlank() -> R.string.editor_ai_no_change
                    else -> null
                }
                issue?.let {
                    Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedButton(model::saveProposalAsNewNote, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    enabled = !busy && draft.content.isNotBlank()) { Text(uiText("Save as new note")) }
                DraftDecision(busy, current && state.canReplaceMatches,
                    model::regenerateProposal, model::discardProposal)
            }
        }
    } else if (draft != null || state.isGenerating || session.error != null) {
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.isGenerating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else HaloIcon(R.drawable.halo_ic_ai_draft, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                if (draft != null && !state.isGenerating) {
                    TextButton({ session.visible = true }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.editor_ai_draft))
                    }
                } else {
                    Text(if (state.isGenerating) uiText("halo is writing…") else stringResource(session.error ?: R.string.editor_ai_failed),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                    if (state.isGenerating) TextButton(model::cancelAssistance) { Text(stringResource(R.string.editor_ai_cancel)) }
                    else IconButton({ session.error = null }) { HaloIcon(R.drawable.halo_ic_close, uiText("Close")) }
                }
            }
        }
    }
}
