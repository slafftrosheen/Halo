package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R

@Composable
internal fun HomeImportedSourceDialog(source: HomeImportedSource, onAttach: () -> Unit,
    onStudy: () -> Unit, onNotebook: () -> Unit, onDismiss: () -> Unit, binding: Boolean = false,
    preview: (@Composable () -> Unit)? = null) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.home_attach_saved), style = MaterialTheme.typography.labelLarge)
                Text(source.title, style = MaterialTheme.typography.titleMedium)
                preview?.invoke()
                Text(stringResource(when (source.kind) {
                    HomeImportedSourceKind.PDF -> R.string.home_attach_pdf_saved
                    HomeImportedSourceKind.AUDIO -> R.string.home_attach_audio_saved
                    HomeImportedSourceKind.OTHER -> R.string.home_attach_other_saved
                    else -> R.string.home_attach_not_attached
                }))
                if (source.attachmentFailed) Text(stringResource(R.string.home_attach_bind_failed), color = MaterialTheme.colorScheme.error)
                if (binding) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.home_attach_checking)) }
                if (source.canAttach) Button(onClick = onAttach, enabled = !binding, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.home_attach_to_chat))
                }
                if (source.kind == HomeImportedSourceKind.PDF) Button(onClick = onStudy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.home_tools_open_study)) }
                TextButton(onClick = onNotebook, enabled = !binding, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.home_tools_open_notebook))
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.home_tools_close))
                }
        }
    }
}
