package com.halo.app.ui.cards

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import com.halo.app.R
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.workspace.*
import com.halo.app.data.studio.studioProjectType
import com.halo.app.data.studio.StudioFileArtwork
import com.halo.app.ui.workspace.verifyStudioImport
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.study.StudyPdfPageRenderer
import kotlinx.coroutines.*

private sealed interface Preview {
    data class Page(val bitmap: Bitmap, val count: Int) : Preview
    data class Archive(val rows: List<ArchiveRow>) : Preview
    data class Text(val sample: String) : Preview
    data class Deck(val slides: List<ChatSlide>) : Preview
    data object Missing : Preview
}

private suspend fun readPreview(resolver: ContentResolver, file: WorkspaceFile, index: Int): Preview {
    val ext = file.displayName.substringAfterLast('.', "").lowercase()
    if (file.mimeType == "application/pdf" || ext == "pdf") {
        return requireNotNull(resolver.openFileDescriptor(file.uri, "r")).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                renderer.openPage(index).use { page ->
                    val (w, h) = StudyPdfPageRenderer.boundedSize(page.width, page.height)
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    Preview.Page(bitmap, renderer.pageCount)
                }
            }
        }
    }
    val job = currentCoroutineContext()
    return requireNotNull(resolver.openInputStream(file.uri)).use { input ->
        when {
            ext == "pptx" || file.mimeType.endsWith("presentationml.presentation") ->
                Preview.Deck(readChatOffice(input, true) { job.ensureActive() })
            ext == "docx" || file.mimeType.endsWith("wordprocessingml.document") ->
                Preview.Text(readChatOffice(input, false) { job.ensureActive() }.single().lines.single())
            ext == "zip" || file.mimeType == "application/zip" -> Preview.Archive(readArchive(input) { job.ensureActive() })
            PreviewFormats.text(file.displayName, file.mimeType) -> {
                val reader = input.reader(Charsets.UTF_8)
                val chars = CharArray(16385)
                var total = 0
                while (total < chars.size) {
                    job.ensureActive()
                    val count = reader.read(chars, total, chars.size - total)
                    if (count <= 0) break
                    total += count
                }
                val sample = String(chars, 0, total)
                require('\u0000' !in sample)
                Preview.Text(sample)
            }
            else -> Preview.Missing
        }
    }
}

@Composable
internal fun ChatFilePreview(id: String): Unit = key(id) {
    val file by remember(id) { Graph.workspaceFileRepository.observeFile(WorkspaceObjectId(id)) }
        .collectAsStateWithLifecycle(null)
    val objects by remember { Graph.workspaceRepository.observe(WorkspaceQuery(types =
        setOf(WorkspaceObjectType.FILE, WorkspaceObjectType.MEDIA, WorkspaceObjectType.ARTIFACT))) }
        .collectAsStateWithLifecycle(emptyList())
    val source = file
    if (source == null || objects.none { it.id.value == id }) Text(uiText("Preview unavailable"))
    else ChatLocalPreview(source)
}

@Composable
internal fun ChatLocalPreview(source: WorkspaceFile) {
    if (source.availability !in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL) ||
        source.uri.scheme != "content") {
        Text(uiText("Preview unavailable"))
    } else key(source.objectId, source.uri, source.version) {
        val context = LocalContext.current
        if (source.studioProjectType() != null) {
            StudioFileCard(source)
        } else if (source.mimeType in setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/heic", "image/avif")) {
            var image by remember { mutableStateOf<Bitmap?>(null) }
            SubcomposeAsyncImage(model = coil.request.ImageRequest.Builder(context).data(source.uri).allowHardware(false)
                .memoryCachePolicy(coil.request.CachePolicy.DISABLED).diskCachePolicy(coil.request.CachePolicy.DISABLED)
                .size(1200, 1200).build(), contentDescription = source.displayName,
                modifier = Modifier.fillMaxWidth().height(220.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                onSuccess = { image = (it.result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap },
                error = { Text(uiText("Preview unavailable")) })
            image?.let {
                ReadCodeButton(it)
                com.halo.app.cross.PictureTools(it,source.uri)
            }
        } else {
            var page by remember { mutableIntStateOf(0) }
            key(page) {
                val preview by produceState<Preview?>(null, source, page) {
                    value = try {
                        withContext(Dispatchers.IO) { readPreview(context.contentResolver, source, page) }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { Preview.Missing }
                }
                when (val item = preview) {
                    null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is Preview.Page -> {
                        Image(item.bitmap.asImageBitmap(), source.displayName, Modifier.fillMaxWidth().heightIn(max = 440.dp))
                        ReadCodeButton(item.bitmap)
                        com.halo.app.cross.PictureTools(item.bitmap,source.uri)
                        PageButtons(page, item.count) { page = it }
                    }
                    is Preview.Deck -> {
                        Text(stringResource(R.string.preview_plain), style = MaterialTheme.typography.labelMedium)
                        ChatDeck(item.slides)
                    }
                    is Preview.Archive -> ArchivePreview(item.rows,source.uri)
                    is Preview.Text -> {
                        com.halo.app.cross.InlineDataButton(item.sample,source.uri)
                        TextPreviewTools(item.sample.take(16384), truncated = item.sample.length > 16384)
                        var expanded by remember { mutableStateOf(false) }
                        val excerpt = remember(item) { item.sample.lineSequence().take(12).joinToString("\n").take(1024) }
                        SelectionContainer {
                            Text(if (expanded) item.sample.take(16384) else excerpt, fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (item.sample != excerpt) TextButton({ expanded = !expanded }) {
                            Text(stringResource(if (expanded) R.string.preview_less else R.string.preview_all))
                        }
                        if (item.sample.length > 16384) Text(stringResource(R.string.preview_truncated))
                    }
                    Preview.Missing -> Text(uiText("Preview unavailable"))
                }
            }
        }
    }
}

@Composable
internal fun StudioFileCard(file: WorkspaceFile) = key(file) {
    var failed by remember(file) { mutableStateOf(false) }
    val artwork by produceState<StudioFileArtwork?>(null, file) {
        try {
            val lease = Graph.kidsPreferences.adultActionRevision()
            val result = Graph.studioService.inspectArtwork(file) { verifyStudioImport(lease) }
            verifyStudioImport(lease)
            value = result
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
        catch (_: OutOfMemoryError) { failed = true }
    }
    val current = artwork
    when {
        failed -> Text(uiText("Preview unavailable"))
        current == null -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (current.motion != null) com.halo.app.ui.workspace.StudioLoopPlayer(current.motion, file.displayName)
            else com.halo.app.cross.ZoomableProof(current.image, file.displayName, true)
            Text(listOfNotNull(current.type.name, stringResource(R.string.desk_dimensions, current.width, current.height),
                if (current.motion == null) stringResource(R.string.desk_layer_summary, current.count, current.hidden) else null).joinToString("  ·  "),
                style = MaterialTheme.typography.labelMedium)
        }
    }
}
