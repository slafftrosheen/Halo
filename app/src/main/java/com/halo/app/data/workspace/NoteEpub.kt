package com.halo.app.data.workspace

import com.halo.app.data.notebook.InlineFormatting
import com.halo.app.data.notebook.NoteTable
import com.halo.app.data.notebook.NoteColumn
import com.halo.app.data.notebook.NoteBlock
import com.halo.app.data.notebook.NoteBlockType
import com.halo.app.data.notebook.NotebookDocument
import com.halo.app.data.notebook.isPendingDeletion
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A self-contained, reflowable reading copy. Text never becomes executable HTML or an external link. */
internal object NoteEpub {
    const val MIME = "application/epub+zip"
    val languages = listOf("und", "en", "ru", "lv", "pl")
    private const val XML = """<?xml version="1.0" encoding="UTF-8"?>"""
    private const val MAX_CHARS = 2_000_000

    internal data class Part(val type: NoteBlockType, val text: String)
    internal data class Book(val title: String, val parts: List<Part>)

    /** Keep displayed labels but never substitute an internal object id for a missing label. */
    fun project(title: String, blocks: List<NoteBlock>): Book {
        val visible = blocks.filterNot { it.isPendingDeletion() }
        require(visible.sumOf { it.text.length.toLong() } <= MAX_CHARS)
        val parts = visible.mapNotNull { block ->
            val text = when (block.type) {
                NoteBlockType.DIVIDER -> ""
                NoteBlockType.CODE -> block.text
                NoteBlockType.PARAGRAPH -> if (NoteTable.parse(block.text) != null) block.text else InlineFormatting.stripInlineMarkers(block.text)
                NoteBlockType.REFERENCE -> {
                    val value = block.text.trim()
                    val label = if (value.startsWith("[[") && value.endsWith("]]"))
                        value.drop(2).dropLast(2).substringAfter('|', "") else value
                    if (label == block.refObjectId || label == block.presentation.drawing) "" else label
                }
                else -> (if (block.type != NoteBlockType.CHECKLIST) "" else if (block.checked) "☑ " else "☐ ") +
                    InlineFormatting.stripInlineMarkers(block.text)
            }
            if (block.type == NoteBlockType.DIVIDER || text.isNotBlank()) Part(block.type, text) else null
        }
        val fallback = requireNotNull(parts.firstOrNull { it.text.isNotBlank() }).text.lineSequence()
            .first { it.isNotBlank() }.take(100)
        val heading = title.takeUnless { candidate ->
            candidate.isBlank() || candidate.trim().startsWith("[[") || visible.any { block ->
                block.type == NoteBlockType.REFERENCE && (candidate == block.refObjectId || candidate == block.presentation.drawing)
            }
        } ?: fallback
        return Book(heading, parts)
    }

    private val marker = Regex("""\[\^([1-9]\d{0,4})]""")
    private val definition = Regex("""^\[\^([1-9]\d{0,4})]:\s+""")

    fun render(note: NotebookDocument, language: String): ByteArray =
        encode(project(note.title, note.blocks), language)

