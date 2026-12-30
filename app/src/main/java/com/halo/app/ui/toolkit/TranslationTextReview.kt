package com.halo.app.ui.toolkit

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.room.withTransaction
import com.halo.app.R
import com.halo.app.cross.ExportCopy
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.*
import com.halo.app.ui.workspace.ToolNoteOrigin
import com.halo.app.ui.workspace.markToolOrigin
import kotlinx.coroutines.*
import java.io.InputStream

internal enum class TranslationPanel { DOCUMENT, CARDS, PICTURES }

// Private drafts survive a rotation but never enter a Bundle, the clipboard or storage automatically.
internal class TranslationDrafts : ViewModel() {
    private var ticket: HaloRecordAuthority? = null
    val first = mutableStateOf("")
    val second = mutableStateOf("")
    val last = mutableStateOf<TranslationTurn?>(null)
    val history = mutableStateOf(emptyList<TranslationTurn>())
    val saved = mutableStateOf<String?>(null)
    var panel by mutableStateOf<TranslationPanel?>(null)
    var document by mutableStateOf<TranslationDocument?>(null)
    var cards by mutableStateOf<TranslationDeck?>(null)
    var pictures by mutableStateOf<TranslationDeck?>(null)
    fun bind(owner: HaloRecordAuthority?) {
        if (owner == ticket && owner != null) return
        first.value = ""
        second.value = ""
        last.value = null
        history.value = emptyList()
        saved.value = null
        invalidateDirection()
        ticket = owner
    }
    fun invalidateDirection() {
        panel = null
        document = null
        cards = null
        pictures = null
    }
}

internal class TranslationDocument(initial: String) {
    var source by mutableStateOf(initial)
    var origin by mutableStateOf<Uri?>(null)
    var output by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)
    fun change(value: String) {
        source = value
        output = null
        note = null
    }
}

internal fun readTranslationText(input: InputStream): String {
    val bytes = ByteArray(TRANSLATION_INPUT_LIMIT * 4 + 4)
    var used = 0
    while (used < bytes.size) {
        val n = input.read(bytes, used, bytes.size - used)
        if (n < 0) break
        require(n > 0)
        used += n
    }
    require(used < bytes.size)
    val source = bytes.decodeToString(0, used, throwOnInvalidSequence = true).removePrefix("\uFEFF")
    require(translationInputReady(source) && source.none { it.isISOControl() && it !in "\r\n\t" })
    return source
}

@Composable
internal fun TranslationDocumentReview(
    draft: TranslationDocument, from: String, to: String, phrases: List<TranslationTurn>,
    owner: HaloRecordAuthority?, packsReady: Boolean?, packBusy: Boolean, packsFailed: Boolean, onPacks: () -> Unit,
    onOpen: (String) -> Unit, close: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var error by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    val busy = running || copying || packBusy
    val source = draft.source
    val output = draft.output
    val note = draft.note
    val layout = remember(source) { runCatching { TranslationLayout.parse(source) }.getOrNull() }
    val canTranslate = packsReady == true || layout?.terms?.all { phrases.phraseTranslation(it) != null } == true
    fun verify() { checkNotNull(owner).verify(context, Graph.haloPause) }
    fun perform(failure: Int, block: suspend () -> Unit) {
        if (busy) return
        running = true
        error = 0
        scope.launch {
            try { verify(); block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = failure }
            finally { running = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && draft.source.isEmpty()) perform(R.string.editor_trans_file_error) {
            val value = withContext(Dispatchers.IO) {
                require(uri.scheme == "content")
                requireNotNull(context.contentResolver.openInputStream(uri)).use(::readTranslationText)
            }
            verify()
            check(draft.source.isEmpty())
            draft.change(value)
            draft.origin = uri
        }
    }
    val title = stringResource(R.string.editor_trans_layout)
    val direction = "${from.uppercase()} → ${to.uppercase()}"
    val confirm = when {
        note != null -> R.string.editor_trans_open
        output != null -> R.string.editor_trans_keep_note
        else -> R.string.editor_trans_review
    }
    EditorReview(title, close, stringResource(confirm), enabled = owner != null && from != to &&
        layout != null && (canTranslate || output != null), busy = busy, onApply = {
        when {
            note != null -> { close(); onOpen("notebook/note/${Uri.encode(note)}") }
            output != null -> perform(R.string.halo11_translate_keep_failed) {
                draft.note = Graph.appDatabase.withTransaction {
                    verify()
                    check(draft.source == source && draft.output == output && draft.note == null)
                    val value = Graph.notebookRepository.createNote(
                        title = "$title · $direction", body = "$source\n\n$output")
                        .markToolOrigin(ToolNoteOrigin.TRANSLATE)
                    verify()
                    value.id
                }
            }
            else -> perform(R.string.halo11_translate_failed) {
                val translated = translateLayout(source, from, to, phrases, ::verify)
                verify()
                check(draft.source == source)
                draft.output = translated
            }
        }
    }) {
        Text(direction, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        if (output == null) {
            Text(stringResource(R.string.editor_trans_detail), style = MaterialTheme.typography.bodyMedium)
            if (source.isEmpty()) OutlinedButton({
                try { verify(); picker.launch(arrayOf("text/plain", "text/markdown", "text/tab-separated-values")) }
                catch (_: Exception) { error = R.string.editor_trans_file_error }
            }, enabled = !busy) { Text(stringResource(R.string.editor_trans_file)) }
            else if (draft.origin != null) Text(stringResource(R.string.editor_trans_source_status),
                style = MaterialTheme.typography.labelMedium)
            TranslationTextEditor(source, from, !busy) {
                draft.change(it)
                error = 0
            }
            when {
                from == to -> Text(stringResource(R.string.editor_trans_no_pair))
                source.isNotBlank() && layout == null -> Text(stringResource(R.string.editor_trans_long),
                    color = MaterialTheme.colorScheme.error)
                !canTranslate && source.isNotBlank() -> {
                    if (packsFailed) Text(stringResource(R.string.halo11_translate_pack_failed),
                        color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onPacks, enabled = !busy) { Text(stringResource(R.string.halo11_translate_packs)) }
                }
            }
        } else {
            EditorStrip {
                OutlinedButton({ draft.output = null; error = 0 }, enabled = !busy) { Text(uiText("Edit")) }
                CopyTranslation(output, !busy)
            }
            ExportCopy(remember(output) { output.toByteArray() }, "Translation-$to.txt", "text/plain", source = draft.origin,
                label = stringResource(R.string.editor_trans_save_txt), checkSource = ::verify, onBusy = { copying = it },
                checkRevision = { check(draft.source == source && draft.output == output) })
            EditorCompare(from.uppercase(), to.uppercase()) { changed ->
                SelectionContainer { Text(if (changed) output else source, Modifier.fillMaxWidth()) }
            }
        }
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
    }
}
