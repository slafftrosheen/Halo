package com.halo.app.ui.screens.home

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.ai.OnlineFeature
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.wasm.*
import kotlinx.coroutines.*

@Composable
internal fun ChatProjects(chat: String, language: CommandLanguage,
    resolve: suspend (String) -> HomeToolAction?) {
    val graph = ManualDependencyGraph
    val owner = graph.scriptReviews
    val scope = rememberCoroutineScope()
    val desk by owner.workspace.collectAsStateWithLifecycle()
    var folders by remember(chat) { mutableStateOf(emptyList<ProjectStore.Folder>()) }
    var error by remember(chat) { mutableIntStateOf(0) }
    var more by remember(chat) { mutableStateOf(false) }
    var busy by remember(chat) { mutableStateOf(false) }
    LaunchedEffect(chat, desk) {
        if (desk == null) {
            val lease = graph.captureSavedChatMutationAuthority()
            if (lease != null && lease()) {
                val list = withContext(Dispatchers.IO) { owner.projects.list() }
                folders = if (lease()) list else emptyList()
            }
        }
    }
    fun open(folder: ProjectStore.Folder?, library: Boolean = false) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                check(resolve("work.coding") == HomeToolAction.CODING)
                owner.present(chat, folder, when {
                    folder != null -> null
                    library -> CodeProject.libraryExample(language)
                    else -> CodeProject.example(language)
                })
                error = 0
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = R.string.home_tools_changed }
            finally { busy = false }
        }
    }
    Button(onClick = { open(null) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.project_create, language.title))
    }
    FilledTonalButton(onClick = { open(null, true) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.git_starter))
    }
    if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
    if (folders.isNotEmpty()) {
        Text(stringResource(R.string.project_recent), style = MaterialTheme.typography.titleMedium)
        folders.take(if (more) folders.size else 3).forEach { folder ->
            OutlinedButton(onClick = { open(folder) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(folder.title, Modifier.weight(1f))
                Text(folder.head?.take(8) ?: stringResource(R.string.project_local_tag))
            }
        }
        if (folders.size > 3 && !more) TextButton({ more = true }) { Text(stringResource(R.string.project_all)) }
    }
}

