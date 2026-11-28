package com.halo.app.study

import com.halo.app.everyday.collectors.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

internal data class StudyPublicReading(
    val title: String,
    val publisher: String,
    val url: String?,
    val excerpt: String,
    val article: SavedArticleIdentity? = null,
    val wiki: KnowledgeHit? = null,
)

internal class StudyPublicReadingSearch(
    private val wiki: OfflineKnowledge,
    private val sources: CollectorRepository,
) {
    suspend fun find(topic: String, child: Boolean): List<StudyPublicReading> = withContext(Dispatchers.IO) {
        val terms = Regex("[\\p{L}\\p{N}]+").findAll(topic.take(160)).map { it.value }
            .filter { it.length >= 2 && it.lowercase() !in guideWords }.distinct().take(8).toList()
        if (terms.isEmpty()) return@withContext emptyList()
        val query = terms.joinToString(" ")
        val wikiHits = wiki.search(query).ifEmpty {
            terms.take(3).flatMap { wiki.search(it).take(2) }
        }.filter { !child || it.pack.format == KnowledgeFormat.WIKIPEDIA }
            .distinctBy { it.entry.url }.take(6)
        val articleHits = sources.states().asSequence().flatMap { row ->
            val source = row.source
            val snapshot = row.snapshot?.takeIf {
                source.enabled && source.selected && !source.muted && (!child || source.external && source.childApproved) &&
                    it.sourceVersion == source.version
            }
            val articles = (snapshot?.payload as? CollectorPayload.Articles)?.items.orEmpty()
            articles.asSequence().mapNotNull { article ->
                val titleHits = terms.count { article.title.contains(it, ignoreCase = true) }
                val bodyHits = terms.count { article.text.contains(it, ignoreCase = true) }
                if (titleHits + bodyHits == 0 || article.text.isBlank()) return@mapNotNull null
                Triple(titleHits * 2 + bodyHits, article.publishedAt ?: Instant.MIN,
                    StudyPublicReading(article.title, article.publisher, article.url, article.text.take(1200),
                        article = SavedArticleIdentity(source.id, source.version, requireNotNull(snapshot).contentRevision, article.id)))
            }
        }.sortedWith(compareByDescending<Triple<Int, Instant, StudyPublicReading>> { it.first }
            .thenByDescending { it.second }).take(6).map { it.third }.toList()
        wikiHits.map { StudyPublicReading(it.entry.title, it.pack.publisher, it.entry.url, it.entry.text.take(1200), wiki = it) } + articleHits
    }

    suspend fun requireWiki(reading: StudyPublicReading): KnowledgeHit {
        val hit = requireNotNull(reading.wiki)
        val current = wiki.search(hit.entry.title.take(160), hit.pack.id, hit.revision)
        return requireNotNull(current.firstOrNull { it.entry.url == hit.entry.url && it.entry.title == hit.entry.title })
    }

    private companion object {
        val guideWords = setOf("want", "learn", "about", "what", "when", "where", "why", "how", "the", "this", "that",
            "teach", "help", "explain", "lesson", "some", "does", "can", "with", "from", "and", "are")
    }
}
