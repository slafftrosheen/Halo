package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

/** One bounded drawing window for both live Studio layers and explicit-save notebook drafts. */
@Composable
internal fun InkWorkspace(
    title: String, secure: Boolean, onDismiss: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.(expanded: Boolean) -> Unit,
) {
    val density = LocalDensity.current
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = if (secure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit)) {
        CompositionLocalProvider(LocalDensity provides density) {
            Surface(Modifier.fillMaxSize().testTag("studio-dialog"), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.weight(2.4f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
                            content = actions)
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                        val expanded = maxHeight >= (320 * density.fontScale.coerceAtLeast(1f)).dp
                        Column(Modifier.fillMaxSize().then(if (expanded) Modifier else Modifier.verticalScroll(rememberScrollState())),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            content(expanded)
                        }
                    }
                }
            }
        }
    }
}
