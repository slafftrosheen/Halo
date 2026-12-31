package com.halo.app.ui.screens.notebook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.halo.app.cross.ImageOnlyPdf
import com.halo.app.data.notebook.*
import com.halo.app.data.studio.StudioService
import com.halo.app.data.workspace.NoteAttachment
import com.halo.app.data.workspace.WorkspaceFileAvailability
import com.halo.app.ui.toolkit.SCAN_PAGE_LIMIT
import com.halo.sdk.runtime.ink.InkCodec
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class CanvasPrintPage(val frame: CanvasNode, val cards: List<CanvasNode>)

internal fun canvasPrintFrames(state: CanvasEditorUiState) =
    state.nodes.filter { it.type == CanvasNodeType.FRAME }.sortedBy { it.zIndex }

internal fun canvasPrintPages(state: CanvasEditorUiState, order: List<String>): List<CanvasPrintPage> {
    require(order.size in 1..SCAN_PAGE_LIMIT && order.distinct().size == order.size)
    val frames = canvasPrintFrames(state).associateBy { it.id }
    return order.map { id ->
        val frame = requireNotNull(frames[id])
        require(frame.width > 0 && frame.height > 0 && frame.width.isFinite() && frame.height.isFinite())
        CanvasPrintPage(frame, if (frame.refObjectId == null) frame.pageCards(state.nodes) else emptyList())
    }
}

internal data class CanvasPrintTicket(
    val version: String,
    val board: CanvasEditorUiState,
    val sources: Map<String, String>,
    val pages: List<CanvasPrintPage>,
    val images: Boolean,
    val connectors: Boolean,
    val resolution: Int,
    val linkStyle: CanvasLinkStyle = CanvasLinkStyle.STRAIGHT,
    val linkLabels: Boolean = false,
    val posters: Map<String, StudioService.PosterPage> = emptyMap(),
) {
    init {
        require(resolution in setOf(1080, 1920, 2560))
        require(pages.filter { it.frame.refObjectId != null }.map { it.frame.id }.toSet() == posters.keys)
        require(posters.values.all { page ->
            page.frame.canvasVersion == version && pages.any {
                it.frame.id == page.frame.nodeId && it.frame.refObjectId == page.projectId && it.cards.isEmpty()
            }
        })
    }
    val dependencies = sources.keys + posters.values.flatMap { listOf(it.projectId) + it.sources.map { file -> file.objectId } }
    val originals: Set<Uri> = sources.keys.mapNotNull { board.files[it]?.uri }.toSet()
    fun current(live: CanvasEditorUiState) = live.saveState == CanvasSaveState.SAVED && live.canEditBoard() &&
        live.nodes == board.nodes && live.edges == board.edges &&
        sources.keys.all { live.images[it] == board.images[it] && live.files[it] == board.files[it] }
}

internal fun CanvasEditorUiState.printablePreview(id: String): Boolean {
    val file = files[id]
    return (file != null && file.isCanvasVisualSource() && file.availability == WorkspaceFileAvailability.OWNED_LOCAL &&
        !file.version.isNullOrBlank()) || images[id]?.storageType == "MANAGED_FILE"
}

