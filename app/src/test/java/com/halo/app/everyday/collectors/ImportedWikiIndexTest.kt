package com.halo.app.everyday.collectors

import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ImportedWikiIndexTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun indexesArticlesFromCompressedDumpsAndKeepsPublishedRevisionAfterFailure() = runTest {
        val files = folder.newFolder()
        val index = ImportedWikiIndex(files)
        val xml = """
            <mediawiki xmlns="http://www.mediawiki.org/xml/export-0.11/">
              <siteinfo><base>https://en.wikipedia.org/wiki/Main_Page</base></siteinfo>
              <page><title>Shadow</title><ns>0</ns><revision><text>
                '''Shadow''' is a dark area where light is blocked by an object. [[Optics|Light]] travels.
                &lt;ref&gt;Hidden reference&lt;/ref&gt;
              </text></revision></page>
              <page><title>Talk:Shadow</title><ns>1</ns><revision><text>Only discussion.</text></revision></page>
              <page><title>Redirect to shadow</title><ns>0</ns><redirect title="Shadow"/>
                <revision><text>#REDIRECT [[Shadow]]</text></revision></page>
            </mediawiki>
        """.trimIndent().toByteArray()
        val gzip = ByteArrayOutputStream().also { buffer -> GZIPOutputStream(buffer).use { it.write(xml) } }
        assertEquals(1, index.import({ gzip.toByteArray().inputStream() }, {}))
        val reopened = ImportedWikiIndex(files)
        val first = reopened.search("shadow").single()
        assertEquals("Shadow", first.entry.title)
        assertEquals("https://en.wikipedia.org/wiki/Shadow", first.entry.url)
        assertTrue(first.entry.text.contains("Light travels"))
        assertFalse(first.entry.text.contains("Hidden reference"))
        val bzip = ByteArrayOutputStream().also { buffer -> BZip2CompressorOutputStream(buffer).use { it.write(xml) } }
        assertEquals(1, index.import({ bzip.toByteArray().inputStream() }, {}))
        val second = reopened.search("shadow").single()
        assertNotEquals(first.revision, second.revision)
        assertTrue(runCatching { reopened.search("shadow", first.revision) }.isFailure)
        assertTrue(runCatching { index.import({ "<other/>".byteInputStream() }, {}) }.isFailure)
        assertEquals(second, reopened.search("shadow", second.revision).single())
    }
}
