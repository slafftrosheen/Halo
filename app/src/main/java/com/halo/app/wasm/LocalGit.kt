package com.halo.app.wasm

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

internal fun validBranch(name: String) = name.length in 1..120 &&
    name.split('/').all { it.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")) &&
        ".." !in it && !it.endsWith('.') && !it.endsWith(".lock") } && name != "HEAD"

internal fun ByteArray.gitHex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
internal fun String.gitBytes(): ByteArray {
    require(matches(Regex("[a-f0-9]{40}")))
    return ByteArray(20) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
internal fun ByteArray.gitDigest(): ByteArray = MessageDigest.getInstance("SHA-1").digest(this)
internal fun File.atomicGit(bytes: ByteArray) {
    parentFile!!.mkdirs()
    val tmp = File.createTempFile("update", ".lock", parentFile)
    try {
        tmp.writeBytes(bytes)
        Files.move(tmp.toPath(), toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally { tmp.delete() }
}
internal fun File.gitLine(line: String) = atomicGit((line + "\n").encodeToByteArray())

/** Loose objects only. Neither Git configuration nor repository content is evaluated. */
internal class LocalGit(val dir: File, private val allowed: () -> Boolean) {
    val git = File(dir, ".git")
    data class Entry(val mode: String, val id: String)
    data class State(val branch: String, val head: String?, val tracking: String?, val origin: String?,
                     val branches: Map<String, String>, val base: Map<String, Entry>, val work: Map<String, Entry>,
                     val subject: String) {
        val changes = (work.keys + base.keys).filter { work[it] != base[it] }.sorted()
        val clean get() = changes.isEmpty()
    }
    class ObjectData(val type: String, val body: ByteArray) {
        private val header = "$type ${body.size}\u0000".encodeToByteArray()
        val id = MessageDigest.getInstance("SHA-1").apply { update(header) }.digest(body).gitHex()
        fun store(file: File) {
            if (file.isFile) return
            val out = ByteArrayOutputStream()
            DeflaterOutputStream(out).use { it.write(header); it.write(body) }
            file.atomicGit(out.toByteArray())
        }
    }

    private fun objectFile(id: String): File {
        id.gitBytes()
        return File(git, "objects/" + id.take(2) + "/" + id.drop(2))
    }

    internal fun read(id: String): ObjectData {
        check(allowed())
        val bytes = InflaterInputStream(objectFile(id).inputStream().buffered()).use { it.readBytes() }
        val end = bytes.indexOf(0)
        require(end in 6..32 && bytes.size <= 4194336)
        val type = bytes.decodeToString(0, end).substringBefore(' ')
        return ObjectData(type, bytes.copyOfRange(end + 1, bytes.size)).also { require(it.id == id) }
    }
    private fun save(type: String, data: ByteArray): String {
        check(allowed())
        val obj = ObjectData(type, data)
        obj.store(objectFile(obj.id))
        return obj.id
    }

    internal fun treeFor(commit: String): String {
        val obj = read(commit)
        require(obj.type == "commit")
        return obj.body.decodeToString(0, 46).removePrefix("tree ").trim().also { it.gitBytes() }
    }

    internal fun treeEntries(id: String): Map<String, Entry> {
        val obj = read(id)
        require(obj.type == "tree")
        val bytes = obj.body
        val entries = linkedMapOf<String, Entry>()
        var p = 0
        while (p < bytes.size) {
            val first = p
            while (bytes[p] != 0.toByte()) p++
            val header = bytes.decodeToString(first, p++, throwOnInvalidSequence = true)
            val name = header.substringAfter(' ')
            val mode = header.substringBefore(' ')
            require(safeGitName(name) && mode in listOf("40000", "100644", "100755") && name !in entries)
            entries[name] = Entry(mode, bytes.copyOfRange(p, p + 20).gitHex())
            p += 20
        }
        return entries
    }

    private fun snapshot(head: String): Map<String, Entry> {
        val files = linkedMapOf<String, Entry>()
        fun walk(prefix: String, id: String) {
            require(prefix.length <= 512 && prefix.count { it == '/' } < 24)
            for ((name, entry) in treeEntries(id)) {
                if (entry.mode == "40000") walk("$prefix$name/", entry.id)
                else files[prefix + name] = entry
                require(files.size <= 6000)
            }
        }
        walk("", treeFor(head))
        return files
    }

    fun status(): State {
        check(allowed() && dir.isDirectory)
        val raw = File(git, "HEAD").takeIf { it.isFile }?.readText()?.trim()
        val branch = if (raw?.startsWith("ref: refs/heads/") == true) raw.substringAfter("ref: refs/heads/")
            else if (raw == null) "main" else "halo-local"
        require(validBranch(branch))
        val heads = File(git, "refs/heads")
        val branches = heads.walkTopDown().filter { it.isFile && !it.name.endsWith(".lock") }.associate {
            val name = it.relativeTo(heads).invariantSeparatorsPath
            require(validBranch(name))
            name to it.readText().trim().also { hash -> hash.gitBytes() }
        }
        val head = branches[branch] ?: raw?.takeUnless { it.startsWith("ref:") }
        val base = head?.let(::snapshot).orEmpty()
        val origin = File(git, "config").takeIf { it.isFile }?.readLines()?.firstOrNull {
            it.trim().startsWith("url = https://github.com/")
        }?.trim()?.substringAfter("https://github.com/")?.removeSuffix(".git")?.also { require(validRepository(it)) }
        val tracking = File(git, "refs/remotes/origin/$branch").takeIf { it.isFile }?.readText()?.trim()
            ?.also { it.gitBytes() }
        val work = linkedMapOf<String, Entry>()
        var size = 0L
        dir.walkTopDown().onEnter { it != git && !Files.isSymbolicLink(it.toPath()) }.forEach { file ->
            check(allowed() && !Files.isSymbolicLink(file.toPath()))
            if (!file.isFile) return@forEach
            val path = file.relativeTo(dir).invariantSeparatorsPath
            size += file.length()
            require(path.split('/').all(::safeGitName) && path.length <= 512 && work.size < 6000 &&
                file.length() <= 4194304 && size <= 33554432)
            work[path] = Entry(base[path]?.mode ?: "100644", ObjectData("blob", file.readBytes()).id)
        }
        val subject = head?.let { read(it).body.decodeToString().substringAfter("\n\n", "").substringBefore('\n').take(120) }.orEmpty()
        return State(branch, head, tracking, origin, branches, base, work, subject)
    }

    fun checkCurrent(s: State) { check(status() == s && allowed()) }

    fun diff(s: State, path: String): String {
        require(path in s.changes)
        checkCurrent(s)
        val before = s.base[path]?.let { read(it.id).body.decodeToString(throwOnInvalidSequence = true).lines() }.orEmpty()
        val after = s.work[path]?.let { File(dir, path).readText().lines() }.orEmpty()
        var start = 0
        while (start < minOf(before.size, after.size) && before[start] == after[start]) start++
        var end = 0
        while (end + start < minOf(before.size, after.size) && before[before.lastIndex - end] == after[after.lastIndex - end]) end++
        val removed = before.subList(start, before.size - end).map { "- $it" }
        val added = after.subList(start, after.size - end).map { "+ $it" }
        return "@@ " + (start + 1) + " @@\n" + (removed + added).joinToString("\n")
    }

    fun bind(s: State, slug: String) {
        require(s.origin == null && s.head != null && validRepository(slug))
        checkCurrent(s)
        val config = File(git, "config")
        config.gitLine(config.readText().trimEnd() + "\n[remote \"origin\"]\n\turl = https://github.com/$slug.git\n\tfetch = +refs/heads/*:refs/remotes/origin/*")
    }

    fun createBranch(s: State, name: String) {
        require(validBranch(name) && name !in s.branches && name != s.branch)
        val head = requireNotNull(s.head)
        checkCurrent(s)
        val ref = File(git, "refs/heads/$name")
        require(!ref.exists())
        ref.gitLine(head)
        File(git, "HEAD").gitLine("ref: refs/heads/$name")
    }

    fun commit(s: State, message: String, login: String? = null): String {
        require(!s.clean && message.isNotBlank() && message.length <= 160 && message.none { it.isISOControl() })
        checkCurrent(s)
        for (path in s.changes) {
            val entry = s.work[path] ?: continue
            check(save("blob", File(dir, path).readBytes()) == entry.id)
        }
        fun tree(prefix: String): String {
            val entries = linkedMapOf<String, Entry>()
            for ((path, file) in s.work) if (path.startsWith(prefix)) {
                val name = path.removePrefix(prefix).substringBefore('/')
                if (name !in entries) entries[name] = if (path == prefix + name) file
                    else Entry("40000", tree("$prefix$name/"))
            }
            val buf = ByteArrayOutputStream()
            for ((name, entry) in entries.entries.sortedBy {
                (it.key + if (it.value.mode == "40000") "/" else "").encodeToByteArray().gitHex()
            }) {
                buf.write((entry.mode + " " + name + "\u0000").encodeToByteArray())
                buf.write(entry.id.gitBytes())
            }
            return save("tree", buf.toByteArray())
        }
        val user = login?.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,39}")) }
        val author = (if (user == null) "Halo <local@halo.invalid>" else "$user <$user@users.noreply.github.com>") +
            " " + System.currentTimeMillis() / 1000 + " +0000"
        val body = "tree " + tree("") + "\n" + (s.head?.let { "parent $it\n" } ?: "") +
            "author $author\ncommitter $author\n\n" + message.trim() + "\n"
        val id = save("commit", body.encodeToByteArray())
        checkCurrent(s)
        if (!File(git, "config").exists()) File(git, "config").gitLine("[core]\n\tbare = false\n\tfilemode = false")
        writeGitIndex(git, s.work)
        File(git, "refs/heads/" + s.branch).gitLine(id)
        File(git, "HEAD").gitLine("ref: refs/heads/" + s.branch)
        return id
    }

    fun switch(s: State, branch: String) {
        require(s.clean && branch != s.branch && validBranch(branch))
        val head = s.branches.getValue(branch)
        val next = snapshot(head)
        replace(s) { stage ->
            git.copyRecursively(File(stage, ".git"))
            for ((path, entry) in next) {
                val file = File(stage, path)
                file.parentFile!!.mkdirs()
                val blob = read(entry.id)
                require(blob.type == "blob")
                file.writeBytes(blob.body)
            }
            writeGitIndex(File(stage, ".git"), next)
            File(stage, ".git/HEAD").gitLine("ref: refs/heads/$branch")
        }
    }

    /** Caller verifies ancestry with GitHub before supplying the checked remote snapshot. */
    fun pull(s: State, head: String, pack: ByteArray) {
        require(s.clean && s.head != null && s.head == s.tracking && s.head != head)
        replace(s) { stage ->
            val dest = File(stage, ".git")
            ShallowCheckout(stage, allowed).unpack(head, pack, requireNotNull(s.origin))
            for (path in listOf("objects", "refs/heads", "refs/remotes")) {
                val source = File(git, path)
                if (source.exists()) source.copyRecursively(File(dest, path), overwrite = true)
            }
            val old = File(git, "shallow").takeIf { it.exists() }?.readLines().orEmpty()
            File(dest, "shallow").gitLine((old + head).distinct().joinToString("\n"))
            attach(dest, s.branch, head)
        }
    }

    fun updateWorkingTree(s: State, edit: (File) -> Unit) = replace(s) { stage ->
        check(dir.copyRecursively(stage))
        check(allowed())
        edit(stage)
        LocalGit(stage, allowed).status()
    }

    private fun replace(s: State, prepare: (File) -> Unit) {
        checkCurrent(s)
        val stage = File(dir.parentFile, ".stage-" + UUID.randomUUID())
        val backup = File(dir.parentFile, ".restore-" + dir.name)
        check(!backup.exists() && stage.mkdir())
        try {
            prepare(stage)
            checkCurrent(s)
            Files.move(dir.toPath(), backup.toPath(), ATOMIC_MOVE)
            try { Files.move(stage.toPath(), dir.toPath(), ATOMIC_MOVE) }
            catch (e: Exception) { Files.move(backup.toPath(), dir.toPath(), ATOMIC_MOVE); throw e }
            backup.deleteRecursively()
        } finally { if (stage.exists()) stage.deleteRecursively() }
    }

    companion object {
        fun attach(git: File, branch: String, head: String) {
            require(validBranch(branch))
            head.gitBytes()
            File(git, "refs/heads/$branch").gitLine(head)
            File(git, "refs/remotes/origin/$branch").gitLine(head)
            File(git, "HEAD").gitLine("ref: refs/heads/$branch")
        }
    }
}

internal fun writeGitIndex(git: File, files: Map<String, LocalGit.Entry>) {
    val bytes = ByteArrayOutputStream()
    val out = DataOutputStream(bytes)
    out.writeInt(0x44495243)
    out.writeInt(2)
    out.writeInt(files.size)
    for ((path, info) in files.entries.sortedBy { it.key.encodeToByteArray().gitHex() }) {
        val name = path.encodeToByteArray()
        repeat(10) { out.writeInt(if (it == 6) info.mode.toInt(8) else 0) }
        out.write(info.id.gitBytes())
        out.writeShort(name.size)
        out.write(name)
        out.write(ByteArray(8 - (62 + name.size) % 8))
    }
    File(git, "index").atomicGit(bytes.toByteArray() + bytes.toByteArray().gitDigest())
}
