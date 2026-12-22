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
        val head = File(dir, ".git/HEAD").takeIf { it.isFile }?.readText()?.trim()
        return Folder(dir, dir.name.substringBeforeLast('~'), head)
    }

    fun list(): List<Folder> = root.listFiles().orEmpty().filter {
        !it.name.startsWith('.') && it.isDirectory && '~' in it.name
    }.sortedByDescending { it.lastModified() }.map(::folder)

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

    private fun editable(path: String) = path.substringAfterLast('/').lowercase() in
        setOf("readme", "license", "makefile", "dockerfile", "notice", "changelog", "authors") ||
        path.substringAfterLast('.').lowercase() in
        setOf("py","js","c","cpp","h","hpp","go","rs","md","txt","kt","kts","java","json","toml","ts",
            "tsx","jsx","css","html","xml","yaml","yml","csv","sh","swift","dart","gradle","mod","sql","rb")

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
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            folder.directory.setLastModified(System.currentTimeMillis())
            return Document(folder, path, text)
        } finally { temp.delete() }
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
        val contents = siblings.associateWith { open(folder, parent + it).text }
        check(contents[name] == document.text)
        return CodeProject(language, name, contents)
    }
}

internal fun safeGitName(name: String) = name.length in 1..180 && name != "." && name != ".." &&
    !name.equals(".git", true) && name.none { it.isISOControl() || it in "/\\:" || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