@Composable
internal fun GitHubPanel(chat: String, resolve: suspend (String) -> HomeToolAction?) {
    val graph = ManualDependencyGraph
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val api = remember { GitHubProjects() }
    var slug by remember(chat) { mutableStateOf("") }
    var client by remember(chat) { mutableStateOf(context.getSharedPreferences("project_setup", 0).getString("github_client", "").orEmpty()) }
    var account by remember(chat) { mutableStateOf(graph.scriptReviews.account(chat)) }
    var branch by remember(slug) { mutableStateOf("") }
    var branches by remember(slug) { mutableStateOf(emptyList<String>()) }
    var repos by remember(account) { mutableStateOf(emptyList<GitHubProjects.Repository>()) }
    var page by remember(account) { mutableIntStateOf(1) }
    var tokenEntry by remember(chat) { mutableStateOf(false) }
    var challenge by remember(chat) { mutableStateOf<GitHubProjects.Challenge?>(null) }
    var setup by remember(chat) { mutableStateOf(false) }
    var busy by remember(chat) { mutableStateOf(false) }
    var status by remember(chat) { mutableIntStateOf(0) }

    fun request(action: suspend (() -> Boolean) -> Unit) {
        if (busy) return
        busy = true
        status = 0
        scope.launch {
            try {
                check(resolve("work.coding") == HomeToolAction.CODING)
                val lease = requireNotNull(graph.captureSavedChatMutationAuthority())
                val revision = graph.privacyModes.revision
                val job = currentCoroutineContext().job
                val allowed = { job.isActive && lease() && graph.privacyModes.revision == revision &&
                    graph.powerModeEnabled() && OnlineFeature.CONNECTED_SERVICES in graph.privacyModes.activeProfile().onlineFeatures }
                if (!allowed()) status = R.string.project_power else action(allowed)
            } catch (e: CancellationException) { throw e }
            catch (e: GitHubProjects.Problem) {
                status = when (e.status) {
                    410 -> { challenge = null; R.string.project_denied }
                    401, 403, 404 -> R.string.project_access
                    else -> R.string.project_network
                }
            } catch (_: Exception) { status = R.string.project_network }
            finally { busy = false }
        }
    }
    val session = account
    if (tokenEntry) TokenEntry(close = { tokenEntry = false }) { token ->
        tokenEntry = false
        request { allowed ->
            val verified = withContext(Dispatchers.IO) { api.verify(token, 3600, allowed) }
            check(allowed())
            graph.scriptReviews.signIn(chat, verified)
            account = verified
            challenge = null
        }
    }
    val pending = challenge
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("GitHub", style = MaterialTheme.typography.titleMedium)
        if (session != null) {
            Text("@" + session.login)
            TextButton(enabled = !busy && page > 0, onClick = {
                request { allowed ->
                    val results = withContext(Dispatchers.IO) { api.repos(session, page, allowed) }
                    check(allowed())
                    repos = repos + results
                    if (results.size == 30) page++ else page = 0
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.git_repositories))
            }
            if (repos.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    repos.forEach { repo ->
                        TextButton(enabled = !busy, onClick = { slug = repo.slug; status = 0 }) {
                            Text(repo.slug + if (repo.privateRepo) " · " + stringResource(R.string.git_private) else "")
                        }
                    }
                }
            }
            TextButton(enabled = !busy, onClick = { graph.scriptReviews.disconnect(chat); account = null; status = 0; setup = false; slug = ""; branches = emptyList() }) {
                Text(stringResource(R.string.project_logout))
            }
        } else if (pending != null) {
            Text(stringResource(R.string.project_code))
            Text(pending.code, style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(enabled = !busy, onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/login/device"))) }
                    .onFailure { status = R.string.project_network }
            }) { Text("github.com/login/device") }
            Button(enabled = !busy, onClick = {
                request { allowed ->
                    val result = withContext(Dispatchers.IO) { api.finish(pending, allowed) }
                    check(allowed())
                    if (result == null) status = R.string.project_wait else {
                        graph.scriptReviews.signIn(chat, result)
                        account = result
                        challenge = null
                        context.getSharedPreferences("project_setup", 0).edit().putString("github_client", pending.client).apply()
                    }
                }
            }) { Text(stringResource(R.string.project_finish)) }
            TextButton(enabled = !busy, onClick = { challenge = null; status = 0 }) { Text(stringResource(R.string.project_close)) }
        } else {
            TextButton(enabled = !busy, onClick = { setup = !setup }) { Text(stringResource(R.string.project_login)) }
            if (setup) {
                OutlinedButton(enabled = !busy, onClick = { tokenEntry = true }) { Text(stringResource(R.string.git_token)) }
                Text(stringResource(R.string.project_auth), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(client, { client = it.trim().take(40) }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text("GitHub App client ID") }, singleLine = true)
                FilledTonalButton(enabled = !busy && client.matches(Regex("[a-zA-Z0-9_]{10,40}")), onClick = {
                    request { allowed ->
                        val result = withContext(Dispatchers.IO) { api.begin(client, allowed) }
                        check(allowed())
                        challenge = result
                    }
                }) { Text(stringResource(R.string.project_get_code)) }
            }
        }
        if (pending == null) {
            OutlinedTextField(slug, { slug = it.trim().take(150) }, Modifier.fillMaxWidth(), enabled = !busy,
                singleLine = true, label = { Text("owner/repository") })
            Text(stringResource(R.string.project_clone_help), style = MaterialTheme.typography.bodySmall)
            val repo = slug.removePrefix("https://github.com/").trimEnd('/').removeSuffix(".git")
            if (validRepository(repo)) {
                OutlinedTextField(branch, { branch = it.trim().take(120) }, Modifier.fillMaxWidth(), enabled = !busy,
                    singleLine = true, label = { Text(stringResource(R.string.git_branch)) })
                TextButton(enabled = !busy, onClick = {
                    request { allowed ->
                        val result = withContext(Dispatchers.IO) { api.branches(repo, session, allowed) }
                        check(allowed())
                        branches = result
                    }
                }) { Text(stringResource(R.string.git_list)) }
                if (branches.isNotEmpty()) ProjectTabs(branches, branch) { if (!busy) branch = it }
            }
            FilledTonalButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && validRepository(repo) && (branch.isEmpty() || validBranch(branch)), onClick = {
                request { allowed ->
                    val dir = withContext(Dispatchers.IO) { api.clone(graph.scriptReviews.projects, repo, session, branch.ifBlank { null }, allowed) }
                    check(allowed())
                    graph.scriptReviews.present(chat, dir)
                }
            }) { Text(stringResource(R.string.project_clone)) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status != 0) Text(stringResource(status), color = MaterialTheme.colorScheme.error)
    }
}
