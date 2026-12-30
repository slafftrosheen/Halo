package com.halo.app.ui.workspace

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.EditorStrip
import kotlinx.coroutines.*

internal class StudioEffectPreview(val request: Any, val bitmap: Bitmap?, val failed: Boolean = false)

/** Only the matching request may enable Apply. The previous image stays visible while a slider moves. */
@Composable
internal fun rememberEffectPreview(request: Any?, render: suspend () -> Bitmap?): StudioEffectPreview? {
    val result by produceState<StudioEffectPreview?>(null, request) {
        if (request == null) { value = null; return@produceState }
        delay(64)
        var owned: Bitmap? = null
        try {
            owned = render()
            ensureActive()
            value = StudioEffectPreview(request, owned)
            owned = null
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { value = StudioEffectPreview(request, null, failed = true) }
        finally { owned?.recycle() }
    }
    // A published bitmap may still be referenced by a RenderNode after disposal. Recycle only unpublished frames.
    return result
}

@Composable
internal fun StudioEffectReview(
    title: String, layer: String, left: Boolean, enabled: Boolean, updating: Boolean,
    showingSource: Boolean, showSource: (Boolean) -> Unit, close: () -> Unit, apply: () -> Unit,
    preview: @Composable BoxScope.() -> Unit, tools: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false,
        securePolicy = SecureFlagPolicy.SecureOn, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize().semantics { paneTitle = title }) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = close) { HaloIcon(R.drawable.halo_ic_close, uiText("Cancel")) }
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(layer, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(onClick = apply, enabled = enabled && !updating && !showingSource,
                        contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.editor_studio_apply), maxLines = 1)
                    }
                }
                if (updating) {
                    val message = stringResource(R.string.editor_studio_preview_progress)
                    LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = message })
                } else Spacer(Modifier.height(4.dp))
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val scale = LocalDensity.current.fontScale
                    val wide = maxWidth >= 740.dp || maxWidth >= 500.dp && maxHeight < 410.dp
                    val short = maxHeight < 300.dp || maxHeight < 420.dp && scale > 1.65f
                    val picture: @Composable (Modifier) -> Unit = { modifier ->
                        Box(modifier.background(Color(0xff242629)), contentAlignment = Alignment.Center, content = preview)
                    }
                    val controls: @Composable (Modifier) -> Unit = { modifier ->
                        Column(modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            EditorStrip {
                                FilterChip(showingSource, { showSource(true) },
                                    label = { Text(stringResource(R.string.editor_before)) })
                                FilterChip(!showingSource, { showSource(false) },
                                    label = { Text(stringResource(R.string.editor_after)) })
                            }
                            tools()
                        }
                    }
                    val scroll = rememberScrollState()
                    if (wide) {
                        val rail = (maxWidth * .42f).coerceIn(260.dp, 380.dp)
                        Row(Modifier.fillMaxSize()) {
                            val pane = Modifier.width(rail).fillMaxHeight().verticalScroll(scroll)
                            if (left) controls(pane)
                            picture(Modifier.weight(1f).fillMaxHeight())
                            if (!left) controls(pane)
                        }
                    } else if (short) {
                        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                            picture(Modifier.fillMaxWidth().height(170.dp))
                            controls(Modifier.fillMaxWidth())
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            picture(Modifier.fillMaxWidth().height((this@BoxWithConstraints.maxHeight * .42f).coerceAtMost(400.dp)))
                            controls(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll))
                        }
                    }
                }
            }
        }
    }
}
