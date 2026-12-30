package com.halo.app.ui.screens.home

import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal fun ProjectBuffer.sourceKey(
    key: KeyEvent, tabs: ProjectBuffers, comment: String?, show: (ProjectBuffer) -> Unit,
    command: (ProjectEditCommand) -> Unit,
): Boolean {
    if (key.isAltPressed || key.action != KeyEvent.ACTION_DOWN || key.repeatCount != 0) return false
    if (!key.isCtrlPressed && !key.isMetaPressed) {
        if (!tabs.indent || key.keyCode != KeyEvent.KEYCODE_TAB) return false
        if (key.isShiftPressed) set(edit.editLines(ProjectLineEdit.OUTDENT))
        else if (edit.selection.collapsed) set(edit.insertCode(if (base.path.endsWith(".go")) "\t" else "    "))
        else set(edit.editLines(ProjectLineEdit.INDENT))
        return true
    }
    when (key.keyCode) {
        KeyEvent.KEYCODE_S -> command(if (key.isShiftPressed) ProjectEditCommand.DRAFTS else ProjectEditCommand.SAVE)
        KeyEvent.KEYCODE_F -> command(ProjectEditCommand.FIND)
        KeyEvent.KEYCODE_G -> command(ProjectEditCommand.LINE)
        KeyEvent.KEYCODE_Z -> if (key.isShiftPressed) redo() else undo()
        KeyEvent.KEYCODE_Y -> redo()
        KeyEvent.KEYCODE_P -> command(ProjectEditCommand.TREE)
        KeyEvent.KEYCODE_SLASH -> if (comment != null) set(edit.editLines(ProjectLineEdit.COMMENT, comment)) else return false
        KeyEvent.KEYCODE_TAB -> if (tabs.tabs.size > 1) {
            val next = (tabs.tabs.indexOf(this) + if (key.isShiftPressed) -1 else 1).mod(tabs.tabs.size)
            tabs.tabs[next].also { it.focusRequest = true; show(it) }
        } else return false
        else -> return false
    }
    return true
}

/** Line numbers use the actual baselines of wrapped text. No prefixes enter selection, copy, or project bytes. */
@Composable
internal fun ProjectSourceField(
    buffer: ProjectBuffer, modifier: Modifier, enabled: Boolean, valid: Boolean, mono: TextStyle,
    syntax: VisualTransformation, indent: Boolean, onShortcut: (KeyEvent) -> Boolean,
) {
    val input = buffer.edit
    val path = buffer.base.path
    val label = (if (buffer.dirty) "● " else "") + path
    val starts = remember(input.text) { projectStarts(input.text) }
    val logical = starts.binarySearch(input.selection.end).let { if (it >= 0) it else -it - 2 }.coerceAtLeast(0)
    val color = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val gutter = with(density) { (starts.size.toString().length.coerceAtLeast(2) * 8).sp.toDp() } + 18.dp
    val size = with(density) { 12.sp.toPx() }
    val paint = remember(size) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = size
            textAlign = Paint.Align.RIGHT
        }
    }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var height by remember { mutableIntStateOf(0) }
    val scroll = buffer.scroll
    val options = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii)
    val focusOwner = androidx.compose.ui.platform.LocalFocusManager.current
    val field = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_DOWN) {
                focusOwner.clearFocus()
                true
            } else enabled && onShortcut(event)
        }.semantics { contentDescription = path }
    val accept: (TextFieldValue) -> Unit = { proposed ->
        if (proposed.text.length <= SOURCE_LIMIT + 1 || proposed.text.length < input.text.length)
            buffer.set(if (indent) input.withProjectIndent(proposed, path.substringAfterLast('.')) else proposed, typing = true)
    }
    LaunchedEffect(buffer.focusRequest, enabled) {
        if (enabled && buffer.focusRequest) {
            focus.requestFocus()
            buffer.focusRequest = false
        }
    }
    BoxWithConstraints(modifier) {
        // Very large layouts use the platform field's bounded internal viewport.
        val wideEnough = maxWidth - gutter >= 164.dp
        val estimatedLines = starts.size + input.text.length / (maxWidth.value / (18f * density.fontScale)).toInt().coerceAtLeast(3)
        if (!wideEnough || estimatedLines * size * 2.8f > 90000f) {
            OutlinedTextField(input, accept, field.fillMaxHeight(), textStyle = mono, enabled = enabled, isError = !valid,
                label = { Text(label, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = options, visualTransformation = syntax)
        } else {
            val current = layout?.takeIf { it.layoutInput.text.text == input.text }
            LaunchedEffect(current, height, input.selection, focused) {
                if (current == null || height <= 0 || !focused) return@LaunchedEffect
                val caret = current.getCursorRect(input.selection.end)
                val margin = with(density) { 14.dp.toPx() }
                when {
                    caret.top - margin < scroll.value -> scroll.scrollTo((caret.top - margin).roundToInt().coerceAtLeast(0))
                    caret.bottom + margin > scroll.value + height ->
                        scroll.scrollTo((caret.bottom + margin - height).roundToInt().coerceAtLeast(0))
                }
            }
            Surface(Modifier.fillMaxSize(), shape = MaterialTheme.shapes.medium,
                color = color.surfaceContainerLowest, border = BorderStroke(if (focused) 2.dp else 1.dp,
                    when { !valid -> color.error; focused -> color.primary; else -> color.outlineVariant })) {
                Column(Modifier.fillMaxSize().padding(4.dp)) {
                    Text(label, Modifier.padding(start = 8.dp, end = 8.dp, top = 2.dp),
                        fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium, color = color.onSurfaceVariant)
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    val minHeight = with(density) { height.toDp() }
                    Box(Modifier.fillMaxWidth().weight(1f).onSizeChanged { height = it.height }.verticalScroll(scroll)) {
                        BasicTextField(input, accept, Modifier.fillMaxWidth().heightIn(min = minHeight)
                            .drawBehind {
                                drawRect(color.surfaceContainerLow, size = Size(gutter.toPx() - 6.dp.toPx(), this.size.height))
                                val lines = current ?: return@drawBehind
                                val start = lines.getLineForVerticalPosition(scroll.value.toFloat())
                                val end = lines.getLineForVerticalPosition((scroll.value + height).toFloat())
                                for (i in start..end) {
                                    val offset = lines.getLineStart(i)
                                    val number = starts.binarySearch(offset)
                                    if (focused && offset >= starts[logical] && offset < (starts.getOrNull(logical + 1) ?: Int.MAX_VALUE)) {
                                        drawRect(color.primary.copy(alpha = .08f), Offset(0f, lines.getLineTop(i)),
                                            Size(this.size.width, lines.getLineBottom(i) - lines.getLineTop(i)))
                                    }
                                    if (number >= 0) {
                                        paint.color = (if (number == logical) color.primary else color.onSurfaceVariant).toArgb()
                                        drawContext.canvas.nativeCanvas.drawText((number + 1).toString(),
                                            gutter.toPx() - 12.dp.toPx(), lines.getLineBaseline(i), paint)
                                    }
                                }
                            }.padding(start = gutter, end = 6.dp).then(field),
                            textStyle = mono.copy(color = color.onSurface), enabled = enabled,
                            keyboardOptions = options, visualTransformation = syntax,
                            cursorBrush = SolidColor(color.primary), onTextLayout = { layout = it })
                    }
                }
            }
        }
    }
}
