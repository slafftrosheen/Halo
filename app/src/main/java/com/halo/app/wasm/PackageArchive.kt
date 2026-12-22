package com.halo.app.wasm

import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

/** Archive paths are lookup keys only. Never unpack directly into the filesystem. */
internal fun unpackLibrary(spec: PackageSpec, integrity: String, archive: ByteArray,
                           children: List<PackageSpec> = emptyList()): PackageDownload {
    val files = linkedMapOf<String, ByteArray>()
    val name = spec.name
    val alias = name.replace('-', '_')
    val prefix = when (spec.registry) {
        Registry.NPM -> "package/"
        Registry.PYPI -> ""
        Registry.CARGO -> "$name-" + spec.version + "/"
    }
    var remaining = 4194304
    var count = 0
    fun accept(raw: String, directory: Boolean, stream: java.io.InputStream) {
        require(++count <= 512 && raw.length <= 256 && raw.startsWith(prefix))
        val key = raw.removePrefix(prefix)
        require(key.removeSuffix("/").split('/').all(::safeGitName) || directory && key.isEmpty())
        val content = stream.readLimited(remaining)
        remaining -= content.size
        if (!directory) require(files.put(key, content) == null)
    }
    if (spec.registry == Registry.PYPI) {
        ZipInputStream(archive.inputStream()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                accept(entry.name, entry.isDirectory, input)
            }
        }
        require(files.keys.none { it.endsWith(".so") || it.endsWith(".pyd") || it.endsWith(".pth") })
    } else {
        val inflated = GZIPInputStream(archive.inputStream()).use { it.readLimited(4194304) }
        TarArchiveInputStream(inflated.inputStream()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                require(entry.isCheckSumOK && !entry.isSparse && !entry.isLink && !entry.isSymbolicLink &&
                    (entry.isFile || entry.isDirectory))
                accept(entry.name, entry.isDirectory, input)
            }
        }
    }

    fun source(key: String) = files.getValue(key).also { require(it.size in 1..32768) }
        .decodeToString(throwOnInvalidSequence = true).also { require('\u0000' !in it) }
    val notices = files.keys.filter {
        it.substringAfterLast('/').lowercase().matches(Regex("""(?:licen[cs]e|copying|notice)(?:[-._][a-z0-9.-]+)?"""))
    }.take(6).mapIndexed { i, key -> "notice$i.txt" to source(key) }.toMap()
    var deps = children
    val sources = linkedMapOf<String, String>()
    when (spec.registry) {
        Registry.NPM -> {
            val meta = jsonObject(source("package.json"))
            require(meta["name"] == name && meta["version"] == spec.version && meta["type"] != "module")
            require(meta.fields("peerDependencies").isEmpty() && meta.fields("optionalDependencies").isEmpty())
            deps = meta.fields("dependencies").map { (key, value) -> PackageSpec(Registry.NPM, key as String, value as String) }
            val main = ((meta["main"] as? String) ?: "index.js").removePrefix("./")
            // Resolve only literal CommonJS imports inside this archive. File keys never become host paths.
            val queue = ArrayDeque<String>()
            fun resolve(base: String, request: String): String {
                val parts = base.split('/').dropLast(1).toMutableList()
                for (part in request.split('/')) when (part) {
                    "", "." -> Unit
                    ".." -> { require(parts.isNotEmpty()); parts.removeLast() }
                    else -> parts.add(part)
                }
                val key = parts.joinToString("/")
                return listOf("", ".js", ".cjs", ".json", "/index.js", "/index.cjs", "/index.json")
                    .map { key + it }.first { it in files }
            }
            val entry = resolve("", main)
            if (entry != "index.js") {
                require(CodeProject.libraryFile(CommandLanguage.JAVASCRIPT, "$name/$entry"))
                sources["$name/index.js"] = "module.exports = require('./$entry');\n"
            }
            queue.add(entry)
            val imports = Regex("""\brequire\s*\(\s*['"](\.[^'"]*)['"]\s*\)""")
            val visited = mutableSetOf<String>()
            while (queue.isNotEmpty()) {
                val path = queue.removeFirst()
                if (!visited.add(path)) continue
                require("$name/$path" !in sources && sources.size < 15)
                val body = source(path)
                sources["$name/$path"] = body
                if (!path.endsWith(".json")) imports.findAll(body).forEach {
                    queue.addLast(resolve(path, it.groupValues[1]))
                }
            }
        }
        Registry.PYPI -> {
            if ("$alias/__init__.py" in files) {
                for (key in files.keys.filter { it.startsWith("$alias/") && it.endsWith(".py") }) {
                    if (key == "$alias/tests.py" || key.startsWith("$alias/tests/")) continue
                    sources[key] = source(key)
                }
            } else sources["$alias/__init__.py"] = source("$alias.py")
        }
        Registry.CARGO -> {
            val manifest = source("Cargo.toml")
            require("build.rs" !in files && !Regex("""(?m)^\s*(proc-macro|build)\s*=\s*(true|["'])""").containsMatchIn(manifest))
            for (key in files.keys.filter { it.startsWith("src/") && it.endsWith(".rs") }) {
                if (key == "src/main.rs" || key.startsWith("src/bin/")) continue
                sources[alias + "/" + key.removePrefix("src/")] = source(key)
            }
            require("$alias/lib.rs" in sources)
            if (children.isNotEmpty()) sources["$alias/crate.deps"] =
                children.map { it.name.replace('-', '_') }.sorted().joinToString("\n", postfix = "\n")
        }
    }
    val language = when (spec.registry) {
        Registry.NPM -> CommandLanguage.JAVASCRIPT
        Registry.PYPI -> CommandLanguage.PYTHON
        Registry.CARGO -> CommandLanguage.RUST
    }
    require(sources.size in 1..15 && sources.keys.all { CodeProject.libraryFile(language, it) })
    return PackageDownload(spec, integrity, sources, notices, deps)
}
