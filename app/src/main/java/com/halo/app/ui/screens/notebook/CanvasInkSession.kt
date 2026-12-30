package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.ui.canvas.v13.InkSheets
import com.halo.app.R
import com.halo.app.data.notebook.CanvasDrawingDraft
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.sdk.runtime.ink.InkCodec
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Includes the original payload, which can exceed the Activity's entire saved-state budget. */
internal class CanvasInkSource(
    val node: String?, val original: String,
    val file: String? = null, val version: String? = null,
) {
    val token = UUID.randomUUID().toString()
    val kind get() = if (file != null) "annotation" else "sketch"

    fun accepts(draft: CanvasDrawingDraft): Boolean =
        draft.matchesSource(node, kind, original, version) && (draft.sourceId == null || file == draft.sourceId)

    fun available(state: CanvasEditorUiState, locked: Set<String>): Boolean {
        if (state.missing || state.loading) return false
        if (node == null) return file == null && original.isEmpty()
        if (node in locked) return false
        val card = state.nodes.firstOrNull { it.id == node && it.text == original } ?: return false
        if (file == null) return card.type == CanvasNodeType.SKETCH
        return card.refObjectId == file && state.files[file]?.let { it.version == version } == true
    }
}

/** One foreground editor and at most one recovery slot. A pending stroke also survives rotation. */
internal class CanvasInkSession {
    var active by mutableStateOf<CanvasInkSource?>(null)
        private set
    var latest by mutableStateOf<CanvasDrawingDraft?>(null)
    var review by mutableStateOf<CanvasDrawingDraft?>(null)
    var closing by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var storageFailed by mutableStateOf(false)

    fun open(card: CanvasNode?, draft: CanvasDrawingDraft?, annotate: Boolean = false, version: String? = null) {
        if (busy || active != null) return
        val source = if (annotate) {
            if (card == null) return
            CanvasInkSource(card.id, card.text, card.refObjectId ?: return, version)
        } else CanvasInkSource(card?.id, card?.text.orEmpty())
        if (draft != null && !source.accepts(draft)) {
            review = draft
            return
        }
        begin(source, draft)
    }

    fun begin(source: CanvasInkSource, draft: CanvasDrawingDraft?) {
        check(draft == null || source.accepts(draft))
        review = null
        latest = draft
        failed = false
        storageFailed = false
        closing = false
        active = source
    }

    fun finish() {
        active = null
        latest = null
        review = null
        closing = false
        failed = false
        busy = false
        storageFailed = false
    }
}

private data class DraftSheet(val number: Int, val ink: String, val strokes: Int)

