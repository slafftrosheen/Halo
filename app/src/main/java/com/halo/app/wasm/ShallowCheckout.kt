package com.halo.app.wasm

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.security.MessageDigest
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater

/**
 * Depth-one, detached Git checkout for small GitHub repositories. Only non-thin packs,
 * no hooks, filters, symbolic links, submodules, configuration or external processes.
 * Published by ProjectStore only after validating the complete referenced tree.
 */
internal class ShallowCheckout(private val root: File, private val allowed: () -> Boolean) {
    private class Obj(val kind: String, val data: ByteArray)
    private val objects = mutableMapOf<String, Obj>()
    private val offsets = mutableMapOf<Int, Obj>()
    private val git = File(root, ".git")
    private val index = sortedMapOf<String, Pair<Int, ByteArray>>(compareBy { it.encodeToByteArray().hex() })
    private var expanded = 0
    private var written = 0
    private var visited = 0

    fun unpack(head: String, pack: ByteArray, origin: String) {
        require(head.matches(Regex("[a-f0-9]{40}")) && validRepository(origin))
        require(pack.size in 32..(12 * 1024 * 1024))
        val end = pack.size - 20
        require(digest(pack.copyOf(end)).contentEquals(pack.copyOfRange(end, pack.size)))
        val input = ByteBuffer.wrap(pack, 0, end)
        require(input.int == 0x5041434b && input.int == 2)
        val count = input.int
        require(count in 1..6000)
        repeat(count) {
            check(allowed())
            val start = input.position()
            val first = input.byteInt()
            val type = (first shr 4) and 7
            val length = (first and 15) + if (first < 128) 0 else input.variable() * 16
            require(length in 0..MAX_BLOB)
            val base = when (type) {
                6 -> {
                    var b = input.byteInt()
                    var distance = b and 127
                    while (b >= 128) {
                        require(distance < 100000)
                        b = input.byteInt()
                        distance = ((distance + 1) shl 7) + (b and 127)
                    }
                    offsets.getValue(start - distance)
                }
                7 -> objects.getValue(input.id().hex())
                else -> null
            }
            val raw = inflate(input, length)
            val obj = if (base != null) Obj(base.kind, delta(base.data, ByteBuffer.wrap(raw)))
                else Obj(when (type) { 1 -> "commit"; 2 -> "tree"; 3 -> "blob"; else -> error("Git type") }, raw)
            val header = (obj.kind + " " + obj.data.size + "\u0000").encodeToByteArray()
            val id = MessageDigest.getInstance("SHA-1").apply { update(header) }.digest(obj.data).hex()
            offsets[start] = obj
            objects[id] = obj
            val path = File(git, "objects/" + id.take(2) + "/" + id.drop(2))
            path.parentFile!!.mkdirs()
            DeflaterOutputStream(path.outputStream()).use { it.write(header); it.write(obj.data) }
        }
        require(!input.hasRemaining())
        val commit = objects.getValue(head)
        require(commit.kind == "commit" && commit.data.size >= 46)
        val firstLine = commit.data.decodeToString(0, 46)
        require(firstLine.matches(Regex("tree [0-9a-f]{40}\n")))
        tree(firstLine.substring(5, 45), "", 0)
        check(allowed())
        File(git, "refs/remotes/origin").mkdirs()
        File(git, "refs/remotes/origin/HEAD").writeText("$head\n")
        File(git, "HEAD").writeText("$head\n")
        File(git, "shallow").writeText("$head\n")
        File(git, "config").writeText("[core]\n\trepositoryformatversion = 0\n\tbare = false\n\tfilemode = false\n" +
            "[remote \"origin\"]\n\turl = https://github.com/$origin.git\n\tfetch = +refs/heads/*:refs/remotes/origin/*\n")
        writeIndex()
    }

