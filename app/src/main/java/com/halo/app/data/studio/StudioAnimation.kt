package com.halo.app.data.studio

import com.halo.sdk.runtime.ink.InkCodec
import com.halo.sdk.runtime.ink.InkDocument
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32

internal data class StudioAnimation(val group: StudioGroup, val frames: List<StudioLayer>) {
    val durationMs get() = frames.sumOf { it.frameTicks } * 1000 / group.fps
}

/** Start a timeline from one layer, or add an exposure directly after a frame in an existing
 * animation. A blank drawing always covers the page and has no inherited crop or source. */
internal fun StudioDocument.insertFrame(edit: StudioStackEdit.AddFrame): StudioDocument {
    val source = layers.single { it.id == edit.after }
    val series = source.group
    require(layers.size < StudioDocument.MAX_LAYERS && layers.none { it.id == edit.resultId })
    require(!source.editLocked && source.visible && source.opacity > 0)
    require(source.clipTo == null && layers.none { it.clipTo == source.id })
    if (series == null) require(!edit.seriesName.isNullOrBlank())
    else require(edit.seriesName == null && series.visible && series.cel != null)
    val frame = if (edit.duplicate) source.copy(id = edit.resultId, name = edit.name, group = null)
    else StudioLayer(id = edit.resultId, name = edit.name, kind = StudioLayerKind.INK,
        color = if (source.kind == StudioLayerKind.INK) source.color else 0xff18203a.toInt(),
        strokeWidth = if (source.kind == StudioLayerKind.INK) source.strokeWidth else 5,
        pencil = source.pencil, symmetry = source.symmetry,
        ink = InkCodec.encode(InkDocument(aspectMilli = (width * 1000 / height).takeIf { it in 125..8000 } ?: 0)))
    val withFrame = applyStack(StudioStackEdit.Insert(source.id, frame))
    val grouped = if (series != null) withFrame else withFrame.applyStack(
        StudioStackEdit.Group(listOf(source.id, frame.id), requireNotNull(edit.seriesName), edit.seriesId))
    return grouped.applyStack(StudioStackEdit.Frames(series?.id ?: edit.seriesId, frame.id, series?.onion ?: 220,
        series?.fps ?: 6))
}

/** One unambiguous strip. Non-animated groups and the rest of the artwork stay in every frame. */
internal fun StudioDocument.animation(): StudioAnimation? {
    val animated = layers.mapNotNull { it.group }.distinctBy { it.id }.filter { it.visible && it.cel != null }
    val selected = layers.firstOrNull { it.id == selectedLayerId }?.group
    val group = animated.firstOrNull { it.id == selected?.id } ?: animated.singleOrNull() ?: return null
    val frames = members(group).filter { it.visible && it.opacity > 0 }
    val (w, h) = rasterBounds(false)
    if (frames.size < 2 || frames.size * w.toLong() * h > 48_000_000L) return null
    return StudioAnimation(group, frames)
}

/** Reuse Android's PNG encoder, preserving full frame alpha. SOURCE replaces the entire previous
 * frame, so erasure and transparent pixels do not turn into trails. No guide layers are exported. */
internal suspend fun StudioRenderer.animate(document: StudioDocument, verify: () -> Unit): ByteArray {
    val animation = requireNotNull(document.animation())
    val sources = LayerReader()
    val result = StudioLimitedBuffer()
    val file = DataOutputStream(result)
    val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    file.write(signature)
    var sequence = 0
    var expected: ByteArray? = null
    fun chunk(type: String, data: ByteArray, numbered: Boolean = false) {
        val id = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32()
        file.writeInt(data.size + if (numbered) 4 else 0)
        file.write(id); crc.update(id)
        if (numbered) {
            val prefix = ByteBuffer.allocate(4).putInt(sequence++).array()
            file.write(prefix); crc.update(prefix)
        }
        file.write(data); crc.update(data)
        file.writeInt(crc.value.toInt())
    }
    for ((index, frame) in animation.frames.withIndex()) {
        verify()
        val snapshot = document.frameView(animation.group, frame.id)
        val png = renderWithSources(snapshot, false, sources).using { bitmap ->
            bitmap.setHasAlpha(true)
            bitmap.studioPng()
        }
        val buffer = ByteBuffer.wrap(png)
        require(ByteArray(8).also { buffer.get(it) }.contentEquals(signature))
        var header = false
        var pixels = false
        var done = false
        while (buffer.remaining() >= 12) {
            val length = buffer.int
            require(length in 0..(buffer.remaining() - 8))
            val kind = String(ByteArray(4).also { buffer.get(it) }, Charsets.US_ASCII)
            val payload = ByteArray(length).also { buffer.get(it) }
            val crc = buffer.int
            require(crc == CRC32().apply { update(png, buffer.position() - length - 8, length + 4) }.value.toInt())
            when (kind) {
                "IHDR" -> {
                    require(!header && length == 13 && payload[9].toInt() in setOf(2, 6))
                    if (index == 0) {
                        expected = payload
                        chunk("IHDR", payload)
                        chunk("acTL", ByteBuffer.allocate(8).putInt(animation.frames.size).putInt(0).array())
                    } else require(payload.contentEquals(requireNotNull(expected)))
                    val info = ByteBuffer.allocate(22).put(payload, 0, 8).putInt(0).putInt(0)
                        .putShort(frame.frameTicks.toShort()).putShort(animation.group.fps.toShort()).put(0).put(0)
                    chunk("fcTL", info.array(), numbered = true)
                    header = true
                }
                "IDAT" -> {
                    require(header)
                    if (index == 0) chunk(kind, payload) else chunk("fdAT", payload, numbered = true)
                    pixels = true
                }
                "IEND" -> { require(!buffer.hasRemaining()); done = true }
            }
        }
        require(header && pixels && done)
    }
    chunk("IEND", ByteArray(0))
    val bytes = result.toByteArray()
    val reopened = StudioFrameFile.read(bytes, verify)
    check(reopened.fps == animation.group.fps && reopened.holds == animation.frames.map { it.frameTicks })
    return bytes
}
