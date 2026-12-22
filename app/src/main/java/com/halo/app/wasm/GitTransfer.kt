package com.halo.app.wasm

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream

/** A single compare-and-swap ref update. No deletions, force mode, hooks, options or arbitrary remote URLs. */
internal object GitTransfer {
    const val ZERO = "0000000000000000000000000000000000000000"
    private const val LIMIT = 12 * 1024 * 1024

    fun push(repo: LocalGit, state: LocalGit.State): ByteArray {
        require(state.clean && validBranch(state.branch) && state.head != state.tracking)
        val head = requireNotNull(state.head)
        repo.checkCurrent(state)
        val stop = state.tracking
        val shallow = File(repo.git, "shallow").takeIf { it.isFile }?.readLines().orEmpty().toSet()
        val known = mutableSetOf<String>()
        val pending = linkedSetOf<String>()
        fun trees(id: String, target: MutableSet<String>) {
            if (id in known || !target.add(id)) return
            for (entry in repo.treeEntries(id).values) {
                if (entry.mode == "40000") trees(entry.id, target)
                else if (entry.id !in known) target.add(entry.id)
            }
        }
        // Only walk locally generated single-parent history. Never include another branch or unreachable objects.
        var current: String? = head
        val commits = mutableListOf<String>()
        while (current != null && current != stop && current !in shallow) {
            require(commits.size < 100)
            val commit = repo.read(current)
            require(commit.type == "commit")
            commits.add(current)
            val parents = commit.body.decodeToString().substringBefore("\n\n").lines().filter { it.startsWith("parent ") }
            require(parents.size <= 1)
            current = parents.singleOrNull()?.removePrefix("parent ")
        }
        require(stop == null || current == stop)
        if (current != null) trees(repo.treeFor(current), known)
        for (id in commits) {
            pending.add(id)
            trees(repo.treeFor(id), pending)
        }
        val payload = ByteArrayOutputStream()
        val out = DataOutputStream(payload)
        out.writeInt(0x5041434b)
        out.writeInt(2)
        out.writeInt(pending.size)
        var total = 0
        for (id in pending) {
            val obj = repo.read(id)
            total += obj.body.size
            require(total <= 33554432)
            val kind = when (obj.type) { "commit" -> 1; "tree" -> 2; "blob" -> 3; else -> error("Git type") }
            var size = obj.body.size
            var b = (kind shl 4) or (size and 15)
            size = size ushr 4
            while (size != 0) {
                out.writeByte(b or 128)
                b = size and 127
                size = size ushr 7
            }
            out.writeByte(b)
            val compressed = ByteArrayOutputStream()
            DeflaterOutputStream(compressed).use { it.write(obj.body) }
            out.write(compressed.toByteArray())
            require(payload.size() <= LIMIT)
        }
        val request = ((stop ?: ZERO) + " " + head + " refs/heads/" + state.branch + "\u0000report-status\n").encodeToByteArray()
        val body = payload.toByteArray()
        return (request.size + 4).toString(16).padStart(4, '0').encodeToByteArray() +
            request + "0000".encodeToByteArray() + body + body.gitDigest()
    }

    fun confirmed(bytes: ByteArray, branch: String): Boolean {
        var offset = 0
        val lines = mutableListOf<String>()
        while (offset + 4 <= bytes.size) {
            val length = bytes.decodeToString(offset, offset + 4).toIntOrNull(16) ?: return false
            if (length == 0) return offset + 4 == bytes.size &&
                lines == listOf("unpack ok", "ok refs/heads/$branch")
            if (length < 4 || offset + length > bytes.size) return false
            lines.add(bytes.decodeToString(offset + 4, offset + length).trimEnd('\n'))
            offset += length
        }
        return false
    }
}
