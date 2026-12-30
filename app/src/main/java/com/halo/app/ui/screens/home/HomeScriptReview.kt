package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import com.halo.app.R
import com.halo.app.ui.cards.SeriesPlot
import com.halo.app.ui.cards.consoleChart
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.wasm.TurnScript
import com.halo.runtime.cognition.conversation.ConversationTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ScriptReviewAction(turn: ConversationTurn, enabled: Boolean) {
    ChatPatch(turn)
    PackageAnswerCard(turn, enabled)
    val project = remember(turn) { com.halo.app.wasm.projectAnswer(turn) }
    if (project != null) {
        ProjectAnswerCard(turn, project, enabled)
        return
    }
    val script = remember(turn) { TurnScript.from(turn) } ?: return
    val owner = ManualDependencyGraph.scriptReviews
    val scope = rememberCoroutineScope()
    var unavailable by remember(script.version) { mutableStateOf(false) }
    TextButton(enabled = enabled, onClick = { scope.launch {
        try { owner.open(owner.source(script.chat, script.turn), script.version); unavailable = false }
        catch (c: CancellationException) { throw c } catch (_: Exception) { unavailable = true }
    } }) {
        Icon(painterResource(R.drawable.halo_chat_terminal), null)
        Spacer(Modifier.width(8.dp))
        Text(uiText("Review script"))
    }
    if (unavailable) Text(uiText("This turn is no longer available for review."))
}

@Composable
internal fun HomeScriptReview(chat: String?) {
    val owner = ManualDependencyGraph.scriptReviews
    val desk by owner.workspace.collectAsStateWithLifecycle()
    desk?.let { ProjectEditor(owner, it, chat) }
    val state by owner.state.collectAsStateWithLifecycle()
    val review = state ?: return
    val script = review.script
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(review.id, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) owner.dismiss(review.id) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); owner.dismiss(review.id) }
    }
    LaunchedEffect(review.id, chat) {
        while (chat == script.chat && owner.status(script)?.id == review.id) delay(250)
        owner.dismiss(review.id)
    }
    if (chat != script.chat || owner.status(script)?.id != review.id) return
    var input by remember(review.id) { mutableStateOf("") }
    var workingText by remember(review.id, review.editVersion) { mutableStateOf(review.text) }
    var receipt by remember(review.editVersion) { mutableStateOf<String?>(null) }
    var busy by remember(review.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun perform(action: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch { try { receipt = action() } catch (c: CancellationException) { throw c }
            catch (_: Exception) { receipt = "Could not confirm the operation. Check the review or Workspace before retrying." }
            finally { busy = false } }
    }
    val project = script.project
    val supported = remember(review.id) { owner.available(script.language, project != null) }
    val running = review.started && review.outcome == null
    var changed by remember(review.id) { mutableStateOf(false) }
    val clean = !changed && workingText == review.text && !busy && !review.started
    val valid = remember(workingText, input) {
        com.halo.app.wasm.CommandDraft(script.chat, review.editVersion, script.language, workingText, input, project).valid()
    }
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val scroll = rememberScrollState()
    LaunchedEffect(review.outcome) { if (review.outcome != null) scroll.scrollTo(0) }
    AlertDialog(onDismissRequest = { owner.dismiss(review.id) },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(R.drawable.halo_chat_terminal), null, tint = MaterialTheme.colorScheme.primary)
                Text(script.language.title)
            }
        }, text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                review.outcome?.let { outcome ->
                    Text(uiText(outcome.recovery), style = MaterialTheme.typography.titleSmall)
                    if (review.output.isNotEmpty()) {
                        Text(stringResource(R.string.console_output), style = MaterialTheme.typography.labelLarge)
                        // No Markdown, links, automatic actions, screen context or transcript copies.
                        Column(Modifier.clearAndSetSemantics { }) {
                            val chart = remember(review) {
                                if (outcome == com.halo.app.wasm.CommandOutcome.FINISHED) consoleChart(review.output) else null
                            }
                            if (chart != null) SeriesPlot(chart)
                            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                                Text(review.output, Modifier.padding(12.dp), style = mono)
                            }
                        }
                    }
                    HorizontalDivider()
                }
                Text(stringResource(when {
                    script.starter && supported -> R.string.coding_expiry
                    !script.language.bundled && supported -> R.string.console_android_compiler
                    !script.language.bundled -> R.string.console_compiler
                    supported -> R.string.console_notice
                    else -> R.string.console_unavailable
                }),
                    style = MaterialTheme.typography.bodySmall)
                if (project != null) {
                    Text(stringResource(R.string.editor_project_build_items, project.files.size,
                        project.files.values.sumOf { it.toByteArray().size }), style = MaterialTheme.typography.labelLarge)
                    var tab by remember(review.id) { mutableStateOf(project.entry) }
                    ProjectTabs(project.files.keys.toList(), tab) { tab = it }
                    Text(project.files.getValue(tab), style = mono)
                } else OutlinedTextField(workingText, { workingText = it.take(32769) },
                    Modifier.fillMaxWidth(), minLines = 3, maxLines = 9, textStyle = mono,
                    enabled = !review.started && !busy, isError = !valid,
                    label = { Text(uiText("Script source (review copy)")) })
                if (!valid) Text(stringResource(R.string.console_invalid), color = MaterialTheme.colorScheme.error)
                if (!review.started) {
                    if (workingText != review.text) {
                        FilledTonalButton(enabled = valid && !busy, onClick = {
                            perform { owner.edit(review, workingText); "Updated this review only." }
                        }) { Text(uiText("Apply source edit")) }
                    }
                    if (supported) OutlinedTextField(input, { input = it.take(16385) }, Modifier.fillMaxWidth(),
                        minLines = 1, maxLines = 4, textStyle = mono, enabled = !busy,
                        label = { Text(stringResource(R.string.console_input)) })
                    if (project == null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(enabled = clean, onClick = { perform { owner.copy(review); "Copied source to clipboard." } }) {
                            Text(uiText("Copy source"))
                        }
                        TextButton(enabled = clean, onClick = { perform { "Saved source in Workspace: ${owner.export(review).objectId.value}" } }) {
                            Text(stringResource(R.string.console_export))
                        }
                    }
                }
                if (changed) Text(stringResource(R.string.editor_project_stale), color = MaterialTheme.colorScheme.error)
                receipt?.let { Text(uiText(it)) }
                Text((project?.entry ?: if (script.starter) "main." + script.language.extension else script.turn) + " · " + script.version.take(12), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }, confirmButton = {
            if (review.outcome != null) {
                FilledTonalButton(onClick = { runCatching { owner.revise(review) }.onFailure { owner.dismiss(review.id) } }) {
                    Text(stringResource(R.string.console_revise))
                }
            } else if (supported && !running) {
                Button(enabled = clean && valid, onClick = {
                    val displayedInput = input
                    busy = true
                    scope.launch {
                        try { owner.confirm(review, displayedInput) }
                        catch (c: CancellationException) { throw c }
                        catch (_: com.halo.app.wasm.ProjectSourceChanged) { changed = true; scroll.scrollTo(0) }
                        catch (_: Exception) { owner.dismiss(review.id) }
                        finally { busy = false }
                    }
                }) { Text(stringResource(R.string.console_run)) }
            }
        }, dismissButton = { TextButton(onClick = { owner.dismiss(review.id) }) {
            Text(if (running) stringResource(R.string.console_stop) else uiText("Close"))
        } })
}
