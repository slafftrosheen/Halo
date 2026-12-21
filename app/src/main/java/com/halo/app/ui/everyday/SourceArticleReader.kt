package com.halo.app.ui.everyday

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.everyday.collectors.ArticleContent
import com.halo.app.everyday.collectors.ArticleFact
import com.halo.app.everyday.collectors.articleReadingText

internal data class ArticleReaderCopy(val original: String, val reading: String, val full: Boolean)

internal fun ArticleFact.readerCopy(body: ArticleContent?): ArticleReaderCopy {
    val captured = body?.takeIf { it.status == "PAGE_CAPTURED" || it.status == "TEXT_LIMIT" }
        ?.text?.takeIf { it.isNotBlank() }
    val raw = captured ?: text
    return ArticleReaderCopy(raw, articleReadingText(raw, title), captured != null && body?.status == "PAGE_CAPTURED")
}

/** No ellipses or discarded whitespace. Joining the pages must recover the selected text exactly. */
internal fun articleReaderPages(text: String, limit: Int = 1800): List<String> {
    require(limit >= 2)
    if (text.length <= limit) return listOf(text)
    return buildList {
        var start = 0
        while (start < text.length) {
            var end = minOf(text.length, start + limit)
            if (end < text.length) {
                val lower = start + limit / 2
                val paragraph = (end - 1 downTo lower).firstOrNull { text[it] == '\n' }
                val split = paragraph ?: (end - 1 downTo lower).firstOrNull {
                    text[it].isWhitespace() && text[it - 1] in ".!?"
                } ?: (end - 1 downTo lower).firstOrNull { text[it].isWhitespace() }
                if (split != null) end = split + 1
                if (text[end].isLowSurrogate()) end--
            }
            add(text.substring(start, end))
            start = end
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun SourceArticleReader(original: String, reading: String) {
    var showOriginal by rememberSaveable { mutableStateOf(false) }
    var large by rememberSaveable { mutableStateOf(false) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val text = if (showOriginal) original else reading
    val pages = remember(text) { articleReaderPages(text) }
    val page = index.coerceIn(pages.indices)
    val top = remember { BringIntoViewRequester() }
    var jump by remember { mutableStateOf(false) }
    fun goTo(next: Int) {
        index = next.coerceIn(pages.indices)
        jump = true
    }
    LaunchedEffect(page, jump) {
        if (jump) {
            top.bringIntoView()
            jump = false
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(Modifier.fillMaxWidth().bringIntoViewRequester(top),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = large, onClick = { large = !large },
                modifier = Modifier.heightIn(min = 48.dp),
                leadingIcon = { HaloIcon(R.drawable.halo_ic_text_size, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(R.string.source_reader_large_text)) })
            if (original != reading) FilterChip(selected = showOriginal, onClick = { showOriginal = !showOriginal },
                modifier = Modifier.heightIn(min = 48.dp),
                leadingIcon = { HaloIcon(R.drawable.halo_ic_read_mode, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(R.string.source_reader_original)) })
        }
        if (pages.size > 1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.source_reader_page, page + 1, pages.size),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress = { (page + 1f) / pages.size }, modifier = Modifier.weight(1f))
            }
        }
        key(page, showOriginal) {
            SelectionContainer {
                Text(pages[page], style = if (large) MaterialTheme.typography.bodyLarge.copy(fontSize = 21.sp, lineHeight = 32.sp)
                    else MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp))
            }
        }
        if (pages.size > 1) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton({ goTo(page - 1) }, enabled = page > 0, modifier = Modifier.heightIn(min = 48.dp)) {
                    HaloIcon(R.drawable.halo_ic_back, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.source_reader_prev_page))
                }
                FilledTonalButton({ goTo(page + 1) }, enabled = page < pages.lastIndex, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.source_reader_next_page))
                    Spacer(Modifier.width(6.dp))
                    HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(18.dp))
                }
            }
        }
    }
}
