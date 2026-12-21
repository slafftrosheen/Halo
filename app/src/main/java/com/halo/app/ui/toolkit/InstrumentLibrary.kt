package com.halo.app.ui.toolkit

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

// Keep operators and decimal points significant, including searches for negative results.
private fun String.tapeKey() = replace('×', '*').replace('÷', '/').replace('−', '-').filterNot(Char::isWhitespace)

internal fun matchingCalculations(lines: List<CalcHistoryLine>, query: String): List<CalcHistoryLine> {
    val key = query.tapeKey()
    if (key.isEmpty()) return lines
    return lines.filter { "${it.input}=${it.value}".tapeKey().contains(key, ignoreCase = true) }
}

internal fun matchesTableTitle(title: String, query: String): Boolean {
    if (query.isBlank()) return true
    val words = normalizeToolQuery(query)
    if (words.isEmpty()) return title.contains(query.trim())
    val normalized = normalizeToolQuery(title)
    return words.split(' ').all { it in normalized }
}

@Composable
internal fun InstrumentLibrarySearch(query: String, update: (String) -> Unit,
    @StringRes label: Int, @StringRes empty: Int?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HaloTextField(query, update, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
            leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp)) },
            label = { Text(stringResource(label)) }, clearable = true, singleLine = true, maxChars = 120)
        if (empty != null) {
            Text(stringResource(empty), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { update("") }) { Text(stringResource(R.string.find_clear)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SheetStartActions(busy: Boolean, onNew: () -> Unit, onImport: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onNew, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.sheets_create))
        }
        OutlinedButton(onClick = onImport, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.instrument_new_csv))
        }
    }
}
