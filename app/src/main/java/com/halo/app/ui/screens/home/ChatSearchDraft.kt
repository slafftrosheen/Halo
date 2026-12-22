package com.halo.app.ui.screens.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.cognition.language.NativeServiceSearchIntent
import com.halo.cognition.language.SearchService

@Composable
private fun SearchChoices(current: SearchService, compact: Boolean, change: (SearchService) -> Unit) {
    @Composable fun Choice(item: SearchService, modifier: Modifier) {
        FilterChip(current == item, { change(item) }, label = { Text(item.label) },
            modifier = modifier.heightIn(min = 48.dp))
    }
    if (compact) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SearchService.entries.forEach { Choice(it, Modifier) }
        }
    } else {
        SearchService.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { Choice(it, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun SearchDraftEditor(draft: (String) -> Unit) {
    val language = LocalConfiguration.current.locales[0].language
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(SearchService.YOUTUBE) }
    val command = remember(query, selected, language) { selected.draft(query, language) }
    val invalid = query.isNotBlank() && command == null
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SearchChoices(selected, compact = false) { selected = it }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp)) },
                label = { Text(stringResource(R.string.search_service_query, selected.label)) },
                isError = invalid,
                supportingText = {
                    Text(if (invalid) stringResource(R.string.search_service_error)
                        else stringResource(R.string.search_service_voice,
                            selected.prefix(language) + " Kotlin"))
                })
            Button({ command?.let { focus.clearFocus(); draft(it) } },
                Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = command != null) {
                Text(stringResource(R.string.service_draft))
            }
        }
    }
}

/** Switching destinations edits this draft only. It never submits or opens another app. */
@Composable
internal fun SearchDraftReview(search: NativeServiceSearchIntent, edit: (String) -> Unit) {
    val language = LocalConfiguration.current.locales[0].language
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(stringResource(R.string.search_service_review, search.service.label),
                style = MaterialTheme.typography.bodySmall)
            SearchChoices(search.service, compact = true) { target ->
                if (target != search.service) target.draft(search.query, language)?.let(edit)
            }
        }
    }
}
