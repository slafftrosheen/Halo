package com.halo.app.ui.cards

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.halo.app.R

/** Only Chat opts in; other hosts of the shared Markdown and structured renderers are unchanged. */
internal val LocalChatTableOwner = staticCompositionLocalOf<Any?> { null }

@Composable
internal fun ChatTableDisclosure(
    identity: Any,
    total: Int,
    previewSize: Int,
    chart: Boolean = false,
    content: @Composable () -> Unit,
) {
    val owner = LocalChatTableOwner.current
    if (owner == null) {
        content()
        return
    }
    key(owner, identity) {
        var userExpanded by rememberSaveable { mutableStateOf<Boolean?>(null) }
        val expanded = userExpanded ?: (total <= 5)
        val state = stringResource(if (expanded) R.string.chat_table_expanded else R.string.chat_table_collapsed)
        val label = when {
            chart && expanded -> R.string.chat_hide_chart_data
            chart -> R.string.chat_show_chart_data
            expanded -> R.string.chat_hide_table
            else -> R.string.chat_show_table
        }
        TextButton(onClick = { userExpanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)
            .semantics { stateDescription = state }) {
            Text(stringResource(label))
        }
        Text(if (previewSize < total) stringResource(R.string.chat_table_preview_count, total, previewSize)
            else stringResource(R.string.chat_table_count, total), style = MaterialTheme.typography.labelMedium)
        if (expanded) content()
    }
}
