package com.halo.sdk.runtime.wearables.frame

/** Short reviewed pages. Text is data: only decimal byte escapes reach the literal. */
object FrameReadout {
    private const val BYTES = 16
    private fun valid(c: Char) = c in ' '..'~' || c in '\u00a1'..'\u024f' && c != '\u00ad' || c in '\u0400'..'\u04ff'

    fun pages(text: String): List<String> {
        val normalized = text.trim().replace(Regex("\\s+"), " ")
        if (normalized.isEmpty() || normalized.length > 500 || !normalized.all(::valid)) return emptyList()
        val pages = mutableListOf<String>()
        var remaining = normalized
        while (remaining.isNotEmpty()) {
            var end = minOf(BYTES, remaining.length)
            while (remaining.take(end).toByteArray().size > BYTES) end--
            if (end < remaining.length && remaining[end] != ' ') {
                val space = remaining.lastIndexOf(' ', end)
                if (space > 0) end = space
            }
            pages += remaining.take(end).trimEnd()
            remaining = remaining.drop(end).trimStart()
        }
        return pages
    }

    internal fun draw(page: String): FramePhoto.Exchange {
        require(page.isNotBlank() && page.length <= BYTES && page.all(::valid))
        val bytes = page.toByteArray(Charsets.UTF_8)
        require(bytes.size <= BYTES)
        val literal = bytes.joinToString("") { "\\" + (it.toInt() and 255).toString().padStart(3, '0') }
        return FramePhoto.Exchange("frame.display.text('$literal',20,174);frame.display.show()", draw = true)
    }

    internal fun clear() = FramePhoto.Exchange("frame.display.show()", draw = true)
}
