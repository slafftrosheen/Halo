package com.halo.app.ui.toolkit

import android.graphics.Bitmap
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

internal const val MAX_REVIEWED_SCAN_TEXT = 16_000

internal data class ScanPaperText(val text: String, val unreadablePages: Int, val truncated: Boolean,
    val suggestedTitle: String = "")

/** One immutable paper revision. UI and local tool calls use the same recognizer. */
internal class ScanPaperTextDraft(
    val pages: List<Bitmap>,
    private val validate: () -> Unit,
    private val heading: (Int) -> String,
    private val unreadable: String,
) {
    val token: String = UUID.randomUUID().toString()
    val revision: Long = 1

    suspend fun read(onPage: (Int) -> Unit = {}): ScanPaperText {
        checkCurrent()
        val results = pages.mapIndexed { index, page ->
            checkCurrent()
            onPage(index + 1)
            try {
                scanFrameText(page).toScanTranscription()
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
        check(ScanPaperTextSessions.current === this)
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
