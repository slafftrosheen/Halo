package com.halo.app.wasm

/** Only receives ProjectStore.files paths. A filter expands matching ancestors without changing stored disclosure. */
internal data class ProjectPath(val path: String, val level: Int, val directory: Boolean, val count: Int = 0) {
    val name get() = path.substringAfterLast('/')
}

internal fun projectParents(path: String): List<String> {
    val names = mutableListOf<String>()
    var at = path.indexOf('/')
    while (at > 0) {
        names.add(path.substring(0, at))
        at = path.indexOf('/', at + 1)
    }
    return names
}

internal fun projectPaths(files: List<String>, expanded: Set<String>, query: String): List<ProjectPath> {
    val filter = query.trim()
    val directories = linkedMapOf<String, Int>()
    val children = mutableMapOf<String, MutableList<String>>()
    fun add(path: String) {
        children.getOrPut(path.substringBeforeLast('/', "")) { mutableListOf() }.add(path)
    }
    for (path in files) {
        if (!path.contains(filter, ignoreCase = true)) continue
        for (dir in projectParents(path)) {
            if (dir !in directories) add(dir)
            directories[dir] = (directories[dir] ?: 0) + 1
        }
        add(path)
    }
    val result = mutableListOf<ProjectPath>()
    fun visit(parent: String, depth: Int) {
        val entries = children[parent] ?: return
        entries.sortWith(compareBy<String> { it !in directories }.thenBy { it.lowercase() }.thenBy { it })
        for (path in entries) {
            val count = directories[path]
            result.add(ProjectPath(path, depth, count != null, count ?: 0))
            if (count != null && (filter.isNotEmpty() || path in expanded)) visit(path, depth + 1)
        }
    }
    visit("", 0)
    return result
}

internal fun projectManifest(path: String) = path == "halo.deps" || path == "halo.packages" ||
    Registry.entries.any { it.manifest == path }

internal fun projectNewPath(path: String, files: List<String>) = path.length in 1..512 &&
    path.split('/').all(::safeGitName) && com.halo.app.data.workspace.PreviewFormats.text(path) &&
    files.none { it == path || it.startsWith("$path/") || path.startsWith("$it/") }

internal data class ProjectCommitLine(val id: String, val subject: String, val parents: Int)

/** Local first-parent log only. A shallow clone can end before the requested page. */
internal fun LocalGit.history(snapshot: LocalGit.State, count: Int = 24): List<ProjectCommitLine> {
    require(count in 1..64)
    checkCurrent(snapshot)
    val seen = hashSetOf<String>()
    val lines = mutableListOf<ProjectCommitLine>()
    var at = snapshot.head
    while (at != null && lines.size < count) {
        val id = at
        check(seen.add(id))
        val item = try { read(id) } catch (missing: java.io.FileNotFoundException) {
            if (lines.isEmpty()) throw missing else break
        }
        require(item.type == "commit")
        val raw = item.body.decodeToString()
        val parents = raw.substringBefore("\n\n").lineSequence().filter { it.startsWith("parent ") }
            .map { it.removePrefix("parent ").also { hash -> hash.gitBytes() } }.toList()
        val subject = raw.substringAfter("\n\n", "").lineSequence().first().take(200).filterNot {
            it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
        }
        lines.add(ProjectCommitLine(id, subject, parents.size))
        at = parents.firstOrNull()
    }
    return lines
}

internal data class ProjectManifestReview(val path: String, val text: String, val specs: List<PackageSpec>?,
    val invalid: Boolean)
internal data class ProjectReviewData(
    val git: LocalGit.State?, val commits: List<ProjectCommitLine>?,
    val manifests: List<ProjectManifestReview>, val pins: PinReview?,
)

internal fun ProjectStore.reviewData(folder: ProjectStore.Folder, allowed: () -> Boolean): ProjectReviewData = synchronized(this) {
    check(allowed())
    val git = LocalGit(folder.directory, allowed)
    val state = runCatching { git.status() }.getOrNull()
    val log = state?.let { runCatching { git.history(it) }.getOrNull() }
    val reports = files(folder).filter(::projectManifest).map { path ->
        check(allowed())
        val text = runCatching { open(folder, path).text }.getOrNull()
        val registry = Registry.entries.firstOrNull { it.manifest == path }
        val specs = if (registry != null && text != null) runCatching { PackageSpec.manifest(registry, text) }.getOrNull() else null
        ProjectManifestReview(path, text.orEmpty(), specs, text == null || registry != null && specs == null)
    }
    val pins = runCatching { verifyPins(folder) }.getOrNull()
    check(allowed())
    ProjectReviewData(state, log, reports, pins)
}

internal class ProjectSourceChanged : IllegalStateException()

internal fun ProjectStore.matchesBuild(document: ProjectStore.Document, expected: CodeProject): Boolean = synchronized(this) {
    runCatching {
        val actual = build(document)
        actual.language == expected.language && actual.entry == expected.entry && actual.files == expected.files
    }.getOrDefault(false)
}

/** Keep binary and oversized blobs out of text widgets, rechecking exact Git entries on both sides. */
internal fun LocalGit.reviewDiff(state: LocalGit.State, path: String): List<LineChange>? {
    require(path in state.changes)
    checkCurrent(state)
    val left = state.base[path]?.let { read(it.id).also { obj -> require(obj.type == "blob") }.body } ?: byteArrayOf()
    val right = state.work[path]?.let {
        val source = java.io.File(dir, path)
        if (source.length() > 65536) return null
        source.readBytes().also { bytes -> require(LocalGit.ObjectData("blob", bytes).id == it.id) }
    } ?: byteArrayOf()
    if (left.size > 65536 || right.size > 65536) return null
    fun utf8(bytes: ByteArray) = runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }
        .getOrNull()?.takeUnless { '\u0000' in it }
    val lines = changedLines(utf8(left) ?: return null, utf8(right) ?: return null)
    checkCurrent(state)
    return lines
}
