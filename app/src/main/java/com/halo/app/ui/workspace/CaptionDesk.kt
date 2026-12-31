package com.halo.app.ui.workspace

import androidx.compose.runtime.*
import androidx.compose.ui.text.input.TextFieldValue
import com.halo.app.cross.Cue
import com.halo.app.cross.cueClock
import com.halo.app.data.workspace.*

internal enum class CaptionPage { TRACK, CUE, LOAD, EXPORT }

internal data class CaptionInput(val track: VideoCaptions, val ref: WorkspaceFileVersion?, val name: String?)

internal class CaptionLine(val index: Int?, val original: Cue) {
    var start by mutableStateOf(cueClock(original.startMs))
    var end by mutableStateOf(cueClock(original.endMs))
    var text by mutableStateOf(TextFieldValue(original.words))
    var deleting by mutableStateOf(false)
    fun value(): Cue? {
        val first = captionTime(start) ?: return null
        val last = captionTime(end) ?: return null
        return Cue(first, last, text.text)
    }
    fun nudge(delta: Long, duration: Int) {
        val line = value() ?: return
        if (line.startMs + delta < 0 || line.endMs + delta > duration) return
        start = cueClock(line.startMs + delta)
        end = cueClock(line.endMs + delta)
    }
}

/** Lives on one exact video session, never in the saved-state bundle or assistant history.
 * Keep the import identity with each undo step so a revised file cannot stand in for the original. */
@Stable
internal class CaptionDesk(duration: Int) {
    private val undo = mutableStateListOf<CaptionInput>()
    private val redo = mutableStateListOf<CaptionInput>()
    var input by mutableStateOf(CaptionInput(VideoCaptions(duration, emptyList()), null, null))
        private set
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    var page by mutableStateOf(CaptionPage.TRACK)
    var draft by mutableStateOf<CaptionLine?>(null)
    var pasted by mutableStateOf("")
    var pending by mutableStateOf<CaptionInput?>(null)
    var readFailed by mutableStateOf(false)
    var query by mutableStateOf("")
    var shift by mutableStateOf("")
    var shiftOpen by mutableStateOf(false)
    var format by mutableStateOf(VideoCaptionFormat.SRT)
    var boundary by mutableStateOf(false)
    var saved by mutableStateOf<WorkspaceFile?>(null)
    var exportStarted by mutableStateOf(false)
    var leaving by mutableStateOf(false)
    var opening by mutableStateOf<WorkspaceFile?>(null)
    var savedInput by mutableStateOf<CaptionInput?>(null)
    val unsaved get() = input != savedInput && (input.track.cues.isNotEmpty() || canUndo)
    fun begin(index: Int?, cue: Cue) {
        draft = CaptionLine(index, cue)
        page = CaptionPage.CUE
    }
    fun replace(next: CaptionInput) {
        if (next != input) {
            if (undo.size == 16) undo.removeAt(0)
            undo.add(input)
            redo.clear()
            move(next)
        }
        back()
    }
    fun edit(track: VideoCaptions) = replace(input.copy(track = track))
    fun history(forward: Boolean) {
        val from = if (forward) redo else undo
        if (from.isEmpty()) return
        (if (forward) undo else redo).add(input)
        move(from.removeAt(from.lastIndex))
    }
    private fun move(next: CaptionInput) {
        input = next
        saved = null
        query = ""
        shift = ""
        shiftOpen = false
        boundary = false
    }
    fun back() {
        draft = null
        pending = null
        pasted = ""
        readFailed = false
        exportStarted = false
        page = CaptionPage.TRACK
    }
}
