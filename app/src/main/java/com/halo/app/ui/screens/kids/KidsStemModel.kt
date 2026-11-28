package com.halo.app.ui.screens.kids

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText

@Composable
internal fun KidsStemModel(mission: KidsStemMission, target: Dp, busy: Boolean, onTried: () -> Unit) {
    val (activity, first, second) = mission
    var step by rememberSaveable(activity.name, first, second) { mutableIntStateOf(0) }
    val pairs = activity in setOf(KidsStemActivity.BIRD_FEET, KidsStemActivity.WING_PAIRS, KidsStemActivity.TRACK_SETS)
    val changed = step > 0
    val label = when {
        pairs -> uiText("%1\$d pairs, %2\$d marks", step, step * 2)
        activity == KidsStemActivity.SHADOW_COMPARE ->
            uiText(if (changed) "Same start. Shadow A: %1\$d units. Shadow B: %2\$d units."
                else "Different starts. Shadow A: %1\$d units. Shadow B: %2\$d units.", first, second)
        activity == KidsStemActivity.FOSSIL_LAYERS ->
            if (changed) uiText("%1\$d shell marks above, %2\$d below", first, second)
            else uiText("%1\$d shell marks above. Lower layer covered.", first)
        activity == KidsStemActivity.LEAF_SORT ->
            if (changed) uiText("%1\$d smooth leaves, %2\$d toothed leaves", first, second)
            else uiText("%1\$d unsorted leaves", first + second)
        changed -> uiText("%1\$d shapes together", first + second)
        else -> uiText("%1\$d circles and %2\$d squares", first, second)
    }
    val action = when {
        pairs -> "Add a pair"
        activity == KidsStemActivity.SHADOW_COMPARE -> "Align the shadows"
        activity == KidsStemActivity.FOSSIL_LAYERS -> "Uncover the lower layer"
        activity == KidsStemActivity.LEAF_SORT -> "Sort by edge"
        else -> "Combine the shapes"
    }
    val main = MaterialTheme.colorScheme.onPrimaryContainer
    val accent = MaterialTheme.colorScheme.tertiary
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Canvas(Modifier.fillMaxWidth().height(100.dp)) {
                val unit = size.width / 11
                val dot = minOf(unit * 0.30f, size.height / 7)
                val top = size.height * 0.28f
                val bottom = size.height * 0.72f
                when {
                    pairs -> repeat(step) { index ->
                        val x = (index + 1) * unit
                        drawLine(main, Offset(x, top), Offset(x, bottom), strokeWidth = dot / 3)
                        drawCircle(main, dot, Offset(x, top))
                        drawCircle(main, dot, Offset(x, bottom))
                    }
                    activity == KidsStemActivity.SHADOW_COMPARE -> {
                        fun row(count: Int, offset: Int, y: Float, color: androidx.compose.ui.graphics.Color) {
                            repeat(count) { index ->
                                drawRect(color, Offset((index + offset + 0.1f) * unit, y - dot),
                                    Size(unit * 0.82f, dot * 2))
                            }
                        }
                        row(first, 0, top, main)
                        row(second, if (changed) 0 else 2, bottom, accent)
                    }
                    else -> {
                        val total = first + if (activity == KidsStemActivity.FOSSIL_LAYERS && !changed) 0 else second
                        val mixed = (activity == KidsStemActivity.LEAF_SORT && !changed) ||
                            (activity == KidsStemActivity.SORT_COLLECTIONS && changed)
                        val marks = List(total) { it < first }.let { groups ->
                            if (mixed) groups.indices.sortedBy { if (groups[it]) it * 2 else (it - first) * 2 + 1 }
                                .map(groups::get) else groups
                        }
                        if (activity == KidsStemActivity.FOSSIL_LAYERS) {
                            drawLine(main.copy(alpha = 0.4f), Offset(0f, size.height / 2),
                                Offset(size.width, size.height / 2), strokeWidth = 2.dp.toPx())
                            if (!changed) drawRect(main.copy(alpha = 0.18f), Offset(0f, size.height / 2),
                                Size(size.width, size.height / 2))
                        }
                        marks.forEachIndexed { index, firstGroup ->
                            val position = if (mixed) index % 9 else if (firstGroup) index else index - first
                            val y = if (mixed) { if (index < 9) top else bottom } else if (firstGroup) top else bottom
                            val x = (position + 1) * unit
                            if (activity == KidsStemActivity.LEAF_SORT && !firstGroup) {
                                val leaf = Path().apply {
                                    moveTo(x - dot, y)
                                    lineTo(x - dot / 3, y - dot)
                                    lineTo(x, y - dot / 2)
                                    lineTo(x + dot / 3, y - dot)
                                    lineTo(x + dot, y)
                                    lineTo(x, y + dot)
                                    close()
                                }
                                drawPath(leaf, accent)
                            } else if (activity == KidsStemActivity.SORT_COLLECTIONS && !firstGroup) {
                                drawRect(accent, Offset(x - dot, y - dot), Size(dot * 2, dot * 2))
                            } else {
                                drawOval(if (firstGroup) main else accent, Offset(x - dot, y - dot / 1.4f),
                                    Size(dot * 2, dot * 1.4f))
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    step++
                    if (!pairs || step == first) onTried()
                }, enabled = !busy && step < if (pairs) first else 1,
                    modifier = Modifier.weight(1f).heightIn(min = target)) { Text(uiText(action)) }
                if (changed) OutlinedButton(onClick = { step = 0 }, enabled = !busy,
                    modifier = Modifier.heightIn(min = target)) { Text(uiText("Reset")) }
            }
        }
    }
}
