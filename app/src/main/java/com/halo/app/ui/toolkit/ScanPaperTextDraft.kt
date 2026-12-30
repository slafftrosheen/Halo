package com.halo.app.ui.toolkit

import android.graphics.Bitmap
import android.graphics.Rect
import com.halo.app.cross.privateLine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

internal const val MAX_REVIEWED_SCAN_TEXT = 16_000

internal data class ScanPaperText(val text: String, val unreadablePages: Int, val truncated: Boolean,
    val suggestedTitle: String = "")

internal data class PagePrivacy(val boxes: List<Rect>, val unreadable: Boolean, val missedLocations: Int)

internal fun locatePrivateLines(lines: List<HaloScanLine>, width: Int, height: Int): PagePrivacy {
    require(width > 0 && height > 0)
    val boxes = linkedSetOf<Rect>()
    var missed = 0
    for (line in lines) {
        if (!privateLine(line.text)) continue
        val rect = line.position?.let { Rect(it) }
        if (rect == null || rect.isEmpty || !rect.intersect(0,0,width,height)) {
            missed++
            continue
        }
        rect.inset(-6,-6)
        rect.intersect(0,0,width,height)
        if (boxes.size < 80 || rect in boxes) boxes.add(rect) else missed++
    }
    return PagePrivacy(boxes.toList(),lines.none { it.text.isNotBlank() },missed)
}

/** One immutable paper revision. UI and local tool calls use the same recognizer. */
internal class ScanPaperTextDraft(
    val pages: List<Bitmap>,
    private val validate: () -> Unit,
    private val heading: (Int) -> String,
    private val unreadable: String,
    // Files can request local mask suggestions without becoming the current Scan voice source.
    private val filePrivacyGuard: (suspend () -> Unit)? = null,
) {
    val token: String = UUID.randomUUID().toString()
    val revision: Long = 1

    private val privacyLock = Mutex()
    private var locations: List<PagePrivacy>? = null
    private val generations = pages.map { it.generationId }

    fun unchanged() = pages.size == generations.size && pages.indices.all {
        !pages[it].isRecycled && pages[it].generationId == generations[it]
    }

    private suspend fun checkPrivacy() {
        val file = filePrivacyGuard ?: return checkCurrent()
        coroutineContext.ensureActive()
        check(unchanged())
        validate()
        file()
    }

    // Only locations are cached. Recognized words never enter a privacy report.
    suspend fun privacy(onPage: (Int) -> Unit = {}): List<PagePrivacy> = privacyLock.withLock {
        checkPrivacy()
        locations?.let { return@withLock it }
        val checked = pages.mapIndexed { index, page ->
            checkPrivacy()
            onPage(index + 1)
            val lines = try { scanPaperFrameText(page, ::checkPrivacy) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            checkPrivacy()
            locatePrivateLines(lines,page.width,page.height)
        }
        checkPrivacy()
        if (checked.none { it.unreadable }) locations = checked
        checked
    }

    /** Corrected text is a local read operation. Saving pages and approving masks remain explicit. */
    suspend fun readPage(index: Int, recipe: ScanPageCorrection): ScanPaperText {
        checkCurrent()
        val source = pages[index]
        val corrected = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { recipe.render(source) }
        return try {
            checkCurrent()
            val text = scanPaperFrameText(corrected, ::checkCurrent).toScanTranscription()
            checkCurrent()
            assembleScanPaperText(listOf(text), { heading(index + 1) }, unreadable)
        } finally {
            if (source !== corrected) corrected.recycle()
        }
    }

    suspend fun read(onPage: (Int) -> Unit = {}): ScanPaperText {
        checkCurrent()
        val results = pages.mapIndexed { index, page ->
            checkCurrent()
            onPage(index + 1)
            try {
                scanPaperFrameText(page, ::checkCurrent).toScanTranscription()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ""
            }
        }
        checkCurrent()
        return assembleScanPaperText(results, heading, unreadable)
    }

    private suspend fun checkCurrent() {
        coroutineContext.ensureActive()
        check(filePrivacyGuard == null && ScanPaperTextSessions.current === this && unchanged())
        validate()
    }
}

/** Access is confined to Main; navigation or replacement invalidates the token. */
internal object ScanPaperTextSessions {
    var current: ScanPaperTextDraft? = null
        private set

    fun enter(draft: ScanPaperTextDraft) { current = draft }
    fun leave(draft: ScanPaperTextDraft) { if (current === draft) current = null }
}

internal fun List<HaloScanLine>.toScanTranscription(): String =
    groupBy(HaloScanLine::paragraph).values.joinToString("\n\n") { lines -> lines.joinToString("\n") { it.text } }

internal fun assembleScanPaperText(pages: List<String>, heading: (Int) -> String, unreadable: String): ScanPaperText {
    val missed = pages.count(String::isBlank)
    if (missed == pages.size) return ScanPaperText("", missed, false)
    val combined = pages.mapIndexed { index, text -> "${heading(index + 1)}\n${text.ifBlank { unreadable }}" }
        .joinToString("\n\n")
    val capped = combined.take(MAX_REVIEWED_SCAN_TEXT)
    return ScanPaperText(capped.dropLast(if (capped.lastOrNull()?.isHighSurrogate() == true) 1 else 0),
        missed, combined.length > MAX_REVIEWED_SCAN_TEXT, pages.firstNotNullOfOrNull { scanNoteTitle(it) }.orEmpty())
}

internal const val MAX_SCAN_NOTE_TITLE = 100

internal fun scanNoteTitle(text: String): String? = text.lineSequence()
    .map(String::trim)
    .firstOrNull { it.isNotBlank() && !it.equals("[illegible]", ignoreCase = true) }
    ?.take(MAX_SCAN_NOTE_TITLE)
    ?.trimEnd { it.isHighSurrogate() }
