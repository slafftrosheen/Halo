package com.halo.app.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ai.PrivacyMode
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.toolkit.normalizeToolQuery

internal fun cloudVoiceReady(mode: PrivacyMode, configured: Boolean, model: String?, voice: String?) =
    mode == PrivacyMode.CLOUD && configured && !model.isNullOrBlank() && !voice.isNullOrBlank()

internal data class SpeechChoice(val id: String, val name: String = id) {
    val index = normalizeToolQuery("$name $id")
}

internal fun speechChoices(choices: List<SpeechChoice>, query: String, selected: String?): List<SpeechChoice> {
    val terms = normalizeToolQuery(query).split(' ').filter(String::isNotBlank)
    return choices.filter { option -> terms.all { it in option.index } }.sortedByDescending { it.id == selected }
}

@Composable
internal fun SpeechCatalogPicker(title: String, choices: List<SpeechChoice>, selected: String?,
    dismiss: () -> Unit, choose: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val matches = remember(choices, selected, query) { speechChoices(choices, query, selected) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HaloTextField(query, { query = it }, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.speech_catalog_find)) }, clearable = true, singleLine = true, maxChars = 200)
            Text(stringResource(R.string.speech_catalog_results, matches.size, choices.size),
                style = MaterialTheme.typography.labelLarge)
            if (matches.isEmpty()) TextButton({ query = "" }) { Text(stringResource(R.string.speech_catalog_clear)) }
            key(query) {
                LazyColumn(Modifier.heightIn(max = 360.dp).selectableGroup()) {
                    items(matches, key = { it.id }) { choice ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .selectable(choice.id == selected, role = Role.RadioButton) { choose(choice.id) }
                            .padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = choice.id == selected, onClick = null)
                            Column(Modifier.weight(1f)) {
                                Text(choice.name, style = MaterialTheme.typography.titleSmall)
                                if (choice.id != choice.name) Text(choice.id, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(dismiss) { Text(stringResource(android.R.string.cancel)) } })
}
