package com.halo.app.cross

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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle

internal fun textCard(input: String,theme: Int): Pair<Bitmap,ByteArray> {
    require(input.isNotBlank() && input.length <= 420)
    val color = listOf(0xff10263d,0xfffcf4da,0xff073f39)[theme].toInt()
    val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 48f
        this.color = if (theme == 1) 0xff241935.toInt() else 0xfffaf8ee.toInt()
        typeface = android.graphics.Typeface.SERIF
    }
    val layout = StaticLayout.Builder.obtain(input,0,input.length,paint,920).setIncludePad(true).build()
    require(layout.height in 1..2420)
    val bitmap = Bitmap.createBitmap(1080,maxOf(600,layout.height+200),Bitmap.Config.ARGB_8888)
    Canvas(bitmap).apply {
        drawColor(color)
        translate(80f,(bitmap.height-layout.height)/2f)
        layout.draw(this)
    }
    return bitmap to ByteArrayOutputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)); it.toByteArray() }
}

@Composable
internal fun TextDeskButton(source: String) {
    if (!Graph.crossToolsAvailable) return
    var show by remember(source) { mutableStateOf(false) }
    if (source.isNotBlank()) TextButton({ show = true }) { Text(uiText("Reading, text and data")) }
    if (show) TextDesk(source) { show = false }
}

@Composable
internal fun TextDesk(source: String,close: () -> Unit) {
    if (!Graph.crossToolsAvailable) return
    val ready by Graph.kidsPreferences.loadedState.collectAsState()
    val kids by Graph.kidsPreferences.enabled.collectAsState()
    if (!ready || kids) { LaunchedEffect(Unit) { close() }; return }
    var tab by remember(source) { mutableIntStateOf(0) }
    key(source) { Dialog(close,properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(close) { Text(uiText("Close")) }
                    listOf("Read along","Text and data","Text card","Pick one").forEachIndexed { index,name ->
                        FilterChip(index == tab,{ tab = index },label = { Text(uiText(name)) })
                    }
                }
                when (tab) {
                    0 -> ReadAlong(source)
                    1 -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { DataWorkbench(source) }
                    2 -> QuoteCopy(source)
                    3 -> PickOne(source)
                }
            }
        }
    } }
}

@Composable
private fun ColumnScope.ReadAlong(source: String) {
    val scroll = rememberScrollState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    var speed by remember { mutableFloatStateOf(28f) }
    var font by remember { mutableFloatStateOf(28f) }
    var playing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(playing,speed) {
        if (playing) {
            var last = withFrameNanos { it }
            while (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && scroll.canScrollForward) {
                val now = withFrameNanos { it }
                scroll.dispatchRawDelta(speed * density * ((now-last)/1e9f).coerceIn(0f,.1f))
                last = now
            }
            playing = false
        }
    }
    SelectionContainer(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
        Text(source,fontSize = font.sp,lineHeight = (font*1.45f).sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ playing = !playing }) { Text(uiText(if (playing) "Pause" else "Scroll")) }
        TextButton({ playing = false; scope.launch { scroll.scrollTo(0) } }) { Text(uiText("Reset")) }
        TextButton({ font = if (font < 42) font + 6 else 22f }) { Text("Aa · " + font.toInt()) }
    }
    Slider(speed,{ speed = it },valueRange = 6f..100f)
}

@Composable
private fun QuoteCopy(source: String) {
    var text by remember { mutableStateOf(source.take(420)) }
    var theme by remember { mutableIntStateOf(0) }
    val card by key(text,theme) {
        produceState<Pair<Bitmap,ByteArray>?>(null) {
            delay(190)
            value = withContext(Dispatchers.Default) { runCatching { textCard(text,theme) }.getOrNull() }
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text,{ text = it.take(420) },Modifier.fillMaxWidth(),maxLines = 6,
            label = { Text("${text.length} / 420") })
        if (source.length > 420) Text(uiText("Only the first 420 characters were copied into the draft."))
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Night","Paper","Forest").forEachIndexed { index,label ->
                FilterChip(index == theme,{ theme = index },label = { Text(uiText(label)) })
            }
        }
        card?.let {
            Image(it.first.asImageBitmap(),uiText("Text card"),Modifier.fillMaxWidth().heightIn(max = 360.dp))
            ExportCopy(it.second,"Halo-card.png","image/png")
        } ?: Text(uiText("Choose a shorter excerpt to preview."))
        com.halo.app.ui.cards.TextPreviewTools(text)
    }
}

@Composable
private fun PickOne(source: String) {
    var draft by remember { mutableStateOf(source.lineSequence().filter { it.isNotBlank() }.take(30).joinToString("\n").take(1500)) }
    var picked by remember(draft) { mutableStateOf("") }
    val choices = remember(draft) { draft.lines().map { it.trim() }.filter { it.isNotBlank() }.distinct() }
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(draft,{ draft = it.take(1500) },Modifier.fillMaxWidth(),maxLines = 8,
            label = { Text(uiText("One choice per line")) })
        Button({ picked = choices.random() },enabled = choices.size >= 2) { Text(uiText("Pick one") + " · " + choices.size) }
        Text(picked,style = MaterialTheme.typography.headlineSmall)
        TextButton({ draft = (1..6).joinToString("\n") }) { Text(uiText("Use a six-sided die")) }
    }
}
