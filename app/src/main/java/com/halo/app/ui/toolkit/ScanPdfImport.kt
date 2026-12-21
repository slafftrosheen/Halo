package com.halo.app.ui.toolkit

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R

internal data class ScanPdfImport(val uri: Uri, val pages: IntRange? = null)
internal data class ScanPdfChoice(val uri: Uri, val total: Int, val capacity: Int)

/** Display page numbers start at one. Only the renderer deals with zero-based indices. */
internal fun scanPdfPages(first: String, last: String, total: Int, capacity: Int): IntRange? {
    val start = first.toIntOrNull() ?: return null
    val end = last.toIntOrNull() ?: return null
    if (capacity !in 1..SCAN_PAGE_LIMIT || start !in 1..total || end !in start..total || end - start >= capacity) return null
    return start..end
}

@Composable
internal fun ScanPdfPagesDialog(total: Int, capacity: Int, onDismiss: () -> Unit, onImport: (IntRange) -> Unit) {
    var first by remember(total, capacity) { mutableStateOf("1") }
    var last by remember(total, capacity) { mutableStateOf(minOf(total, capacity).toString()) }
    val range = scanPdfPages(first, last, total, capacity)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scan_pdf_select_pages)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.scan_pdf_available, total, minOf(total, capacity)))
                OutlinedTextField(
                    first, { value ->
                        if (value.all(Char::isDigit) && value.length <= total.toString().length) {
                            first = value
                            value.toIntOrNull()?.takeIf { it in 1..total }?.let { start ->
                                last = (start + minOf(total - start, capacity - 1)).toString()
                            }
                        }
                    },
                    label = { Text(stringResource(R.string.scan_pdf_first)) }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    last, { if (it.all(Char::isDigit) && it.length <= total.toString().length) last = it },
                    label = { Text(stringResource(R.string.scan_pdf_last)) }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (range == null) Text(
                    stringResource(R.string.scan_pdf_invalid), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(enabled = range != null, onClick = { range?.let(onImport) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.scan_pdf_add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