internal suspend fun CanvasPrintTicket.render(
    context: Context, attachment: suspend (NoteAttachment) -> ByteArray, archive: Boolean = false,
    studio: suspend (StudioService.PosterPage) -> Bitmap = { error("Studio unavailable") },
    guard: suspend () -> Unit,
): ByteArray = withContext(Dispatchers.IO) {
    val bytes = ImageOnlyPdf.writeOwned(pages.size, if (archive) ImageOnlyPdf.archive(context) else null) { index ->
        guard()
        val page = pages[index]
        val frame = page.frame
        val scale = resolution.toFloat() / maxOf(frame.width, frame.height)
        val bitmap = Bitmap.createBitmap((frame.width * scale).roundToInt().coerceAtLeast(1),
            (frame.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val poster = posters[frame.id]
            if (poster != null) {
                val image = studio(poster)
                try {
                    val fit = minOf(bitmap.width.toFloat() / image.width, bitmap.height.toFloat() / image.height)
                    val x = (bitmap.width - image.width * fit) * 0.5f
                    val y = (bitmap.height - image.height * fit) * 0.5f
                    canvas.drawBitmap(image, null, RectF(x, y, bitmap.width - x, bitmap.height - y),
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                } finally { image.recycle() }
                return@writeOwned bitmap
            }
            canvas.scale(scale, scale)
            canvas.translate(-frame.x, -frame.y)
            if (connectors) canvas.printConnections(page, board.edges, linkStyle, linkLabels)
            for (card in page.cards) {
                currentCoroutineContext().ensureActive()
                val saved = canvas.save()
                try {
                    canvas.translate(card.x, card.y)
                    if (!canvas.clipRect(0f, 0f, card.width, card.height)) continue
                    when (card.type) {
                        CanvasNodeType.SHAPE -> drawCanvasShape(canvas, requireNotNull(CanvasVisualShape.decode(card.text)),
                            card.width, card.height, 1f, 0xff303344.toInt())
                        CanvasNodeType.SKETCH -> canvas.printInk(card.text, card, null)
                        else -> {
                            val ref = card.refObjectId
                            if (images && ref != null && board.printablePreview(ref) &&
                                card.type in setOf(CanvasNodeType.IMAGE, CanvasNodeType.FILE)) {
                                val file = board.files[ref]
                                val markup = CanvasFileMarkupCodec.decode(card.text)
                                val shown = if (file?.mimeType == "application/pdf") markup.displayPage else 1
                                val image = if (file != null && file.isCanvasVisualSource() &&
                                    file.availability == WorkspaceFileAvailability.OWNED_LOCAL && !file.version.isNullOrBlank()) {
                                    requireNotNull(renderInkPage(context, file, shown, 1536)).bitmap
                                } else {
                                    val data = attachment(requireNotNull(board.images[ref]))
                                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                                    require(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768)
                                    var scaleDown = 1
                                    while (maxOf(bounds.outWidth, bounds.outHeight) / scaleDown > 1536) scaleDown *= 2
                                    requireNotNull(BitmapFactory.decodeByteArray(data, 0, data.size,
                                        BitmapFactory.Options().apply { inSampleSize = scaleDown }))
                                }
                                try {
                                    val zoom = minOf(card.width / image.width, card.height / image.height)
                                    val dx = (card.width - image.width * zoom) / 2f
                                    val dy = (card.height - image.height * zoom) / 2f
                                    val drawArea = RectF(dx, dy, card.width - dx, card.height - dy)
                                    canvas.drawBitmap(image, null, drawArea, Paint(Paint.FILTER_BITMAP_FLAG))
                                    markup.pages[shown]?.takeIf { it.isNotBlank() }?.let {
                                        canvas.printInk(it, card, Rect(drawArea.left, drawArea.top, drawArea.right, drawArea.bottom))
                                    }
                                } finally { image.recycle() }
                            } else canvas.printTextCard(card)
                        }
                    }
                } finally { canvas.restoreToCount(saved) }
            }
            bitmap
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }
    guard()
    bytes
}

private fun Canvas.printInk(raw: String, card: CanvasNode, bounds: Rect?) {
    val ink = requireNotNull(InkCodec.decode(raw))
    val area = bounds ?: inkBounds(card.width, card.height, ink.aspectMilli)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(this),
        Size(card.width, card.height)) { drawInk(ink, androidx.compose.ui.graphics.Color(0xff202438), area) }
}

internal fun Canvas.printConnections(page: CanvasPrintPage, edges: List<CanvasEdge>, kind: CanvasLinkStyle, labels: Boolean,
    color: Int = 0xff676481.toInt(), paper: Int = 0xfff1f1f7.toInt(), ink: Int = 0xff1f2132.toInt()) {
    val boxes = page.cards.associate { it.id to RectF(it.x, it.y, it.x + it.width, it.y + it.height) }
    val lines = CanvasLinkPainter(this, kind, 1f, color, paper, ink, labels)
    for (edge in edges) {
        val from = boxes[edge.fromNodeId] ?: continue
        val to = boxes[edge.toNodeId] ?: continue
        lines.connect(edge, from, to)
    }
}

private fun Canvas.printTextCard(card: CanvasNode) {
    val fill = when (card.type) {
        CanvasNodeType.STICKY -> 0xffffefb8.toInt()
        CanvasNodeType.TAG -> 0xffe6dcfc.toInt()
        else -> 0xfff1f1f7.toInt()
    }
    drawRoundRect(0f, 0f, card.width, card.height, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
    val label = card.readableText()
    val type = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f; color = 0xff1f2132.toInt() }
    val width = (card.width - 24f).toInt().coerceAtLeast(1)
    val height = (card.height - 24f).coerceAtLeast(1f)
    val layout = StaticLayout.Builder.obtain(label, 0, label.length, type, width)
        .setIncludePad(false).setAlignment(Layout.Alignment.ALIGN_NORMAL).setEllipsize(TextUtils.TruncateAt.END)
        .setMaxLines((height / type.fontSpacing).toInt().coerceAtLeast(1)).build()
    translate(12f, 12f)
    clipRect(0f, 0f, width.toFloat(), height)
    layout.draw(this)
}
