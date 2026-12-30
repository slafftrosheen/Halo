package com.halo.app.wasm

import android.content.Context
import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer
import com.halo.runtime.cognition.conversation.ConversationTurn
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import java.util.UUID

/** Release-source decision only. No preference, intent, model argument or remote override. */
internal object CommandQualification { const val enabled = false }

internal class TurnScript(val chat: String, val turn: String, val version: String, val language: CommandLanguage,
    val source: String, val starter: Boolean = false, val project: CodeProject? = null,
    val sourceDocument: ProjectStore.Document? = null) {
    fun draft(input: String) = CommandDraft(chat, version, language, source, input, project)
    companion object {
        private val delimiter = Regex("(?m)^([^\\r\\n]*(?:```|~~~)[^\\r\\n]*)\\r?$")
        fun from(turn: ConversationTurn): TurnScript? {
            val answer = turn.assistantText
            val commit = turn.metadata["commitId"]?.takeIf { it.isNotBlank() } ?: return null
            val provider = turn.metadata["providerId"]?.takeUnless { it.isBlank() || it == "native" } ?: return null
            if (answer.length > 65536) return null
            val marks = delimiter.findAll(answer).take(3).toList()
            if (marks.size != 2 || marks[1].groupValues[1] != "```") return null
            val opening = marks[0].groupValues[1]
            if (!opening.startsWith("```")) return null
            val language = CommandLanguage.fromFence(opening.drop(3)) ?: return null
            val headerEnd = marks[0].range.first + marks[0].groupValues[1].length
            val start = when {
                answer.startsWith("\r\n", headerEnd) -> headerEnd + 2
                answer.startsWith("\n", headerEnd) -> headerEnd + 1
                else -> return null
            }
            if (start >= marks[1].range.first) return null
            val source = answer.substring(start, marks[1].range.first)
            val version = ToolArgumentCanonicalizer.sha256Hex(listOf(turn.conversationId, turn.id, commit, provider, answer).joinToString { "${it.length}:$it" })
            return TurnScript(turn.conversationId, turn.id, version, language, source).takeIf { it.draft("").valid() }
        }
    }
}

