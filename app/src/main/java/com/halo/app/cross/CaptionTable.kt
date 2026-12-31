package com.halo.app.cross

import java.util.Locale

internal data class Cue(val startMs: Long,val endMs: Long,val words: String)
private val timing = Regex("""((?:\d{2,4}:)?\d\d:\d\d[.,]\d{3})[ \t]+-->[ \t]+((?:\d{2,4}:)?\d\d:\d\d[.,]\d{3})(?:[ \t]+.*)?""")

private fun cueTime(clock: String,web: Boolean): Long {
    require(clock[clock.length-4] == if (web) '.' else ',')
    val parts = clock.dropLast(4).split(':').map { it.toLong() }
    require((web || parts.size == 3) && parts.takeLast(2).all { it in 0..59 })
    return parts.fold(0L) { total,n -> total*60+n }*1000 + clock.takeLast(3).toLong()
}

internal fun readCues(input: String): List<Cue> = readTimedCues(input, EXCERPT_LIMIT)

internal fun readTimedCues(input: String, limit: Int): List<Cue> {
    require(limit in 1..160_000 && input.length in 1..limit)
    val blocks = input.removePrefix("\uFEFF").replace("\r\n","\n").replace('\r','\n').trim()
        .replace(Regex("""(?m)^[ \t]+$"""),"").split(Regex("""\n{2,}"""))
    val web = blocks.first().substringBefore('\n').let { it == "WEBVTT" || it.startsWith("WEBVTT ") }
    if (web) require("-->" !in blocks.first())
    val cues = mutableListOf<Cue>()
    for (block in blocks.drop(if (web) 1 else 0)) {
        if (web && (block == "NOTE" || block.startsWith("NOTE ") || block.startsWith("NOTE\n") ||
            block.startsWith("STYLE\n") || block.startsWith("REGION\n"))) continue
        val rows = block.lines()
        val at = if ("-->" in rows.first()) 0 else 1
        require(rows.size > at+1)
        if (!web && at == 1) require(rows.first().trim().toIntOrNull() != null)
        val match = requireNotNull(timing.matchEntire(rows[at].trim()))
        val start = cueTime(match.groupValues[1],web)
        val end = cueTime(match.groupValues[2],web)
        require(end > start && cues.size < 999)
        val line = rows.drop(at+1).joinToString("\n")
        require("-->" !in line && line.isNotBlank())
        val words = if (web) line.replace("&lt;","<").replace("&gt;",">").replace("&amp;","&") else line
        cues.add(Cue(start,end,words))
    }
    return cues.also { require(it.isNotEmpty()) }
}

internal fun cueClock(ms: Long): String = String.format(Locale.ROOT,"%02d:%02d:%02d.%03d",
    ms/3600000,ms/60000%60,ms/1000%60,ms%1000)

internal fun cueGrid(cues: List<Cue>) = DataGrid(listOf("Start","End","Duration ms","Text"),
    cues.map { listOf(cueClock(it.startMs),cueClock(it.endMs),(it.endMs-it.startMs).toString(),it.words) })
