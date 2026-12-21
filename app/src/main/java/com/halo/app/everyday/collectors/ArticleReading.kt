package com.halo.app.everyday.collectors

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

/** Text nodes only, after the extractor has removed active markup and hidden elements. */
internal fun articlePlainText(root: Element): String {
    val output = StringBuilder()
    var metadataDepth = 0
    fun metadata(node: Element) = node.normalName() in metadataElements ||
        node.attr("itemprop") in metadataProperties || node.hasClass("byline")
    fun boundary(node: Element) {
        when {
            node.isBlock || node.normalName() == "br" -> output.append('\n')
            metadataDepth > 0 && node.normalName() in metadataInline -> output.append(' ')
        }
    }
    NodeTraversor.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) {
            when (node) {
                is TextNode -> output.append(node.wholeText)
                is Element -> {
                    if (metadata(node)) metadataDepth++
                    boundary(node)
                }
            }
        }

        override fun tail(node: Node, depth: Int) {
            if (node is Element) {
                boundary(node)
                if (metadata(node)) metadataDepth--
            }
        }
    }, root)
    return output.toString().replace(Regex("[\\p{Cc}&&[^\\n\\t]]"), "")
        .replace(Regex("[ \\t\\u00a0]+"), " ")
        .replace(Regex(" *\\n *"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n").trim()
}

private val metadataElements = setOf("header", "figcaption", "address", "time")
private val metadataProperties = setOf("author", "datePublished", "dateModified", "copyrightHolder")
private val metadataInline = setOf("a", "span", "time", "strong", "b")
private val metadataStart = Regex("^(?:Image (?:source|caption),|By(?=\\p{Lu}|\\s)|(?:Published|Updated)(?=\\d|\\s))")
private val joinedCredit = Regex("(?<=[\\p{L}\\p{N}])(?=Image (?:source|caption),)")
private val joinedAuthor = Regex("(?<=[\\p{L}\\p{N}])By(?=\\p{Lu}|\\s+\\p{Lu})")
private val joinedName = Regex("(?<!\\p{L})By(?=\\p{Lu})")
private val joinedRole = Regex("(?<=\\p{Ll})(?=(?:International |Senior |Chief |Business |Technology |Political |Health |Science |Correspondent\\b|Reporter\\b))")
private val joinedDate = Regex("(Published|Updated)(?=\\d)")
private val joinedRelativeTime = Regex("(\\d+ (?:seconds?|minutes?|hours?|days?) ago)(?=\\p{Lu})")
private val joinedSentence = Regex("(?<=\\p{Ll})([.!?])(?=\\p{Lu}\\p{Ll}{1,18}\\s)")

/**
 * Repair presentation of old snapshots whose adjacent HTML blocks were flattened by wholeText().
 * Keep source offsets in the original UTF-16 string. Never parse already saved text as HTML.
 */
internal fun articleReadingText(text: String, title: String, firstPage: Boolean = true): String {
    if (text.isBlank()) return text
    var value = text
    if (firstPage) {
        val start = value.trimStart()
        if (title.isNotBlank() && start.startsWith(title)) {
            val after = start.drop(title.length)
            if (after.isNotBlank() && (after.startsWith('\n') || metadataStart.containsMatchIn(after.trimStart()))) {
                value = after.trimStart()
            }
        }
        // Split publisher labels only where the stored opening actually looks like a byline.
        val header = value.take(1400)
        if (metadataStart.containsMatchIn(header.trimStart()) || joinedDate.containsMatchIn(header)) {
            val repaired = header.replace(joinedCredit, "\n")
                .replace(joinedAuthor, "\nBy")
                .replace(joinedName, "By ")
                .replace(joinedRole, "\n")
                .replace(joinedDate) { "\n" + it.value + " " }
                .replace(joinedRelativeTime) { it.value + "\n\n" }
            value = repaired.trimStart() + value.drop(header.length)
        }
    }
    return joinedSentence.replace(value) { match ->
        val prefix = value.substring((match.range.first - 100).coerceAtLeast(0), match.range.first)
            .substringAfterLast(' ').substringAfterLast('\n')
        if ("://" in prefix || '@' in prefix || '.' in prefix) match.value else match.value + "\n\n"
    }
}
