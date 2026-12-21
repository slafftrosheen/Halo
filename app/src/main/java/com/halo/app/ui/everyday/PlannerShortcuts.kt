package com.halo.app.ui.everyday

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.everyday.organizer.OrganizerKind

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlannerQuickCreate(enabled: Boolean, create: (OrganizerKind) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(OrganizerKind.EVENT to R.string.dailytool_add_event, OrganizerKind.TASK to R.string.dailytool_add_task,
            OrganizerKind.REMINDER to R.string.dailytool_add_reminder).forEach { (kind, title) ->
            FilledTonalButton(onClick = { create(kind) }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                Text(stringResource(title))
            }
        }
    }
}

@Composable
internal fun PlannerSearchStatus(query: String, onClear: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.dailytool_plan_filter, query), Modifier.weight(1f),
                maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.find_clear))
            }
        }
    }
}

@Composable
internal fun PlannerSearchDialog(query: String, dismiss: () -> Unit, apply: (String) -> Unit) {
    var draft by rememberSaveable(query) { mutableStateOf(query) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.dailytool_plan_search)) },
        text = { OutlinedTextField(draft, { draft = it.take(200) }, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.halo11_search_title)) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { apply(draft.trim()) }) {
            Text(stringResource(if (draft.isBlank()) R.string.find_clear else R.string.dailytool_plan_apply))
        } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } })
}
