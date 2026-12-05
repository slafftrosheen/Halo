package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.di.ManualDependencyGraph
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun HomeVoiceReadAlong(reply: PresentedAssistantResponse, playback: StateFlow<HomeVoiceReadAlongState?>) {
    val follow by ManualDependencyGraph.readAloud.followWords.collectAsStateWithLifecycle()
    if (!follow) return
    val playing by playback.collectAsStateWithLifecycle()
    val excerpt = remember(reply, playing) { homeVoiceExcerpt(reply, playing) } ?: return
    val colors = MaterialTheme.colorScheme
    val spoken = remember(excerpt, colors.primaryContainer, colors.onPrimaryContainer) {
        buildAnnotatedString {
            append(excerpt.text)
            addStyle(SpanStyle(color = colors.onPrimaryContainer, background = colors.primaryContainer),
                excerpt.highlight.first, excerpt.highlight.last + 1)
        }
    }
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = MaterialTheme.shapes.small,
        color = colors.surfaceContainerHigh, contentColor = colors.onSurface) {
        SelectionContainer {
            Text(spoken, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
