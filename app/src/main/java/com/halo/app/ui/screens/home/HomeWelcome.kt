package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

/** Suggestions prepare an editable draft; only Send submits it. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun HomeWelcome(onDraft: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(uiText("Start with a draft"), style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val plotPrompt = androidx.compose.ui.res.stringResource(com.halo.app.R.string.plot_prompt)
            SuggestionChip(onClick = { onDraft(plotPrompt) },
                label = { Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.plot_title)) },
                icon = { Icon(androidx.compose.ui.res.painterResource(com.halo.app.R.drawable.halo_chat_plot), null, Modifier.size(16.dp)) },
                modifier = Modifier.heightIn(min = 48.dp), shape = com.halo.app.ui.design.HaloShapes.pill)
            listOf(
                Triple(HaloGlyph.CALENDAR, "Make a plan", "Help me plan my day. Ask me what I need to get done."),
                Triple(HaloGlyph.NOTE, "Write a message", "Help me write a message. Ask me who it is for and what I want to say."),
                Triple(HaloGlyph.READ_MODE, "Learn something", "Help me understand a topic. Ask me what I want to learn."),
                Triple(HaloGlyph.TOOL, "Build a widget", "Help me design a Today widget. Ask me what information I want to see."),
                Triple(HaloGlyph.SUCCESS, "Checklist", "Make a packing checklist for a day hike."),
                Triple(HaloGlyph.QUESTION, "Quick check", "Quiz me on the planets with one multiple-choice question."),
                Triple(HaloGlyph.TOOL, "Calculate", "Calculate 12 * 8"),
            ).forEach { (icon, title, prompt) ->
                val draft = uiText(prompt)
                SuggestionChip(onClick = { onDraft(draft) }, label = { Text(uiText(title)) },
                    icon = { HaloIcon(icon, null, Modifier.size(16.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp), shape = com.halo.app.ui.design.HaloShapes.pill)
            }
        }
    }
}
