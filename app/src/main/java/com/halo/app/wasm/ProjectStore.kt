package com.halo.app.wasm

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Projects are private to the app, outside Android backup and excluded from AI indexing. */
internal class ProjectStore(private val root: File) {
    class Folder(val directory: File, val title: String, val head: String?)
    class Document(val folder: Folder, val path: String, val text: String)

    private fun folder(dir: File): Folder {
        val raw = File(dir, ".git/HEAD").takeIf { it.isFile }?.readText()?.trim()
        val head = if (raw?.startsWith("ref: refs/heads/") == true) {
            val name = raw.removePrefix("ref: refs/heads/")
            require(validBranch(name))
            File(dir, ".git/refs/heads/$name").readText().trim()
        } else raw
        return Folder(dir, dir.name.substringBeforeLast('~'), head)
    }

    @Synchronized fun list(): List<Folder> {
        // Recover an interrupted atomic checkout before listing any projects.
        for (saved in root.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith(".restore-") }) {
            val dest = File(root, saved.name.removePrefix(".restore-"))
            if (!dest.exists()) Files.move(saved.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
            else saved.deleteRecursively()
        }
        return root.listFiles().orEmpty().filter {
        !it.name.startsWith('.') && it.isDirectory && '~' in it.name
    }.sortedByDescending { it.lastModified() }.map(::folder)
    }

    fun create(title: String, allowed: () -> Boolean, populate: (File) -> Unit): Folder {
        require(title.matches(Regex("[\\p{L}0-9][\\p{L}0-9._ -]{0,99}")))
        check(allowed())
        root.mkdirs()
        val id = UUID.randomUUID().toString()
        val stage = File(root, ".tmp-$id")
        check(stage.mkdir())
        try {
            populate(stage)
            check(allowed())
            val target = File(root, "$title~$id")
            Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return folder(target)
        } finally { if (stage.exists()) stage.deleteRecursively() }
    }

    fun files(folder: Folder): List<String> {
        require(folder.directory.parentFile == root)
        return folder.directory.walkTopDown().onEnter {
            it.name != ".git" && !Files.isSymbolicLink(it.toPath())
        }.filter { it.isFile && !Files.isSymbolicLink(it.toPath()) && it.length() <= 32768L }
            .map { it.relativeTo(folder.directory).invariantSeparatorsPath }.filter(::editable).sorted().toList()
    }

    private fun editable(path: String) = com.halo.app.data.workspace.PreviewFormats.text(path)

    private fun target(folder: Folder, path: String): File {
        require(folder.directory.parentFile == root && path.length in 1..512 && editable(path))
        // Android can alias the trusted private root (/data/user/0 and /data/data).
        // Reject links in every untrusted component, including dangling links.
        var file = folder.directory
        require(!Files.isSymbolicLink(file.toPath()))
        for (part in path.split('/')) {
            require(safeGitName(part))
            file = File(file, part)
            require(!Files.isSymbolicLink(file.toPath()))
        }
        return file
    }

    fun open(folder: Folder, path: String): Document {
        val file = target(folder, path)
        require(file.length() <= 32768L)
        val text = file.readBytes().decodeToString(throwOnInvalidSequence = true)
        require('\u0000' !in text)
        return Document(folder, path, text)
    }

    @Synchronized fun save(folder: Folder, path: String, before: String?, text: String, allowed: () -> Boolean): Document {
        val file = target(folder, path)
        val bytes = text.encodeToByteArray(throwOnInvalidSequence = true)
        require(bytes.size <= 32768 && '\u0000' !in text)
        check(allowed())
        require(if (before == null) !file.exists() else open(folder, path).text == before)
        val temp = File.createTempFile("save", ".tmp", root)
        try {
            temp.writeBytes(bytes)
            check(allowed())
            if (before == null) file.parentFile!!.mkdirs()
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            folder.directory.setLastModified(System.currentTimeMillis())
            return Document(folder, path, text)
        } finally { temp.delete() }
    }

    class Edit(val source: Document, val replacement: String)
    class ChangeReview internal constructor(
        val owner: Folder, val snapshot: LocalGit.State, val edits: List<Edit>,
    )

