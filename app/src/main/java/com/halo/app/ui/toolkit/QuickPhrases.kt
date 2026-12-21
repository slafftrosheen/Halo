package com.halo.app.ui.toolkit

import com.halo.app.ui.icons.HaloIcon
import android.content.res.Resources
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import java.text.Normalizer

// Entries at the same index represent the same idea in every language, independent of the UI locale.
private val phraseTables = mapOf(
    "en" to R.array.quick_phrases_en, "lv" to R.array.quick_phrases_lv,
    "pl" to R.array.quick_phrases_pl, "ru" to R.array.quick_phrases_ru,
    "de" to R.array.quick_phrases_de, "es" to R.array.quick_phrases_es,
    "fr" to R.array.quick_phrases_fr, "uk" to R.array.quick_phrases_uk,
)

internal fun quickPhrasePairs(resources: Resources, from: String, to: String): List<TranslationTurn> {
    val source = resources.getStringArray(phraseTables.getValue(from))
    val target = resources.getStringArray(phraseTables.getValue(to))
    return source.zip(target) { original, translated -> TranslationTurn(original, translated, to, false) }
}

// Search can match fragments, but actual translations require the complete phrase.
internal fun List<TranslationTurn>.phraseTranslation(input: String): String? {
    fun normalized(text: String) = text.trim().trimEnd('.', '!', '?').replace('’', '\'')
    val phrase = normalized(input)
    if (phrase.isEmpty()) return null
    return firstOrNull { normalized(it.original).equals(phrase, ignoreCase = true) }?.translated
}

private val accents = Regex("\\p{M}+")
internal fun String.searchKey(): String = Normalizer.normalize(trim().lowercase(), Normalizer.Form.NFD)
    .replace(accents, "").replace('ł', 'l').replace('’', '\'')

internal fun List<TranslationTurn>.matchingPhrases(query: String): List<TranslationTurn> {
    val words = query.searchKey().split(Regex("\\s+")).filter(String::isNotEmpty)
    if (words.isEmpty()) return this
    return filter { turn ->
        val source = turn.original.searchKey()
        val target = turn.translated.searchKey()
        words.all { it in source || it in target }
    }
}

/** A reversed phrase belongs in the other speaker's box in Talk, or needs a direction change in Type. */
internal data class PhraseDraft(val text: String, val reply: Boolean, val swap: Boolean) {
    fun wouldReplace(input: String, replyInput: String): Boolean {
        val current = if (reply) replyInput else input
        return current.isNotEmpty() && (current != text || swap)
    }
}

internal fun TranslationTurn.asPhraseDraft(from: String, conversation: Boolean): PhraseDraft {
    val reverse = language == from
    return PhraseDraft(original, reply = reverse && conversation, swap = reverse && !conversation)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickPhraseSheet(
    from: String, to: String, busy: Boolean, saved: Map<TranslationTurn, String>, failedSave: TranslationTurn?,
    onRead: (TranslationTurn) -> Unit, onKeep: (TranslationTurn) -> Unit,
    onOpen: (String) -> Unit, onEdit: (TranslationTurn) -> Unit, onDismiss: () -> Unit,
) {
    val resources = LocalContext.current.resources
    val focus = LocalFocusManager.current
    var swapped by remember { mutableStateOf(false) }
    val source = if (swapped) to else from
    val target = if (swapped) from else to
    val phrases = remember(source, target) { quickPhrasePairs(resources, source, target) }
    var query by remember { mutableStateOf("") }
    val matches = remember(phrases, query) { phrases.matchingPhrases(query) }
    var selected by remember { mutableStateOf<TranslationTurn?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.translate_quick_phrases), style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    IconButton(onClick = onDismiss) {
                        HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.translate_close_phrases))
                    }
                }
                Text(stringResource(R.string.translate_quick_hint), style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.translate_quick_pair,
                        uiText(scanLanguages.first { it.code == source }.name),
                        uiText(scanLanguages.first { it.code == target }.name)),
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = {
                        selected = selected?.let { TranslationTurn(it.translated, it.original, source, false) }
                        swapped = !swapped
                        focus.clearFocus()
                    }, enabled = !busy) {
                        Text(stringResource(R.string.halo11_translate_swap))
                    }
                }
            }
            item {
                OutlinedTextField(query, { query = it; selected = null }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.translate_quick_search)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    leadingIcon = { HaloIcon(R.drawable.halo_ic_search, null, Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = ""; selected = null }) {
                            HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.translate_quick_clear))
                        }
                    })
                if (matches.isEmpty()) Text(stringResource(R.string.translate_quick_empty),
                    modifier = Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
                else if (query.isNotBlank()) Text(stringResource(R.string.translate_phrase_count, matches.size, phrases.size),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
            }
            items(matches, key = { it.original }) { turn ->
                val expanded = selected == turn
                QuickPhraseCard(turn, expanded, busy, saved[turn] != null, turn == failedSave,
                    onToggle = { focus.clearFocus(); selected = if (expanded) null else turn },
                    onRead = { onRead(turn) }, onKeep = { saved[turn]?.let(onOpen) ?: onKeep(turn) },
                    onEdit = { onEdit(turn) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickPhraseCard(
    turn: TranslationTurn, expanded: Boolean, busy: Boolean, saved: Boolean, saveFailed: Boolean,
    onToggle: () -> Unit, onRead: () -> Unit, onKeep: () -> Unit,
    onEdit: () -> Unit,
) {
    val description = stringResource(if (expanded) R.string.translate_quick_hide else R.string.translate_quick_show)
    OutlinedCard(onClick = onToggle, modifier = Modifier.fillMaxWidth().semantics { stateDescription = description }) {
        Column(Modifier.fillMaxWidth().animateContentSize().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(turn.original, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(turn.translated, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                HaloIcon(R.drawable.ic_halo_action_down, null, Modifier.size(24.dp).rotate(if (expanded) 180f else 0f))
            }
            if (expanded) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(onClick = onEdit, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(R.drawable.halo_control_edit, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.translate_phrase_edit))
                    }
                    CopyTranslation(turn.translated, !busy)
                    TextButton(onClick = onRead, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(R.drawable.halo_ic_speaker, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.halo11_translate_listen))
                    }
                    TextButton(onClick = onKeep, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(if (saved) R.drawable.halo_ic_notebook else R.drawable.ic_halo_action_bookmark,
                            null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (saved) R.string.halo11_translate_saved else R.string.halo11_translate_keep))
                    }
                }
                if (saveFailed) Text(stringResource(R.string.halo11_translate_keep_failed), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
