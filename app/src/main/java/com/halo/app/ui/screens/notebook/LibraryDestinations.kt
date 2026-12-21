package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIconBadge

private data class Shortcut(val label: String, @param:androidx.annotation.DrawableRes val icon: Int, val open: () -> Unit)

@Composable
internal fun LibraryDestinations(
    enabled: Boolean,
    onCanvases: (() -> Unit)?,
    onStudio: (() -> Unit)?,
    onPrivate: (() -> Unit)?,
    onNote: (() -> Unit)? = null,
) {
    val shortcuts = listOfNotNull(
        onNote?.let { Shortcut(uiText("New note"), R.drawable.halo_ic_new_note, it) },
        onCanvases?.let { Shortcut(uiText("Canvases"), R.drawable.ic_workspace_canvases, it) },
        onStudio?.let { Shortcut(stringResource(R.string.directory_studio), R.drawable.ic_workspace_studio, it) },
        onPrivate?.let { Shortcut(stringResource(R.string.halo11_library_private_papers), R.drawable.ic_halo_action_lock, it) },
    )
    if (shortcuts.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth().alpha(if (enabled) 1f else .5f)) {
        val columns = minOf(shortcuts.size, when {
            maxWidth >= 320.dp && LocalDensity.current.fontScale <= 1.2f -> 4
            maxWidth >= 224.dp -> 2
            else -> 1
        })
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shortcuts.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { shortcut ->
                        Column(
                            Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                                .clickable(enabled = enabled, role = Role.Button, onClick = shortcut.open)
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            HaloIconBadge(shortcut.icon, 48.dp)
                            Text(shortcut.label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
