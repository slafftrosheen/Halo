package com.halo.app.ui.screens.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.cognition.language.NativeCommandParser
import com.halo.cognition.language.NativeDestination
import com.halo.cognition.language.NativeDestinationIntent

/** Only fixed Android destinations. No package, action, deep link or model output becomes a command. */
internal enum class ChatPhoneAction(val destination: NativeDestination, val title: Int, val glyph: HaloGlyph) {
    DOCUMENT(NativeDestination.DOCUMENT_PICKER, R.string.quick_document, HaloGlyph.FILE),
    PHOTO(NativeDestination.PHOTO_PICKER, R.string.quick_photo, HaloGlyph.SEE),
    DOCUMENTS(NativeDestination.DOCUMENTS_PICKER, R.string.service_files, HaloGlyph.FILE),
    SCAN(NativeDestination.DOCUMENT_SCAN, R.string.quick_scan, HaloGlyph.CAMERA),
    BROWSER(NativeDestination.BROWSER, R.string.quick_browser, HaloGlyph.OPEN_APP),
    MUSIC(NativeDestination.MUSIC, R.string.quick_music, HaloGlyph.PLAY),
    GALLERY(NativeDestination.GALLERY, R.string.quick_gallery, HaloGlyph.SEE),
    TASKS(NativeDestination.REMINDERS, R.string.quick_tasks, HaloGlyph.SUCCESS),
    RECORDER(NativeDestination.SOUND_RECORDING, R.string.quick_audio, HaloGlyph.RECORD);

    fun draft(language: String): String? {
        val text = destination.draftPhrase(language) ?: return null
        return text.takeIf { NativeCommandParser.match(it).deterministicIntent == NativeDestinationIntent(destination) }
    }
}

internal fun phoneActionFor(text: String): ChatPhoneAction? {
    if (text.length !in 1..384 || text.any(Char::isISOControl)) return null
    val intent = NativeCommandParser.match(text).deterministicIntent as? NativeDestinationIntent ?: return null
    return ChatPhoneAction.entries.firstOrNull { it.destination == intent.destination }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneDrafts(onDraft: ((String) -> Unit)?) {
    val language = LocalConfiguration.current.locales[0].language
    Text(stringResource(R.string.quick_review), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChatPhoneAction.entries.forEach { action ->
            val command = remember(action, language) { action.draft(language) }
            if (command != null) SuggestionChip(onClick = { onDraft?.invoke(command) }, enabled = onDraft != null,
                label = { Text(stringResource(action.title)) },
                icon = { HaloIcon(action.glyph, null, Modifier.size(18.dp)) },
                modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}

@Composable
internal fun ChatStarters(answers: Boolean, onConnections: (() -> Unit)?, setup: (() -> Unit)? = null,
    onCoding: (() -> Unit)? = null, onDraft: (String) -> Unit) {
    var page by rememberSaveable(answers) { mutableIntStateOf(0) }
    val sections = listOf(R.string.quick_local, R.string.quick_apps) + if (answers) listOf(R.string.quick_ask) else emptyList()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            sections.forEachIndexed { index, label ->
                FilterChip(page == index, { page = index }, label = { Text(stringResource(label)) },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
            if (!answers && setup != null) TextButton(setup, Modifier.heightIn(min = 48.dp)) {
                Text(uiText("Set up answers"))
            }
        }
        when (page) {
            1 -> {
                ChatServiceDrafts(draft = onDraft)
                PhoneDrafts(onDraft)
                if (onConnections != null) OutlinedButton(onConnections, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    HaloIcon(HaloGlyph.INTEGRATIONS, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(uiText("Apps & services"))
                }
            }
            2 -> if (answers) HomeWelcome(onDraft)
            else -> LocalDrafts(onDraft, onCoding)
        }
    }
}

@Composable
private fun LocalDrafts(onDraft: (String) -> Unit, onCoding: (() -> Unit)?) {
    val choices = remember {
        listOf("work.calculate", "work.convert", "work.planner", "find.library", "find.places", "work.room")
            .map { id -> homeLocalActions.single { it.id == id } }
    }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val owner = requireNotNull(choices[selected].examples)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (onCoding != null) AssistChip(onClick = onCoding, label = { Text(stringResource(R.string.coding_title)) },
            leadingIcon = { Icon(painterResource(R.drawable.halo_chat_terminal), null, Modifier.size(16.dp)) },
            modifier = Modifier.heightIn(min = 48.dp))
        choices.forEachIndexed { index, tool ->
            FilterChip(selected == index, { selected = index }, label = { Text(stringResource(tool.title)) },
                leadingIcon = { Icon(painterResource(requireNotNull(tool.examples).icon), null, Modifier.size(16.dp)) },
                modifier = Modifier.heightIn(min = 48.dp))
        }
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(stringResource(R.string.local_tools_draft_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            owner.prompts.forEach { res ->
                val prompt = stringResource(res)
                val eligible = remember(owner, prompt) { owner.accepts(prompt) && homeRequestKind(prompt) == HomeRequestKind.LOCAL_ACTION }
                TextButton(onClick = { onDraft(prompt) }, enabled = eligible, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(prompt, Modifier.weight(1f))
                    HaloIcon(HaloGlyph.NEXT, null, Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
internal fun PhoneActionReview(action: ChatPhoneAction) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            HaloIcon(action.glyph, null, Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(action.title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.quick_pending), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
