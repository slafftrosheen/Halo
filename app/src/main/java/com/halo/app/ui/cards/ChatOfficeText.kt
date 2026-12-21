package com.halo.app.ui.cards

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** Only extract text. Never resolve external references, macros or embedded objects. */
internal fun readChatOffice(input: InputStream, deck: Boolean, checkActive: () -> Unit = {}): List<ChatSlide> {
    val slides = mutableMapOf<String, ChatSlide>()
    val order = mutableListOf<String>()
    val links = mutableMapOf<String, String>()
    val path = Regex("""ppt/slides/slide[1-9]\d{0,4}\.xml""")
    fun readPart(name: String, data: ByteArray) {
        val xml = data.toString(Charsets.UTF_8)
        require("<!DOCTYPE" !in xml && "<!ENTITY" !in xml && '\u0000' !in xml)
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setInput(xml.reader())
        val content = StringBuilder()
        val body = name == "word/document.xml" || path.matches(name)
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            checkActive()
            require(parser.depth <= 96)
            if (parser.eventType == XmlPullParser.END_TAG && parser.name == "p") content.append('\n')
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when {
                name == "ppt/presentation.xml" && parser.name == "sldId" -> {
                    val id = (0 until parser.attributeCount).first {
                        parser.getAttributeName(it) == "id" && parser.getAttributeNamespace(it).endsWith("/relationships")
                    }
                    order += parser.getAttributeValue(id)
                    require(order.size <= 64)
                }
                name == "ppt/_rels/presentation.xml.rels" && parser.name == "Relationship" -> {
                    val target = parser.getAttributeValue(null, "Target") ?: continue
                    val key = parser.getAttributeValue(null, "Id") ?: continue
                    val part = if (target.startsWith("/")) target.drop(1) else "ppt/$target"
                    if (path.matches(part) && parser.getAttributeValue(null, "TargetMode") != "External")
                        require(links.put(key, part) == null)
                }
                body -> when (parser.name) {
                    "br" -> content.append('\n')
                    "tab" -> content.append('\t')
                    "t" -> content.append(parser.nextText())
                }
            }
            require(content.length <= 262144)
        }
        if (!deck) slides[name] = ChatSlide("", listOf(content.toString().trim().take(16385)))
        else if (body) {
            val lines = content.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
            require(lines.size <= 40 && content.length <= 8192)
            slides[name] = ChatSlide(lines.firstOrNull().orEmpty(), lines.drop(1))
        }
    }
    ZipInputStream(input).use { zip ->
        var entries = 0
        var scanned = 0
        val buffer = ByteArray(8192)
        while (true) {
            val entry = zip.nextEntry ?: break
            require(++entries <= 512)
            val name = entry.name
            val wanted = if (deck) path.matches(name) || name == "ppt/presentation.xml" ||
                name == "ppt/_rels/presentation.xml.rels" else name == "word/document.xml"
            val out = if (wanted) ByteArrayOutputStream() else null
            while (true) {
                checkActive()
                val count = zip.read(buffer)
                if (count < 0) break
                scanned += count
                require(scanned <= 32 * 1024 * 1024)
                out?.write(buffer, 0, count)
                require((out?.size() ?: 0) <= 2 * 1024 * 1024)
            }
            if (out != null) {
                require(name !in slides)
                readPart(name, out.toByteArray())
                if (!deck) break
                require(slides.size <= 64)
            }
        }
    }
    if (!deck) return listOf(slides.getValue("word/document.xml"))
    require(order.isNotEmpty())
    return order.map { slides.getValue(links.getValue(it)) }
}
