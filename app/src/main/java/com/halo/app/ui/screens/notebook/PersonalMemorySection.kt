package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.memory.MemoryConflict
import com.halo.app.data.memory.PersonalMemoryCodec
import com.halo.app.data.memory.PersonalSuggestionEntity
import com.halo.app.data.memory.isMemoryPage
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.workspace.HaloWorkspaceCard
import com.halo.runtime.cognition.memory.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Notebook and Inbox both lead to the same review owner. */
@Composable
fun PersonalMemorySection(viewModel: NotebookViewModel, inboxOnly: Boolean = false) {
    TextButton(onClick = { viewModel.openMemoryHub(if (inboxOnly) "Suggestions" else "Memories") },
        modifier = Modifier.heightIn(min = 48.dp)) {
        HaloIcon(HaloGlyph.MEMORY, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (inboxOnly) R.string.personal_memory_inbox else R.string.personal_memory_browse))
    }
}

internal sealed interface ReviewableSuggestion {
    val row: PersonalSuggestionEntity
    data class Fact(override val row: PersonalSuggestionEntity, val proposal: MemoryProposal) : ReviewableSuggestion
    data class Workflow(override val row: PersonalSuggestionEntity, val suggestion: PersonalSuggestion) : ReviewableSuggestion
}

/** Derive both the badge and the list from the same bounded, displayable rows. */
internal fun PersonalSuggestionEntity.reviewableSuggestion(): ReviewableSuggestion? {
    if (state != "PENDING") return null
    return runCatching {
        if (kind == "MEMORY") {
            val proposal = PersonalMemoryCodec.decodeProposal(json)
            if (MemorySensitivityClassifier.classify(proposal.content, proposal.sensitivity) == MemorySensitivity.SECRET ||
                proposal.scope == MemoryScope.CONVERSATION) return null
            ReviewableSuggestion.Fact(this, proposal)
        } else {
            val suggestion = PersonalMemoryCodec.decodeSuggestion(json)
            if (suggestion.kind.name != kind || MemorySensitivityClassifier.classify(suggestion.title) == MemorySensitivity.SECRET ||
                MemorySensitivityClassifier.classify(suggestion.content) == MemorySensitivity.SECRET) return null
            ReviewableSuggestion.Workflow(this, suggestion)
        }
    }.getOrNull()
}

