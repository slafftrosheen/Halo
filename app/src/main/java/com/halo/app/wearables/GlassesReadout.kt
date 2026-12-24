package com.halo.app.wearables

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.R
import com.halo.sdk.runtime.wearables.frame.FrameReadout
import kotlinx.coroutines.*

/** Only text lives here. Closing the preview releases every line. */
internal fun collectedLines(before: List<String>, incoming: List<String>): List<String> {
    val result = before.toMutableList()
    for (raw in incoming) {
        if (result.size >= 40) break
        val line = raw.filterNot { it.isISOControl() && !it.isWhitespace() }
            .trim().replace(Regex("\\s+"), " ").take(180)
        if (line.isNotEmpty() && result.none { it.equals(line, true) }) result += line
    }
    return result
}

@Composable
internal fun CollectedText(lines: List<String>, clear: () -> Unit, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.gl_lines, lines.size)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.gl_collect_hint), style = MaterialTheme.typography.bodySmall)
                com.halo.app.ui.cards.TextPreviewTools(lines.joinToString("\n"))
                SelectionContainer { Text(lines.joinToString("\n")) }
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(clear) { Text(stringResource(R.string.gl_clear_lines)) } })
}

internal class ReadoutTarget(val version: () -> String, val show: suspend (String, String) -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FrameReadoutButton(text: String, target: ReadoutTarget, allowed: () -> Boolean) {
    val pages = remember(text) { FrameReadout.pages(text) }
    var version by remember(text) { mutableStateOf<String?>(null) }
    TextButton(onClick = { if (allowed()) version = target.version() }) {
        Text(stringResource(R.string.gl_on_frame))
    }
    val request = version ?: return
    var index by remember { mutableIntStateOf(0) }
    var status by remember(index) { mutableIntStateOf(0) }
    var busy by remember(request) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) version = null },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.gl_on_frame)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pages.isEmpty()) Text(stringResource(R.string.gl_glyphs))
                else {
                    Text(stringResource(R.string.gl_display_help), style = MaterialTheme.typography.bodyMedium)
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
                        Text(pages[index], Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.titleLarge)
                    }
                    if (pages.size > 1) {
                        Text(stringResource(R.string.gl_page, index + 1, pages.size))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton({ index-- }, enabled = !busy && index > 0) {
                                Text(stringResource(R.string.device_files_previous))
                            }
                            TextButton({ index++ }, enabled = !busy && index < pages.lastIndex) {
                                Text(stringResource(R.string.device_files_next))
                            }
                        }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (status != 0) Text(stringResource(status), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            if (pages.isNotEmpty()) Button(onClick = {
                if (busy) return@Button
                val page = pages[index]
                busy = true
                status = 0
                scope.launch {
                    try {
                        check(allowed())
                        target.show(request, page)
                        version = target.version()
                        status = R.string.gl_display_done
                    } catch (_: TimeoutCancellationException) { status = R.string.gl_display_failed }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { status = R.string.gl_display_failed }
                    finally { busy = false }
                }
            }, enabled = !busy) { Text(stringResource(R.string.gl_show_page)) }
        },
        dismissButton = { TextButton({ version = null }, enabled = !busy) { Text(stringResource(android.R.string.cancel)) } })
}
