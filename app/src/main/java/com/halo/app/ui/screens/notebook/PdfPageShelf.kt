package com.halo.app.ui.screens.notebook

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.CanvasPdfPageTools
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.language.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Bound descriptor use when the strip is flung quickly, especially with linked documents.
private val pdfPreviewSlots = Semaphore(2)

@Composable
internal fun PdfPageShelf(
    file: WorkspaceFile, count: Int, focused: Int, included: List<Int>,
    enabled: Boolean, onSelect: (Int) -> Unit,
) {
    val list = rememberLazyListState()
    LaunchedEffect(focused, count) {
        if (focused in 1..count && list.layoutInfo.visibleItemsInfo.none { it.index == focused - 1 })
            list.scrollToItem(focused - 1)
    }
    val colours = MaterialTheme.colorScheme
    LazyRow(Modifier.fillMaxWidth(), state = list, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(count, key = { it + 1 }) { index ->
            val number = index + 1
            val order = included.indexOf(number)
            val active = focused == number
            val contained = order >= 0
            Surface(onClick = { onSelect(number) }, enabled = enabled,
                modifier = Modifier.width(94.dp).semantics { selected = active },
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(if (active) 2.dp else 1.dp, if (active) colours.primary else colours.outlineVariant),
                color = if (contained) colours.secondaryContainer else colours.surfaceContainerHigh) {
                Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PdfPagePicture(file, number, thumb = true, modifier = Modifier.size(72.dp, 80.dp))
                    Text(stringResource(R.string.editor_pdf_source, number), style = MaterialTheme.typography.labelMedium)
                    if (contained) Text("✓ ${order + 1}", style = MaterialTheme.typography.labelSmall,
                        color = colours.onSecondaryContainer)
                }
            }
        }
    }
}

@Composable
internal fun PdfPagePicture(
    file: WorkspaceFile, number: Int, modifier: Modifier,
    turns: Int = 0, thumb: Boolean = false, onLoaded: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val notify by rememberUpdatedState(onLoaded)
    key(file.objectId, file.version, number, turns, thumb) {
        var bitmap by remember { mutableStateOf<Bitmap?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            try {
                if (thumb) delay(70)
                bitmap = pdfPreviewSlots.withPermit {
                    val raw = if (thumb) CanvasPdfPageTools.thumbnail(context, file, number)
                        else CanvasPdfPageTools.preview(context, file, number)
                    if (turns == 0) raw else {
                        val rotation = Matrix().apply { setRotate(90f * turns) }
                        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, rotation, false)
                        if (rotated !== raw) raw.recycle()
                        rotated
                    }
                }
                notify(true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true; notify(false) }
            catch (_: OutOfMemoryError) { failed = true; notify(false) }
        }
        // Never recycle a bitmap once published to Compose. Android may still retain the display list.
        Box(modifier, contentAlignment = Alignment.Center) {
            val current = bitmap
            when {
                current != null -> Image(current.asImageBitmap(),
                    if (thumb) null else stringResource(R.string.editor_pdf_rotation, number, turns * 90),
                    Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                failed -> Text(if (thumb) "—" else uiText("PDF preview unavailable"), color = MaterialTheme.colorScheme.error)
                else -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
    }
}