    /** Only existing editable UTF-8 files from this desk. Never stage manifest downloads or Git operations. */
    @Synchronized fun reviewChanges(folder: Folder, requested: List<Edit>, allowed: () -> Boolean): ChangeReview {
        check(allowed())
        require(folder.directory.parentFile == root && folder.directory.isDirectory &&
            requested.size in 1..12 && requested.distinctBy { it.source.path }.size == requested.size)
        val edits = requested.toList()
        for ((original, value) in edits.map { it.source to it.replacement }) {
            check(allowed())
            require(original.folder.directory == folder.directory && original.text != value &&
                '\u0000' !in value && value.encodeToByteArray(throwOnInvalidSequence = true).size <= 32768)
            check(open(folder, original.path).text == original.text)
        }
        val state = LocalGit(folder.directory, allowed).status()
        check(allowed())
        return ChangeReview(folder, state, edits)
    }

    /** Reuse the recoverable checkout swap. All sources are checked again before the staged tree becomes live. */
    @Synchronized fun saveChanges(review: ChangeReview, allowed: () -> Boolean): List<Document> {
        val folder = review.owner
        val current = reviewChanges(folder, review.edits, allowed)
        check(current.snapshot == review.snapshot)
        val git = LocalGit(folder.directory, allowed)
        git.updateWorkingTree(review.snapshot) { stage ->
            check(allowed())
            val temporary = Folder(stage, folder.title, folder.head)
            for (edit in current.edits) {
                val path = edit.source.path
                val output = target(temporary, path)
                check(allowed() && open(temporary, path).text == edit.source.text)
                output.writeBytes(edit.replacement.encodeToByteArray(throwOnInvalidSequence = true))
                check(open(temporary, path).text == edit.replacement)
            }
        }
        return current.edits.map { Document(folder, it.source.path, it.replacement) }
    }

    fun createExample(title: String, example: CodeProject, allowed: () -> Boolean) = create(title, allowed) { stage ->
        for ((name, value) in example.files) {
            val path = if ('/' in name) "vendor/$name" else name
            File(stage, path).apply { parentFile!!.mkdirs(); writeText(value) }
        }
        val library = example.files.filterKeys { '/' in it }
        if (library.isNotEmpty()) File(stage, "halo.deps").writeText(manifest(library))
    }

    private fun manifest(libraries: Map<String, String>): String =
        libraries.toSortedMap().entries.joinToString("") { (name, body) ->
            java.security.MessageDigest.getInstance("SHA-256").digest(body.encodeToByteArray()).gitHex() + "  vendor/$name\n"
        }

    class Pins(val folder: Folder, val before: String?, val after: String)
    fun previewPins(folder: Folder): Pins {
        val paths = files(folder).filter { path ->
            path.startsWith("vendor/") && CommandLanguage.entries.any { CodeProject.libraryFile(it, path.removePrefix("vendor/")) }
        }
        require(paths.size in 1..15)
        val library = paths.associate { it.removePrefix("vendor/") to open(folder, it).text }
        val before = if (target(folder, "halo.deps").exists()) open(folder, "halo.deps").text else null
        return Pins(folder, before, manifest(library))
    }

    @Synchronized fun pin(review: Pins, allowed: () -> Boolean) {
        val latest = previewPins(review.folder)
        check(latest.after == review.after && latest.before == review.before)
        save(review.folder, "halo.deps", review.before, review.after, allowed)
    }

    @Synchronized fun build(document: Document): CodeProject {
        val folder = document.folder
        val path = document.path
        val name = path.substringAfterLast('/')
        val language = CommandLanguage.entries.single { name.endsWith("." + it.extension) }
        val parent = path.removeSuffix(name)
        val siblings = requireNotNull(target(folder, path).parentFile?.listFiles())
            .filter { it.isFile && CodeProject.accepts(language, it.name) }.map { it.name }.sorted()
        require(siblings.size in 1..16)
        val contents = siblings.associateWith { open(folder, parent + it).text }.toMutableMap()
        if (!path.startsWith("vendor/") && target(folder, "halo.deps").isFile) {
            val lock = open(folder, "halo.deps").text
            val rows = lock.lineSequence().filter { it.isNotBlank() }.toList()
            require(rows.size in 1..15)
            for (row in rows) {
                val dep = row.substringAfter("  vendor/", "")
                require(CommandLanguage.entries.any { CodeProject.libraryFile(it, dep) })
                if (!CodeProject.libraryFile(language, dep)) continue
                val body = open(folder, "vendor/$dep").text
                require(manifest(mapOf(dep to body)) == row + "\n" && dep !in contents)
                contents[dep] = body
            }
        }
        check(contents[name] == document.text)
        return CodeProject(language, name, contents)
    }
}

internal fun safeGitName(name: String) = name.length in 1..180 && name != "." && name != ".." &&
    !name.equals(".git", true) && name.none { it.isISOControl() || it in "/\\:" || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
