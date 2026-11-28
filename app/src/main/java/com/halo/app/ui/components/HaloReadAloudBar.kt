package com.halo.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.fx.rememberHaloReducedMotion
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.presence.HaloSignalFace
import com.halo.app.ui.presence.HaloSignalPresentation
import com.halo.app.ui.presence.HaloSignalState

/** Verified word ranges when available. Pausing resumes from the start of the current section. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HaloReadAloudBar(allowVoiceSettings: Boolean = true, onVoiceSettings: () -> Unit) {
    val controller = remember { Graph.readAloud }
    val state by controller.state.collectAsStateWithLifecycle()
    val followWords by controller.followWords.collectAsStateWithLifecycle()
    val current = state ?: return
    val reduced = rememberHaloReducedMotion()
    val kids by Graph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val target = if (kids) 56.dp else 48.dp
    var speeds by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (current.playing) HaloSignalFace(
                    HaloSignalPresentation(HaloSignalState.SPEAKING), size = 32.dp, zone5 = true,
                    contentDescription = uiText("Speaking"))
                Text(uiText(if (current.limited) "Read first part aloud" else "Read aloud") + " · ${current.index + 1}/${current.sections.size}",
                    style = MaterialTheme.typography.labelLarge)
            }
            if (followWords) {
                val highlight = MaterialTheme.colorScheme.primary.copy(alpha = .18f)
                val text = buildAnnotatedString {
                    append(current.current)
                    if (current.playing && current.range == null)
                        addStyle(SpanStyle(textDecoration = TextDecoration.Underline), 0, current.current.length)
                    current.range?.takeIf { it.first >= 0 && it.last < current.current.length }?.let { range ->
                        addStyle(if (reduced) SpanStyle(textDecoration = TextDecoration.Underline)
                            else SpanStyle(background = highlight),
                            range.first, range.last + 1)
                    }
                }
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                }
            }
            current.notice?.let { Text(uiText(it), style = MaterialTheme.typography.bodySmall) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { controller.sentence(-1) }, enabled = current.index > 0,
                    modifier = Modifier.size(target)) { HaloIcon(HaloGlyph.PREVIOUS, uiText("Previous section")) }
                TextButton(onClick = controller::toggle, modifier = Modifier.heightIn(min = target)) {
                    HaloIcon(if (current.playing || current.preparing) HaloGlyph.PAUSE else HaloGlyph.PLAY, null)
                    Text(uiText(if (current.preparing) "Cancel voice preparation" else if (current.playing) "Pause reading" else "Resume reading"))
                }
                IconButton(onClick = { controller.sentence(1) }, enabled = current.index < current.sections.lastIndex,
                    modifier = Modifier.size(target)) { HaloIcon(HaloGlyph.NEXT, uiText("Next section")) }
                TextButton(onClick = controller::stop, modifier = Modifier.heightIn(min = target)) { Text(uiText("Stop")) }
                TextButton(onClick = { speeds = !speeds }, modifier = Modifier.heightIn(min = target)) { Text("${current.speed}×") }
                if (allowVoiceSettings) TextButton(onClick = onVoiceSettings, modifier = Modifier.heightIn(min = target)) { Text(uiText("Voice")) }
            }
            if (speeds) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(.75, 1.0, 1.25, 1.5).forEach { rate ->
                    FilterChip(current.speed == rate, { controller.speed(rate) }, { Text("${rate}×") }, modifier = Modifier.heightIn(min = target))
                }
            }
        }
    }
}

@Composable
fun HaloReadAloud(text: String, enabled: Boolean = true, label: String? = null, compact: Boolean = false,
    category: com.halo.sdk.provider.RemoteDataCategory = com.halo.sdk.provider.RemoteDataCategory.WORKSPACE,
    sourceIds: Set<String> = emptySet()) {
    HaloVoiceTextActions(text = "", onText = {}, allowDictation = false,
        readText = text, enabled = enabled, readActionLabel = label, compactRead = compact,
        readCategory = category, readSourceIds = sourceIds)
}
