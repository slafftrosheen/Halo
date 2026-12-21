package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.halo.app.R
import com.halo.app.ai.readRuntimeAiContextPolicy
import com.halo.app.data.AppDatabase
import com.halo.app.data.memory.MemoryRecord
import com.halo.app.data.memory.isMemoryPage
import com.halo.app.data.notebook.WorkspaceObjectLifecycle
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.workspace.WorkspaceMediaAiPolicy
import com.halo.app.language.uiText
import com.halo.app.notebook.WorkspaceUseCases
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.workspace.StudioAlertDialog
import com.halo.runtime.cognition.memory.MemoryEvidenceKind
import com.halo.runtime.cognition.memory.MemoryEvidenceRef
import com.halo.sdk.runtime.Storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A transient review of a live reference. No fact text is copied to the Working Set. */
internal data class MemoryChatReview(
    val record: MemoryRecord, val add: Boolean, val cloud: Boolean, val familyRevision: Long,
) {
    fun matches(latest: MemoryRecord?): Boolean = latest != null &&
        record.copy(usageCount = latest.usageCount, lastUsedAt = latest.lastUsedAt) == latest
}

internal enum class MemoryChatStatus { SELECTED, UNSELECTED, UNAVAILABLE }

/** The selection and its final checks share the same Room transaction as WorkspaceUseCases. */
class MemoryChatSelection internal constructor(
    private val database: AppDatabase,
    private val workspace: WorkspaceUseCases,
    private val storage: Storage,
    private val evidenceExists: suspend (MemoryEvidenceRef) -> Boolean,
    private val adultRevision: () -> Long,
) {
    private val access = WorkspaceMediaAiPolicy(database, storage)

    private suspend fun permitsCloud(record: MemoryRecord): Boolean =
        workspace.remoteAllowed("MEMORY") && access.permitsObject(record.id, isLocal = false) &&
            (record.sourceObjectId?.let { access.permitsObject(it.value, isLocal = false) } ?: true)

    internal fun status(id: String) = workspace.workingSet.map { ids ->
        if (id in ids) MemoryChatStatus.SELECTED else MemoryChatStatus.UNSELECTED
    }.distinctUntilChanged().catch {
        if (it is CancellationException) throw it
        emit(MemoryChatStatus.UNAVAILABLE)
    }

    internal suspend fun review(record: MemoryRecord, add: Boolean): MemoryChatReview = database.withTransaction {
        val revision = adultRevision()
        val review = MemoryChatReview(record, add, add && permitsCloud(record), revision)
        validate(review, selected = !add)
        review
    }

    internal suspend fun apply(review: MemoryChatReview) = database.withTransaction {
        validate(review, selected = !review.add)
        if (review.add) workspace.select(review.record.id) else workspace.remove(review.record.id)
        // A scope can fall outside the active 20 entries when the new reference is inserted.
        // Any failed recheck rolls back this operation without changing other selections.
        validate(review, selected = review.add)
    }

    private suspend fun validate(review: MemoryChatReview, selected: Boolean) {
        val record = review.record
        check(review.matches(workspace.getMemory(record.id)) && record.isMemoryPage())
        check((database.workspaceContextDao().selectedEntry(record.id) != null) == selected)
        if (review.add) {
            check(record.userConfirmed && record.validUntil?.let { it <= System.currentTimeMillis() } != true)
            val item = requireNotNull(workspace.getObject(record.id))
            check(item.type == WorkspaceObjectType.MEMORY && item.lifecycle == WorkspaceObjectLifecycle.ACTIVE)
            record.sourceObjectId?.let { source ->
                check(workspace.sourceVersion(source.value) != null)
                record.sourceRevision?.let { check(database.notebookDocumentDao().getRevision(source.value) == it) }
            }
            record.evidence.filter { it.kind == MemoryEvidenceKind.WORKSPACE_OBJECT }.forEach { ref ->
                check(evidenceExists(ref) && access.permitsObject(ref.id, isLocal = true))
                if (review.cloud) check(access.permitsObject(ref.id, isLocal = false))
            }
            // Ask the canonical context owner about scope, source access and privacy.
            check(workspace.contextText(record.id) != null)
            val policy = storage.readRuntimeAiContextPolicy()
            check(policy.includeMemories && policy.includeWorkspace)
            check(review.cloud == permitsCloud(record))
        }
        check(adultRevision() == review.familyRevision)
    }
}

@Composable
internal fun MemoryChatControl(
    status: MemoryChatStatus, enabled: Boolean, ready: Boolean, busy: Boolean, failed: Boolean,
    onReview: (Boolean) -> Unit,
) {
    val selected = status == MemoryChatStatus.SELECTED
    val canAdd = enabled && ready && status == MemoryChatStatus.UNSELECTED
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (selected || canAdd) {
            FilledTonalButton(onClick = { onReview(!selected) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                HaloIcon(HaloGlyph.CONVERSATION, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (selected) R.string.mem_chat_remove else R.string.mem_chat_add))
            }
        }
        val explanation = when {
            failed || status == MemoryChatStatus.UNAVAILABLE -> R.string.mem_chat_failed
            selected && !enabled -> R.string.mem_chat_selected_off
            selected -> R.string.mem_chat_selected
            !enabled -> R.string.mem_chat_off
            !ready -> R.string.mem_chat_review_first
            else -> null
        }
        if (explanation != null) Text(stringResource(explanation), style = MaterialTheme.typography.bodyMedium,
            color = if (failed || status == MemoryChatStatus.UNAVAILABLE) scheme.error else scheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
internal fun MemoryChatReviewDialog(
    review: MemoryChatReview, current: Boolean, busy: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit,
) {
    StudioAlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(if (review.add) R.string.mem_chat_add_title else R.string.mem_chat_remove_title)) },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!current) Text(stringResource(R.string.mem_chat_changed), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                else {
                    Text(stringResource(if (review.add) R.string.mem_chat_effect else R.string.mem_chat_remove_effect))
                    if (review.add) Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top) {
                        HaloIcon(if (review.cloud) HaloGlyph.CLOUD else HaloGlyph.SECURITY, null, Modifier.size(20.dp))
                        Text(stringResource(if (review.cloud) R.string.mem_chat_cloud else R.string.mem_chat_local),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(review.record.content, style = MaterialTheme.typography.bodyLarge)
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy && current, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (review.add) R.string.mem_chat_add else R.string.mem_chat_remove))
            }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(uiText("Cancel")) } })
}
