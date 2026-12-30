package com.halo.app.ui.instruments

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/** The owner holds the draft. Back and outside taps never commit it. */
@Composable
internal fun EditorReview(
    title: String, onClose: () -> Unit, confirm: String? = null,
    enabled: Boolean = true, busy: Boolean = false, onApply: () -> Unit = {},
    dismissLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalDensity provides density) {
            BoxWithConstraints(Modifier.safeDrawingPadding().imePadding().padding(10.dp)) {
                val compact = maxHeight < 360.dp || density.fontScale > 1.4f && maxHeight < 500.dp
                val largeOnPhone = maxWidth < 430.dp && density.fontScale > 1.25f
                Surface(Modifier.widthIn(max = 780.dp).fillMaxWidth().heightIn(max = 860.dp).semantics { paneTitle = title },
                    shape = RoundedCornerShape(if (compact) 18.dp else 28.dp), tonalElevation = 4.dp) {
                    Column(Modifier.then(if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
                        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f).semantics { heading() },
                                style = if (largeOnPhone) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                                maxLines = if (largeOnPhone) 3 else 2, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = onClose, enabled = !busy) {
                                HaloIcon(R.drawable.halo_ic_close, uiText("Close"))
                            }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Column(Modifier.fillMaxWidth()
                            .then(if (compact) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
                            .padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                            content = content)
                        if (confirm != null) {
                            HorizontalDivider()
                            ReviewFooter(confirm, dismissLabel ?: uiText("Cancel"), enabled && !busy, busy, onClose, onApply)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewFooter(confirm: String, dismiss: String, enabled: Boolean, busy: Boolean, close: () -> Unit, apply: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val stack = maxWidth < 260.dp * scale ||
            (confirm.length > 18 || dismiss.length > 11 || confirm.length + dismiss.length > 26) && maxWidth < 360.dp * scale
        if (stack) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Button(apply, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) { Text(confirm) }
                TextButton(close, Modifier.heightIn(min = 48.dp), enabled = !busy) { Text(dismiss) }
            }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = close, enabled = !busy, modifier = Modifier.weight(1f, false).heightIn(min = 48.dp)) {
                Text(dismiss)
            }
            Button(onClick = apply, enabled = enabled, modifier = Modifier.weight(1.6f, false).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) { Text(confirm) }
        }
    }
}

@Composable
internal fun EditorStrip(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
internal fun EditorCompare(
    before: String = stringResource(R.string.editor_before),
    after: String = stringResource(R.string.editor_after),
    content: @Composable (after: Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 540.dp && LocalDensity.current.fontScale < 1.6f) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(false, true).forEach { changed ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (changed) after else before, style = MaterialTheme.typography.labelLarge)
                        content(changed)
                    }
                }
            }
        } else {
            var changed by remember { mutableStateOf(true) }
            Column {
                EditorStrip {
                    FilterChip(!changed, { changed = false }, label = { Text(before) })
                    FilterChip(changed, { changed = true }, label = { Text(after) })
                }
                content(changed)
            }
        }
    }
}

@Composable
internal fun <T> EditorResultPage(items: List<T>, content: @Composable (T) -> Unit) {
    val pageSize = 8
    var start by remember(items) { mutableIntStateOf(0) }
    val end = minOf(items.size, start + pageSize)
    if (items.size > pageSize) {
        key(items) {
            ReviewPages(start, end, pageSize, items.size) { start = it }
        }
    }
    for (i in start until end) key(i) { content(items[i]) }
}

@Composable
private fun ReviewPages(start: Int, end: Int, size: Int, count: Int, jump: (Int) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var number by remember { mutableStateOf("") }
    val position = number.toIntOrNull()?.takeIf { it in 1..count }
    val hint = stringResource(R.string.editor_result_go, count)
    fun go() {
        val target = position ?: return
        jump(target - 1)
        number = ""
        editing = false
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ editing = false; jump((start - size).coerceAtLeast(0)) }, enabled = start > 0) {
                HaloIcon(R.drawable.halo_control_chevron_right, uiText("Previous"), Modifier.rotate(180f))
            }
            TextButton(onClick = { editing = !editing; number = "" }, modifier = Modifier.weight(1f)
                .heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite; onClick(label = hint, action = null) }) {
                Text(stringResource(R.string.editor_jump_page, start + 1, end, count))
                HaloIcon(R.drawable.halo_ic_chevron_down, null, Modifier.size(18.dp).rotate(if (editing) 180f else 0f))
            }
            IconButton({ editing = false; jump(start + size) }, enabled = end < count) {
                HaloIcon(R.drawable.halo_control_chevron_right, uiText("Next"))
            }
        }
        if (editing) {
            OutlinedTextField(number, { number = it.filter(Char::isDigit).take(count.toString().length) },
                singleLine = true, label = { Text(hint) }, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }), isError = number.isNotEmpty() && position == null)
            TextButton({ go() }, enabled = position != null, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.editor_result_jump))
            }
        }
    }
}

/** An inspector that can remain visible while the user changes selection on a wide work surface. */
@Composable
internal fun EditorDock(title: String, onClose: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxHeight().semantics { paneTitle = title }, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = onClose) { HaloIcon(R.drawable.halo_ic_close, uiText("Close")) }
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().weight(1f), content = content)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorActions(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}
