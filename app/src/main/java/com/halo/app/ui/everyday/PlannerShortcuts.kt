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
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.language.uiText
import com.halo.app.everyday.organizer.OrganizerKind

internal fun OrganizerKind.plannerName() = when (this) {
    OrganizerKind.EVENT -> R.string.plan_event
    OrganizerKind.TASK -> R.string.plan_task
    OrganizerKind.REMINDER -> R.string.plan_reminder
    OrganizerKind.ALARM -> R.string.plan_alarm
    OrganizerKind.TIMER -> R.string.plan_timer
}

@Composable
internal fun PlannerQuickCreate(enabled: Boolean, find: () -> Unit, create: (OrganizerKind) -> Unit) {
    val items = listOf(OrganizerKind.EVENT to HaloGlyph.CALENDAR, OrganizerKind.TASK to HaloGlyph.SUCCESS,
        OrganizerKind.REMINDER to HaloGlyph.NOTIFICATIONS, OrganizerKind.ALARM to HaloGlyph.WATCH,
        OrganizerKind.TIMER to HaloGlyph.PLAY, null to HaloGlyph.SEARCH)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 270.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) 2 else 3
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.chunked(columns).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    group.forEach { (kind, glyph) ->
                        Surface(onClick = { if (kind == null) find() else create(kind) }, enabled = enabled,
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 76.dp),
                            shape = MaterialTheme.shapes.large,
                            color = if (kind == null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Column(Modifier.padding(horizontal = 4.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                                HaloIcon(glyph, null)
                                Text(stringResource(kind?.plannerName() ?: R.string.plan_free), style = MaterialTheme.typography.labelLarge,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                    }
                }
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
