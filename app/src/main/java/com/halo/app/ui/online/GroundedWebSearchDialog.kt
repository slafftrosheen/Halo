package com.halo.app.ui.online

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.online.*
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.toolkit.requireAdultToolkit
import com.halo.app.ui.workspace.WorkspaceNoteDestination
import com.halo.app.ui.workspace.prepareWorkspaceNoteHandoff
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

@Composable
private fun SearchFrame(inline: Boolean, onDismissRequest: () -> Unit, title: @Composable () -> Unit,
    text: @Composable () -> Unit, confirmButton: @Composable () -> Unit, dismissButton: @Composable () -> Unit) {
    if (!inline) AlertDialog(onDismissRequest = onDismissRequest, title = title, text = text,
        confirmButton = confirmButton, dismissButton = dismissButton)
    else Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ProvideTextStyle(MaterialTheme.typography.titleMedium) { title() }
            text()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                dismissButton()
                confirmButton()
            }
        }
    }
}

@Composable fun GroundedWebSearchDialog(initialQuery: String, onOpenWorkspace: ((String) -> Unit)? = null, inline: Boolean = false, onDismiss: () -> Unit) {
    val service = rememberOnlineSearchService()
    val context = LocalContext.current
    val language by com.halo.app.di.ManualDependencyGraph.appLanguagePreferences.language.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf(initialQuery.take(2000)) }
    var result by remember { mutableStateOf<GroundedWebAnswer?>(null) }
    var savedToScreen by remember { mutableStateOf(false) }
    var savingToScreen by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    var workspaceMenu by remember { mutableStateOf(false) }
    var workspaceSaving by remember { mutableStateOf(false) }
    var workspaceFailed by remember { mutableStateOf(false) }
    var prepared by remember { mutableStateOf<WebSearchReview?>(null) }
    var preparedQuery by remember { mutableStateOf("") }
    var preparedLanguage by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<OnlineProblem?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var generation by remember { mutableLongStateOf(0L) }
    var costs by remember { mutableStateOf(false) }
    fun cancel() {
        generation++; job?.cancel(); service.discard(prepared?.challenge); prepared = null; busy = false
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner, service) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) cancel() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); cancel() }
    }
    SearchFrame(inline, onDismissRequest = { cancel(); onDismiss() }, title = { Text(stringResource(R.string.online_title)) },
        text = {
            Column(if (inline) Modifier.fillMaxWidth() else Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HaloTextField(query, { service.discard(prepared?.challenge); prepared = null; query = it.take(2000); result = null; savedToScreen = false; saveError = false },
                    enabled = !busy, label = { Text(stringResource(R.string.online_query)) }, kind = VoiceFieldKind.SEARCH,
                    modifier = Modifier.fillMaxWidth(), minLines = 2)
                Text(stringResource(R.string.online_query_only), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.online_search_price), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { costs = true }) { Text(stringResource(R.string.online_costs)) }
                if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.online_loading)) }
                error?.let {
                    Text(if (it == OnlineProblem.KEY_REQUIRED) uiText("Set up an OpenAI or OpenRouter API key to search the web.")
                        else onlineProblemText(it), color = MaterialTheme.colorScheme.error)
                    if (it == OnlineProblem.LOCAL_ONLY) com.halo.app.ui.components.CloudModeResolution() }
                result?.let { answer ->
                    val linkStyle = SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
                    Text(buildAnnotatedString {
                        append(answer.answer)
                        var lastEnd = 0
                        for (citation in answer.citations.sortedBy { it.start }) {
                            if (citation.start >= lastEnd && citation.end <= length) {
                                addLink(LinkAnnotation.Url(citation.url, TextLinkStyles(style = linkStyle)), citation.start, citation.end)
                                lastEnd = citation.end
                            }
                        }
                    })
                    Text(stringResource(R.string.online_retrieved, DateFormat.getDateTimeInstance().format(Date(answer.retrievedAtMs))), style = MaterialTheme.typography.labelSmall)
                    Text(stringResource(R.string.online_sources), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.online_source_warning), style = MaterialTheme.typography.bodySmall)
                    answer.sources.forEach { source ->
                        OutlinedButton(onClick = { runCatching { uri.openUri(source.url) } }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) { Text(source.title); Text(source.url, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    if (onOpenWorkspace != null) Box {
                        TextButton(enabled = !workspaceSaving, onClick = { workspaceMenu = true }) {
                            Text(uiText("Send to workspace"))
                        }
                        DropdownMenu(expanded = workspaceMenu, onDismissRequest = { workspaceMenu = false }) {
                            WorkspaceNoteDestination.entries.forEach { destination ->
                                DropdownMenuItem(text = { Text(uiText(destination.label)) }, onClick = {
                                    workspaceMenu = false
                                    workspaceFailed = false
                                    workspaceSaving = true
                                    val title = query.trim().take(120)
                                    scope.launch {
                                        try {
                                            val family = requireAdultToolkit(context)
                                            fun verify() {
                                                check(!Graph.haloPause.isPaused() && result === answer)
                                                requireAdultToolkit(context, family)
                                            }
                                            val route = prepareWorkspaceNoteHandoff(destination, ::verify) {
                                                Graph.notebookUseCases.createNote(webAnswerNoteText(answer), title)
                                            }
                                            verify()
                                            onDismiss()
                                            onOpenWorkspace(route)
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                        catch (_: Exception) { workspaceFailed = true }
                                        finally { workspaceSaving = false }
                                    }
                                })
                            }
                        }
                    } else TextButton(enabled = !savedToScreen && !savingToScreen && answer.sources.any { it.url.startsWith("https://") }, onClick = {
                        savingToScreen = true
                        scope.launch {
                            try {
                                val store = com.halo.app.di.ManualDependencyGraph.screenStore
                                val idDigest = java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(query.trim().lowercase(java.util.Locale.ROOT).toByteArray(Charsets.UTF_8))
                                    .take(12).joinToString("") { "%02x".format(it.toInt() and 0xff) }
                                val itemId = "research:$idDigest"
                                val item = com.halo.app.screen.ScreenItem(
                                    id = itemId,
                                    sourceType = com.halo.app.screen.ScreenSourceType.RESEARCH,
                                    sourceId = null,
                                    title = query.trim().take(200),
                                    summary = answer.answer.take(6000),
                                    contentType = com.halo.app.screen.ScreenContentType.ARTICLES,
                                    updatedAt = java.time.Instant.ofEpochMilli(answer.retrievedAtMs),
                                    lastSuccessAt = java.time.Instant.ofEpochMilli(answer.retrievedAtMs),
                                    expiresAt = null,
                                    state = com.halo.app.screen.ScreenItemState.READY,
                                    sensitivity = com.halo.app.screen.ScreenSensitivity.PRIVATE,
                                    attribution = "Grounded web search",
                                    availableActions = listOf(com.halo.app.screen.ScreenAction.OpenSource,
                                        com.halo.app.screen.ScreenAction.SaveToNotebook, com.halo.app.screen.ScreenAction.HideFromScreen),
                                    sourceLinks = answer.sources.asSequence().filter { it.url.startsWith("https://") }
                                        .take(8).map { com.halo.app.screen.ScreenSourceLink(it.title.take(200), it.url.take(2048)) }.toList(),
                                )
                                val observedLayout = store.layout.value
                                val current = observedLayout ?: com.halo.app.screen.ScreenWidgets.starter("Morning")
                                val existing = current.cards.indexOfFirst { it.widgetType == "research" && it.itemId == itemId }
                                val unbound = current.cards.indexOfFirst { it.widgetType == "research" && it.itemId == null }
                                if (existing < 0 && unbound < 0 && current.cards.size >= 24) {
                                    saveError = true
                                    return@launch
                                }
                                val cards = when {
                                    existing >= 0 -> current.cards
                                    unbound >= 0 -> current.cards.mapIndexed { index, card ->
                                        if (index == unbound) card.copy(itemId = itemId) else card
                                    }
                                    else -> current.cards + com.halo.app.screen.ScreenCard("research", itemId,
                                        com.halo.app.screen.CardSize.STANDARD, false)
                                }
                                check(store.publishAndSaveLayout(item, current.copy(cards = cards),
                                    expectedLayoutVersion = observedLayout?.version ?: 0)) { "Screen changed before publication" }
                                savedToScreen = true
                                saveError = false
                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (_: Exception) { saveError = true }
                            finally { savingToScreen = false }
                        }
                    }) { Text(com.halo.app.language.uiText(when {
                        savedToScreen -> "Saved to Screen"
                        savingToScreen -> "Saving to Screen"
                        else -> "Save to Screen"
                    })) }
                    if (answer.sources.none { it.url.startsWith("https://") }) Text(com.halo.app.language.uiText("No source links to save."),
                        style = MaterialTheme.typography.bodySmall)
                    if (saveError) Text(com.halo.app.language.uiText("Screen is full or could not save this research."),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (workspaceFailed) Text(uiText("Could not send this research to Workspace."),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    answer.reportedCostUsd?.let { Text(stringResource(R.string.online_reported, it.toPlainString())) }
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(webAnswerNoteText(answer)))
                    }) { Text(stringResource(R.string.online_copy)) }
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy && query.isNotBlank(), onClick = {
            val version = ++generation
            val text = query.trim(); val lang = language.tag
            busy = true; error = null
            job = scope.launch {
                try {
                    val review = service.prepareReview(text, lang)
                    if (version == generation) { preparedQuery = text; preparedLanguage = lang; prepared = review }
                    else service.discard(review.challenge)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: OnlineOperationRejected) { if (version == generation) error = failure.problem }
                catch (_: Exception) { if (version == generation) error = OnlineProblem.UNAVAILABLE }
                finally { if (version == generation) busy = false }
            }
        }) { Text(stringResource(R.string.online_search)) } },
        dismissButton = { TextButton(onClick = { cancel(); onDismiss() }) { Text(stringResource(if (busy) R.string.online_cancel else R.string.online_close)) } })
    prepared?.let { review ->
        val challenge = review.challenge
        OnlineSpendApprovalDialog(challenge.id, review.providerName, review.model,
            preparedQuery + "\n\n" + stringResource(when (review.searchMode) {
                "native_openai" -> R.string.online_search_engine_openai
                "exa" -> R.string.online_search_engine_exa
                else -> R.string.online_search_engine_auto
            }) + "\n" + stringResource(R.string.online_search_price), initialReservation = "0.01",
            pricingUrl = review.pricingUrl,
            onDismiss = { service.discard(challenge); prepared = null }, onApprove = { amount ->
                prepared = null
                val text = preparedQuery; val lang = preparedLanguage
                val version = ++generation
                busy = true; error = null; result = null
                job = scope.launch {
                    try {
                        val answer = service.search(text, lang, challenge, amount, acknowledgeVariableCost = true)
                        if (version == generation) result = answer
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: OnlineOperationRejected) { if (version == generation) error = failure.problem }
                    catch (_: Exception) { if (version == generation) error = OnlineProblem.NETWORK }
                    finally { if (version == generation) busy = false }
                }
            })
    }
    if (costs) OnlineCostDialog { costs = false }
}

private fun webAnswerNoteText(answer: GroundedWebAnswer): String =
    answer.answer + "\n\n" + "Retrieved (UTC): ${java.time.Instant.ofEpochMilli(answer.retrievedAtMs)}\n" +
        answer.sources.joinToString("\n") { "${it.title}: ${it.url}" }