/** One transient review. Never attach this state (including output or input) to the transcript. */
internal class ScriptReviewOwner(context: Context, private val resolve: suspend (String, String) -> ConversationTurn,
    private val current: (TurnScript) -> Boolean, private val captureAuthority: () -> (() -> Boolean)?,
    private val exportSource: (suspend (Review, () -> Unit) -> com.halo.app.data.workspace.WorkspaceFile)? = null) {
    private val clipboard = com.halo.app.di.tools.host.ClipboardTools(context)
    internal class Review(val script: TurnScript, val id: String, val allowed: () -> Boolean,
        val outcome: CommandOutcome? = null, val started: Boolean = false, val text: String = script.source,
        val editVersion: String = UUID.randomUUID().toString(), val output: String = "")
    private val mutable = MutableStateFlow<Review?>(null)
    val state = mutable.asStateFlow()
    private var running: Job? = null
    private var admitted: CommandDraft? = null
    private val host = OfflineCommandHost(context) { draft -> synchronized(this) {
        draft === admitted && mutable.value?.let { it.allowed() && current(it.script) } == true
    } }
    fun available(language: CommandLanguage, project: Boolean = false) = host.available(language, project)
    val projects = ProjectStore(java.io.File(context.noBackupFilesDir, "coding"))
    class Desk(val chat: String, val allowed: () -> Boolean, val folder: ProjectStore.Folder?, val example: CodeProject?,
        val focus: String, val packages: ProjectPackages.Plan?) {
        data class DraftCounts(val open: Int, val changed: Int, val outsideLimit: Int)
        // No names, draft bytes or selection offsets may leave the editor via the status tool.
        @Volatile var counts: DraftCounts? = null
    }
    private var signedIn: Pair<String, GitHubProjects.Account>? = null
    @Synchronized fun account(chat: String): GitHubProjects.Account? =
        signedIn?.takeIf { it.first == chat && it.second.valid() }?.second
    @Synchronized fun signIn(chat: String, account: GitHubProjects.Account) {
        check(captureAuthority()?.invoke() == true && account.valid())
        signedIn = chat to account
    }
    @Synchronized fun disconnect(chat: String) {
        if (signedIn?.first == chat) signedIn = null
    }
    private val desk = MutableStateFlow<Desk?>(null)
    val workspace = desk.asStateFlow()

    @Synchronized fun present(chat: String, folder: ProjectStore.Folder? = null, example: CodeProject? = null, focus: String = "files",
                              packages: ProjectPackages.Plan? = null) {
        require(chat.isNotBlank() && chat.length <= 256 && (folder == null) != (example == null))
        check(desk.value == null && mutable.value == null && running == null)
        val lease = requireNotNull(captureAuthority())
        val marker = TurnScript(chat, "desk", "desk", CommandLanguage.PYTHON, "", starter = true)
        val allowed = { lease() && current(marker) }
        check(allowed())
        desk.value = Desk(chat, allowed, folder, example, focus, packages)
    }
    suspend fun inspect(chat: String, view: String, requests: List<PackageSpec>? = null): PinReview? {
        require(view in setOf("libraries", "changes", "source pins", "downloads"))
        var verification: PinReview? = null
        var packages: ProjectPackages.Plan? = null
        val lease = requireNotNull(captureAuthority())
        check(lease())
        val folder = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val selected = projects.list().first()
            val snapshot = LocalGit(selected.directory, lease).status()
            if (view == "downloads") packages = ProjectPackages(projects, selected).plan(requests, lease)
                .also { check(it.snapshot == snapshot) }
            if (view == "source pins") {
                verification = projects.verifyPins(selected)
                LocalGit(selected.directory, lease).checkCurrent(snapshot)
            }
            if (view == "libraries" && projects.files(selected).any { it.startsWith("vendor/") })
                projects.previewPins(selected)
            check(lease() && projects.list().first().directory == selected.directory && snapshot.head == selected.head)
            selected
        }
        check(lease())
        present(chat, folder, focus = if (view == "changes") view else "libraries", packages = packages)
        return verification
    }

    suspend fun packagesFromAnswer(turn: ConversationTurn, selected: Set<PackageSpec>) {
        val lease = requireNotNull(captureAuthority())
        check(lease())
        val latest = resolve(turn.conversationId, turn.id)
        check(latest.assistantText == turn.assistantText && latest.metadata["commitId"] == turn.metadata["commitId"] &&
            latest.metadata["providerId"] == turn.metadata["providerId"] && lease())
        val offered = requireNotNull(packageAnswer(latest))
        require(selected.isNotEmpty() && offered.containsAll(selected))
        inspect(turn.conversationId, "downloads", offered.filter { it in selected })
    }
    @Synchronized fun close(d: Desk) {
        if (desk.value !== d) return
        mutable.value?.takeIf { it.script.project != null }?.let { dismiss(it.id) }
        desk.value = null
    }
    @Synchronized fun reviewProject(d: Desk, snapshot: CodeProject, document: ProjectStore.Document? = null) {
        check(desk.value === d && d.allowed() && mutable.value == null)
        val version = UUID.randomUUID().toString()
        open(TurnScript(d.chat, "project-$version", version, snapshot.language,
            snapshot.files.getValue(snapshot.entry), starter = true, project = snapshot, sourceDocument = document), version) {
            desk.value === d && d.allowed()
        }
    }
    suspend fun source(chat: String, turn: String): TurnScript {
        val lease = requireNotNull(captureAuthority()); check(lease())
        return requireNotNull(TurnScript.from(resolve(chat, turn))).also { check(lease() && current(it)) }
    }
    suspend fun fromAnswer(turn: ConversationTurn) {
        val lease = requireNotNull(captureAuthority())
        check(lease())
        val latest = resolve(turn.conversationId, turn.id)
        check(latest.assistantText == turn.assistantText && latest.metadata["commitId"] == turn.metadata["commitId"] &&
            latest.metadata["providerId"] == turn.metadata["providerId"] && lease())
        present(turn.conversationId, example = requireNotNull(projectAnswer(latest)))
    }
    /** Scratch IDs cannot be addressed as saved conversation turns. */
    @Synchronized fun start(chat: String, language: CommandLanguage): Review {
        require(chat.isNotBlank() && chat.length <= 256)
        check(mutable.value == null && running == null && desk.value == null)
        val source = language.starterText()
        val id = "scratch-" + UUID.randomUUID()
        val version = ToolArgumentCanonicalizer.sha256Hex("$id|$chat|$language|$source")
        val script = TurnScript(chat, id, version, language, source, starter = true)
        require(script.draft("").valid())
        return open(script, version)
    }
    @Synchronized fun open(script: TurnScript, expected: String, routeAllowed: () -> Boolean = { true }): Review {
        require(script.version == expected && current(script) && (desk.value == null || script.project != null))
        check(mutable.value?.script?.starter != true)
        val lease = requireNotNull(captureAuthority()); check(lease())
        check(running == null)
        val openedAt = android.os.SystemClock.elapsedRealtime()
        val lifetime = if (script.starter) 900_000L else if (script.language.bundled) 60_000L else 180_000L
        val allowed = { lease() && routeAllowed() && android.os.SystemClock.elapsedRealtime() - openedAt in 0L until lifetime }
        check(allowed())
        return Review(script, UUID.randomUUID().toString(), allowed).also { mutable.value = it }
    }
    @Synchronized fun status(script: TurnScript): Review? = mutable.value?.takeIf { it.script.version == script.version && it.allowed() && current(script) }
    @Synchronized fun dismiss(id: String): Boolean {
        if (mutable.value?.id != id) return false
        mutable.value = null; admitted = null; host.revoke(); running?.cancel(); running = null
        return true
    }
    private fun verify(review: Review) {
        check(mutable.value === review && !review.started && review.allowed() && current(review.script))
    }
    @Synchronized fun edit(review: Review, text: String): Review {
        verify(review)
        require(review.script.project == null)
        require(CommandDraft(review.script.chat, review.script.version, review.script.language, text, "").valid())
        if (review.text == text) return review
        return Review(review.script, review.id, review.allowed, text = text).also { mutable.value = it }
    }
    // A completed run never grants another execution. Keep the text, rotate the
    // working version and require a new explicit gesture for the next run.
    @Synchronized fun revise(review: Review) {
        check(mutable.value === review && review.outcome != null && running == null)
        check(review.allowed() && current(review.script))
        mutable.value = Review(review.script, review.id, review.allowed, text = review.text)
    }
    @Synchronized fun copy(review: Review) {
        verify(review)
        clipboard.copySensitiveSource(review.text)
    }
    suspend fun export(review: Review, route: () -> Boolean = { true }): com.halo.app.data.workspace.WorkspaceFile {
        val guard = { synchronized(this) { verify(review); check(route()) } }
        guard()
        return requireNotNull(exportSource)(review, guard)
    }
    /** Only local UI calls this with its displayed review and literal input. */
    suspend fun confirm(review: Review, input: String) {
        val source = if (review.script.starter) review.script else source(review.script.chat, review.script.turn)
        val job = currentCoroutineContext().job
        val document = source.sourceDocument
        if (document != null) {
            val same = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                review.allowed() && projects.matchesBuild(document, requireNotNull(source.project))
            }
            if (!same) throw ProjectSourceChanged()
        }
        val draft = CommandDraft(source.chat, review.editVersion, source.language, review.text, input, source.project)
        val ticket = synchronized(this) {
            require(mutable.value === review && !review.started && running == null && source.version == review.script.version && review.allowed() && current(source))
            val id = requireNotNull(host.confirmed(draft))
            mutable.value = Review(source, review.id, review.allowed, started = true, text = review.text, editVersion = review.editVersion)
            admitted = draft; running = job; id
        }
        try {
            val result = host.execute(ticket, draft)
            synchronized(this) { if (mutable.value?.id == review.id) mutable.value = if (review.allowed() && current(source))
                Review(source, review.id, review.allowed, result.outcome, true, review.text, review.editVersion, result.output) else null }
        } finally { synchronized(this) { if (running === job) { running = null; admitted = null; host.revoke() } } }
    }
}
