package com.halo.app.cross

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color as Ink
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Size
import com.halo.app.ui.toolkit.scanFrameText
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.language.uiText
import com.halo.app.di.ManualDependencyGraph as Graph
import kotlinx.coroutines.*

private val privateMarker = Regex("""(?iu)(?:\d[ ().+\-/]*){7}|iban|passport|address|адрес|pase|adrese|password|pin code|пароль|hasło""")
private val wordToken = Regex("""\S+""")
internal fun privateLine(value: String): Boolean {
    if (privateMarker.containsMatchIn(value)) return true
    if ('@' !in value) return false
    return wordToken.findAll(value).any {
        val token = it.value
        val at = token.indexOf('@',startIndex = 1)
        val dot = token.lastIndexOf('.',startIndex = token.length - 2)
        at > 0 && dot > at+1
    }
}

// The PDF writer only sees already flattened pixels. Never add OCR, source objects or attachments.
internal fun picturePdf(image: Bitmap): ByteArray = flattenedPdf(1) { image }

internal fun flattenedPdf(count: Int, pageAt: (Int) -> Bitmap): ByteArray {
    require(count in 1..com.halo.app.ui.toolkit.SCAN_PAGE_LIMIT)
    val document = PdfDocument()
    return try {
        repeat(count) { index ->
            val image = pageAt(index)
            val scale = 842.0 / maxOf(image.width,image.height)
            val width = maxOf(1,(image.width * scale).roundToInt())
            val height = maxOf(1,(image.height * scale).roundToInt())
            val page = document.startPage(PdfDocument.PageInfo.Builder(width,height,index+1).create())
            try {
                page.canvas.drawBitmap(image,null,Rect(0,0,width,height),Paint(Paint.FILTER_BITMAP_FLAG))
            } finally { document.finishPage(page) }
        }
        ByteArrayOutputStream().use { document.writeTo(it); it.toByteArray() }
    } finally { document.close() }
}

internal data class PictureResult(val image: Bitmap,val bytes: ByteArray,val palette: List<Int>)
internal fun flattenPage(input: Bitmap, areas: List<Rect>, crop: Rect? = null): Bitmap {
    val rect = crop ?: Rect(0,0,input.width,input.height)
    require(rect.width() > 0 && rect.height() > 0 && Rect(0,0,input.width,input.height).contains(rect))
    require(input.width.toLong()*input.height <= 16000000)
    val output = Bitmap.createBitmap(rect.width(),rect.height(),Bitmap.Config.ARGB_8888)
    Canvas(output).apply {
        drawColor(Color.WHITE)
        drawBitmap(input,rect,Rect(0,0,rect.width(),rect.height()),null)
        val paint = Paint().apply { color = Color.BLACK; isAntiAlias = false }
        translate(-rect.left.toFloat(),-rect.top.toFloat())
        for (area in areas) drawRect(area,paint)
    }
    return output
}

internal fun pictureCopy(input: Bitmap, areas: List<Rect>, crop: Rect?, limit: Int): PictureResult {
    var output = flattenPage(input,areas,crop)
    var quality = 95
    repeat(18) {
        val bytes = ByteArrayOutputStream().use { buffer ->
            check(if (limit == 0) output.compress(Bitmap.CompressFormat.PNG,100,buffer)
                else output.compress(Bitmap.CompressFormat.JPEG,quality,buffer))
            buffer.toByteArray()
        }
        if (limit == 0 || bytes.size <= limit) {
            val image = if (limit == 0) output else requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size))
            val colors = mutableMapOf<Int,Int>()
            for (y in 0 until image.height step maxOf(1,image.height / 64))
                for (x in 0 until image.width step maxOf(1,image.width / 64)) {
                    val pixel = image.getPixel(x,y) and 0xfff0f0f0.toInt()
                    colors[pixel] = (colors[pixel] ?: 0) + 1
                }
            return PictureResult(image,bytes,colors.entries.sortedByDescending { it.value }.take(5).map { it.key })
        }
        if (quality > 55) quality -= 10 else {
            output = Bitmap.createScaledBitmap(output,(output.width * .76).toInt().coerceAtLeast(1),
                (output.height * .76).toInt().coerceAtLeast(1),true)
            quality = 85
        }
    }
    error("Size unavailable")
}

@Composable
internal fun PictureTools(image: Bitmap, source: Uri? = null, comparison: Bitmap? = null) {
    if (!Graph.crossToolsAvailable) return
    key(image) {
        var show by remember { mutableStateOf(false) }
        val kids by Graph.kidsPreferences.enabled.collectAsState()
        val ready by Graph.kidsPreferences.loadedState.collectAsState()
        if (ready && !kids) {
            TextButton({ show = true }) { Text(uiText("Redact, crop or export")) }
            if (show) PictureStudio(image,source,comparison,{ show = false })
        }
    }
}

