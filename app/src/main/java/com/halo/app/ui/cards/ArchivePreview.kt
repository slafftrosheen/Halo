package com.halo.app.ui.cards

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.PreviewFormats
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream



internal data class ArchiveRow(val name: String, val size: Int, val sample: String?)

/** Inspect a small ZIP in memory. Paths remain display data. Never extract or recurse. */
internal fun readArchive(input: InputStream, checkActive: () -> Unit): List<ArchiveRow> {
    val limit = 8 * 1024 * 1024
    val buffer = ByteArray(8192)
    val raw = ByteArrayOutputStream()
    while (true) {
        checkActive()
        val n = input.read(buffer)
        if (n < 0) break
        require(n > 0 && raw.size() + n <= limit)
        raw.write(buffer, 0, n)
    }
    val rows = mutableListOf<ArchiveRow>()
    val seen = mutableSetOf<String>()
    var total = 0
    ZipInputStream(ByteArrayInputStream(raw.toByteArray())).use { zip ->
        while (true) {
            checkActive()
            val entry = zip.nextEntry ?: break
            val name = entry.name
            require(name.length in 1..512 && seen.size < 100 && seen.add(name) &&
                name.none { it.isISOControl() || it in "\\:" || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' } &&
                name.removeSuffix("/").split('/').none { it.isBlank() || it == "." || it == ".." })
            val sample = ByteArrayOutputStream()
            var size = 0
            while (true) {
                checkActive()
                val n = zip.read(buffer)
                if (n < 0) break
                require(n > 0 && total + n <= limit)
                total += n
                size += n
                if (sample.size() < 16385) sample.write(buffer, 0, minOf(n, 16385 - sample.size()))
            }
            if (!entry.isDirectory) {
                val text = if (PreviewFormats.text(name)) sample.toString("UTF-8").takeIf { '\u0000' !in it } else null
                rows += ArchiveRow(name, size, text)
            }
        }
    }
    return rows.also { require(it.isNotEmpty()) }
}

@Composable
internal fun ArchivePreview(files: List<ArchiveRow>,source: android.net.Uri? = null) = key(files) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<ArchiveRow?>(null) }
    val matches = remember(query) { files.filter { it.name.contains(query.trim(), true) } }
    Text(stringResource(R.string.ob_archive, matches.size, files.size), style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(query, { query = it.take(80); selected = null }, singleLine = true,
        label = { Text(stringResource(R.string.beta_device_search)) }, modifier = Modifier.fillMaxWidth())
    Column(Modifier.fillMaxWidth().heightIn(max = 212.dp).verticalScroll(rememberScrollState())) {
        matches.forEach { row ->
            TextButton({ selected = row }, enabled = row.sample != null, modifier = Modifier.fillMaxWidth()) {
                Text(row.name, Modifier.weight(1f), maxLines = 3)
                Text(android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current,
                    row.size.toLong()), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    selected?.let { row ->
        val text = row.sample.orEmpty().take(16384)
        Text(row.name, style = MaterialTheme.typography.titleSmall)
        key(row.name) { com.halo.app.cross.InlineDataButton(text,source,truncated = row.size > 16384) }
        TextPreviewTools(text, truncated = row.size > 16384)
        SelectionContainer {
            Text(text, Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        if (row.size > 16384) Text(stringResource(R.string.preview_truncated))
    }
}
