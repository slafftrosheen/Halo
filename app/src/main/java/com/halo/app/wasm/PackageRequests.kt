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
        require(name.matches(Regex("[a-z][a-z0-9_-]{0,62}")))
        require(version.isEmpty() || version.matches(Regex(
            if (registry == Registry.PYPI) """\d{1,8}(\.\d{1,8}){0,3}"""
            else """[~^]?\d{1,8}(\.\d{1,8}){2}""")))
    }
    val id get() = registry.title + " " + name
    val label get() = id + if (version.isEmpty()) "" else "@$version"

    fun accepts(value: String): Boolean {
        if (version.isEmpty()) return true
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
            val text = value.trim().lowercase().let { if (registry == Registry.PYPI) it.replace("==", "@") else it }
            val parts = text.split('@')
            require(parts.size == 1 || parts.size == 2 && parts.last().isNotBlank())
            return PackageSpec(registry, parts.first(), parts.getOrElse(1) { "" })
        }

        fun fromCommand(line: String): PackageSpec? {
            val value = line.trim().lowercase()
            for ((prefix, registry) in listOf("npm install " to Registry.NPM, "npm i " to Registry.NPM,
                "pip install " to Registry.PYPI, "pip3 install " to Registry.PYPI, "cargo add " to Registry.CARGO)) {
                if (value.startsWith(prefix)) return runCatching { parse(registry, value.removePrefix(prefix)) }.getOrNull()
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
                        val (name, spec) = requireNotNull(Regex("""([a-z][a-z0-9_-]*)\s*=\s*["']([=^~]?\d+(?:\.\d+){0,2})["']""")
                            .matchEntire(it)).destructured
                        val version = spec.trimStart('=', '^', '~')
                        val partial = version.count { c -> c == '.' }
                        require(partial == 2 || spec.first() !in "=~")
                        PackageSpec(registry, name, (if (spec.startsWith('=')) "" else if (spec.startsWith('~')) "~" else "^") +
                            version + ".0".repeat(2 - partial))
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
