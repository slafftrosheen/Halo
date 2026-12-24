package com.halo.app.wasm

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class ProjectMatch(val path: String, val line: Int, val start: Int, val snippet: String)
internal data class ProjectHits(val hits: List<ProjectMatch>, val skipped: Int, val truncated: Boolean)

/** Search the same allowlisted sources the editor can open, without building a persistent index. */
internal suspend fun ProjectStore.findIn(
    folder: ProjectStore.Folder, files: List<String>, query: String, exact: Boolean, allowed: () -> Boolean
): ProjectHits {
    require(query.isNotBlank() && query.length <= 120)
    val hits = mutableListOf<ProjectMatch>()
    var skipped = 0
    for (path in files) {
        currentCoroutineContext().ensureActive()
        check(allowed())
        val source = try { open(folder, path).text }
        catch (_: java.io.IOException) { skipped++; continue }
        catch (_: IllegalArgumentException) { skipped++; continue }
        var offset = 0
        for ((line, value) in source.splitToSequence('\n').withIndex()) {
            val at = value.indexOf(query, ignoreCase = !exact)
            if (at >= 0) {
                if (hits.size == 120) return ProjectHits(hits, skipped, true)
                hits += ProjectMatch(path, line + 1, offset + at, value.drop((at - 36).coerceAtLeast(0)).take(156))
            }
            offset += value.length + 1
        }
    }
    check(allowed())
    return ProjectHits(hits, skipped, false)
}

internal data class LineChange(val old: Int?, val new: Int?, val value: String)

/** Match equal lines, including trailing empty lines. Large unmatched regions use a whole-range replacement. */
internal fun changedLines(before: String, after: String): List<LineChange> {
    require(before.length <= 65536 && after.length <= 65536)
    if (before == after) return emptyList()
    val a = if (before.isEmpty()) emptyList() else before.split('\n')
    val b = if (after.isEmpty()) emptyList() else after.split('\n')
    var i = 0
    var m = a.size
    var n = b.size
    while (i < minOf(m, n) && a[i] == b[i]) i++
    var j = i
    while (m > i && n > j && a[m-1] == b[n-1]) { m--; n-- }
    val start = i
    val width = n - start + 1
    val cells = (m - start + 1L) * width
    val grid = if (cells <= 600000L) IntArray(cells.toInt()) else null
    fun index(x: Int, y: Int) = (x - start) * width + y - start
    if (grid != null) {
        for (x in m - 1 downTo i) for (y in n - 1 downTo j) {
            grid[index(x,y)] = if (a[x] == b[y]) 1 + grid[index(x+1,y+1)]
                else maxOf(grid[index(x+1,y)], grid[index(x,y+1)])
        }
    }
    return buildList {
        while (i < m || j < n) {
            if (i < m && j < n && a[i] == b[j]) { i++; j++ }
            else if (i < m && (j == n || grid == null || grid[index(i+1,j)] >= grid[index(i,j+1)])) {
                add(LineChange(i + 1, null, a[i++]))
            } else add(LineChange(null, j + 1, b[j++]))
        }
    }
}
