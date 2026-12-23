package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeSlotActions(count: Int, onDraft: (String) -> Unit) {
    var selected by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf("") }
    Text(stringResource(if (count == 1) R.string.sp13_review_slot else R.string.slot_hint), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (index in 1..count) {
            SuggestionChip(onClick = { selected = index }, modifier = Modifier.heightIn(min = 48.dp),
                label = { Text(stringResource(R.string.slot_option, index)) })
        }
    }
    if (selected !in 1..count) return
    val prompt = stringResource(R.string.slot_request, selected, title.trim())
    AlertDialog(onDismissRequest = { selected = 0 },
        title = { Text(stringResource(R.string.slot_option, selected)) },
        text = {
            OutlinedTextField(title, { title = it.filterNot(Char::isISOControl).take(200) },
                singleLine = true, label = { Text(uiText("Title")) })
        },
        confirmButton = {
            Button({ selected = 0; onDraft(prompt) }, enabled = title.isNotBlank()) {
                Text(stringResource(R.string.slot_draft))
            }
        },
        dismissButton = { TextButton({ selected = 0 }) { Text(uiText("Cancel")) } })
}