    fun encode(book: Book, language: String): ByteArray {
        require(language in languages)
        val title = xml(book.title)
        val modified = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        val header = """$XML<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="$language" lang="$language"><head><title>$title</title></head><body>"""
        val nav = StringBuilder(header).append("""<nav epub:type="toc" id="toc"><h1>$title</h1><ol>""")
        val content = StringBuilder(header)
        var links = 0
        // Only link unambiguous endnotes. Unknown or repeated definitions stay literal.
        val definitions = book.parts.mapNotNull { part ->
            if (part.type == NoteBlockType.PARAGRAPH) definition.find(part.text)?.groupValues?.get(1) else null
        }.groupingBy { it }.eachCount().filterValues { it == 1 }.keys
        val references = mutableMapOf<String, Int>()
        var list: String? = null
        fun closeList() {
            list?.let { content.append("</$it>") }
            list = null
        }
        fun inline(text: String) {
            var offset = 0
            for (hit in marker.findAll(text)) {
                val key = hit.groupValues[1]
                if (key !in definitions) continue
                val count = references.getOrDefault(key, 0) + 1
                if (count > 64) continue
                references[key] = count
                content.append(xml(text.substring(offset, hit.range.first)).lines().joinToString("<br/>"))
                content.append("""<a epub:type="noteref" href="#fn$key" id="r$key-$count">[$key]</a>""")
                offset = hit.range.last + 1
            }
            content.append(xml(text.substring(offset)).lines().joinToString("<br/>"))
        }
        for ((i, part) in book.parts.withIndex()) {
            val group = when (part.type) {
                NoteBlockType.NUMBERED_LIST -> "ol"
                NoteBlockType.BULLET_LIST -> "ul"
                else -> null
            }
            if (group != list) {
                closeList()
                if (group != null) content.append("<$group>")
                list = group
            }
            val table = if (part.type == NoteBlockType.PARAGRAPH) NoteTable.parse(part.text) else null
            if (table != null) {
                content.append("""<table id="b$i" style="border-collapse:collapse;max-width:100%">""")
                for ((rowIndex, row) in table.rows.withIndex()) {
                    if (rowIndex == 0) content.append("<thead>") else if (rowIndex == 1) content.append("<tbody>")
                    content.append("<tr>")
                    for ((column, value) in row.withIndex()) {
                        val align = when (table.columns[column]) {
                            NoteColumn.CENTER -> "center"
                            NoteColumn.RIGHT -> "right"
                            else -> "left"
                        }
                        val opening = if (rowIndex == 0) "<th scope=\"col\"" else "<td"
                        content.append(opening).append(""" style="border:1px solid;padding:0.35em;text-align:$align;white-space:pre-wrap;overflow-wrap:anywhere">""")
                        content.append(xml(value)).append(if (rowIndex == 0) "</th>" else "</td>")
                    }
                    content.append("</tr>")
                    if (rowIndex == 0) content.append("</thead>")
                }
                if (table.bodyRows > 0) content.append("</tbody>")
                content.append("</table>")
                continue
            }
            val foot = if (part.type == NoteBlockType.PARAGRAPH) definition.find(part.text) else null
            if (foot != null && foot.groupValues[1] in definitions) {
                val key = foot.groupValues[1]
                content.append("""<aside epub:type="footnote" id="fn$key"><p>""")
                if (key in references) content.append("""<a href="#r$key-1">[$key] ↩</a> """)
                else content.append("[$key] ")
                content.append(xml(part.text.substring(foot.range.last + 1)).lines().joinToString("<br/>"))
                content.append("</p></aside>")
                continue
            }
            val tag = when (part.type) {
                NoteBlockType.HEADING, NoteBlockType.HEADING_2, NoteBlockType.HEADING_3 -> "h" + part.type.headingLevel
                NoteBlockType.CODE -> "pre"
                NoteBlockType.QUOTE -> "blockquote"
                NoteBlockType.DIVIDER -> { content.append("<hr/>"); continue }
                NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST -> "li"
                else -> "p"
            }
            if (part.type.isHeading) {
                links++
                nav.append("""<li><a href="text.xhtml#b$i">${xml(part.text)}</a></li>""")
            }
            content.append("""<$tag id="b$i">""")
            if (tag == "pre" || part.type == NoteBlockType.REFERENCE) content.append(xml(part.text)) else inline(part.text)
            content.append("</$tag>")
        }
        closeList()
        if (links == 0) nav.append("""<li><a href="text.xhtml">$title</a></li>""")
        nav.append("</ol></nav></body></html>")
        content.append("</body></html>")
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun put(name: String, data: String, stored: Boolean = false) {
                val bytes = data.toByteArray(Charsets.UTF_8)
                val entry = ZipEntry(name)
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.compressedSize = entry.size
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
            put("mimetype", MIME, stored = true)
            put("META-INF/container.xml", """$XML<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="Book/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            put("Book/package.opf", """$XML<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="book">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="book">urn:uuid:${UUID.randomUUID()}</dc:identifier>
                <dc:title>$title</dc:title><dc:language>$language</dc:language><meta property="dcterms:modified">$modified</meta>
                </metadata><manifest><item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/>
                <item id="text" href="text.xhtml" media-type="application/xhtml+xml"/></manifest>
                <spine><itemref idref="text"/></spine></package>""")
            put("Book/nav.xhtml", nav.toString())
            put("Book/text.xhtml", content.toString())
        }
        return output.toByteArray()
    }

    /** Validate our own five-entry projection before Workspace publishes any durable identity. */
    fun checkPackage(bytes: ByteArray) {
        require(bytes.size in 128..16_000_000)
        val remaining = mutableSetOf("mimetype", "META-INF/container.xml", "Book/package.opf", "Book/nav.xhtml", "Book/text.xhtml")
        java.util.zip.ZipInputStream(bytes.inputStream()).use { input ->
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val entry = input.nextEntry ?: break
                val first = remaining.size == 5
                require(remaining.remove(entry.name) && !entry.isDirectory)
                if (first) {
                    require(entry.name == "mimetype" && entry.method == ZipEntry.STORED && entry.size == MIME.length.toLong())
                    val label = ByteArray(MIME.length)
                    java.io.DataInputStream(input).readFully(label)
                    require(label.decodeToString() == MIME && input.read() == -1)
                } else {
                    val before = total
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(count > 0 && total <= 32_000_000L)
                    }
                    require(total > before)
                }
                input.closeEntry()
            }
        }
        check(remaining.isEmpty())
    }

    private fun xml(text: String) = buildString {
        var index = 0
        while (index < text.length) {
            val point = Character.codePointAt(text, index)
            index += Character.charCount(point)
            when (point) {
                38 -> append("&amp;")
                60 -> append("&lt;")
                62 -> append("&gt;")
                9, 10, 13, in 32..0xD7FF, in 0xE000..0xFFFD, in 0x10000..0x10FFFF -> appendCodePoint(point)
                else -> append('�')
            }
        }
    }
}