    private fun tree(id: String, parent: String, level: Int) {
        require(level < 24 && parent.length <= 512)
        val obj = objects.getValue(id)
        require(obj.kind == "tree")
        val data = ByteBuffer.wrap(obj.data)
        while (data.hasRemaining()) {
            require(++visited <= 6000)
            check(allowed())
            val start = data.position()
            while (data.byteInt() != 0) require(data.position() - start <= 256)
            val entry = obj.data.decodeToString(start, data.position() - 1, throwOnInvalidSequence = true)
            val name = entry.substringAfter(' ')
            require(safeGitName(name))
            val path = parent + name
            val dest = File(root, path)
            val child = data.id()
            when (val mode = entry.substringBefore(' ')) {
                "40000" -> {
                    require(dest.mkdir())
                    tree(child.hex(), "$path/", level + 1)
                }
                "100644", "100755" -> {
                    val blob = objects.getValue(child.hex())
                    written += blob.data.size
                    require(blob.kind == "blob" && written <= LIMIT)
                    Files.write(dest.toPath(), blob.data, CREATE_NEW)
                    index[path] = mode.toInt(8) to child
                }
                else -> error("Unsupported checkout entry")
            }
        }
    }

    private fun writeIndex() {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        out.writeInt(0x44495243)
        out.writeInt(2)
        out.writeInt(index.size)
        for ((path, info) in index) {
            val name = path.encodeToByteArray()
            repeat(10) { out.writeInt(if (it == 6) info.first else 0) }
            out.write(info.second)
            out.writeShort(name.size)
            out.write(name)
            out.write(ByteArray(8 - (62 + name.size) % 8))
        }
        File(git, "index").outputStream().use { it.write(bytes.toByteArray()); it.write(digest(bytes.toByteArray())) }
    }

    private fun inflate(input: ByteBuffer, length: Int): ByteArray {
        expanded += length
        require(expanded <= LIMIT)
        val inflater = Inflater()
        try {
            inflater.setInput(input.array(), input.position(), input.remaining())
            val result = ByteArray(length + 1)
            var size = 0
            while (!inflater.finished()) {
                val n = inflater.inflate(result, size, result.size - size)
                require(n > 0 || inflater.finished())
                size += n
                require(size <= length)
            }
            require(size == length)
            input.position(input.position() + inflater.totalIn)
            return result.copyOf(size)
        } finally { inflater.end() }
    }

    private fun delta(base: ByteArray, input: ByteBuffer): ByteArray {
        require(input.variable() == base.size)
        val size = input.variable()
        expanded += size
        require(size in 0..MAX_BLOB && expanded <= LIMIT)
        val target = ByteBuffer.allocate(size)
        while (input.hasRemaining()) {
            val op = input.byteInt()
            require(op != 0)
            if (op < 128) {
                target.put(input.array(), input.position(), op)
                input.position(input.position() + op)
            } else {
                fun field(bit: Int) = if (op and bit != 0) input.byteInt() else 0
                val off = field(1) + (field(2) shl 8) + (field(4) shl 16) + (field(8) shl 24)
                val count = field(16) + (field(32) shl 8) + (field(64) shl 16)
                target.put(base, off, if (count == 0) 65536 else count)
            }
        }
        require(!target.hasRemaining())
        return target.array()
    }

    private fun ByteBuffer.byteInt() = get().toInt() and 255
    private fun ByteBuffer.id() = ByteArray(20).also { get(it) }
    private fun ByteBuffer.variable(): Int {
        var result = 0
        for (shift in 0..21 step 7) {
            val b = byteInt()
            result += (b and 127) shl shift
            if (b < 128) return result
        }
        error("Oversize")
    }
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-1").digest(bytes)
    private fun ByteArray.hex() = buildString(size * 2) {
        for (b in this@hex) { append(HEX[(b.toInt() and 255) shr 4]); append(HEX[b.toInt() and 15]) }
    }
    companion object {
        private const val HEX = "0123456789abcdef"
        private const val MAX_BLOB = 4 * 1024 * 1024
        private const val LIMIT = 32 * 1024 * 1024
    }
}

internal fun validRepository(slug: String) =
    Regex("[a-zA-Z0-9][a-zA-Z0-9-]{0,38}/[a-zA-Z0-9_.-]{1,100}").matches(slug) &&
        slug.substringAfter('/') !in setOf(".", "..")
