package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.components.HaloAlertDialog
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteFindBar(state: NoteEditorUiState, onQuery: (String) -> Unit, previous: () -> Unit,
    next: () -> Unit, onReplaceText: (String) -> Unit, replace: () -> Unit, replaceAll: () -> Unit, onClose: () -> Unit) {
    var replaceExpanded by rememberSaveable { mutableStateOf(false) }
    var confirming by remember(state.blocks, state.findQuery, state.replaceText, state.canReplaceMatches) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    val match = state.currentMatch
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HaloTextField(state.findQuery, onQuery, modifier = Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (state.matches.size > 1) next() }),
                    label = { Text(uiText("Find")) }, kind = VoiceFieldKind.SEARCH, clearable = true)
                IconButton(onClick = onClose) {
                    HaloIcon(R.drawable.ic_halo_action_close, uiText("Close find"))
                }
            }
            if (state.findQuery.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (match == null) uiText("No matches") else stringResource(R.string.note_find_position,
                        state.currentMatchIndex + 1, state.matches.size),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = previous, enabled = state.matches.size > 1) {
                        HaloIcon(R.drawable.ic_halo_action_up, uiText("Previous match"))
                    }
                    IconButton(onClick = next, enabled = state.matches.size > 1) {
                        HaloIcon(R.drawable.ic_halo_action_down, uiText("Next match"))
                    }
                }
                if (match != null) {
                    val text = state.blocks.first { it.id == match.blockId }.text
                    val start = if (match.start <= 40) 0 else
                        text.offsetByCodePoints(match.start, -minOf(20, text.codePointCount(0, match.start)))
                    val end = text.offsetByCodePoints(match.end, minOf(40, text.codePointCount(match.end, text.length)))
                    val snippet = buildAnnotatedString {
                        if (start > 0) append("…")
                        append(text.substring(start, match.start))
                        withStyle(SpanStyle(background = MaterialTheme.colorScheme.primaryContainer,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)) { append(text.substring(match.start, match.end)) }
                        append(text.substring(match.end, end))
                        if (end < text.length) append("…")
                    }
                    Text(snippet, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (state.canReplaceMatches) {
                TextButton(onClick = { replaceExpanded = !replaceExpanded }) {
                    HaloIcon(if (replaceExpanded) R.drawable.ic_halo_action_up else R.drawable.ic_halo_action_down, null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (replaceExpanded) stringResource(R.string.note_find_hide_replace) else uiText("Replace with"))
                }
                if (replaceExpanded) {
                    HaloTextField(state.replaceText, onReplaceText, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(uiText("Replace with")) }, kind = VoiceFieldKind.TEXT, compactSpeechSetup = true)
                    if (match != null && state.replaceText.isEmpty()) {
                        Text(stringResource(R.string.notebook_empty_replacement), Modifier.padding(vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = replace, enabled = match != null, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(uiText("Replace"))
                        }
                        TextButton(onClick = { confirming = true }, enabled = match != null, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.note_find_replace_all))
                        }
                    }
                }
            }
        }
    }
    if (confirming && state.canReplaceMatches && match != null) {
        HaloAlertDialog(onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.note_find_replace_all)) },
            text = { Text(stringResource(if (state.replaceText.isEmpty()) R.string.notebook_remove_matches
                else R.string.notebook_replace_matches, state.matches.size)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; replaceAll() }) { Text(uiText("Replace")) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(uiText("Cancel")) } })
    }
}
