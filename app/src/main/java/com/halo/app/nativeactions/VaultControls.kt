package com.halo.app.nativeactions

import android.app.KeyguardManager
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorStrip
import kotlinx.coroutines.delay

internal enum class VaultPanel { CLOCK, VISIBILITY, CAMERA, RECOVERY }

internal val vaultMinutes = listOf(1, 2, 5, 10)

/** Lengthening a preference never extends an authenticated session. Also checked at storage boundaries. */
internal class VaultLimit(minutes: Int, private val now: () -> Long = SystemClock::elapsedRealtime) {
    private val start = now()
    @Volatile private var duration = minutes.takeIf { it in vaultMinutes } ?: 5
    fun shorten(minutes: Int) { require(minutes in vaultMinutes); duration = minOf(duration, minutes) }
    fun left(minutes: Int = duration): Long {
        val elapsed = now() - start
        return if (elapsed < 0L) 0L else (minOf(minutes, duration) * 60_000L - elapsed).coerceAtLeast(0L)
    }
    fun verify() { check(left() > 0) }
}

internal fun VaultPaper.matchesVaultSearch(query: String, folderName: String?): Boolean {
    if (folderName != null && folderName != folder) return false
    val term = query.trim()
    return term.isEmpty() || !hiddenInSearch && listOf(name, kind.name, folder, text).any { it.contains(term, true) }
}

private fun vaultClock(ms: Long): String {
    val seconds = (ms + 999) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
internal fun VaultClock(limit: VaultLimit, compact: Boolean = false) {
    var left by remember(limit) { mutableLongStateOf(limit.left()) }
    LaunchedEffect(limit) {
        while (true) {
            left = limit.left()
            if (left <= 0L) break
            delay(minOf(left, 1000L))
        }
    }
    Column {
        Text(stringResource(R.string.editor_vault_clock, vaultClock(left)),
            style = MaterialTheme.typography.labelLarge,
            color = if (left <= 30_000) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        if (!compact && left <= 30_000) Text(stringResource(R.string.editor_vault_warning),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun VaultLimitReview(limit: VaultLimit, minutes: Int, close: () -> Unit, apply: (Int) -> Unit) {
    var selected by remember { mutableIntStateOf(minutes) }
    var immediate by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        immediate = limit.left(selected) == 0L
        if (!immediate) { delay(limit.left(selected)); immediate = true }
    }
    EditorReview(stringResource(R.string.editor_vault_timer), close, stringResource(android.R.string.ok),
        onApply = { apply(selected) }) {
        VaultClock(limit)
        Text(stringResource(R.string.editor_vault_timer_body))
        EditorStrip {
            for (value in vaultMinutes) FilterChip(selected == value, { selected = value },
                label = { Text(vaultClock(value * 60000L)) })
        }
        if (immediate) Text(stringResource(R.string.editor_vault_auto_closes), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun VaultRecoveryReview(papers: List<VaultPaper>, close: () -> Unit) {
    val locked = LocalContext.current.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    EditorReview(stringResource(R.string.editor_vault_notice), close) {
        Text(stringResource(if (locked) R.string.editor_vault_check_success else R.string.editor_vault_check_missing),
            style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.editor_vault_index, papers.size, papers.count { it.photo }))
        HorizontalDivider()
        Text(stringResource(R.string.editor_vault_no_backup))
    }
}

@Composable
internal fun VaultVisibilityReview(papers: List<VaultPaper>, close: () -> Unit, pick: (VaultPaper) -> Unit) {
    EditorReview(stringResource(R.string.editor_vault_hide), close) {
        Text(stringResource(R.string.editor_vault_hidden_pick))
        Text(stringResource(R.string.editor_vault_hide_detail), style = MaterialTheme.typography.bodySmall)
        EditorResultPage(remember(papers) { papers.sortedBy { it.name.lowercase() } }) { paper ->
            OutlinedButton({ pick(paper) }, Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()) {
                    Text(paper.name)
                    if (paper.hiddenInSearch) Text(stringResource(R.string.editor_vault_hidden),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun VaultHiddenToggle(hidden: Boolean, busy: Boolean, toggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(hidden, !busy, Role.Switch, onValueChange = toggle).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.editor_vault_hide))
            Text(stringResource(R.string.editor_vault_hide_detail), style = MaterialTheme.typography.bodySmall)
        }
        Switch(hidden, null, enabled = !busy)
    }
}
