package com.halo.app.ui.cards

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import kotlinx.coroutines.launch

internal data class ChatSlide(val title: String, val lines: List<String>)

internal fun parseChatSlides(text: String): List<ChatSlide>? {
    if (text.length !in 1..32_768) return null
    val groups = mutableListOf(mutableListOf<String>())
    for (line in text.lineSequence().map(String::trim).filter(String::isNotEmpty)) {
        if (line == "---") {
            if (groups.last().isEmpty() || groups.size >= 24) return null
            groups.add(mutableListOf())
        } else groups.last().add(line)
    }
    return groups.map { group ->
        val title = group.firstOrNull()?.trimStart('#', ' ') ?: return null
        if (title.isBlank() || title.length > 120 || group.size > 9 || group.any { it.length > 320 }) return null
        ChatSlide(title, group.drop(1))
    }
}

@Composable
internal fun ChatDeck(slides: List<ChatSlide>) = key(LocalChatTableOwner.current, slides) {
    val pager = rememberPagerState { slides.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalPager(pager, pageSpacing = 10.dp, verticalAlignment = Alignment.Top) { index ->
            val slide = slides[index]
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().heightIn(min = 176.dp).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text((index + 1).toString().padStart(2, '0'), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge)
                    Text(slide.title.ifBlank { stringResource(R.string.preview_no_text) }, style = MaterialTheme.typography.headlineSmall)
                    slide.lines.forEach { line ->
                        val bullet = line.startsWith("- ") || line.startsWith("* ")
                        Row {
                            if (bullet) Text("•  ", color = MaterialTheme.colorScheme.primary)
                            Text(if (bullet) line.drop(2) else line, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        PageButtons(pager.currentPage, slides.size) { target ->
            scope.launch { pager.scrollToPage(target) }
        }
    }
}

@Composable
internal fun PageButtons(index: Int, count: Int, select: (Int) -> Unit) {
    if (count < 2) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton({ select(index - 1) }, enabled = index > 0) { Text(stringResource(R.string.preview_previous)) }
        Text("${index + 1} / $count", style = MaterialTheme.typography.labelLarge)
        TextButton({ select(index + 1) }, enabled = index + 1 < count) { Text(stringResource(R.string.preview_next)) }
    }
}
