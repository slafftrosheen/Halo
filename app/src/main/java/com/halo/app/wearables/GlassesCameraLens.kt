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
    OFF(R.string.gl_off), TEXT(R.string.gl_read), SCENE(R.string.gl_scene)
}

/** The model runs only inside a visible preview. No queued frames, persistence or prompt execution. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CameraLens(photo: Int, allowed: () -> Boolean, frame: suspend () -> Bitmap,
    review: suspend (Bitmap) -> Unit) {
    var mode by remember { mutableStateOf(LensMode.OFF) }
    var result by remember(mode, photo) { mutableStateOf<String?>(null) }
    var failed by remember(mode, photo) { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var reviewError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentFrame by rememberUpdatedState(frame)
    val currentAccess by rememberUpdatedState(allowed)
    LaunchedEffect(mode, photo, reviewing) {
        if (mode == LensMode.OFF || reviewing) return@LaunchedEffect
        do {
            try {
                check(currentAccess())
                val bitmap = currentFrame()
                val reading = withContext(Dispatchers.Default) {
                    when (mode) {
                        LensMode.TEXT -> scanFrameText(bitmap).take(12).joinToString(" ") { it.text }
                        LensMode.SCENE -> labelFrame(bitmap).orEmpty()
                        LensMode.OFF -> ""
                    }.trim().take(500)
                }
                ensureActive()
                check(currentAccess())
                result = reading
                failed = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { result = null; failed = true; break }
            // Stills get one pass per photo. Video is sampled only after the prior analysis completed.
            if (photo > 0) break
            delay(2500)
        } while (isActive && currentAccess())
    }
    val height = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    Column(Modifier.fillMaxWidth().heightIn(max = minOf(220, (height * .29f).toInt()).dp).verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.gl_on_device), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LensMode.entries.forEach { option ->
                FilterChip(mode == option, { mode = option }, label = { Text(stringResource(option.label)) },
                    enabled = !reviewing)
            }
        }
        if (mode != LensMode.OFF) {
            val label = when {
                failed -> stringResource(R.string.gl_ai_error)
                result == null -> stringResource(R.string.gl_scanning)
                result.isNullOrBlank() -> stringResource(R.string.gl_no_match)
                else -> result.orEmpty()
            }
            Text(label, Modifier.padding(bottom = 6.dp), maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = {
            if (reviewing) return@OutlinedButton
            reviewing = true
            reviewError = false
            scope.launch {
                try {
                    check(currentAccess())
                    val snapshot = currentFrame()
                    check(currentAccess())
                    review(snapshot)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { reviewError = true }
                finally { reviewing = false }
            }
        }, enabled = !reviewing, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.gl_review))
        }
        if (reviewError) Text(stringResource(R.string.gl_review_error), color = MaterialTheme.colorScheme.error)
    }
}
