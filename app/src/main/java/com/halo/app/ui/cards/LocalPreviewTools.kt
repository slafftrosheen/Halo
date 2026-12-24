package com.halo.app.ui.cards

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.halo.app.R
import com.halo.app.wearables.GlassesCode
import com.halo.app.wearables.readGlassesCode
import kotlinx.coroutines.*

internal fun canRenderQr(text: String): Boolean = text.isNotBlank() && text.length <= 900 &&
    text.toByteArray().size <= 900 && text.none { it.isISOControl() && it !in "\n\r\t" ||
        it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }

internal fun localQr(text: String): Bitmap {
    require(canRenderQr(text))
    val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 640, 640,
        mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 4))
    val pixels = IntArray(bits.width * bits.height) { index ->
        if (bits[index % bits.width, index / bits.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, bits.width, bits.height, Bitmap.Config.ARGB_8888)
}

@Composable
internal fun LocalQrPreview(text: String) = key(text) {
    val bitmap by produceState<Bitmap?>(null, text) {
        value = withContext(Dispatchers.Default) { localQr(text) }
    }
    bitmap?.let {
        Image(it.asImageBitmap(), stringResource(R.string.ob_qr), Modifier.fillMaxWidth().height(246.dp),
            filterQuality = FilterQuality.None)
    } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
internal fun ReadCodeButton(image: Bitmap, enabled: Boolean = true) = key(image) {
    var requested by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<GlassesCode?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(requested) {
        if (requested) {
            try {
                result = withContext(Dispatchers.Default) { readGlassesCode(image) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finished = true
        }
    }
    Column(Modifier.fillMaxWidth()) {
        TextButton({
            result = null
            failed = false
            finished = false
            requested = !requested
        }, enabled = enabled) {
            Text(stringResource(if (requested) R.string.ob_hide_code else R.string.ob_read_code))
        }
        if (requested && !finished) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (requested && finished) {
            val value = result
            if (value == null) Text(stringResource(if (failed) R.string.gl_ai_error else R.string.gl_no_code))
            else {
                Text(value.format, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                com.halo.app.wearables.CodeDisclosure(value.value) {
                    SelectionContainer { Text(value.value, Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodyMedium) }
                }
                Text(stringResource(R.string.gl_code_help), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

internal fun matchingLines(text: String, term: String): List<IndexedValue<String>> {
    if (term.isBlank() || term.length > 80) return emptyList()
    return text.take(65536).lineSequence().withIndex().filter { it.value.contains(term, ignoreCase = true) }
        .take(101).toList()
}

/** Rendering controls operate only on text the user can already see. No URL or code execution. */
@Composable
internal fun TextPreviewTools(text: String, truncated: Boolean = false) {
    if (text.isNotBlank()) key(text, truncated) { TextPreviewControls(text, truncated) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextPreviewControls(text: String, truncated: Boolean) {
    var find by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf(false) }
    val fits = !truncated && remember(text) { canRenderQr(text) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ find = !find; qr = false }) {
                Text(stringResource(if (find) R.string.ob_close_find else R.string.ob_find))
            }
            if (fits) TextButton({ qr = !qr; find = false }) {
                Text(stringResource(if (qr) R.string.ob_hide_code else R.string.ob_qr))
            }
        }
        if (qr) LocalQrPreview(text)
        if (find) {
            var term by remember { mutableStateOf("") }
            var index by remember(term) { mutableIntStateOf(0) }
            val hits = remember(term) { matchingLines(text, term) }
            OutlinedTextField(term, { term = it.take(80) }, label = { Text(stringResource(R.string.ob_find)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (truncated || text.length > 65536) Text(stringResource(R.string.preview_truncated))
            if (hits.isNotEmpty()) {
                val hit = hits[index]
                val start = (hit.value.indexOf(term, ignoreCase = true) - 48).coerceAtLeast(0)
                Text(stringResource(R.string.ob_hit, hit.index + 1, index + 1,
                    if (hits.size > 100) "100+" else hits.size.toString()), style = MaterialTheme.typography.labelMedium)
                SelectionContainer {
                    Text((if (start > 0) "…" else "") + hit.value.drop(start).take(320),
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
                FlowRow {
                    TextButton({ index-- }, enabled = index > 0) { Text(stringResource(R.string.device_files_previous)) }
                    TextButton({ index++ }, enabled = index < minOf(100, hits.size) - 1) {
                        Text(stringResource(R.string.device_files_next))
                    }
                }
            } else if (term.isNotBlank()) Text(stringResource(R.string.beta_device_no_matches))
        }
    }
}
