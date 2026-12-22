package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.wasm.PinReview

@Composable
internal fun SourceStatus(audit: PinReview) {
    val total = audit.paths.size
    if (total == 0) {
        Text(stringResource(R.string.pkg_no_pins), style = MaterialTheme.typography.bodyMedium)
        return
    }
    val ok = total == audit.matching
    var expanded by remember(audit) { mutableStateOf(!ok) }
    val colors = MaterialTheme.colorScheme
    Surface(color = if (ok) colors.secondaryContainer else colors.errorContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(if (ok) R.string.git_locked else R.string.pkg_attention),
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.pkg_match, audit.matching, total), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.pkg_less else R.string.pkg_sources))
            }
            if (expanded) for (path in audit.paths.sortedBy { audit.current[it] == audit.expected[it] }) {
                HorizontalDivider()
                Text(path, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                val label = when (path) {
                    in audit.missing -> R.string.pkg_missing_file
                    in audit.extra -> R.string.pkg_unpinned
                    in audit.changed -> R.string.pkg_changed
                    else -> R.string.pkg_match_file
                }
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
                val old = audit.expected[path]?.take(12)
                val new = audit.current[path]?.take(12)
                Text("SHA-256  " + listOfNotNull(old, new).distinct().joinToString(" → ") { "$it…" },
                    style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
