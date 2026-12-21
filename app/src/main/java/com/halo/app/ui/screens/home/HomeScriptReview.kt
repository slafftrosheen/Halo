package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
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
import com.halo.app.wasm.CommandQualification
import com.halo.app.wasm.TurnScript
import com.halo.runtime.cognition.conversation.ConversationTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ScriptReviewAction(turn: ConversationTurn, enabled: Boolean) {
    val script = remember(turn) { TurnScript.from(turn) } ?: return
    val owner = ManualDependencyGraph.scriptReviews
    val scope = rememberCoroutineScope()
    var unavailable by remember(script.version) { mutableStateOf(false) }
    TextButton(enabled = enabled, onClick = { scope.launch {
        try { owner.open(owner.source(script.chat, script.turn), script.version); unavailable = false }
        catch (c: CancellationException) { throw c } catch (_: Exception) { unavailable = true }
    } }) { Text(uiText("Review script")) }
    if (unavailable) Text(uiText("This turn is no longer available for review."))
}

@Composable
internal fun HomeScriptReview(chat: String?) {
    val owner = ManualDependencyGraph.scriptReviews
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
    AlertDialog(onDismissRequest = { owner.dismiss(review.id) }, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(uiText("Review offline script")) }, text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text("${script.language.name} · ${script.turn}\n${script.version}")
                OutlinedTextField(workingText, { if (it.length <= 32768) workingText = it },
                    enabled = !review.started && !busy, label = { Text(uiText("Script source (review copy)")) })
                val clean = workingText == review.text && !busy && !review.started
                TextButton(enabled = !clean && workingText.isNotEmpty() && !busy && !review.started, onClick = {
                    perform { owner.edit(review, workingText); "Updated this review only." }
                }) { Text(uiText("Apply source edit")) }
                TextButton(enabled = clean, onClick = { perform { owner.copy(review); "Copied source to clipboard." } }) { Text(uiText("Copy source")) }
                TextButton(enabled = clean, onClick = { perform { "Saved source in Workspace: ${owner.export(review).objectId.value}" } }) { Text(uiText("Export source to Workspace")) }
                receipt?.let { Text(uiText(it)) }
                OutlinedTextField(input, { if (script.draft(it).valid()) input = it }, enabled = !review.started,
                    label = { Text(uiText("Local input (empty means end of input)")) })
                if (!CommandQualification.enabled) Text(uiText("Execution is disabled pending security qualification."))
                review.outcome?.let { Text(it.recovery) }
                // No stdout/stderr in accessibility, screen context, saved state or conversation.
            }
        }, confirmButton = { TextButton(enabled = CommandQualification.enabled && !review.started && !busy && workingText == review.text, onClick = {
            val displayedInput = input
            scope.launch { try { owner.confirm(review, displayedInput) } catch (c: CancellationException) { throw c }
                catch (_: Exception) { owner.dismiss(review.id) } }
        }) { Text(uiText("Run this revision with this input")) } },
        dismissButton = { TextButton(onClick = { owner.dismiss(review.id) }) { Text(uiText("Close review")) } })
}
