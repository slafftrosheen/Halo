package com.halo.app.cross

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.floor

internal fun gradientPng(first: Int, last: Int, vertical: Boolean): ByteArray {
    val bitmap = Bitmap.createBitmap(1200,600,Bitmap.Config.ARGB_8888)
    try {
        val paint = Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(0f,0f,if (vertical) 0f else 1200f,if (vertical) 600f else 0f,
                first,last,Shader.TileMode.CLAMP)
        }
        Canvas(bitmap).drawRect(0f,0f,1200f,600f,paint)
        return ByteArrayOutputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)); it.toByteArray() }
    } finally { bitmap.recycle() }
}

internal fun gradientCss(first: Int,last: Int,vertical: Boolean) =
    "linear-gradient(" + (if (vertical) "180" else "90") + "deg, ${colorLabel(first)}, ${colorLabel(last)})"

@Composable
internal fun ColorWorkbench(colors: List<Int>,uri: Uri?, export: Boolean = true,
    usePigment: ((Int) -> Unit)? = null) = key(colors) {
    val choices = (colors + listOf(0xff18483c.toInt(),0xfffcf4e2.toInt(),0xffcb9451.toInt(),
        0xff2a3a51.toInt(),0xff000000.toInt(),0xffffffff.toInt())).distinct()
    var first by remember { mutableStateOf(colorLabel(choices[0])) }
    var last by remember { mutableStateOf(colorLabel(choices[1])) }
    var background by remember { mutableStateOf(true) }
    var vertical by remember { mutableStateOf(false) }
    val start = paletteValues(first).firstOrNull()
    val end = paletteValues(last).firstOrNull()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (start != null && end != null) {
            val ratio = contrastRatio(start,end)
            Surface(Modifier.fillMaxWidth(),shape = MaterialTheme.shapes.large,
                color = Color(start),contentColor = Color(end)) {
                Text("Aa   123",Modifier.padding(20.dp),style = MaterialTheme.typography.headlineLarge)
            }
            Text(String.format(Locale.ROOT,"%.2f:1",floor(ratio*100)/100) + "  ·  " +
                uiText(if (ratio >= 4.5) "Meets 4.5 to 1" else "Below 4.5 to 1"),
                color = if (ratio >= 4.5) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        } else Text(uiText("Enter six hex digits"),color = MaterialTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(first,last).forEachIndexed { index,hex ->
                OutlinedTextField(hex.removePrefix("#"),{ raw ->
                    val next = "#" + raw.removePrefix("#").uppercase(Locale.ROOT)
                    if (next.length <= 7 && next.drop(1).all { it in "0123456789ABCDEF" }) {
                        if (index == 0) first = next else last = next
                    }
                },Modifier.weight(1f),singleLine = true,prefix = { Text("#") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    label = { Text(uiText(if (index == 0) "Background" else "Text")) })
            }
        }
        Strip {
            FilterChip(background,{ background = true },label = { Text(uiText("Background")) })
            FilterChip(!background,{ background = false },label = { Text(uiText("Text")) })
            TextButton({ val old = first; first = last; last = old }) { Text(uiText("Swap colors")) }
        }
        Strip {
            choices.forEach { color ->
                val label = colorLabel(color)
                Surface({ if (background) first = label else last = label },
                    Modifier.size(48.dp).semantics { contentDescription = label },
                    shape = MaterialTheme.shapes.medium,color = Color(color),
                    border = androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.outline)) {
                    if (label == (if (background) first else last)) {
                        Text("✓",Modifier.padding(12.dp),
                            color = if (contrastRatio(color,0) > contrastRatio(color,-1)) Color.Black else Color.White)
                    }
                }
            }
        }
        if (start != null && end != null) {
            if (usePigment != null) Button({ usePigment(if (background) start else end) }, Modifier.fillMaxWidth()) {
                Text(com.halo.app.ui.instruments.editorLabel("Use for drawing") + " · " + if (background) first else last)
            }
            ScreenCheckButton(colorLabel(start).removePrefix("#"))
            Strip {
                FilterChip(!vertical,{ vertical = false },label = { Text(uiText("Horizontal")) })
                FilterChip(vertical,{ vertical = true },label = { Text(uiText("Vertical")) })
            }
            val stops = listOf(Color(start),Color(end))
            val brush = if (vertical) Brush.verticalGradient(stops) else Brush.horizontalGradient(stops)
            Box(Modifier.fillMaxWidth().aspectRatio(2f).background(brush, MaterialTheme.shapes.medium))
            val css = gradientCss(start,end,vertical)
            SelectionContainer { Text(css,style = MaterialTheme.typography.bodyMedium) }
            if (export) key(start,end,vertical) {
                var generate by remember { mutableStateOf(false) }
                if (!generate) OutlinedButton({ generate = true }, Modifier.fillMaxWidth()) { Text("PNG  ·  1200 × 600") }
                else {
                    val bytes by produceState<ByteArray?>(null) {
                        value = withContext(Dispatchers.Default) { gradientPng(start,end,vertical) }
                    }
                    ExportCopy(bytes,"Halo-gradient.png","image/png",uri)
                }
                ExportCopy(remember { ("background: $css;\n").let { ".halo-gradient { $it}\n".encodeToByteArray() } },
                    "Halo-gradient.css","text/css",uri,label = "Save CSS")
            }
        }
    }
}