@Composable
internal fun SuggestionCard(review: ReviewableSuggestion, notebook: NotebookViewModel, hub: MemoryHubViewModel, busy: Boolean) {
    val row = review.row
    key(row.id, row.updatedAt, row.json) {
        HaloWorkspaceCard {
            val dismiss: (Boolean) -> Unit = { suppress -> hub.act { hub.learning.dismiss(row.id, suppress) } }
            when (review) {
                is ReviewableSuggestion.Fact -> {
                    val proposal = review.proposal
                    var resolvedName by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(proposal.scopeId) {
                        val id = proposal.scopeId ?: return@LaunchedEffect
                        try {
                            resolvedName = hub.scopeName(proposal.scope, id)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            resolvedName = null
                        }
                    }
                    FactSuggestion(proposal, resolvedName, busy,
                        check = { content -> hub.learning.conflicts(row.id, content) },
                        accept = { content, replaceId -> hub.act { hub.learning.acceptMemory(row.id, content, replaceId) } },
                        dismiss = dismiss)
                }
                is ReviewableSuggestion.Workflow -> WorkflowSuggestion(review, notebook, hub, busy, dismiss)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FactSuggestion(
    proposal: MemoryProposal, resolvedName: String?, busy: Boolean,
    check: suspend (String) -> MemoryConflict, accept: (String, String?) -> Unit, dismiss: (Boolean) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var content by remember { mutableStateOf(proposal.content) }
    var attempt by remember { mutableIntStateOf(0) }
    val draft = content
    val valid = remember(draft) {
        draft.isNotBlank() && MemorySensitivityClassifier.classify(draft) != MemorySensitivity.SECRET
    }
    // Invalidate synchronously on every edit. A delayed result can only update its own draft.
    var checked by remember(draft, attempt) { mutableStateOf<MemoryConflict?>(null) }
    var failed by remember(draft, attempt) { mutableStateOf(false) }
    LaunchedEffect(draft, attempt) {
        if (!valid) return@LaunchedEffect
        delay(250)
        try {
            val result = withContext(Dispatchers.IO) { check(draft) }
            if (result.records.all { it.isMemoryPage() }) checked = result else failed = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val result = checked
    val conflict = result?.kind == MemoryConflictKind.CONFLICTS
    val multiple = conflict && result?.records?.size != 1
    val scope = when (proposal.scope) {
        MemoryScope.GLOBAL -> uiText("Everywhere")
        MemoryScope.CONVERSATION -> uiText("Temporary conversation context")
        else -> if (resolvedName == null) stringResource(R.string.personal_memory_scope_missing)
            else uiText(when (proposal.scope) {
                MemoryScope.DEVICE -> "Device"
                MemoryScope.PROJECT -> "Project"
                else -> "Workspace"
            }) + " · " + resolvedName
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HaloIcon(HaloGlyph.MEMORY, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(uiText("Suggested memory"), style = MaterialTheme.typography.titleMedium)
    }
    if (conflict) {
        Text(uiText("This conflicts with something Halo already remembers."), style = MaterialTheme.typography.titleSmall)
        Text(uiText("Currently remembered"), style = MaterialTheme.typography.labelLarge)
        result?.records?.forEach { old -> Text(old.content) }
        Text(uiText("New information"), style = MaterialTheme.typography.labelLarge)
    }
    if (editing) {
        HaloTextField(content, { content = it.take(MemoryLimits.CONTENT) }, VoiceFieldKind.TEXT,
            Modifier.fillMaxWidth(), enabled = !busy, maxLines = 6, maxChars = MemoryLimits.CONTENT,
            label = { Text(uiText("Suggested memory")) }, isError = !valid, readText = null)
        if (!valid) Text(stringResource(R.string.personal_memory_invalid), color = MaterialTheme.colorScheme.error)
    } else Text(content, style = MaterialTheme.typography.bodyLarge)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(uiText("Why this was suggested"), style = MaterialTheme.typography.titleSmall)
        Text(uiText(MemoryPresentation.origin(proposal.origin)), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.personal_memory_evidence, proposal.evidence.size) + " · " +
            stringResource(if (proposal.confidence >= .8f) R.string.personal_memory_strong else R.string.personal_memory_tentative),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(uiText("Where it applies") + " · " + scope, style = MaterialTheme.typography.bodySmall)
    }
    when {
        failed -> {
            Text(stringResource(R.string.personal_memory_check_failed), color = MaterialTheme.colorScheme.error)
            TextButton({ attempt++ }, enabled = !busy) { Text(uiText("Try again")) }
        }
        valid && result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        multiple -> Text(stringResource(R.string.personal_memory_multiple))
        result?.kind == MemoryConflictKind.REINFORCES -> Text(uiText("Halo already remembers this"))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalButton(onClick = {
            if (content == draft) accept(draft, if (conflict) result?.records?.singleOrNull()?.id else null)
        }, enabled = valid && !busy && result != null && !multiple, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(uiText(when (result?.kind) {
                MemoryConflictKind.CONFLICTS -> "Use new"
                MemoryConflictKind.REINFORCES -> "Confirm existing"
                else -> "Remember"
            }))
        }
        TextButton(onClick = {
            if (editing) content = proposal.content
            editing = !editing
        }, enabled = !busy) { Text(uiText(if (editing) "Cancel" else "Edit")) }
    }
    SuggestionDismissal(busy, conflict, dismiss)
}

@Composable
private fun WorkflowSuggestion(
    review: ReviewableSuggestion.Workflow, notebook: NotebookViewModel, hub: MemoryHubViewModel,
    busy: Boolean, dismiss: (Boolean) -> Unit,
) {
    val suggestion = review.suggestion
    val row = review.row
    val graph = ManualDependencyGraph
    val type = when (suggestion.kind) {
        PersonalSuggestionKind.PROCEDURE -> R.string.personal_memory_procedure
        PersonalSuggestionKind.AUTOMATION -> R.string.personal_memory_automation
        else -> R.string.personal_memory_capability
    }
    Text(stringResource(type) + " · " + suggestion.title, style = MaterialTheme.typography.titleSmall)
    Text(suggestion.content)
    Text(stringResource(R.string.personal_memory_occurrences, suggestion.evidenceCount), style = MaterialTheme.typography.bodySmall)
    if (suggestion.kind == PersonalSuggestionKind.PROCEDURE) {
        var editing by remember { mutableStateOf(false) }
        val defaultName = stringResource(R.string.personal_memory_default_name)
        val defaultDescription = stringResource(R.string.personal_memory_default_description)
        var name by remember { mutableStateOf(defaultName) }
        var description by remember { mutableStateOf(defaultDescription) }
        suggestion.tools.forEachIndexed { index, tool ->
            Text("${index + 1}. ${graph.toolRegistry.descriptor(tool)?.presentation?.title ?: tool}")
        }
        if (editing) {
            HaloTextField(name, { name = it.take(80) }, VoiceFieldKind.SHORT,
                enabled = !busy, label = { Text(uiText("Procedure name")) }, maxChars = 80)
            HaloTextField(description, { description = it.take(400) }, VoiceFieldKind.TEXT,
                enabled = !busy, label = { Text(uiText("What this procedure does")) }, maxChars = 400)
            Text(uiText("No private arguments are copied. Execution still needs the usual permissions and approvals."))
        }
        TextButton(onClick = {
            if (!editing) editing = true else hub.act {
                hub.learning.saveProcedure(row.id, name, description, graph.learnedProcedureStore) { graph.toolRegistry.contains(it) }
            }
        }, enabled = !busy && (!editing || name.isNotBlank())) {
            Text(stringResource(if (editing) R.string.personal_memory_save_procedure else R.string.personal_memory_review_procedure))
        }
    } else if (suggestion.kind == PersonalSuggestionKind.AUTOMATION) {
        TextButton(onClick = { suggestion.targetId?.let { notebook.reviewAutomation(it, row.id) } },
            enabled = !busy && !suggestion.targetId.isNullOrBlank()) { Text(uiText("Review trigger and permission")) }
    } else TextButton({ notebook.reviewCapabilities() }, enabled = !busy) { Text(uiText("Review capability setup")) }
    SuggestionDismissal(busy, false, dismiss)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionDismissal(busy: Boolean, conflict: Boolean, dismiss: (Boolean) -> Unit) {
    var more by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ dismiss(false) }, enabled = !busy) { Text(uiText(if (conflict) "Keep current" else "Not now")) }
        TextButton({ more = !more }, enabled = !busy) { Text(uiText(if (more) "Done" else "More")) }
    }
    if (more) {
        Text(stringResource(R.string.personal_memory_suppress), style = MaterialTheme.typography.bodySmall)
        TextButton({ dismiss(true) }, enabled = !busy) { Text(uiText("Don't suggest this again")) }
    }
}
