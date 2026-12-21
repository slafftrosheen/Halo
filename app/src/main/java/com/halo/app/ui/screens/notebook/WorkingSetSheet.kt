package com.halo.app.ui.screens.notebook

import com.halo.app.language.uiText
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.halo.app.data.notebook.WorkspaceObject
import com.halo.app.data.notebook.WorkspaceObjectType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkingSetSheet(
    items: List<WorkspaceObject>,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    estimatedTokens: Map<String, Int> = emptyMap(),
    cloudAllowed: Boolean = false,
    remoteAllowed: (WorkspaceObject) -> Boolean = { cloudAllowed && it.type != WorkspaceObjectType.MEMORY },
    onOpen: (WorkspaceObject) -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = com.halo.app.ui.design.HaloShapes.hero) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = uiText("Halo context"),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = uiText("Items available to Halo: %1\$d", items.size),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (items.isNotEmpty()) {
                            TextButton(onClick = onClearAll) {
                                Text(uiText("Clear all"))
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(uiText("Selected items take priority over older chat. Removing context keeps the original items."),
                        style = MaterialTheme.typography.bodySmall)

                    if (items.isEmpty()) {
                        Text(
                            text = uiText("Nothing added yet. Add a note, chat, file, or memory when you want Halo to use it in a conversation."),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                }
            }
            items(items, key = { it.id.value }) { item ->
                Surface(
                    shape = com.halo.app.ui.design.HaloShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HaloIcon(
                                when (item.type) {
                                    WorkspaceObjectType.NOTE -> R.drawable.ic_halo_type_note
                                    WorkspaceObjectType.CONVERSATION -> R.drawable.ic_halo_type_conversation
                                    WorkspaceObjectType.MEMORY -> R.drawable.ic_halo_memory_fact
                                    WorkspaceObjectType.CANVAS -> R.drawable.ic_halo_type_canvas
                                    WorkspaceObjectType.FILE,
                                    WorkspaceObjectType.MEDIA,
                                    WorkspaceObjectType.ARTIFACT -> R.drawable.ic_halo_type_file
                                },
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.size(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = uiText(when (item.type) {
                                        WorkspaceObjectType.CONVERSATION -> "Saved chat"
                                        WorkspaceObjectType.CANVAS -> "Canvas"
                                        WorkspaceObjectType.NOTE -> "Note"
                                        WorkspaceObjectType.FILE -> "File"
                                        WorkspaceObjectType.MEMORY -> "Memory"
                                        WorkspaceObjectType.MEDIA -> "Media"
                                        WorkspaceObjectType.ARTIFACT -> "Artifact"
                                    }),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val remote = remoteAllowed(item)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                HaloIcon(if (remote) R.drawable.ic_halo_privacy_cloud else R.drawable.ic_halo_privacy_local,
                                    null, Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(uiText(if (remote) "Cloud allowed" else "Local only"), style = MaterialTheme.typography.labelMedium)
                            }
                            estimatedTokens[item.id.value]?.let { tokens ->
                                Text(stringResource(R.string.notebook_tokens, tokens), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        FlowRow(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onOpen(item) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Open")) }
                            TextButton(onClick = { onRemove(item.id.value) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(uiText("Remove from context"))
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextTransparencySheet(
    activeConversationTitle: String?,
    workingSetCount: Int,
    memoryEnabled: Boolean,
    cloudSharingAllowed: Boolean,
    onDismiss: () -> Unit
) {
    val composition by com.halo.runtime.cognition.context.ContextDiagnostics.composition.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = com.halo.app.ui.design.HaloShapes.hero) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Text(
                text = uiText("Why this context?"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = uiText("Halo assembles context only from selected local sources."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(16.dp))

            ContextSourceRow(
                title = "Conversation",
                description = activeConversationTitle?.let { "Active thread: $it" } ?: "New thread"
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            ContextSourceRow(
                title = "Halo context",
                description = "$workingSetCount user-selected workspace ${if (workingSetCount == 1) "item" else "items"}"
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            ContextSourceRow(
                title = "Memory",
                description = if (memoryEnabled) "Enabled · Bounded retrieval" else "Disabled"
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            ContextSourceRow(
                title = "Network Privacy",
                description = if (cloudSharingAllowed) "Network models may receive selected context" else "Local only · Context restricted for cloud models"
            )
            composition?.let { value ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                ContextSourceRow("Context Inspector", "Estimated tokens · window ${value.budget.modelContextTokens}; output ${value.budget.reservedOutputTokens}; system ${value.budget.reservedSystemTokens}; remaining ${value.remainingTokens}")
                value.segmentTokens.forEach { (kind, tokens) ->
                    Text("${kind.name.lowercase().replace('_', ' ')}: $tokens", style = MaterialTheme.typography.labelSmall)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ContextSourceRow(title: String, description: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
