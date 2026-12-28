package com.halo.app.ui.glass.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.ui.cards.ChatDeck
import com.halo.app.ui.cards.ChatMap
import com.halo.app.ui.cards.parseChatSlides
import com.halo.app.ui.cards.parseChatMap
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.viewinterop.AndroidView
import com.halo.app.language.uiText
import com.halo.app.ui.cards.ChatTableDisclosure
import com.halo.app.ui.cards.LocalChatTableOwner
import com.halo.app.ui.cards.pipeCells
import com.halo.app.ui.cards.isTableSeparator
import kotlinx.coroutines.launch

@Composable
fun HaloMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    allowWebContent: Boolean = false,
    interactivePlots: Boolean = false,
) {
    if (markdown.isBlank()) return

    val blocks = remember(markdown) { splitHaloMarkdown(markdown) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val inChat = LocalChatTableOwner.current != null
        var index = 0
        var tableIndex = 0
        var visualCount = 0
        while (index < blocks.size) {
            val block = blocks[index++]
            if (block.language != null) {
                val ready = block.closed && (!inChat || interactivePlots)
                val rich = ready && inChat && visualCount < 3
                val deck = if (rich && block.language.lowercase() in setOf("halo-slides", "slides"))
                    remember(block) { parseChatSlides(block.text) } else null
                val pins = if (rich && block.language.equals("halo-map", true))
                    remember(block) { parseChatMap(block.text) } else null
                val calculator = if (rich) com.halo.cognition.language.ScenarioKind.forFence(block.language) else null
                val seed = if (calculator != null && com.halo.app.cross.canUseScenarios())
                    remember(calculator,block.text) { com.halo.app.cross.scenarioSeed(calculator,block.text) } else null
                val pitch = if (rich && block.language.equals("halo-piano",true) && com.halo.app.cross.canUseScenarios())
                    block.text.trim().takeIf { runCatching { com.halo.app.cross.keyPitch(it) }.isSuccess } else null
                val plot = rich && block.isPlot()
                if (deck != null || pins != null || seed != null || pitch != null || plot || (rich && block.language.lowercase() in setOf("csv","json","halo-palette","srt","vtt","webvtt"))) visualCount++
                key(LocalChatTableOwner.current, index, block.language) {
                    when {
                        pitch != null -> com.halo.app.cross.PitchKeys(pitch)
                        seed != null && calculator != null -> com.halo.app.cross.ScenarioCard(calculator,seed)
                        deck != null -> ChatDeck(deck)
                        pins != null -> ChatMap(pins)
                        plot -> com.halo.app.ui.cards.ChatPlot(block.text)
                        else -> CodeBlock(block.text, block.language, allowWebContent && ready, ready && inChat, rich)
                    }
                }
                continue
            }
            val header = if (inChat) pipeCells(block.text) else null
            val separator = blocks.getOrNull(index)
            if (header != null && separator != null && separator.language == null &&
                isTableSeparator(separator.text, header.size)) {
                var end = index + 1
                while (end < blocks.size && blocks[end].language == null && pipeCells(blocks[end].text)?.size == header.size) end++
                val firstRow = index + 1
                if (end > firstRow) {
                    val count = end - firstRow
                    ChatTableDisclosure(tableIndex++ to header, count, count) {
                        Text(block.text, color = textColor, style = MaterialTheme.typography.labelLarge)
                        for (row in firstRow until end) Text(blocks[row].text, color = textColor)
                    }
                    index = end
                    continue
                }
            }
            val line = block.text
            val trimmed = line.trim()

            when {
                trimmed.startsWith("# ") -> {
                    Text(
                        text = formattedText(trimmed.removePrefix("# "), allowWebContent),
                        style = MaterialTheme.typography.titleLarge,
                        color = textColor,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                trimmed.startsWith("## ") -> {
                    Text(
                        text = formattedText(trimmed.removePrefix("## "), allowWebContent),
                        style = MaterialTheme.typography.titleMedium,
                        color = textColor,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                    )
                }
                trimmed.startsWith("### ") -> {
                    Text(
                        text = formattedText(trimmed.removePrefix("### "), allowWebContent),
                        style = MaterialTheme.typography.labelLarge,
                        color = textColor,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    val content = trimmed.substring(2)
                    Row(
                        modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = formattedText(content, allowWebContent),
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor
                        )
                    }
                }
                trimmed.matches(Regex("^\\d+\\.\\s+.*")) -> {
                    val parts = trimmed.split(Regex("\\s+"), limit = 2)
                    val num = parts.getOrNull(0) ?: "1."
                    val content = parts.getOrNull(1) ?: ""
                    Row(
                        modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(num, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = formattedText(content, allowWebContent),
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor
                        )
                    }
                }
                trimmed.isBlank() -> {
                    Spacer(modifier = Modifier.height(4.dp))
                }
                else -> {
                    Text(
                        text = formattedText(line, allowWebContent),
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                }
            }
        }

    }
}

internal data class HaloMarkdownBlock(val text: String, val language: String? = null, val closed: Boolean = true) {
    fun isPlot(): Boolean = closed && text.length in 1..com.halo.app.ui.cards.MAX_PLOT_SOURCE &&
        (language.equals("halo-plot", ignoreCase = true) ||
            language?.lowercase() in setOf("js", "javascript") && text.trimStart().startsWith("function plot("))
}

internal fun splitHaloMarkdown(markdown: String): List<HaloMarkdownBlock> = buildList {
    var delimiter = ""
    var language = ""
    val code = mutableListOf<String>()
    val fence = Regex("^[ ]{0,3}(`{3,}|~{3,})(.*)$")
    markdown.lineSequence().forEach { line ->
        val marker = fence.matchEntire(line)
        val run = marker?.groupValues?.get(1)
        val info = marker?.groupValues?.get(2)?.trim().orEmpty()
        when {
            delimiter.isEmpty() && run != null -> {
                delimiter = run
                language = info.substringBefore(' ').take(30)
            }
            delimiter.isEmpty() -> add(HaloMarkdownBlock(line))
            run != null && run.first() == delimiter.first() && run.length >= delimiter.length && info.isEmpty() -> {
                add(HaloMarkdownBlock(code.joinToString("\n"), language))
                code.clear()
                delimiter = ""
            }
            else -> code += line
        }
    }
    if (delimiter.isNotEmpty()) add(HaloMarkdownBlock(code.joinToString("\n"), language, closed = false))
}

@Composable
private fun CodeBlock(code: String, language: String, allowWebContent: Boolean, tools: Boolean, rich: Boolean) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var showPreview by remember(code) { mutableStateOf(false) }
    var wrap by remember { mutableStateOf(false) }
    var expanded by remember(code) { mutableStateOf(false) }
    val excerpt = remember(code) { code.lineSequence().take(16).joinToString("\n").take(2048) }
    val canPreview = allowWebContent && language.lowercase() in setOf("html", "svg") && code.length in 1..65_536
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
    ) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(language.ifBlank { uiText("Code") }, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.labelMedium)
            if (canPreview) TextButton(onClick = { showPreview = !showPreview }) {
                Text(if (showPreview) uiText("Code") else uiText("Preview"))
            }
            TextButton(onClick = {
                scope.launch { clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("Code", code))) }
            }) { Text(uiText("Copy")) }
            if (!showPreview) TextButton({ wrap = !wrap }) {
                Text(stringResource(if (wrap) R.string.preview_unwrap else R.string.preview_wrap))
            }
        }
        if (tools && !showPreview) {
            BoxForTextTools(code)
            if (rich) key(code) {
                val mode = when (language.lowercase()) {
                    "csv" -> com.halo.app.cross.DataMode.CSV
                    "json" -> com.halo.app.cross.DataMode.JSON
                    "vtt","webvtt","srt" -> com.halo.app.cross.DataMode.CUES
                    "halo-palette" -> com.halo.app.cross.DataMode.COLORS
                    else -> null
                }
                if (mode != null) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    com.halo.app.cross.InlineDataButton(code,initial = mode,label = when (mode) {
                        com.halo.app.cross.DataMode.CSV -> "Explore table"
                        com.halo.app.cross.DataMode.JSON -> "Explore JSON"
                        com.halo.app.cross.DataMode.CUES -> "Subtitles"
                        else -> "Contrast and gradients"
                    })
                }
            }
        }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (showPreview && canPreview) {
            AndroidView(factory = { context ->
                android.webkit.WebView(context).apply {
                    settings.javaScriptEnabled = false
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest) = true
                    }
                    loadDataWithBaseURL(null, """
                        <!doctype html><meta name="viewport" content="width=device-width">
                        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; form-action 'none'; base-uri 'none'">
                    """.trimIndent() + code, "text/html", "UTF-8", null)
                }
            }, modifier = Modifier.fillMaxWidth().height(300.dp), onRelease = { it.stopLoading(); it.destroy() })
        } else {
            val scroll = rememberScrollState()
            Text(text = if (expanded) code else excerpt,
                modifier = Modifier.fillMaxWidth().then(if (wrap) Modifier else Modifier.horizontalScroll(scroll)).padding(12.dp),
                softWrap = wrap,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface)
            if (code != excerpt) TextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
                Text(stringResource(if (expanded) R.string.preview_less else R.string.preview_all))
            }
        }
    }
}

