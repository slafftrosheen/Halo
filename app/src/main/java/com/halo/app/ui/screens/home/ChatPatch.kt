package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.runtime.cognition.conversation.ConversationTurn

/** Display-only unified diff. File labels are never used as local paths. */
internal fun patchSections(text: String): Map<String, List<String>> {
    if (text.length > 65536) return emptyMap()
    val lines = text.lines()
    val open = lines.indexOfFirst { it == "```diff" || it == "```patch" }
    if (open < 0) return emptyMap()
    val sections = linkedMapOf<String, MutableList<String>>()
    var current: MutableList<String>? = null
    for (i in open + 1 until lines.size) {
        val line = lines[i]
        when {
            line == "```" -> return sections.filterValues { it.any { row -> row.startsWith("@@ ") } }
            line.startsWith("```") -> return emptyMap()
            line.startsWith("diff --git ") || line.startsWith("--- ") && lines.getOrNull(i+1)?.startsWith("+++ ") == true -> current = null
            line.startsWith("+++ ") && lines[i-1].startsWith("--- ") -> {
                val path = (if (line == "+++ /dev/null") lines[i-1] else line).drop(4)
                    .substringBefore('\t').removePrefix("b/").removePrefix("a/")
                if (path.length !in 1..160 || sections.size >= 16 || path.any(Char::isISOControl)) return emptyMap()
                current = sections.getOrPut(path) { mutableListOf() }
            }
            else -> current?.add(line)
        }
    }
    return emptyMap()
}

@Composable
internal fun ChatPatch(turn: ConversationTurn) {
    if (turn.metadata["commitId"].isNullOrBlank() || turn.metadata["providerId"].isNullOrBlank()) return
    val sections = remember(turn) { patchSections(turn.assistantText) }
    if (sections.isEmpty()) return
    var path by remember(sections) { mutableStateOf(sections.keys.first()) }
    var mode by remember(sections) { mutableIntStateOf(0) }
    val lines = sections.getValue(path)
    val added = lines.count { it.startsWith('+') }
    val removed = lines.count { it.startsWith('-') }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.git_patch) + "   +$added   −$removed", style = MaterialTheme.typography.titleMedium)
            ProjectTabs(sections.keys.toList(), path) { path = it }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(R.string.git_changes, R.string.git_before, R.string.git_after).forEachIndexed { index, label ->
                    FilterChip(mode == index, onClick = { mode = index }, label = { Text(stringResource(label)) })
                }
            }
            val hunks = remember(lines) { patchHunks(lines) }
            var hunk by remember(path, sections) { mutableIntStateOf(0) }
            if (hunks.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    TextButton({ hunk-- }, enabled = hunk > 0) { Text(stringResource(R.string.pkg_prev)) }
                    Text("${hunk + 1} / ${hunks.size}", style = MaterialTheme.typography.labelLarge)
                    TextButton({ hunk++ }, enabled = hunk < hunks.lastIndex) { Text(stringResource(R.string.pkg_next)) }
                }
            }
            key(path, mode, hunk) {
                val visible = hunks[hunk].filterNot { mode == 1 && it.startsWith('+') || mode == 2 && it.startsWith('-') }
                val colors = MaterialTheme.colorScheme
                val output = androidx.compose.ui.text.buildAnnotatedString {
                    visible.forEach { line ->
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = when (line.firstOrNull()) {
                            '+' -> colors.primary
                            '-' -> colors.error
                            '@' -> colors.tertiary
                            else -> colors.onSurface
                        }))
                        append(line)
                        append("\n")
                        pop()
                    }
                }
                Text(output, Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}

internal fun patchHunks(lines: List<String>): List<List<String>> {
    val starts = lines.indices.filter { lines[it].startsWith("@@ ") }
    return starts.mapIndexed { i, start -> lines.subList(start, starts.getOrNull(i + 1) ?: lines.size) }
        .ifEmpty { listOf(lines) }
}
