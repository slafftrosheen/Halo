package com.halo.app.everyday.collectors

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.UUID
import java.util.zip.GZIPInputStream

/** One replaceable local index. Parse into a separate database so an interrupted import leaves the previous one readable. */
internal class ImportedWikiIndex(private val directory: File) {
    private val mutex = Mutex()
    private val file get() = File(directory, "wiki-import.sqlite")
    fun isAvailable(): Boolean = file.isFile

    suspend fun import(open: () -> InputStream, verify: () -> Unit): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            verify()
            val owner = currentCoroutineContext()
            check(directory.isDirectory || directory.mkdirs())
            val staging = File(directory, "wiki-import-staging.sqlite")
            SQLiteDatabase.deleteDatabase(staging)
            try {
                val count = SQLiteDatabase.openOrCreateDatabase(staging, null).use { db ->
                    db.execSQL("CREATE VIRTUAL TABLE articles USING fts4(title, body, url, notindexed=url, tokenize=unicode61)")
                    db.execSQL("CREATE TABLE snapshot (revision TEXT, retrieved TEXT)")
                    db.execSQL("INSERT INTO snapshot VALUES (?, ?)", arrayOf(UUID.randomUUID().toString(), Instant.now().toString()))
                    db.beginTransaction()
                    try {
                        db.compileStatement("INSERT INTO articles VALUES (?, ?, ?)").use { insert ->
                            openWikiXml(open()).use { input ->
                                readWikiPages(input) { title, text, url ->
                                    owner.ensureActive()
                                    insert.addArticle(title, text, url)
                                }
                            }.also {
                                require(it > 0) { "No readable Wikipedia articles in the dump" }
                                db.setTransactionSuccessful()
                            }
                        }
                    } finally { db.endTransaction() }
                }
                owner.ensureActive()
                verify()
                Files.move(staging.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                count
            } finally { SQLiteDatabase.deleteDatabase(staging) }
        }
    }

    suspend fun search(query: String, revision: String? = null): List<KnowledgeHit> = withContext(Dispatchers.IO) {
        val terms = Regex("[\\p{L}\\p{N}]+").findAll(query.take(160)).map { it.value }.take(12).toList()
        if (terms.isEmpty() || !file.isFile) return@withContext emptyList()
        val match = terms.joinToString(" ") { "\"$it\"" }
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val (currentRevision, retrieved) = db.rawQuery("SELECT revision, retrieved FROM snapshot", null).use {
                check(it.moveToFirst())
                it.getString(0) to it.getString(1)
            }
            require(revision == null || revision == currentRevision) { "Wiki dump changed" }
            db.rawQuery("SELECT title, body, url FROM articles WHERE articles MATCH ? " +
                "ORDER BY CASE WHEN title = ? COLLATE NOCASE THEN 0 ELSE 1 END, length(title), title LIMIT 12",
                arrayOf(match, query.trim())).use { rows ->
                buildList {
                    while (rows.moveToNext()) add(KnowledgeHit(IMPORTED_WIKI_PACK, currentRevision, retrieved,
                        KnowledgeEntry(rows.getString(0), rows.getString(1), rows.getString(2))))
                }
            }
        }
    }

    private fun SQLiteStatement.addArticle(title: String, text: String, url: String) {
        bindString(1, title)
        bindString(2, text)
        bindString(3, url)
        executeInsert()
        clearBindings()
    }
}

internal val IMPORTED_WIKI_PACK = KnowledgePack("imported-wikipedia", "Imported Wikipedia dump", "Wikipedia",
    "https://www.wikipedia.org/", KnowledgeFormat.WIKIPEDIA)

private fun openWikiXml(input: InputStream): InputStream {
    val buffered = BufferedInputStream(input)
    return try {
        buffered.mark(4)
        val first = buffered.read()
        val second = buffered.read()
        val third = buffered.read()
        buffered.reset()
        when {
            first == 0x1f && second == 0x8b -> GZIPInputStream(buffered)
            first == 'B'.code && second == 'Z'.code && third == 'h'.code -> BZip2CompressorInputStream(buffered, true)
            else -> buffered
        }
    } catch (error: Exception) { buffered.close(); throw error }
}

internal fun readWikiPages(input: InputStream, save: (String, String, String) -> Unit): Int {
    val xml = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        setInput(input, null)
        while (nextToken() != XmlPullParser.START_TAG) {
            require(eventType != XmlPullParser.END_DOCUMENT && eventType != XmlPullParser.DOCDECL)
        }
    }
    require(xml.name == "mediawiki") { "Choose a MediaWiki XML dump" }
    var host: String? = null
    var title = ""
    var content = ""
    var namespace = -1
    var redirected = false
    var count = 0
    while (xml.nextToken() != XmlPullParser.END_DOCUMENT) {
        when (xml.eventType) {
            XmlPullParser.DOCDECL -> error("Unexpected document declaration")
            XmlPullParser.START_TAG -> when {
                xml.name == "base" && xml.depth == 3 -> host = runCatching {
                    java.net.URI(xml.nextText()).host?.lowercase(java.util.Locale.ROOT)
                        ?.takeIf { it.endsWith(".wikipedia.org") }
                }.getOrNull()
                xml.name == "page" && xml.depth == 2 -> { title = ""; content = ""; namespace = -1; redirected = false }
                xml.name == "title" && xml.depth == 3 -> title = xml.nextText().trim().take(300)
                xml.name == "ns" && xml.depth == 3 -> namespace = xml.nextText().trim().toIntOrNull() ?: -1
                xml.name == "redirect" && xml.depth == 3 -> redirected = true
                xml.name == "text" && xml.depth >= 4 && namespace == 0 && !redirected -> {
                    val depth = xml.depth
                    val text = StringBuilder()
                    while (xml.nextToken() != XmlPullParser.END_DOCUMENT) {
                        if (xml.eventType == XmlPullParser.END_TAG && xml.depth == depth) break
                        require(xml.eventType != XmlPullParser.DOCDECL)
                        if (xml.eventType in setOf(XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF))
                            text.append(xml.text.orEmpty().take((24_000 - text.length).coerceAtLeast(0)))
                    }
                    content = wikiArticleExcerpt(text.toString())
                }
            }
            XmlPullParser.END_TAG -> if (xml.name == "page" && xml.depth == 2 && title.isNotBlank() &&
                namespace == 0 && !redirected && content.isNotBlank()) {
                val domain = requireNotNull(host) { "Expected a Wikipedia XML export with a publisher link" }
                save(title, content, "https://$domain/wiki/" + android.net.Uri.encode(title.replace(' ', '_')))
                count++
            }
        }
    }
    return count
}

private fun wikiArticleExcerpt(wikitext: String): String = wikitext
    .replace(Regex("(?is)<!--.*?-->|<ref\\b[^>]*?/>|<ref\\b[^>]*>.*?</ref>|<[^>]+>"), " ")
    .replace(Regex("\\[\\[(?:File|Image|Category):[^]]*]]", RegexOption.IGNORE_CASE), " ")
    .replace(Regex("\\{\\{[^{}]{0,3000}\\}\\}"), " ")
    .replace(Regex("\\[\\[(?:[^\\]|]+\\|)?([^\\]]+)\\]\\]"), "$1")
    .replace(Regex("'{2,}|={2,}"), "")
    .trim().take(20_000)
