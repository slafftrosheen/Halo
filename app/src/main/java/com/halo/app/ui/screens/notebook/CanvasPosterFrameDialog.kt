package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.studio.StudioService
import com.halo.app.data.workspace.CanvasImageFormat
import com.halo.app.di.ManualDependencyGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private data class PosterChoice(val id: String, val title: String, val revision: Long)

@Composable
internal fun PosterFrameReviewButton(node: CanvasNode, title: String, enabled: Boolean, onReview: (CanvasNode) -> Unit) {
    TextButton(onClick = { onReview(node) }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.poster_frame_review, title))
    }
}

/** Freeze the displayed inputs for one review. Never silently retry with a newly observed revision. */
@Composable
internal fun CanvasPosterFrameDialog(board: String, node: CanvasNode?, dismiss: () -> Unit) {
    val studio = ManualDependencyGraph.studioService
    var version by remember(board, node) { mutableStateOf<String?>(null) }
    var choices by remember(board, node) { mutableStateOf(emptyList<PosterChoice>()) }
    var message by remember(board, node) { mutableStateOf<Int?>(null) }
    var outputId by remember(board, node) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(board, node) {
        try {
            val reviewed = studio.boardVersion(board)
            val ids = if (node == null) studio.projects.observePosters().first().map { it.id } else listOfNotNull(node.refObjectId)
            choices = ids.mapNotNull { studio.projects.get(it)?.takeIf { p -> p.session.current.fixedPoster }?.let { p ->
                if (node != null) studio.validateFrame(StudioService.Frame(board, reviewed, node.id), p.id, p.revision)
                PosterChoice(p.id, p.title, p.revision)
            } }
            if (choices.isEmpty()) message = if (node == null) R.string.poster_frame_empty else R.string.poster_frame_unavailable
            version = reviewed
        } catch (c: CancellationException) { throw c } catch (_: Exception) { message = R.string.poster_frame_unavailable }
    }
    fun act(operation: suspend () -> Int) {
        if (busy || message != null) return
        busy = true
        scope.launch { try { message = operation() } catch (c: CancellationException) { throw c }
            catch (_: Exception) { message = R.string.poster_frame_failed }
            finally { busy = false } }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.poster_frame_title), Modifier.semantics { heading() }) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val v = version
            val status = message
            if (status != null || v == null) Text(when (status) {
                null -> stringResource(R.string.poster_frame_loading)
                R.string.poster_frame_saved -> stringResource(R.string.poster_frame_saved, outputId.orEmpty())
                else -> stringResource(status)
            }, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (v != null && status == null) choices.forEach { p ->
                Text(stringResource(R.string.poster_frame_choice, p.title, p.id, p.revision), Modifier.semantics { heading() })
                if (node == null) TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = { act {
                    studio.linkFrame(board, v, p.id, p.revision); R.string.poster_frame_linked
                } }) { Text(stringResource(R.string.poster_frame_link, p.title)) }
                else {
                    val frame = StudioService.Frame(board, v, node.id)
                    TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = { act {
                        studio.openFrame(frame, p.id, p.revision); R.string.poster_frame_requested
                    } }) { Text(stringResource(R.string.poster_frame_open)) }
                    TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = { act {
                        outputId = studio.export(p.id, p.revision, CanvasImageFormat.PNG, frame).objectId.value
                        R.string.poster_frame_saved
                    } }) { Text(stringResource(R.string.poster_frame_export)) }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.canvas_find_close)) } })
}