@Composable
internal fun CanvasDraftReview(viewModel: CanvasEditorViewModel, state: CanvasEditorUiState, locked: Set<String>) {
    val desk = viewModel.inkSession
    val inEditor = desk.closing
    val draft = if (inEditor) desk.latest ?: return else desk.review ?: return
    val current = state.drawingDraft == draft
    val original = state.nodes.firstOrNull { it.id == draft.nodeId }
    val source = if (draft.kind == "annotation") {
        val file = draft.sourceId ?: original?.refObjectId
        file?.let { CanvasInkSource(draft.nodeId, draft.original, it, draft.fileVersion) }
    } else CanvasInkSource(draft.nodeId, draft.original)
    val available = source?.available(state, locked) == true
    var discard by remember(draft.receiptId, inEditor) { mutableStateOf(false) }
    val pages by produceState<List<DraftSheet>?>(null, draft) {
        value = withContext(Dispatchers.Default) {
            draft.sheetsInOrder().map { (number, ink) -> DraftSheet(number, ink, InkCodec.decode(ink)?.strokes?.size ?: -1) }
        }
    }
    val canCopy = pages?.let { group -> group.none { it.strokes < 0 } && group.any { it.strokes > 0 } } == true
    val close = {
        if (discard) discard = false
        else if (inEditor) desk.closing = false
        else desk.review = null
    }
    EditorReview(
        stringResource(if (inEditor) R.string.editor_draft_close else R.string.editor_draft_review), onClose = close,
        confirm = when {
            discard -> stringResource(R.string.editor_draft_discard)
            inEditor -> stringResource(R.string.editor_mark_keep)
            available && current -> stringResource(R.string.editor_draft_resume)
            else -> null
        }, busy = desk.busy, enabled = !desk.busy && (current || inEditor),
        onApply = {
            if (discard || inEditor) viewModel.finishDrawingReview(draft, discard = discard)
            else if (source != null && available && current) desk.begin(source, draft)
        },
    ) {
        if (discard) {
            Text(stringResource(R.string.editor_draft_discard_ask), color = MaterialTheme.colorScheme.error)
        } else {
            Text(stringResource(when {
                inEditor -> R.string.editor_draft_close_help
                !available -> R.string.editor_draft_missing
                else -> R.string.editor_draft_protect
            }))
            if (draft.kind == "annotation") Text(stringResource(R.string.editor_draft_detach_pages), style = MaterialTheme.typography.bodyMedium)
            if (pages == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            pages?.let { sheets ->
                EditorResultPage(sheets) { page ->
                    if (page.strokes < 0) Text(stringResource(R.string.ink_unreadable), color = MaterialTheme.colorScheme.error)
                    else {
                        Text(stringResource(R.string.editor_draft_page, page.number, page.strokes), style = MaterialTheme.typography.labelLarge)
                        if (page.strokes > 0) Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                            CanvasSketchPreview(page.ink, Modifier.fillMaxWidth().height(132.dp).padding(8.dp))
                        }
                    }
                }
            }
            if (!inEditor && canCopy) {
                Text(stringResource(R.string.editor_draft_detach), style = MaterialTheme.typography.bodySmall)
                OutlinedButton({ viewModel.finishDrawingReview(draft, copy = true) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !desk.busy && current && state.canEditBoard()) {
                    Text(stringResource(R.string.editor_draft_copy))
                }
            }
            TextButton({ discard = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !desk.busy && (current || inEditor)) {
                Text(stringResource(R.string.editor_draft_discard), color = MaterialTheme.colorScheme.error)
            }
        }
        if (!inEditor && !current) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        if (desk.storageFailed || desk.failed) Text(stringResource(R.string.editor_draft_not_kept), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun CanvasInkEditor(viewModel: CanvasEditorViewModel, state: CanvasEditorUiState, locked: Set<String>) {
    if (state.loading) return
    val desk = viewModel.inkSession
    desk.active?.let { source ->
        key(source.token) {
            val receipt by viewModel.sketchSave.collectAsStateWithLifecycle()
            val save = receipt?.takeIf { it.token == source.token }
            val saved = save != null && !save.saving && !save.failed
            LaunchedEffect(saved) {
                if (saved && desk.active === source) {
                    viewModel.consumeSketchSave(source.token)
                    viewModel.setInkSelection(null)
                    desk.finish()
                }
            }
            val recovery = desk.latest?.takeIf(source::accepts)
            val attached = source.available(state, locked)
            val annotation = source.file?.let(state.files::get)
            val node = source.node
            val persisting = desk.busy || save?.saving == true
            val label = when {
                desk.storageFailed -> R.string.editor_draft_not_kept
                desk.failed || save?.failed == true -> R.string.editor_mark_retry
                else -> null
            }
            when {
                saved -> Unit
                !attached && !persisting -> EditorReview(
                    stringResource(R.string.editor_draft_review), onClose = viewModel::closeInk,
                ) {
                    Text(stringResource(if (source.file != null) R.string.editor_mark_source_changed else R.string.editor_draft_missing))
                    if (recovery != null) {
                        Button(viewModel::closeInk, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.editor_mark_keep))
                        }
                    }
                }
                source.file != null && node != null && annotation != null -> CanvasSourceInkDialog(
                    annotation, source.original, recovery = recovery,
                    onDraft = { draft ->
                        viewModel.keepDrawingDraft(draft.copy(nodeId = node, fileVersion = source.version, sourceId = source.file))
                    },
                    onSave = { updates ->
                        viewModel.saveFileMarkup(node, updates, source.original, source.version, expectedDraft = desk.latest)
                    },
                    onSaveSelection = { selection, updates ->
                        viewModel.saveFileMarkup(node, updates, source.original, source.version, selection, desk.latest)
                    },
                    onDismiss = viewModel::closeInk, onSelectionChanged = viewModel::setInkSelection,
                    saving = persisting, problem = label,
                )
                source.file == null -> {
                    val chains = state.edges.filter { it.label == InkSheets.CONTINUES_LABEL }
                    val previous = chains.associate { it.toNodeId to it.fromNodeId }
                    val earlier = mutableSetOf<String>()
                    var parent = previous[node]
                    while (parent != null && earlier.add(parent)) parent = previous[parent]
                    val tail = chains.none { it.fromNodeId == node }
                    val limit = if (tail) (InkSheets.MAX_SHEETS - earlier.size).coerceAtLeast(1) else 1
                    if ((recovery?.pages?.size ?: 0) >= limit) {
                        EditorReview(stringResource(R.string.editor_draft_review), viewModel::closeInk) {
                            Text(stringResource(R.string.editor_changed))
                        }
                    } else CanvasSketchPadDialog(
                        initial = source.original, editingExisting = node != null, recovery = recovery?.sketch,
                        selectionOwnerId = node?.let { viewModel.canvasId }, selectionPageId = node,
                        onSelectionChanged = viewModel::setInkSelection, onSaveSelection = viewModel::saveInkSelection,
                        sheetLimit = limit, sheetNumber = earlier.size + 1,
                        recoveredSheets = recovery?.pages?.toSortedMap()?.values?.toList().orEmpty(),
                        onSheetDraft = { sheets ->
                            viewModel.keepDrawingDraft(CanvasDrawingDraft(node, "sketch", source.original,
                                sketch = sheets.first(), pages = sheets.drop(1).mapIndexed { index, ink -> index + 2 to ink }.toMap()))
                        },
                        onSave = {}, saving = persisting, problem = label,
                        onSaveSheets = { sheets ->
                            viewModel.addDrawingSheets(sheets, node, source.original.takeIf { node != null }, desk.latest, source.token)
                        },
                        onDismiss = viewModel::closeInk,
                    )
                }
            }
        }
    }
    CanvasDraftReview(viewModel, state, locked)
}
