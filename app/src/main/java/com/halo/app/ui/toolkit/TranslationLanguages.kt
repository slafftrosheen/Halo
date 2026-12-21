package com.halo.app.ui.toolkit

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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import java.util.Locale

internal data class TranslationLanguage(
    val language: HaloScanLanguage,
    val label: String,
) {
    val nativeName = Locale.forLanguageTag(language.code).let { it.getDisplayLanguage(it) }
        .replaceFirstChar { it.titlecase(Locale.ROOT) }

    fun matches(query: String): Boolean {
        val term = query.searchKey()
        return term.isBlank() || term == language.code ||
            listOf(label, nativeName, language.name).any { term in it.searchKey() }
    }
}

@Composable
internal fun TranslateLanguageMenu(
    selected: String,
    enabled: Boolean,
    roleLabel: String? = null,
    opposite: String? = null,
    onSelect: (String) -> Unit,
) {
    var menu by remember(selected, enabled) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val label = uiText(scanLanguages.first { it.code == selected }.name)
    OutlinedButton(
        onClick = { focus.clearFocus(); menu = true },
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp).semantics {
            if (roleLabel != null) stateDescription = roleLabel
        },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(4.dp))
        HaloIcon(R.drawable.halo_ic_chevron_down, null, Modifier.size(18.dp))
    }
    if (menu) AlertDialog(
        onDismissRequest = { menu = false },
        title = { Text(roleLabel ?: stringResource(R.string.translate_pick_language)) },
        text = {
            TranslationLanguageList(selected, opposite) { code ->
                menu = false
                if (code != selected) onSelect(code)
            }
        },
        confirmButton = { TextButton({ menu = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** Search in the interface language, the native name, English, or by the two-letter code. */
@Composable
internal fun TranslationLanguageList(selected: String, opposite: String?, onSelect: (String) -> Unit) {
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    val languages = scanLanguages.map { language ->
        val label = uiText(language.name)
        remember(language, label) { TranslationLanguage(language, label) }
    }
    // A code such as "en" should not also return every language containing those letters.
    val codeMatch = languages.find { it.language.code.equals(query.trim(), ignoreCase = true) }
    val choices = if (codeMatch != null) listOf(codeMatch) else languages.filter { it.matches(query) }
    val scroll = rememberScrollState()
    LaunchedEffect(query) { scroll.scrollTo(0) }
    Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.translate_find_language)) },
            leadingIcon = { HaloIcon(R.drawable.halo_ic_search, null, Modifier.size(20.dp)) },
            trailingIcon = if (query.isNotEmpty()) ({
                IconButton(onClick = { query = "" }) {
                    HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.translate_quick_clear))
                }
            }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        if (choices.isEmpty()) Text(stringResource(R.string.translate_language_missing),
            modifier = Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
        Column(Modifier.selectableGroup()) {
            for (choice in choices) key(choice.language.code) {
                val code = choice.language.code
                val current = selected == code
                val colors = MaterialTheme.colorScheme
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (current) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = if (current) colors.onPrimaryContainer else colors.onSurface,
                ) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .selectable(current, role = Role.RadioButton, onClick = { onSelect(code) })
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(choice.label, style = MaterialTheme.typography.titleSmall)
                            if (!choice.nativeName.equals(choice.label, ignoreCase = true)) {
                                Text(choice.nativeName, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (code == opposite) Text(stringResource(R.string.dailytool_swap),
                                style = MaterialTheme.typography.labelMedium, color = colors.primary)
                        }
                        if (current) HaloIcon(R.drawable.halo_ic_check, null, Modifier.size(22.dp))
                        else Text(code.uppercase(Locale.ROOT), style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
