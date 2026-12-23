package com.halo.app.wearables

import android.util.Xml
import com.halo.sdk.runtime.wearables.media.DeviceMediaEntry
import com.halo.sdk.runtime.wearables.media.DeviceMediaManager
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/** File formats are specific to the connected family. Device input never becomes a local filename or URL. */
internal enum class NativeMediaCatalog {
    EYE_T, EYE_DCIM, TUNE;

    fun url(target: StreamTarget, file: DeviceMediaEntry? = null): HttpUrl {
        val uri = target.uri
        require(uri.scheme in setOf("http", "https"))
        val base = uri.toASCIIString().toHttpUrl()
        check(base.host == uri.host && base.scheme == uri.scheme)
        val builder = base.newBuilder().port(target.port)
        if (file == null) return when (this) {
            EYE_T -> builder.addPathSegments("app/getfilelist").build()
            EYE_DCIM -> builder.addQueryParameter("custom", "1").addQueryParameter("cmd", "3015").build()
            TUNE -> builder.addPathSegment("media.config").build()
        }
        check(entry(file.id, file.size) == file)
        file.id.split('/').forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private fun entry(raw: String, size: Long?): DeviceMediaEntry? {
        var path = raw.trim().replace('\\', '/')
        if (this != TUNE) path = path.replaceFirst(Regex("^[A-Za-z]:/"), "")
        if (path.startsWith("//")) return null
        path = path.removePrefix("/")
        if (this == EYE_DCIM && !path.startsWith("DCIM/", ignoreCase = true)) path = "DCIM/100HUNTI/$path"
        if (path.length !in 1..512 || path.any { it.isISOControl() || it in ":?#%<>" || it in '\u202A'..'\u202E' ||
                it in '\u2066'..'\u2069' } || path.split('/').any { it.isBlank() || it != it.trim() || it == "." || it == ".." })
            return null
        var name = path.substringAfterLast('/')
        val ext = name.substringAfterLast('.', "").lowercase()
        val kind = when (ext) {
            "jpg", "jpeg" -> "PHOTO"
            "mp4" -> "VIDEO"
            "opus", "ogg", "wav" -> "AUDIO"
            else -> if (this == TUNE && '.' !in name && name.startsWith("video-", true)) {
                name += ".mp4"
                "VIDEO"
            } else return null
        }
        if (name.length > 255 || size == 0L) return null
        return DeviceMediaEntry(path, name, kind, size?.takeIf { it > 0 })
    }

    // Android JSONObject parses recursively. Bound nesting before handing it device data.
    private fun boundedJson(text: String): String {
        var depth = 0
        var quoted = false
        var escaped = false
        for (c in text) {
            when {
                escaped -> escaped = false
                quoted && c == '\\' -> escaped = true
                c == '"' -> quoted = !quoted
                quoted -> continue
                c == '[' || c == '{' -> require(++depth <= 32)
                c == ']' || c == '}' -> require(--depth >= 0)
                c == '/' || c == '#' || c == '\'' -> error("Nonstandard JSON")
            }
        }
        require(depth == 0 && !quoted)
        return text
    }

    fun parse(body: String): List<DeviceMediaEntry> {
        require(body.length <= MAX_MANIFEST && '\u0000' !in body)
        val items = linkedMapOf<String, DeviceMediaEntry>()
        fun add(name: String, size: Long? = null) {
            val item = entry(name, size) ?: return
            val previous = items.put(item.id, item)
            require((previous == null || previous == item) && items.size <= DeviceMediaManager.MAX_FILES)
        }
        val text = body.removePrefix("\uFEFF").trim()
        when (this) {
            EYE_T -> {
                val groups = JSONObject(boundedJson(text)).getJSONArray("info")
                for (i in 0 until groups.length()) {
                    val files = groups.getJSONObject(i).optJSONArray("files") ?: continue
                    for (j in 0 until files.length()) {
                        val item = files.getJSONObject(j)
                        add(item.getString("name"), item.optLong("size", -1L))
                    }
                }
            }
            EYE_DCIM -> {
                require(!text.contains("<!", ignoreCase = true)) // No declarations, entities or external documents.
                val reader = Xml.newPullParser()
                reader.setInput(text.reader())
                var depth = -1
                var name: String? = null
                var size: Long? = null
                while (reader.next() != XmlPullParser.END_DOCUMENT) {
                    require(reader.depth <= 32)
                    if (reader.eventType == XmlPullParser.START_TAG) {
                        if (reader.name.equals("File", true)) {
                            require(depth == -1)
                            depth = reader.depth
                            name = null
                            size = null
                        } else if (depth >= 0 && reader.depth == depth + 1) {
                            when (reader.name.uppercase()) {
                                "NAME" -> name = reader.nextText()
                                "SIZE" -> size = reader.nextText().trim().toLongOrNull()
                            }
                        }
                    } else if (reader.eventType == XmlPullParser.END_TAG && depth == reader.depth) {
                        name?.let { add(it, size) }
                        depth = -1
                    }
                }
            }
            TUNE -> {
                val content = if (text.startsWith("HTTP/", true))
                    text.replace("\r\n", "\n").substringAfter("\n\n", "").trim() else text
                val array = when {
                    content.startsWith("{") -> JSONObject(boundedJson(content)).getJSONArray("files")
                    content.startsWith("[") -> JSONArray(boundedJson(content))
                    else -> null
                }
                if (array == null) content.lineSequence().forEach { add(it) }
                else for (i in 0 until array.length()) {
                    when (val item = array.get(i)) {
                        is String -> add(item)
                        is JSONObject -> add(item.getString("name"), item.optLong("size", -1L))
                    }
                }
            }
        }
        return items.values.toList()
    }

    companion object { const val MAX_MANIFEST = 1024 * 1024 }
}