internal data class Marking(val areas: List<Rect> = emptyList(),val crop: Rect? = null)

@Composable
internal fun PictureStudio(image: Bitmap,source: Uri?,comparison: Bitmap?,close: () -> Unit,initialTab: Int = 0) {
    var history by remember { mutableStateOf(listOf(Marking())) }
    val marks = history.last()
    var tab by remember { mutableIntStateOf(initialTab) }
    var suggestions by remember { mutableStateOf<List<Rect>?>(null) }
    var limit by remember { mutableIntStateOf(0) }
    var pdf by remember { mutableStateOf(false) }
    var detecting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var split by remember { mutableFloatStateOf(.5f) }
    val scope = rememberCoroutineScope()
    val result by key(image,marks,limit,tab >= 2,detecting) {
        produceState<PictureResult?>(null) {
            if (tab >= 2 && !detecting) {
                failed = false
                try {
                    delay(150)
                    value = withContext(Dispatchers.Default) { pictureCopy(image,marks.areas,marks.crop,limit) }
                } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
            }
        }
    }
    fun mark(change: Marking) { history = (history + change).takeLast(30) }
    fun toggle(rect: Rect) {
        mark(marks.copy(areas = if (rect in marks.areas) marks.areas - rect else marks.areas + rect))
    }
    Dialog(close,properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText("Prepare a copy"),Modifier.weight(1f),style = MaterialTheme.typography.titleLarge)
                    TextButton(close) { Text(uiText("Close")) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Redact","Crop","Compare","Export").forEachIndexed { index,name ->
                        FilterChip(tab == index,{ tab = index },label = { Text(uiText(name)) })
                    }
                }
                if (tab < 2) {
                    MarkImage(image,marks,tab) { rect -> if (tab == 1) mark(marks.copy(crop = rect)) else toggle(rect) }
                    Text(uiText(if (tab == 0) "Drag over anything to hide. Check the whole image before saving."
                        else "Drag to select the area to keep."),style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton({ history = history.dropLast(1) },enabled = history.size > 1) { Text(uiText("Undo")) }
                        TextButton({ mark(Marking()) },enabled = marks != Marking()) { Text(uiText("Reset")) }
                    }
                    if (tab == 0) {
                        FilledTonalButton({
                            detecting = true
                            scope.launch {
                                try {
                                    val areas = withContext(Dispatchers.Default) {
                                        scanFrameText(image).filter { privateLine(it.text) }.mapNotNull { it.position }.take(80)
                                            .map { Rect(it).apply { inset(-6,-6); intersect(0,0,image.width,image.height) } }
                                    }
                                    suggestions = areas
                                    if (areas.isNotEmpty()) mark(history.last().copy(areas = (history.last().areas + areas).distinct()))
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { failed = true }
                                finally { detecting = false }
                            }
                        },enabled = !detecting) { Text(uiText("Mask likely personal details")) }
                        if (detecting) LinearProgressIndicator(Modifier.fillMaxWidth())
                        suggestions?.let { detected ->
                            Text(uiText("Suggested lines") + " · " + detected.size)
                            detected.forEachIndexed { index, area ->
                                FilterChip(area in marks.areas,{ toggle(area) },label = { Text(uiText("Line") + " " + (index+1) + " · y=" + area.top) })
                            }
                        }
                    }
                } else {
                    val proof = result
                    if (tab == 3) {
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0,100,250,500,1024).forEach { size ->
                                FilterChip(!pdf && limit == size*1024,{ limit = size*1024; pdf = false },label = { Text(if (size == 0) "PNG" else "≤ $size KiB") })
                            }
                            FilterChip(pdf,{ limit = 0; pdf = true },label = { Text("PDF") })
                        }
                    }
                    if (proof == null && !failed) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (proof != null) {
                        Box(Modifier.fillMaxWidth().height(270.dp)) {
                            Image(proof.image.asImageBitmap(),uiText("Copy"),Modifier.fillMaxSize(),contentScale = ContentScale.Fit)
                            if (tab == 2) {
                                Image((comparison ?: image).asImageBitmap(),uiText("Original image"),
                                    Modifier.fillMaxSize().background(Ink.Transparent).drawWithContent {
                                        clipRect(right = size.width*split) {
                                            drawRect(Ink.DarkGray)
                                            this@drawWithContent.drawContent()
                                        }
                                        drawLine(Ink.White,Offset(size.width*split,0f),Offset(size.width*split,size.height),4f)
                                    })
                            }
                        }
                        if (tab == 2) {
                            Slider(split,{ split = it })
                            Text(uiText("Original image") + "   ↔   " + uiText("Copy"))
                        } else {
                            val orientation = when {
                                proof.image.width > proof.image.height -> "Landscape"
                                proof.image.width < proof.image.height -> "Portrait"
                                else -> "Square"
                            }
                            val pdfBytes by key(proof,pdf) {
                                produceState<ByteArray?>(null) {
                                    if (pdf) {
                                        failed = false
                                        try { value = withContext(Dispatchers.Default) { picturePdf(proof.image) } }
                                        catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
                                    }
                                }
                            }
                            val output = if (pdf) pdfBytes else proof.bytes
                            Text("${proof.image.width} × ${proof.image.height}  ·  ${uiText(orientation)}" +
                                (output?.let { "  ·  ${it.size} B" } ?: ""))
                            if (pdf) {
                                Text(uiText("Single page from this preview. No searchable text layer."))
                                if (output == null && !failed) LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            Text(uiText("Flattened image. Original metadata and location are omitted."),style = MaterialTheme.typography.bodySmall)
                            PaletteReview(proof.palette)
                            var colorsOpen by remember(proof) { mutableStateOf(false) }
                            TextButton({ colorsOpen = !colorsOpen }) {
                                Text(uiText(if (colorsOpen) "Close" else "Contrast and gradients"))
                            }
                            if (colorsOpen) ColorWorkbench(proof.palette,source)
                            val png = limit == 0
                            if (pdf) ExportCopy(output,"Halo-page.pdf","application/pdf",source)
                            else ExportCopy(output,if (png) "Halo-copy.png" else "Halo-copy.jpg",
                                if (png) "image/png" else "image/jpeg",source)
                        }
                    }
                }
                if (failed) Text(uiText("Could not process this image."),color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
internal fun MarkImage(image: Bitmap,marks: Marking,tab: Int,apply: (Rect) -> Unit) {
    var origin by remember { mutableStateOf<Offset?>(null) }
    var end by remember { mutableStateOf(Offset.Zero) }
    val ratio = image.width.toFloat()/image.height
    Box(Modifier.widthIn(max = (350f * ratio).dp).fillMaxWidth().aspectRatio(ratio)
        .pointerInput(tab,marks) {
            detectDragGestures(onDragStart = { origin = it; end = it },onDragCancel = { origin = null },
                onDragEnd = {
                    origin?.let { start ->
                        fun x(v: Float) = v.coerceIn(0f,size.width.toFloat()) * image.width / size.width
                        fun y(v: Float) = v.coerceIn(0f,size.height.toFloat()) * image.height / size.height
                        val rect = Rect(x(min(start.x,end.x)).toInt(),y(min(start.y,end.y)).toInt(),
                            ceil(x(max(start.x,end.x))).toInt(),ceil(y(max(start.y,end.y))).toInt())
                        if (rect.width() > 2 && rect.height() > 2) apply(rect)
                    }
                    origin = null
                }) { change,_ -> change.consume(); end = change.position }
        }) {
        Image(image.asImageBitmap(),uiText("Original image"),Modifier.fillMaxSize(),contentScale = ContentScale.FillBounds)
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val x = size.width/image.width
            val y = size.height/image.height
            marks.areas.forEach { drawRect(Ink.Black,Offset(it.left*x,it.top*y),Size(it.width()*x,it.height()*y)) }
            marks.crop?.let { drawRect(Ink.Cyan,Offset(it.left*x,it.top*y),Size(it.width()*x,it.height()*y),
                style = androidx.compose.ui.graphics.drawscope.Stroke(4f)) }
            origin?.let { drawRect(Ink.Cyan,Offset(min(it.x,end.x),min(it.y,end.y)),Size(abs(it.x-end.x),abs(it.y-end.y)),
                style = androidx.compose.ui.graphics.drawscope.Stroke(4f)) }
        }
    }
}

@Composable
private fun PaletteReview(colors: List<Int>) {
    var choice by remember(colors) { mutableStateOf<Int?>(null) }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        colors.forEach { color ->
            Surface({ choice = color },Modifier.size(48.dp),shape = MaterialTheme.shapes.medium,color = Ink(color)) {}
        }
        TextButton({ choice = null }) { Text(uiText("Reset")) }
    }
    choice?.let { value ->
        val light = Color.luminance(value).toDouble()
        val black = (light+.05)/.05
        val white = 1.05/(light+.05)
        Surface(shape = MaterialTheme.shapes.medium,color = Ink(value),contentColor = if (black > white) Ink.Black else Ink.White) {
            SelectionContainer {
                Text(String.format(Locale.ROOT,"#%06X  ·  %.1f:1",value and 0xffffff,max(black,white)),
                    Modifier.fillMaxWidth().padding(12.dp))
            }
        }
    }
}
