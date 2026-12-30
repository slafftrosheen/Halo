package com.halo.app.ui.toolkit

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.*
import kotlinx.coroutines.*

internal enum class CardStep { CHOOSE, PRACTICE, REVIEW }

internal class TranslationDeck(
    val available: List<TranslationTurn>,
    val pictures: Boolean,
    val recent: Int,
    title: String,
) {
    var name by mutableStateOf(title)
    var step by mutableStateOf(if (pictures) CardStep.PRACTICE else CardStep.CHOOSE)
    var selected by mutableStateOf(if (pictures || recent == 0) available.toSet() else available.take(recent).toSet())
    var lesson by mutableStateOf<String?>(null)
    var position by mutableIntStateOf(0)
    var reverse by mutableStateOf(false)
    var revealed by mutableStateOf(false)
    var order by mutableStateOf(available)
    val choices get() = available.filter { it in selected }

    fun select(items: Set<TranslationTurn>) {
        if (selected == items) return
        selected = items
        lesson = null
    }

    fun practice(shuffle: Boolean) {
        order = if (shuffle) choices.shuffled() else choices
        move(0)
        step = CardStep.PRACTICE
    }

    fun move(index: Int) {
        position = index
        revealed = false
    }
}

@Composable
internal fun TranslationCardReview(
    deck: TranslationDeck, from: String, to: String, owner: HaloRecordAuthority?,
    onOpen: (String) -> Unit, close: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val choices = deck.choices
    val lesson = deck.lesson
    val valid = deck.name.trim().length in 1..100 && deck.name.none(Char::isISOControl)
    val title = if (deck.step == CardStep.REVIEW) stringResource(R.string.editor_trans_save_review, choices.size)
        else stringResource(if (deck.pictures) R.string.editor_trans_pictures else R.string.editor_trans_cards)
    val confirm = when (deck.step) {
        CardStep.CHOOSE -> stringResource(R.string.editor_trans_begin, choices.size)
        CardStep.PRACTICE -> null
        CardStep.REVIEW -> stringResource(if (lesson == null) R.string.editor_trans_to_study else R.string.editor_trans_open_study)
    }
    EditorReview(title, close, confirm, busy = busy,
        enabled = owner != null && choices.isNotEmpty() && from != to && (deck.step != CardStep.REVIEW || valid),
        onApply = {
            when {
                deck.step == CardStep.CHOOSE -> deck.practice(false)
                lesson != null -> {
                    close()
                    onOpen("notebook/study/${Uri.encode(lesson)}?review=true")
                }
                else -> {
                    busy = true
                    failed = false
                    scope.launch {
                        try {
                            deck.lesson = Graph.studyRepository.keepVocabulary(deck.name.trim(), from, to,
                                choices.map { it.original to it.translated }) {
                                checkNotNull(owner).verify(context, Graph.haloPause)
                            }.id
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed = true }
                        finally { busy = false }
                    }
                }
            }
        }) {
        if (from == to) Text(stringResource(R.string.editor_trans_no_pair))
        else when (deck.step) {
            CardStep.CHOOSE -> {
                EditorStrip {
                    Text("${from.uppercase()} → ${to.uppercase()}", style = MaterialTheme.typography.labelLarge)
                    OutlinedButton({ deck.select(if (choices.size == deck.available.size) emptySet() else deck.available.toSet()) }) {
                        Text(stringResource(if (choices.size == deck.available.size) R.string.editor_trans_pick_none else R.string.editor_trans_pick_all))
                    }
                }
                Button({ deck.step = CardStep.REVIEW }, Modifier.fillMaxWidth(), enabled = choices.isNotEmpty()) {
                    Text(stringResource(R.string.editor_trans_save_review, choices.size))
                }
                EditorResultPage(deck.available) { pair ->
                    val index = deck.available.indexOf(pair)
                    if (index == 0 && deck.recent > 0) Text(stringResource(R.string.editor_trans_recent),
                        style = MaterialTheme.typography.titleSmall)
                    if (index == deck.recent) Text(stringResource(R.string.editor_trans_pictures),
                        style = MaterialTheme.typography.titleSmall)
                    val selected = pair in deck.selected
                    Row(Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox,
                        onValueChange = { deck.select(if (it) deck.selected + pair else deck.selected - pair) })
                        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(selected, null, Modifier.padding(end = 14.dp))
                        TranslationCardPair(pair, Modifier.weight(1f))
                    }
                }
            }
            CardStep.PRACTICE -> TranslationPractice(deck, from, to)
            CardStep.REVIEW -> {
                OutlinedButton({ deck.step = if (deck.pictures) CardStep.PRACTICE else CardStep.CHOOSE }, enabled = !busy) {
                    Text(uiText("Back"))
                }
                Text(stringResource(R.string.editor_trans_save_detail))
                HaloTextField(deck.name, { deck.name = it }, kind = VoiceFieldKind.TEXT,
                    modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.editor_trans_name)) },
                    enabled = !busy && lesson == null, voiceEnabled = false, readText = null, maxChars = 100,
                    singleLine = true, isError = !valid)
                if (failed) Text(stringResource(R.string.editor_trans_save_error), color = MaterialTheme.colorScheme.error)
                EditorResultPage(choices) { pair ->
                    HorizontalDivider()
                    TranslationCardPair(pair)
                }
            }
        }
    }
}

