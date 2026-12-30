package com.halo.app.cross

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.instruments.EditorStrip
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Render the bytes about to go through the picker, never the source bitmap or the editable marks. */
internal fun renderImagePdf(context: Context, bytes: ByteArray, expectedPages: Int, index: Int): Bitmap {
    val file = File.createTempFile("proof-", ".pdf", context.cacheDir)
    try {
        file.writeBytes(bytes)
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            file.delete()
            PdfRenderer(fd).use { renderer ->
                require(renderer.pageCount == expectedPages && index in 0 until expectedPages)
                renderer.openPage(index).use { page ->
                    val scale = 1360f / maxOf(page.width, page.height)
                    val bitmap = Bitmap.createBitmap((page.width * scale).roundToInt().coerceAtLeast(1),
                        (page.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return bitmap
                }
            }
        }
    } finally { file.delete() }
}

@Composable
internal fun ImagePdfPreview(
    bytes: ByteArray, sources: List<Int>, saving: Boolean = false, onBack: (() -> Unit)? = null,
    labelForSource: ((Int) -> String)? = null,
    export: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var index by remember(bytes) { mutableIntStateOf(0) }
    var visited by remember(bytes) { mutableStateOf(emptySet<Int>()) }
    var failed by remember(bytes, index) { mutableStateOf(false) }
    val page by key(bytes, index) {
        produceState<Bitmap?>(null) {
            val position = index
            try {
                value = withContext(Dispatchers.IO) { renderImagePdf(context, bytes, sources.size, position) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            catch (_: OutOfMemoryError) { failed = true }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EditorStrip {
            if (onBack != null) OutlinedButton(onBack, enabled = !saving) { Text(stringResource(R.string.editor_pdf_back)) }
            Text(stringResource(R.string.editor_pdf_review), style = MaterialTheme.typography.titleMedium)
        }
        Text(stringResource(R.string.editor_pdf_flat), style = MaterialTheme.typography.bodySmall)
        if (sources.size > 1) EditorStrip {
            sources.forEachIndexed { i, number ->
                FilterChip(i == index, { index = i }, enabled = !saving, label = {
                    Text((labelForSource?.invoke(number) ?: stringResource(R.string.editor_pdf_source, number)) + if (i in visited) "  ✓" else "")
                })
            }
        }
        val bitmap = page
        if (bitmap == null) {
            if (failed) Text(stringResource(R.string.editor_pdf_fail), color = MaterialTheme.colorScheme.error)
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            val label = stringResource(R.string.capture_page_count, index + 1, sources.size)
            Image(bitmap.asImageBitmap(), label, Modifier.fillMaxWidth().heightIn(min = 132.dp, max = 350.dp),
                contentScale = ContentScale.Fit)
            Text("$label  ·  ${(bytes.size + 1023) / 1024} KiB", style = MaterialTheme.typography.labelLarge)
            val next = sources.indices.firstOrNull { it !in visited && it != index }
            if (next != null) {
                Button({ visited = visited + index; index = next }, Modifier.fillMaxWidth(), enabled = !saving) {
                    Text(stringResource(R.string.editor_pdf_next))
                }
            } else export()
        }
    }
}
