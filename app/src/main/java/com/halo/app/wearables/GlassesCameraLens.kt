package com.halo.app.wearables

import android.graphics.Bitmap
import android.view.TextureView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.toolkit.labelFrame
import com.halo.app.ui.toolkit.scanFrameText
import com.halo.app.ui.toolkit.quickPhrasePairs
import com.halo.app.ui.toolkit.phraseTranslation
import com.halo.app.ui.toolkit.scanTranslationReady
import com.halo.app.ui.toolkit.translateScanLines
import com.halo.app.ui.toolkit.TranslateLanguageMenu
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.selection.SelectionContainer
import com.halo.sdk.runtime.multimodal.MediaAssetContent
import com.halo.sdk.runtime.wearables.TuneVideoProfile
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal fun TextureView.previewFrame(aspect: Float): Bitmap {
    check(isAvailable && width > 0 && height > 0)
    val ratio = aspect.coerceIn(.35f, 3f)
    val w = if (ratio > 1f) 1280 else (1280 * ratio).roundToInt()
    return requireNotNull(getBitmap(w, (w / ratio).roundToInt()))
}

internal suspend fun encodePreview(bitmap: Bitmap) = withContext(Dispatchers.Default) {
    val output = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
    MediaAssetContent(output.toByteArray(), "image/jpeg")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TuneQualityPicker(quality: TuneVideoProfile, choose: (TuneVideoProfile) -> Unit) {
    Text(stringResource(R.string.gl_quality), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TuneVideoProfile.entries.forEach { option ->
            FilterChip(quality == option, { choose(option) }, label = {
                Text(stringResource(when (option) {
                    TuneVideoProfile.DEFAULT -> R.string.gl_default
                    TuneVideoProfile.LOW -> R.string.gl_low
                    TuneVideoProfile.BALANCED -> R.string.gl_balanced
                    TuneVideoProfile.HIGH -> R.string.gl_high
                }))
            })
        }
    }
}

private enum class LensMode(val label: Int) {
    OFF(R.string.gl_off), TEXT(R.string.gl_read), SCENE(R.string.gl_scene), TRANSLATE(R.string.gl_translate), COLLECT(R.string.gl_collect), CODE(R.string.gl_code)
}

private data class LensReading(val bitmap: Bitmap, val text: String, val missing: Boolean = false,
    val lines: List<String> = emptyList())

/** The model runs only inside a visible preview. No queued frames, persistence or prompt execution. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CameraLens(photo: Int, allowed: () -> Boolean, frame: suspend () -> Bitmap,
    onInspect: ((Bitmap?) -> Unit)? = null, readout: ReadoutTarget? = null, review: suspend (Bitmap) -> Unit) {
    var mode by remember { mutableStateOf(LensMode.OFF) }
    val context = LocalContext.current
    var from by remember { mutableStateOf("en") }
    var to by remember { mutableStateOf("ru") }
    var collection by remember { mutableStateOf(emptyList<String>()) }
    var readingLines by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<Bitmap?>(null) }
    var zoom by remember(held) { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    val sample = remember(held, zoom) {
        held?.let { image ->
            if (zoom) Bitmap.createBitmap(image, image.width / 4, image.height / 4,
                maxOf(1, image.width / 2), maxOf(1, image.height / 2)) else image
        }
    }
    LaunchedEffect(sample) { onInspect?.invoke(sample) }
    var result by remember(mode, from, to, photo, sample) { mutableStateOf<LensReading?>(null) }
    var failed by remember(mode, photo, from, to, sample) { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var reviewError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentFrame by rememberUpdatedState(frame)
    val currentAccess by rememberUpdatedState(allowed)
    LaunchedEffect(mode, photo, reviewing, from, to, sample, readingLines) {
        if (mode == LensMode.OFF || reviewing || readingLines) return@LaunchedEffect
        do {
            try {
                check(currentAccess())
                val bitmap = sample ?: currentFrame()
                val selected = mode
                val source = from
                val target = to
                val reading = withContext(Dispatchers.Default) {
                    if (selected == LensMode.CODE) {
                        val code = readGlassesCode(bitmap)
                        LensReading(bitmap, code?.let { it.format + "\n" + it.value }.orEmpty())
                    } else if (selected == LensMode.SCENE) LensReading(bitmap, labelFrame(bitmap).orEmpty())
                    else {
                        val lines = scanFrameText(bitmap).take(12)
                        val text = lines.joinToString(" ") { it.text }.trim().take(500)
                        val plain = LensReading(bitmap, text, lines = lines.map { it.text })
                        if (selected != LensMode.TRANSLATE || text.isBlank() || source == target) plain
                        else {
                            ensureActive()
                            val known = quickPhrasePairs(context.resources, source, target).phraseTranslation(text)
                            when {
                                known != null -> LensReading(bitmap, known)
                                !scanTranslationReady(source, target) -> plain.copy(missing = true)
                                else -> {
                                    ensureActive()
                                    val translated = translateScanLines(lines.take(6), source, target, download = false)
                                    LensReading(bitmap, translated.joinToString(" ") { it.text }.take(500))
                                }
                            }
                        }
                    }
                }
                ensureActive()
                check(currentAccess())
                if (selected == LensMode.COLLECT && mode == selected)
                    collection = collectedLines(collection, reading.lines)
                if (selected == LensMode.CODE && reading.text.isNotBlank() && photo == 0 &&
                    sample == null && onInspect != null) held = bitmap
                result = reading
                failed = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { result = null; failed = true; break }
            // Stills get one pass per photo. Video is sampled only after the prior analysis completed.
            if (photo > 0 || sample != null) break
            delay(2500)
        } while (isActive && currentAccess())
    }
    val height = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    Column(Modifier.fillMaxWidth().heightIn(max = minOf(314, (height * .38f).toInt()).dp).verticalScroll(rememberScrollState())) {
        if (onInspect == null) Text(stringResource(R.string.gl_on_device), style = MaterialTheme.typography.labelLarge)
        else Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            if (held == null) Text(stringResource(R.string.gl_on_device), Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge)
            else FilterChip(zoom, { zoom = !zoom }, enabled = !reviewing,
                label = { Text(stringResource(R.string.gl_zoom)) }, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                if (held != null) held = null
                else {
                    val analyzed = result?.bitmap
                    holding = true
                    reviewError = false
                    scope.launch {
                        try {
                            check(currentAccess())
                            val snapshot = analyzed ?: currentFrame()
                            check(currentAccess())
                            held = snapshot
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { reviewError = true }
                        finally { holding = false }
                    }
                }
            }, enabled = !reviewing && !holding) {
                Text(stringResource(if (held == null) R.string.gl_hold else R.string.gl_unhold))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LensMode.entries.forEach { option ->
                FilterChip(mode == option, { mode = option }, label = { Text(stringResource(option.label)) },
                    enabled = !reviewing)
            }
        }
        if (mode == LensMode.TRANSLATE) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) {
                    TranslateLanguageMenu(from, !reviewing, stringResource(R.string.dailytool_from), to) {
                        if (it == to) to = from
                        from = it
                    }
                }
                Box(Modifier.weight(1f)) {
                    TranslateLanguageMenu(to, !reviewing, stringResource(R.string.dailytool_to), from) {
                        if (it == from) from = to
                        to = it
                    }
                }
            }
            if (from in setOf("ru", "uk")) Text(stringResource(R.string.gl_latin), style = MaterialTheme.typography.bodySmall)
            if (result?.missing == true) Text(stringResource(R.string.gl_need_pack),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        if (mode != LensMode.OFF) {
            val label = when {
                failed -> stringResource(R.string.gl_ai_error)
                result == null -> stringResource(R.string.gl_scanning)
                result?.text.isNullOrBlank() && mode == LensMode.CODE -> stringResource(R.string.gl_no_code)
                result?.text.isNullOrBlank() -> stringResource(R.string.gl_no_match)
                else -> result?.text.orEmpty()
            }
            CodeDisclosure(if (mode == LensMode.CODE) label.substringAfter('\n', "") else "") {
                SelectionContainer { Text(label, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (mode == LensMode.CODE) Text(stringResource(R.string.gl_code_help),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (mode == LensMode.COLLECT || collection.isNotEmpty() || readout != null && !result?.text.isNullOrBlank()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mode == LensMode.COLLECT || collection.isNotEmpty()) TextButton(
                    { readingLines = true }, enabled = collection.isNotEmpty() && !reviewing
                ) { Text(stringResource(R.string.gl_lines, collection.size)) }
                if (readout != null && mode != LensMode.CODE) result?.text?.takeIf { it.isNotBlank() }?.let {
                    FrameReadoutButton(it, readout, currentAccess)
                }
            }
            if (mode == LensMode.COLLECT) Text(stringResource(R.string.gl_collect_hint),
                style = MaterialTheme.typography.bodySmall)
        }
        if (readingLines) CollectedText(collection, clear = {
            collection = emptyList()
            readingLines = false
            mode = LensMode.OFF
        }, close = { readingLines = false })
        OutlinedButton(onClick = {
            if (reviewing) return@OutlinedButton
            val analyzed = result?.bitmap
            reviewing = true
            reviewError = false
            scope.launch {
                try {
                    check(currentAccess())
                    val snapshot = analyzed ?: sample ?: currentFrame()
                    check(currentAccess())
                    review(snapshot)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { reviewError = true }
                finally { reviewing = false }
            }
        }, enabled = !reviewing && !holding, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(if (result != null) R.string.gl_review_sample else R.string.gl_review))
        }
        if (reviewError) Text(stringResource(R.string.gl_review_error), color = MaterialTheme.colorScheme.error)
    }
}
