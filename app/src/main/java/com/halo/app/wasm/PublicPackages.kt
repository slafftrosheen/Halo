package com.halo.app.wasm

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class PackageDownload(val spec: PackageSpec, val integrity: String, val sources: Map<String, String>,
                                    val notices: Map<String, String>, val dependencies: List<PackageSpec>) {
    val record get() = spec.label + " " + integrity
}

/** No Git credentials, project contents, custom URLs, lifecycle hooks or redirects. */
internal class PublicPackages(private val fetch: (String, () -> Boolean) -> ByteArray = ::publicGet) {
    fun resolve(requests: List<PackageSpec>, allowed: () -> Boolean,
                progress: (String) -> Unit = {}): List<PackageDownload> {
        require(requests.size in 1..10)
        val pending = ArrayDeque(requests)
        val results = linkedMapOf<String, PackageDownload>()
        var bytes = 0
        fun get(url: String): ByteArray {
            check(allowed())
            val data = fetch(url, allowed)
            bytes += data.size
            require(data.size <= 2097152 && bytes <= 8388608)
            check(allowed())
            return data
        }
        while (pending.isNotEmpty()) {
            val request = pending.removeFirst()
            val existing = results[request.id]
            if (existing != null) {
                require(request.accepts(existing.spec.version))
                continue
            }
            require(results.size < 10)
            progress(request.label)
            val name = request.name
            val version = request.version
            fun json(url: String) = jsonObject(get(url).decodeToString(throwOnInvalidSequence = true))
            fun best(versions: List<String>) = versions.filter {
                it.matches(Regex("""\d{1,8}\.\d{1,8}\.\d{1,8}""")) && request.accepts(it)
            }.maxBy { it.split('.').joinToString("") { part -> part.padStart(8, '0') } }

            val release = when (request.registry) {
                Registry.NPM -> {
                    val root = "https://registry.npmjs.org/$name"
                    val metadata = if (version.startsWith('~') || version.startsWith('^')) {
                        val versions = json(root).fields("versions")
                        versions[best(versions.keys.map { it as String })] as Map<*, *>
                    } else json(root + "/" + version.ifEmpty { "latest" })
                    val v = metadata["version"] as String
                    require(metadata["name"] == name && metadata["deprecated"] == null)
                    val dist = metadata.fields("dist")
                    val url = "$root/-/$name-$v.tgz"
                    require(dist["tarball"] == url)
                    val sri = dist["integrity"] as String
                    require(sri.startsWith("sha512-"))
                    Release(v, url, sri)
                }
                Registry.PYPI -> {
                    val meta = json("https://pypi.org/pypi/$name" + (if (version.isEmpty()) "" else "/$version") + "/json")
                    val info = meta.fields("info")
                    val v = info["version"] as String
                    require((info["name"] as String).lowercase().replace('_', '-') == name.replace('_', '-'))
                    require((info["requires_dist"] as? List<*>).orEmpty().all { "extra ==" in it.toString() })
                    val file = (meta["urls"] as List<*>).filterIsInstance<Map<*, *>>().first {
                        (it["filename"] as String).endsWith("py3-none-any.whl") && it["yanked"] == false
                    }
                    val url = file["url"] as String
                    require(url.matches(Regex("""https://files\.pythonhosted\.org/packages/[a-f0-9/]+/[A-Za-z0-9_.+-]+\.whl""")) &&
                        url.substringAfterLast('/') == file["filename"])
                    Release(v, url, file.fields("digests")["sha256"] as String)
                }
                Registry.CARGO -> {
                    val prefix = when (name.length) {
                        1, 2 -> name.length.toString()
                        3 -> "3/" + name.first()
                        else -> name.take(2) + "/" + name.substring(2, 4)
                    }
                    val entries = get("https://index.crates.io/$prefix/$name").decodeToString(throwOnInvalidSequence = true)
                        .lineSequence().filter { it.isNotBlank() }.map(::jsonObject)
                        .filter { it["name"] == name && it["yanked"] == false }.associateBy { it["vers"] as String }
                    val v = best(entries.keys.toList())
                    val entry = entries.getValue(v)
                    require((entry["deps"] as List<*>).all { (it as Map<*, *>)["kind"] == "dev" })
                    require((entry.fields("features")["default"] as? List<*>).isNullOrEmpty())
                    Release(v, "https://static.crates.io/crates/$name/$name-$v.crate", entry["cksum"] as String)
                }
            }
            val exact = PackageSpec(request.registry, name, release.version)
            require(exact.version.firstOrNull()?.isDigit() == true && request.accepts(exact.version))
            val archive = get(release.url)
            val hash = if (request.registry == Registry.NPM)
                "sha512-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(archive))
            else MessageDigest.getInstance("SHA-256").digest(archive).gitHex()
            require(hash == release.digest) { "Archive integrity mismatch" }
            val result = unpackLibrary(exact, hash, archive)
            require(result.dependencies.size <= 10)
            pending.addAll(result.dependencies)
            results[request.id] = result
            require(results.values.sumOf { it.sources.size } <= 15)
        }
        check(allowed())
        return results.values.toList()
    }

    private class Release(val version: String, val url: String, val digest: String)
}

private val publicClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(25, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
}

private fun publicGet(url: String, allowed: () -> Boolean): ByteArray {
    val request = Request.Builder().url(url).header("User-Agent", "Halo-Android (github.com/slafftrosheen/Halo)").build()
    check(allowed())
    return publicClient.newCall(request).execute().use {
        if (!it.isSuccessful) throw java.io.IOException("HTTP " + it.code)
        requireNotNull(it.body).byteStream().readLimited(2097152, allowed)
    }
}

internal fun InputStream.readLimited(limit: Int, allowed: () -> Boolean = { true }): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        check(allowed())
        val n = read(buffer)
        if (n < 0) break
        require(out.size() + n <= limit)
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