@Composable
private fun BoxForTextTools(code: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        com.halo.app.ui.cards.TextPreviewTools(code)
    }
}

@Composable
private fun formattedText(text: String, allowWebContent: Boolean): AnnotatedString {
    val codeBackground = MaterialTheme.colorScheme.surfaceContainer
    val codeColor = MaterialTheme.colorScheme.primary
    return remember(text, codeBackground, codeColor, allowWebContent) {
        parseFormattedText(text, codeBackground, codeColor, allowWebContent)
    }
}

private val markdownWebLink = Regex("\\[([^\\]\\r\\n]+)]\\((https?://[^)\\s]+)\\)", RegexOption.IGNORE_CASE)

private fun parseFormattedText(text: String, codeBackground: Color, codeColor: Color, allowWebContent: Boolean): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        val len = text.length

        while (i < len) {
            if (allowWebContent && text[i] == '[') {
                val match = markdownWebLink.matchAt(text, i)
                if (match != null) {
                    val (label, address) = match.destructured
                    val uri = runCatching { java.net.URI(address) }.getOrNull()
                    if (uri?.host != null && uri.userInfo == null) {
                        val start = length
                        append(label)
                        addLink(LinkAnnotation.Url(address, TextLinkStyles(style = SpanStyle(color = codeColor,
                            textDecoration = TextDecoration.Underline))), start, length)
                        i = match.range.last + 1
                        continue
                    }
                }
            }
            if (i + 1 < len && text[i] == '*' && text[i + 1] == '*') {
                val end = text.indexOf("**", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(parseFormattedText(text.substring(i + 2, end), codeBackground, codeColor, allowWebContent))
                    }
                    i = end + 2
                    continue
                }
            }

            if (text[i] == '*' || text[i] == '_') {
                val delimiter = text[i]
                val end = text.indexOf(delimiter, i + 1)
                if (end != -1 && end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                    continue
                }
            }

            if (text[i] == '`') {
                val end = text.indexOf('`', i + 1)
                if (end != -1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBackground,
                            color = codeColor
                        )
                    ) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                    continue
                }
            }

            append(text[i])
            i++
        }
    }
}
