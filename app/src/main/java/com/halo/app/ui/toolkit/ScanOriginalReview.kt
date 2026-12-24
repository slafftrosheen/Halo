package com.halo.app.ui.toolkit

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.screens.notebook.ToolZoneHeader
import com.halo.app.ui.workspace.InspectableImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** OCR may return an entire column before the next, even on a simple printed table. */
internal fun scanTableText(lines: List<HaloScanLine>): String {
    if (lines.any { it.position == null }) return lines.toScanTranscription()
    val bands = mutableListOf<MutableList<HaloScanLine>>()
    for (line in lines.sortedBy { requireNotNull(it.position).centerY() }) {
        val box = requireNotNull(line.position)
        val anchor = bands.lastOrNull()?.first()?.position
        if (anchor != null && kotlin.math.abs(box.centerY() - anchor.centerY()) <=
            minOf(anchor.height(), box.height()) / 2) bands.last().add(line)
        else bands.add(mutableListOf(line))
    }
    return bands.joinToString("\n") { row ->
        row.sortedBy { requireNotNull(it.position).left }.joinToString("\t") { it.text.trim() }
    }
}

internal fun decodeScanOriginal(bytes: ByteArray): Bitmap {
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val ratio = (2200f / maxOf(info.size.width, info.size.height)).coerceAtMost(1f)
            decoder.setTargetSize((ratio * info.size.width).toInt().coerceAtLeast(1),
                (ratio * info.size.height).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2200) sample *= 2
    val image = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample }))
    val exif = androidx.exifinterface.media.ExifInterface(bytes.inputStream())
    val transform = android.graphics.Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(image, 0, 0, image.width, image.height, transform, true)
}

@Composable
internal fun ScanOriginalReview(args: Array<String>, back: () -> Unit, open: (String) -> Unit) {
    val context = LocalContext.current
    val id = args.getOrNull(0)
    val digest = args.getOrNull(1)
    val family = args.getOrNull(2)?.toLongOrNull()
    var image by remember(id, digest) { mutableStateOf<Bitmap?>(null) }
    var original by remember(id, digest) { mutableStateOf<ScanOriginal?>(null) }
    var text by remember(id, digest) { mutableStateOf<String?>(null) }
    var failed by remember(id, digest) { mutableStateOf(false) }
    LaunchedEffect(id, digest, family) {
        try {
            requireAdultToolkit(context, requireNotNull(family))
            Graph.haloPause.requireActive()
            val (source, bytes) = Graph.notebookAssetRepository.openScanOriginal(Graph.appDatabase,
                Graph.workspaceMediaAiPolicy, requireNotNull(id), requireNotNull(digest))
            val bitmap = withContext(Dispatchers.IO) { decodeScanOriginal(bytes) }
            requireAdultToolkit(context, family)
            Graph.haloPause.requireActive()
            image = bitmap
            original = source
            val rows = try { scanTableText(scanFrameText(bitmap)) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { "" }
            source.checkCurrent(Graph.appDatabase, Graph.workspaceMediaAiPolicy)
            requireAdultToolkit(context, family)
            Graph.haloPause.requireActive()
            text = rows
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { image = null; original = null; failed = true }
    }
    BindShellPageActions(ShellPageOwner("scan", objectId = id, activeToolId = "scan",
        sourceIdentity = digest, canonicalSourceVersion = digest, guidanceBlocked = true), emptyList())
    Column(Modifier.fillMaxSize()) {
        ToolZoneHeader(stringResource(R.string.astra_scan), back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (failed) {
                Text(stringResource(R.string.flow_scan_failed), color = MaterialTheme.colorScheme.error)
                TextButton(back) { Text(uiText("Back")) }
            } else {
                image?.let { InspectableImage(it, uiText("Original image"), Modifier.fillMaxWidth().height(200.dp)) }
                if (text == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.flow_reading))
                    TextButton(back) { Text(uiText("Cancel")) }
                } else {
                    image?.let {
                        com.halo.app.ui.cards.ReadCodeButton(it)
                        com.halo.app.cross.PictureTools(it)
                    }
                    ScanSheetReview(text.orEmpty(), true, open, original, family)
                }
            }
        }
    }
}