@Composable
private fun TranslationCardPair(pair: TranslationTurn, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(pair.original, style = MaterialTheme.typography.titleMedium)
        Text(pair.translated, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TranslationPractice(deck: TranslationDeck, from: String, to: String) {
    val pair = deck.order[deck.position]
    val front = deck.reverse == deck.revealed
    val language = if (front) from else to
    val value = if (front) pair.original else pair.translated
    var voice by remember { mutableStateOf<String?>(null) }
    val reader = Graph.readAloud
    DisposableEffect(pair, language) { onDispose { voice?.let(reader::stopSession); voice = null } }
    EditorStrip {
        if (!deck.pictures) OutlinedButton({ deck.step = CardStep.CHOOSE }) { Text(uiText("Back")) }
        FilterChip(deck.reverse, { deck.reverse = !deck.reverse; deck.revealed = false },
            label = { Text(stringResource(R.string.halo11_translate_swap)) })
        OutlinedButton({ deck.practice(true) }) { Text(stringResource(R.string.editor_study_shuffle)) }
    }
    Text("${deck.position + 1} / ${deck.order.size}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.labelLarge)
    LinearProgressIndicator(progress = { (deck.position + 1f) / deck.order.size }, modifier = Modifier.fillMaxWidth())
    val prompt = stringResource(R.string.editor_trans_tap)
    Surface(onClick = { deck.revealed = !deck.revealed },
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().heightIn(min = 184.dp).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Text(language.uppercase(), style = MaterialTheme.typography.labelLarge)
            if (deck.pictures) PhrasePicture(deck.available.indexOf(pair))
            Text(value, style = if (value.length < 42) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center)
            Text(prompt, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
    OutlinedButton({
        voice?.let(reader::stopSession)
        voice = reader.start("phrase-cards", value, "provider.android.tts", cloudApproved = false, language = language)
    }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.halo11_translate_listen)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ deck.move(deck.position - 1) }, Modifier.weight(1f), enabled = deck.position > 0) {
            Text(uiText("Previous"))
        }
        val last = deck.position == deck.order.lastIndex
        Button({ deck.move(if (last) 0 else deck.position + 1) }, Modifier.weight(1f)) {
            Text(if (last) stringResource(R.string.editor_trans_start_again) else uiText("Next"))
        }
    }
    TextButton({ deck.step = CardStep.REVIEW }, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.editor_trans_save_review, deck.selected.size))
    }
}
