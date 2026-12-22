package com.halo.app.ui.screens.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.wasm.*
import com.halo.cognition.language.SearchService
import com.halo.cognition.language.StarterLanguage
import com.halo.runtime.cognition.conversation.ConversationTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun codingSearch(language: CommandLanguage, topic: String, locale: String): String? {
    if (topic.any(Char::isISOControl)) return null
    val term = listOf(topic.trim(), "language:" + language.title).filter(String::isNotBlank).joinToString(" ")
    return SearchService.GITHUB.draft(term, locale)
}

internal fun codingQueue(repository: String, pulls: Boolean, locale: String): String? {
    val slug = repository.trim()
    if (!Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}").matches(slug) ||
        slug.substringAfter('/') in setOf(".", "..")) return null
    val kind = if (pulls) "is:pr" else "is:issue"
    return SearchService.GITHUB.draft("$kind is:open repo:$slug", locale)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatCoding(chat: String, turns: List<ConversationTurn>, close: () -> Unit,
    resolve: suspend (String) -> HomeToolAction?, draft: (String) -> Unit) {
    val owner = ManualDependencyGraph.scriptReviews
    DisposableEffect(chat) { onDispose { owner.disconnect(chat) } }
    var section by remember(chat) { mutableIntStateOf(0) }
    val locale = LocalConfiguration.current.locales[0].language
    val scope = rememberCoroutineScope()
    var language by remember(chat) { mutableStateOf(CommandLanguage.PYTHON) }
    var topic by remember(chat) { mutableStateOf("") }
    var busy by remember(chat) { mutableStateOf(false) }
    var failed by remember(chat, language) { mutableStateOf(false) }
    val starter = StarterLanguage.entries.single { it.wire == language.extension }
    val available = remember(language) { owner.available(language) }
    val recent = remember(chat, turns) {
        turns.asReversed().asSequence().filter { it.conversationId == chat }.take(50)
            .mapNotNull { turn -> TurnScript.from(turn)?.let { turn to it } }.take(5).toList()
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(R.drawable.halo_chat_terminal), null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.coding_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(close) { Text(uiText("Close")) }
        }
        TabRow(selectedTabIndex = section) {
            listOf(stringResource(R.string.project_tab), stringResource(R.string.project_examples), "GitHub")
                .forEachIndexed { index, label ->
                    Tab(selected = section == index, onClick = { section = index }, text = { Text(label) })
                }
        }
        if (section != 2) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CommandLanguage.entries.forEach { option ->
                FilterChip(language == option, { language = option }, label = { Text(option.title) },
                    enabled = !busy, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        if (section == 0) {
            ChatProjects(chat, language, resolve)
            val prompt = stringResource(R.string.project_prompt, language.title, language.extension)
            OutlinedButton(onClick = { draft(prompt) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.project_ask))
            }
            Text(stringResource(R.string.project_voice, language.title), style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        if (section == 1) {
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("main." + language.extension, style = MaterialTheme.typography.titleSmall)
                Text(language.starterText().trimEnd(), Modifier.horizontalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                Text(stringResource(when {
                    !available && !language.bundled -> R.string.console_compiler
                    !available -> R.string.console_unavailable
                    language.bundled -> R.string.coding_local
                    else -> R.string.coding_compiler
                }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            check(resolve("work.coding") == HomeToolAction.CODING)
                            owner.start(chat, language)
                            failed = false
                        } catch (c: CancellationException) { throw c }
                        catch (_: Exception) { failed = true }
                        finally { busy = false }
                    }
                }) { Text(stringResource(R.string.coding_edit)) }
                if (failed) Text(stringResource(R.string.home_tools_changed), color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.search_service_voice, starter.draft(locale)),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        if (recent.isNotEmpty()) {
            Text(stringResource(R.string.coding_recent), style = MaterialTheme.typography.titleMedium)
            recent.forEach { (turn, script) ->
                key(script.version) {
                    ListItem(headlineContent = { Text(script.language.title) },
                        supportingContent = { Text(script.source.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace) },
                        trailingContent = { ScriptReviewAction(turn, !busy) })
                }
            }
        }
        return@Column
        }
        GitHubPanel(chat, resolve)
        HorizontalDivider()
        OutlinedTextField(topic, { topic = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.coding_topic, language.title)) })
        val search = remember(language, topic, locale) { codingSearch(language, topic, locale) }
        val issues = remember(topic, locale) { codingQueue(topic, false, locale) }
        val pulls = remember(topic, locale) { codingQueue(topic, true, locale) }
        if (issues != null && pulls != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ draft(issues) }, enabled = !busy) { Text(stringResource(R.string.coding_issues)) }
                FilledTonalButton({ draft(pulls) }, enabled = !busy) { Text(stringResource(R.string.coding_pulls)) }
            }
        } else {
            OutlinedButton({ search?.let(draft) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = search != null && !busy) { Text(stringResource(R.string.coding_repos)) }
        }
    }
}
