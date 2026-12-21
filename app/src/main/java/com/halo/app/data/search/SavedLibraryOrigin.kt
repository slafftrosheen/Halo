package com.halo.app.data.search

import com.halo.app.BuildConfig
import com.halo.app.data.workspace.MeasureReading
import com.halo.app.data.workspace.WorkspaceFileEntity

private val captureRoot = "content://${BuildConfig.APPLICATION_ID}.captures/workspace-owned/"

/** Source tags come from the saving owner, never from a title, body, or user-chosen filename. */
internal enum class SavedLibraryOrigin(
    val noteSources: List<String> = emptyList(),
    val filePrefix: String? = null,
) {
    CALCULATOR(listOf("halo-ask-calc", "halo-calc")),
    TRANSLATE(listOf("halo-ask-translate", "halo-translate")),
    SCAN(listOf("halo-ask-scan", "halo-scan"), captureRoot + "scan-staging/"),
    RECORD(listOf("halo-ask-record", "halo-record"), captureRoot + "record-staging/"),
    MEASURE(listOf("halo-ask-measure"), MeasureReading.SOURCE_PREFIX),
    MAPS(listOf("halo-maps-place")),
    SHEETS,
    STUDIO,
    CANVAS,
    NOTE;

    companion object {
        private val scanFile = Regex("""(?:paper|translation)-[\w-]+\.pdf""")
        private val recordFile = Regex("""voice-[\w-]+\.wav""")

        fun note(sourceId: String?): SavedLibraryOrigin =
            sourceId?.let { id -> entries.firstOrNull { id in it.noteSources } } ?: NOTE

        /** Same owned, app-authority staging provenance as the Library. Only disclose file metadata. */
        fun capture(sourceId: String?, file: WorkspaceFileEntity?): SavedLibraryOrigin? {
            if (sourceId == null || file == null || file.ownership != "HALO_OWNED") return null
            fun staged(origin: SavedLibraryOrigin, pattern: Regex): Boolean {
                val prefix = origin.filePrefix ?: return false
                return sourceId.startsWith(prefix) && pattern.matches(sourceId.substring(prefix.length))
            }
            return when {
                file.mimeType == "application/pdf" && staged(SCAN, scanFile) -> SCAN
                file.mimeType == "audio/wav" && staged(RECORD, recordFile) -> RECORD
                else -> null
            }
        }
    }
}
