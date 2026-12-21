package com.halo.app.ui.screens.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.cognition.language.SavedSearchArea
import com.halo.cognition.language.sameTopicDraft

private val SavedSearchArea.icon: Int
    get() = when (this) {
        SavedSearchArea.ALL -> R.drawable.halo_ic_search
        SavedSearchArea.NOTES -> R.drawable.halo_ic_notebook
        SavedSearchArea.RELATED -> R.drawable.halo_ic_link
        SavedSearchArea.MEMORY -> R.drawable.ic_workspace_memory
        SavedSearchArea.NEWS -> R.drawable.halo_ic_sources
        SavedSearchArea.PLACES -> R.drawable.ic_workspace_maps
        SavedSearchArea.STUDY -> R.drawable.ic_workspace_study
        SavedSearchArea.ROUTINES -> R.drawable.halo_ic_routines
        SavedSearchArea.PAGES -> R.drawable.halo_ic_home
        SavedSearchArea.SCANS -> R.drawable.ic_workspace_scan
        SavedSearchArea.RECORD -> R.drawable.ic_workspace_record
        SavedSearchArea.SHEETS -> R.drawable.ic_workspace_sheets
        SavedSearchArea.TRANSLATE -> R.drawable.ic_workspace_translate
        SavedSearchArea.CALCULATOR -> R.drawable.ic_workspace_calc
        SavedSearchArea.MEASURE -> R.drawable.ic_workspace_measure
        SavedSearchArea.MAPS -> R.drawable.ic_halo_type_note
        SavedSearchArea.CANVAS -> R.drawable.ic_workspace_canvases
        SavedSearchArea.STUDIO -> R.drawable.ic_workspace_studio
    }

private val SavedSearchArea.hint: Int
    get() = when (this) {
        SavedSearchArea.ALL -> R.string.home_search_scope_hint
        SavedSearchArea.NEWS -> R.string.home_search_news_hint
        SavedSearchArea.RELATED -> R.string.home_related_hint
        SavedSearchArea.MEMORY -> R.string.home_search_memory_hint
        SavedSearchArea.PLACES -> R.string.home_search_places_hint
        SavedSearchArea.STUDY -> R.string.home_search_study_hint
        SavedSearchArea.ROUTINES -> R.string.home_search_routines_hint
        SavedSearchArea.PAGES -> R.string.home_search_pages_hint
        SavedSearchArea.MAPS -> R.string.home_search_maps_hint
        else -> R.string.home_search_local_hint
    }

/** Draft only. No submitted text, queries or retrieved contents are stored by the sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeSavedSearch(
    initial: SavedSearchArea = SavedSearchArea.ALL,
    onDismiss: () -> Unit,
    sameTopic: Boolean = false,
    onDraft: (String) -> Unit,
) {
    val density = LocalDensity.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        CompositionLocalProvider(LocalDensity provides density) {
            SavedSearchForm(initial, sameTopic, onDraft)
        }
    }
}

@Composable
internal fun SavedSearchForm(initial: SavedSearchArea, sameTopic: Boolean = false, onDraft: (String) -> Unit) {
    val language = LocalConfiguration.current.locales[0].language
    val focus = LocalFocusManager.current
    var scope by remember(initial, sameTopic) { mutableStateOf(initial) }
    var expanded by remember(initial, sameTopic) { mutableStateOf(sameTopic) }
    var topic by remember(initial, sameTopic) { mutableStateOf("") }
    if (expanded) {
        SavedSearchChooser(scope, language, sameTopic, onBack = { expanded = false }) {
            scope = it
            expanded = false
        }
        return
    }
    val draft = when {
        sameTopic -> scope.sameTopicDraft(language)
        topic.isBlank() -> null
        else -> scope.draft(topic, language)
    }
    val title = stringResource(R.string.home_search_saved)
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
        .semantics { paneTitle = title }.padding(horizontal = 20.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick = { focus.clearFocus(); expanded = true },
            shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            HaloIcon(scope.icon, null, Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(scope.label(language), Modifier.weight(1f))
            HaloIcon(R.drawable.halo_ic_chevron_down, stringResource(R.string.home_search_scope), Modifier.size(20.dp))
        }
        Text(stringResource(scope.hint), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!sameTopic) {
            val invalid = topic.isNotBlank() && draft == null
            OutlinedTextField(topic, { topic = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(when (scope) {
                    SavedSearchArea.PLACES -> R.string.home_search_place_name
                    SavedSearchArea.STUDY -> R.string.home_search_goal
                    SavedSearchArea.ROUTINES -> R.string.home_search_routine_name
                    SavedSearchArea.PAGES -> R.string.home_search_page_title
                    else -> R.string.home_search_topic
                })) },
                trailingIcon = if (topic.isNotEmpty()) {
                    { IconButton(onClick = { topic = "" }) {
                        HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.home_search_clear_topic))
                    } }
                } else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                isError = invalid,
                supportingText = if (invalid) {
                    { Text(stringResource(if (scope.searchesByName) R.string.home_search_invalid_name else R.string.home_search_invalid)) }
                } else if (topic.isBlank()) {
                    { Text(stringResource(if (scope == SavedSearchArea.RELATED) R.string.home_search_needs_topic
                        else R.string.home_search_browse_hint)) }
                } else null)
        }
        if (!sameTopic && topic.isBlank()) scope.browseDraft(language)?.let { browse ->
            TextButton(onClick = { focus.clearFocus(); onDraft(browse) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(browse)
            }
        }
        if (draft != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.home_search_preview), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Text(draft, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Button(onClick = { draft?.let { focus.clearFocus(); onDraft(it) } }, enabled = draft != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.home_read_draft_action))
        }
    }
}

private val searchGroups = SavedSearchArea.entries.groupBy {
    when {
        it.searchesByName -> R.string.home_search_group_names
        it.origin != null -> R.string.home_search_group_tools
        else -> R.string.home_search_group_content
    }
}

@Composable
private fun SavedSearchChooser(scope: SavedSearchArea, language: String, sameTopic: Boolean,
    onBack: () -> Unit, onSelect: (SavedSearchArea) -> Unit) {
    BackHandler(onBack = onBack)
    val title = stringResource(R.string.home_search_scope)
    BoxWithConstraints(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp)) {
        val columns = if (maxWidth >= 320.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 2 else 1
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .semantics { paneTitle = title }.selectableGroup().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_ic_back, stringResource(R.string.home_search_back))
                }
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            if (sameTopic) Text(stringResource(R.string.home_search_same_topic_hint), Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            searchGroups.forEach { (headingId, options) ->
                Text(stringResource(headingId), Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp)
                    .semantics { heading() }, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                options.chunked(columns).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { option ->
                            val chosen = option == scope
                            val colors = MaterialTheme.colorScheme
                            val highlight = if (chosen) Modifier.background(colors.primaryContainer) else Modifier
                            Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium)
                                .then(highlight).selectable(chosen, role = Role.RadioButton) { onSelect(option) }
                                .padding(horizontal = 4.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                HaloIcon(if (chosen) R.drawable.halo_ic_check else option.icon, null,
                                    Modifier.size(20.dp), if (chosen) colors.onPrimaryContainer else colors.onSurfaceVariant)
                                Text(option.label(language), style = MaterialTheme.typography.titleSmall,
                                    color = if (chosen) colors.onPrimaryContainer else colors.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}
