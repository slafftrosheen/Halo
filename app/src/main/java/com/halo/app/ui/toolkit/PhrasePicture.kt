package com.halo.app.ui.toolkit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp

/** Small illustrations keyed to the stable multilingual phrase table. The readable label is always present. */
@Composable
internal fun PhrasePicture(index: Int) {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val accent = MaterialTheme.colorScheme.tertiaryContainer
    val detail = MaterialTheme.colorScheme.onTertiaryContainer
    val paper = MaterialTheme.colorScheme.primaryContainer
    Canvas(Modifier.size(108.dp)) {
        scale(size.width / 100f, size.height / 100f, pivot = Offset.Zero) {
            fun line(x: Int, y: Int, x2: Int, y2: Int, color: Color = ink) =
                drawLine(color, Offset(x.toFloat(), y.toFloat()), Offset(x2.toFloat(), y2.toFloat()), 4f, StrokeCap.Round)
            fun dot(x: Int, y: Int, radius: Float = 3f, color: Color = ink) =
                drawCircle(color, radius, Offset(x.toFloat(), y.toFloat()))
            fun plate(x: Int, y: Int, w: Int, h: Int) {
                val point = Offset(x.toFloat(), y.toFloat())
                val area = Size(w.toFloat(), h.toFloat())
                drawRoundRect(accent, point, area, CornerRadius(10f))
                drawRoundRect(ink, point, area, CornerRadius(10f), Stroke(3f))
            }
            when (index) {
                0, 3, 5 -> {
                    plate(11, 12, 78, 60)
                    line(33, 72, 26, 88)
                    line(26, 88, 52, 72)
                    when (index) {
                        0 -> {
                            dot(36, 34, 4f, detail); dot(64, 34, 4f, detail)
                            drawArc(detail, 10f, 160f, false, Offset(35f, 38f), Size(30f, 21f), style = Stroke(4f))
                        }
                        3 -> {
                            drawArc(detail, 180f, 270f, false, Offset(39f, 22f), Size(22f, 21f), style = Stroke(4f))
                            line(50, 44, 50, 47, detail); dot(50, 57, 3f, detail)
                        }
                        else -> {
                            drawArc(detail, -65f, 295f, false, Offset(32f, 24f), Size(36f, 36f), style = Stroke(4f))
                            line(61, 17, 58, 26, detail); line(58, 26, 67, 29, detail)
                        }
                    }
                }
                1 -> {
                    val heart = Path().apply {
                        moveTo(50f, 83f); cubicTo(0f, 48f, 10f, 5f, 50f, 27f)
                        cubicTo(90f, 5f, 100f, 48f, 50f, 83f); close()
                    }
                    drawPath(heart, accent)
                    drawPath(heart, ink, style = Stroke(4f))
                    line(73, 34, 76, 39, detail)
                }
                2 -> {
                    dot(43, 26, 11f)
                    plate(25, 45, 37, 39)
                    line(62, 55, 75, 43); line(75, 43, 75, 18)
                    line(68, 23, 75, 32); line(81, 19, 75, 32)
                }
                4 -> {
                    // A snail with a spiral shell.
                    line(16, 73, 78, 73); line(78, 73, 85, 49)
                    dot(83, 47, 9f); line(80, 46, 74, 30); line(86, 45, 90, 29)
                    dot(74, 30); dot(90, 29)
                    dot(42, 44, 28f); dot(42, 44, 24f, accent)
                    drawArc(detail, -10f, 290f, false, Offset(27f, 30f), Size(30f, 30f), style = Stroke(4f))
                    dot(42, 44, 4f, detail)
                }
                6 -> {
                    line(37, 68, 21, 92); line(63, 68, 79, 92); line(31, 83, 69, 83)
                    plate(19, 12, 62, 61)
                    drawRoundRect(detail, Offset(26f, 21f), Size(48f, 25f), CornerRadius(6f))
                    line(50, 22, 50, 46, accent)
                    dot(33, 59, 5f, detail); dot(67, 59, 5f, detail)
                }
                7 -> {
                    plate(10, 12, 80, 76); line(50, 23, 50, 77, detail)
                    for (x in listOf(30, 70)) {
                        dot(x, 32, 6f, detail); line(x, 44, x, 58, detail)
                        line(x - 7, 45, x + 7, 45, detail)
                        line(x - 5, 58, x - 5, 71, detail); line(x + 5, 58, x + 5, 71, detail)
                    }
                }
                8 -> rotate(-25f, Offset(50f, 50f)) {
                    plate(14, 28, 72, 46)
                    dot(26, 51, 5f, detail)
                    line(49, 61, 65, 40, detail); dot(50, 42, 4f, detail); dot(64, 59, 4f, detail)
                }
                9 -> {
                    plate(10, 24, 80, 52)
                    drawRect(detail, Offset(12f, 36f), Size(76f, 10f))
                    line(25, 63, 42, 63, detail); line(69, 63, 76, 63, detail)
                }
                10 -> {
                    dot(50, 50, 38f); dot(50, 50, 34f, accent)
                    for (a in 0..3) rotate(a * 90f, Offset(50f, 50f)) {
                        drawRect(detail, Offset(43f, 16f), Size(14f, 22f))
                    }
                    dot(50, 50, 19f); dot(50, 50, 15f, paper)
                }
                else -> {
                    dot(50, 50, 36f); dot(50, 50, 32f, accent)
                    dot(67, 35, 29f, paper)
                    line(70, 18, 70, 42); line(58, 30, 82, 30)
                    dot(86, 12)
                }
            }
        }
    }
}
