package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.R
import com.halo.app.ai.OnlineFeature
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.wasm.*
import kotlinx.coroutines.*

@Composable
internal fun TokenEntry(close: () -> Unit, connect: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) { value = ""; close() }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AlertDialog(onDismissRequest = close, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.git_token)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.git_token_help))
                OutlinedTextField(value, { value = it.trim().take(512) }, Modifier.fillMaxWidth(),
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
            }
        },
        confirmButton = {
            Button(enabled = value.startsWith("github_pat_") && value.length >= 30, onClick = {
                val token = value
                value = ""
                connect(token)
            }) { Text(stringResource(R.string.project_login)) }
        }, dismissButton = { TextButton(close) { Text(stringResource(R.string.project_close)) } })
}

private class GitAction(val title: Int, val detail: String, val online: Boolean, val publish: Boolean,
                        val apply: (() -> Boolean) -> Unit)

@Composable
internal fun ProjectControl(owner: ScriptReviewOwner, desk: ScriptReviewOwner.Desk, folder: ProjectStore.Folder,
                            section: Int, block: (Boolean) -> Unit, refresh: (ProjectStore.Folder) -> Unit) {
    val api = remember { GitHubProjects() }
    val graph = ManualDependencyGraph
    val scope = rememberCoroutineScope()
    val store = owner.projects
    val dir = folder.directory
    var state by remember { mutableStateOf<LocalGit.State?>(null) }
    var pins by remember { mutableStateOf<ProjectStore.Pins?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    var slug by remember { mutableStateOf("") }
    var info by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf("") }
    var review by remember { mutableStateOf<GitAction?>(null) }
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val session = owner.account(desk.chat)

    fun perform(action: GitAction?) {
        if (busy) return
        busy = true
        block(true)
        info = 0
        scope.launch {
            val job = currentCoroutineContext().job
            val allowed = { job.isActive && desk.allowed() && (action?.online != true ||
                graph.powerModeEnabled() && OnlineFeature.CONNECTED_SERVICES in graph.privacyModes.activeProfile().onlineFeatures &&
                owner.account(desk.chat) === session) }
            try {
                if (!allowed()) { info = R.string.project_power; return@launch }
                val next = withContext(Dispatchers.IO) {
                    synchronized(store) {
                        check(allowed())
                        action?.apply?.invoke(allowed)
                        val result = LocalGit(dir, allowed).status()
                        result to store.list().single { it.directory == dir }
                    }
                }
                check(allowed())
                state = next.first
                selected = ""
                if (action != null) {
                    message = ""
                    branch = ""
                    info = if (action.publish) R.string.git_pushed else R.string.git_done
                    if (section == 2) pins = withContext(Dispatchers.IO) { store.previewPins(next.second) }
                    refresh(next.second)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: GitHubProjects.Problem) {
                info = when (e.status) {
                    409 -> R.string.git_conflict
                    401, 403, 404 -> R.string.project_access
                    else -> if (action?.publish == true) R.string.git_uncertain else R.string.project_network
                }
            } catch (_: Exception) {
                info = if (action?.publish == true) R.string.git_uncertain else R.string.git_stale
            } finally { busy = false; block(false) }
        }
    }

    LaunchedEffect(section, dir) {
        info = 0
        if (section == 1) perform(null)
        else pins = withContext(Dispatchers.IO) { runCatching { store.previewPins(folder) }.getOrNull() }
    }
    val current = state
    val pin = pins
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (info != 0) Text(stringResource(info), color = if (info == R.string.git_done || info == R.string.git_pushed)
            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        if (section == 2) {
            Text(stringResource(R.string.git_libraries), style = MaterialTheme.typography.titleLarge)
            PackagePanel(owner, desk, folder, busy, block) {
                scope.launch {
                    pins = withContext(Dispatchers.IO) { store.previewPins(folder) }
                    refresh(it)
                }
            }
            HorizontalDivider()
            Text(stringResource(R.string.pkg_sources), style = MaterialTheme.typography.titleMedium)
            if (pin == null || pin.after != pin.before)
                Text(stringResource(R.string.git_deps_help), style = MaterialTheme.typography.bodyMedium)
            if (pin != null) {
                for (line in pin.after.trim().lines()) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(line.substringAfter("  "), style = mono)
                            Text("SHA-256  " + line.take(12) + "…", style = mono, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (pin.after == pin.before) Text(stringResource(R.string.git_locked))
                else Button(enabled = !busy, onClick = {
                    review = GitAction(R.string.git_pin, pin.after, false, false) { allowed -> store.pin(pin, allowed) }
                }) { Text(stringResource(R.string.git_pin)) }
            }
        } else if (current != null) {
            val s = current
            val id = s.head?.take(10).orEmpty()
            val origin = s.origin.orEmpty()
            Text(s.branch, style = MaterialTheme.typography.titleLarge)
            if (s.origin != null) Text(origin, style = mono)
            if (s.head != null) Text("$id  " + s.subject, style = mono)
            if (s.clean) Text(stringResource(R.string.git_clean)) else {
                Text(stringResource(R.string.git_changed, s.changes.size), style = MaterialTheme.typography.titleMedium)
                ProjectTabs(s.changes, selected) { selected = it }
                LaunchedEffect(selected, s) {
                    preview = ""
                    if (selected.isNotEmpty()) preview = withContext(Dispatchers.IO) {
                        runCatching { LocalGit(dir, desk.allowed).diff(s, selected) }.getOrDefault("")
                    }
                }
                if (preview.isNotEmpty()) Text(preview, Modifier.fillMaxWidth().heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()), style = mono)
                OutlinedTextField(message, { message = it.take(160) }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text(stringResource(R.string.git_message)) }, singleLine = true)
                Button(enabled = !busy && message.isNotBlank(), onClick = {
                    val subject = message.trim()
                    review = GitAction(R.string.git_commit, s.branch + " · " + id + "\n" + subject + "\n\n" +
                        s.changes.joinToString("\n"), false, false) { allowed ->
                        LocalGit(dir, allowed).commit(s, subject, session?.login)
                    }
                }) { Text(stringResource(R.string.git_commit)) }
            }
            if (s.head != null) {
                HorizontalDivider()
                Text(stringResource(R.string.git_list), style = MaterialTheme.typography.titleMedium)
                if (s.branches.size > 1 && s.clean) ProjectTabs(s.branches.keys.sorted(), s.branch) { target ->
                    if (target != s.branch && !busy) review = GitAction(R.string.git_switch,
                        s.branch + " → " + target + "\n" + s.branches.getValue(target), false, false) { allowed ->
                        LocalGit(dir, allowed).switch(s, target)
                    }
                }
                OutlinedTextField(branch, { branch = it.trim().take(120) }, Modifier.fillMaxWidth(), enabled = !busy,
                    singleLine = true, label = { Text(stringResource(R.string.git_create)) })
                OutlinedButton(enabled = !busy && validBranch(branch) && branch !in s.branches, onClick = {
                    val target = branch
                    review = GitAction(R.string.git_create, "$id → $target", false, false) { allowed ->
                        LocalGit(dir, allowed).createBranch(s, target)
                    }
                }) { Text(stringResource(R.string.git_create)) }
                HorizontalDivider()
                Text("GitHub" + (session?.let { " · @" + it.login } ?: ""), style = MaterialTheme.typography.titleMedium)
                if (s.origin == null) {
                    OutlinedTextField(slug, { slug = it.trim().take(150) }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("owner/repository") }, singleLine = true)
                    OutlinedButton(enabled = !busy && validRepository(slug), onClick = {
                        val target = slug
                        review = GitAction(R.string.git_link, target, false, false) { allowed ->
                            LocalGit(dir, allowed).bind(s, target)
                        }
                    }) { Text(stringResource(R.string.git_link)) }
                } else {
                    val destination = "$origin · " + s.branch + "\n" + (s.tracking?.take(10) ?: "∅") + " → " + id
                    if (!s.clean) Text(stringResource(R.string.git_save_first))
                    if (s.head == s.tracking) {
                        OutlinedButton(enabled = !busy && s.clean, onClick = {
                            review = GitAction(R.string.git_pull, "$origin · " + s.branch + "\n$id", true, false) { allowed ->
                                api.pull(LocalGit(dir, allowed), s, session, allowed)
                            }
                        }) { Text(stringResource(R.string.git_pull)) }
                    } else if (session == null) Text(stringResource(R.string.git_connect))
                    else {
                        val warning = stringResource(R.string.git_publish)
                        Button(enabled = !busy && s.clean, onClick = {
                            review = GitAction(R.string.git_push,
                                "@" + session.login + " → " + destination + "\n" + s.subject + "\n\n" + warning,
                                true, true) { allowed -> api.push(LocalGit(dir, allowed), s, session, allowed) }
                        }) { Text(stringResource(R.string.git_push)) }
                    }
                }
            }
        }
        if (section == 1) TextButton(enabled = !busy, onClick = { perform(null) }) { Text(stringResource(R.string.git_refresh)) }
    }
    review?.let { pending ->
        AlertDialog(onDismissRequest = { review = null }, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(pending.title)) },
            text = { Text(pending.detail, Modifier.heightIn(max = 310.dp).verticalScroll(rememberScrollState()), style = mono) },
            confirmButton = { Button(onClick = { review = null; perform(pending) }) { Text(stringResource(pending.title)) } },
            dismissButton = { TextButton({ review = null }) { Text(stringResource(R.string.project_close)) } })
    }
}
