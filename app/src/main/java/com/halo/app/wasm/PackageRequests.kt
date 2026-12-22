package com.halo.app.wasm

import com.squareup.moshi.JsonReader
import okio.Buffer

internal enum class Registry(val title: String, val manifest: String, val sample: String) {
    NPM("npm", "package.json", "is-odd@3.0.1"),
    PYPI("PyPI", "requirements.txt", "peppercorn==0.6"),
    CARGO("Cargo", "Cargo.toml", "maplit@1.0.2")
}

internal data class PackageSpec(val registry: Registry, val name: String, val version: String) {
    init {
        val pattern = if (registry == Registry.NPM) "(@[a-z][a-z0-9_-]{0,62}/)?[a-z][a-z0-9_-]{0,62}"
            else "[a-z][a-z0-9_-]{0,62}"
        require(name.matches(Regex(pattern)) && version.length <= 90)
        require(version.isEmpty() || version.matches(Regex(
            if (registry == Registry.PYPI) """(?:(?:[<>]=?|!=|==)?\d{1,8}(?:\.\d{1,8}){0,3})(?:,(?:[<>]=?|!=|==)\d{1,8}(?:\.\d{1,8}){0,3}){0,3}"""
            else """[~^]?\d{1,8}(\.\d{1,8}){2}""")))
    }
    val id get() = registry.title + " " + name
    val label get() = id + if (version.isEmpty()) "" else "@$version"

    fun accepts(value: String): Boolean {
        if (version.isEmpty()) return true
        if (registry == Registry.PYPI) {
            fun numeric(text: String) = text.split('.').map { it.toInt() } + List(4) { 0 }
            val actual = numeric(value)
            return version.split(',').all { part ->
                val op = part.takeWhile { !it.isDigit() }
                val limit = numeric(part.drop(op.length))
                val cmp = (0..3).firstOrNull { actual[it] != limit[it] }?.let { actual[it].compareTo(limit[it]) } ?: 0
                when (op) {
                    ">" -> cmp > 0
                    ">=" -> cmp >= 0
                    "<" -> cmp < 0
                    "<=" -> cmp <= 0
                    "!=" -> cmp != 0
                    else -> cmp == 0
                }
            }
        }
        if (version.first() !in "^~") return version == value
        val base = version.drop(1).split('.').map { it.toInt() }
        val actual = value.split('.').map { it.toInt() }
        val fixed = if (version.first() == '~') 2 else when {
            base[0] != 0 -> 1
            base[1] != 0 -> 2
            else -> 3
        }
        return actual.take(fixed) == base.take(fixed) &&
            (base.indices.firstOrNull { base[it] != actual[it] }?.let { actual[it] > base[it] } ?: true)
    }

    companion object {
        fun parse(registry: Registry, value: String): PackageSpec {
            val text = value.trim().lowercase()
            if (registry == Registry.PYPI && '@' !in text) {
                val (name, spec) = requireNotNull(Regex("""([a-z][a-z0-9_-]{0,62})\s*((?:[<>=!].*)?)""")
                    .matchEntire(text)).destructured
                return PackageSpec(registry, name.replace('_', '-'), spec.replace(" ", "").removePrefix("=="))
            }
            val split = text.lastIndexOf('@')
            if (split <= 0) return PackageSpec(registry, text, "")
            require(split < text.lastIndex)
            return PackageSpec(registry, text.take(split), text.substring(split + 1))
        }

        fun cargo(name: String, spec: String): PackageSpec {
            require(spec.matches(Regex("""[=^~]?\d{1,8}(?:\.\d{1,8}){0,2}""")))
            val version = spec.trimStart('=', '^', '~')
            val partial = version.count { it == '.' }
            require(partial == 2 || spec.first() !in "=~")
            require(partial == 2 || version.substringBefore('.').toInt() > 0 ||
                partial == 1 && version.substringAfter('.').toInt() > 0)
            return PackageSpec(Registry.CARGO, name,
                (if (spec.startsWith('=')) "" else if (spec.startsWith('~')) "~" else "^") +
                    version + ".0".repeat(2 - partial))
        }

        fun fromCommand(line: String): PackageSpec? = commandPackages(line)?.singleOrNull()

        fun commandPackages(line: String): List<PackageSpec>? {
            val value = line.trim().lowercase()
            for ((prefix, registry) in listOf("npm install " to Registry.NPM, "npm i " to Registry.NPM,
                "pip install " to Registry.PYPI, "pip3 install " to Registry.PYPI, "cargo add " to Registry.CARGO)) {
                if (value.startsWith(prefix)) return runCatching {
                    val tokens = value.removePrefix(prefix).split(Regex("[ \\t]+"))
                    require(tokens.size in 1..10)
                    tokens.map { parse(registry, it) }
                }.getOrNull()
            }
            return null
        }

        fun manifest(registry: Registry, text: String): List<PackageSpec> {
            val lines = text.lines().map { it.substringBefore('#').trim() }.filter { it.isNotBlank() }
            val result = when (registry) {
                Registry.NPM -> jsonObject(text).fields("dependencies").map { (name, version) ->
                    PackageSpec(registry, name as String, (version as String).also { require(it.isNotBlank()) })
                }
                Registry.PYPI -> lines.map { parse(registry, it) }
                Registry.CARGO -> lines.dropWhile { it != "[dependencies]" }.drop(1)
                    .takeWhile { !it.startsWith("[") }.map {
                        val (name, literal) = requireNotNull(Regex("""([a-z][a-z0-9_-]*)\s*=\s*(.+)""")
                            .matchEntire(it)).destructured
                        val field = if (literal.startsWith('{') && literal.endsWith('}'))
                            literal.drop(1).dropLast(1).trim().removeSuffix(",").trim().let { item ->
                                require(item.substringBefore('=').trim() == "version")
                                item.substringAfter('=').trim()
                            } else literal
                        require(field.first() in "\"'" && field.last() == field.first())
                        cargo(name, field.drop(1).dropLast(1))
                    }
            }
            require(result.size <= 10 && result.distinctBy { it.id }.size == result.size)
            return result
        }
    }
}

internal fun jsonObject(text: String): Map<*, *> = JsonReader.of(Buffer().writeUtf8(text)).use {
    val result = it.readJsonValue() as Map<*, *>
    require(it.peek() == JsonReader.Token.END_DOCUMENT)
    result
}

internal fun Map<*, *>.fields(key: String): Map<*, *> =
    if (get(key) == null) emptyMap<String, Any>() else get(key) as Map<*, *>
