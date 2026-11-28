package com.halo.app.ui.screens.kids

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KidsStemMissionPanel(page: KidsAdventurePage, busy: Boolean,
    onDone: (KidsAdventureStop, Int?, String) -> Unit) {
    val mission = page.stem ?: return
    val stop = page.age.stops.firstOrNull { it !in page.done } ?: return
    val first = mission.first
    val second = mission.second
    val size = page.age.target.dp
    Text(uiText(mission.activity.subject), style = MaterialTheme.typography.labelLarge)
    LinearProgressIndicator(progress = { page.done.size.toFloat() / page.age.stops.size }, modifier = Modifier.fillMaxWidth())
    Text(uiText("Step %1\$d of %2\$d", page.done.size + 1, page.age.stops.size), style = MaterialTheme.typography.labelMedium)
    when (stop) {
        KidsAdventureStop.LEARN -> {
            var picked by rememberSaveable(page.day.toString(), mission.activity.name, first, second) { mutableStateOf<Int?>(null) }
            val question = when (mission.activity) {
                KidsStemActivity.BIRD_FEET -> uiText("There are %s birds. Each bird has two feet. How many feet are there?", first)
                KidsStemActivity.WING_PAIRS -> uiText("There are %s butterflies. Count two front wings per butterfly. How many front wings is that?", first)
                KidsStemActivity.TRACK_SETS -> uiText("There are %s pairs of dinosaur tracks. How many individual tracks is that?", first)
                KidsStemActivity.BUILD_ARRAY -> uiText("Make %1\$d rows with %2\$d dots in each row. How many dots are there?", first, second)
                KidsStemActivity.SHADOW_COMPARE -> uiText("One shadow is %1\$d paper squares long. The other is %2\$d. How many squares long is the longer shadow?", first, second)
                KidsStemActivity.FOSSIL_LAYERS -> uiText("A model has %1\$d shell marks in one layer and %2\$d in another. How many shell marks are there altogether?", first, second)
                KidsStemActivity.LEAF_SORT -> uiText("In a drawing, %1\$d leaves have smooth edges and %2\$d have toothed edges. How many leaves are in the drawing?", first, second)
                KidsStemActivity.SORT_COLLECTIONS -> uiText("There are %1\$d circles and %2\$d squares. How many shapes are there altogether?", first, second)
            }
            Text(uiText("Predict and check"), style = MaterialTheme.typography.titleLarge)
            Text(question)
            var hintVisible by rememberSaveable(page.day.toString(), mission.activity.name) { mutableStateOf(false) }
            if (mission.hint.isNotBlank()) {
                if (hintVisible) Text(mission.hint, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                else TextButton(onClick = { hintVisible = true }, enabled = !busy) { Text(uiText("Get a hint")) }
            }
            val correct = mission.answer
            val options = listOf(correct - 1, correct, correct + 1).let {
                if (page.age == KidsAgeBand.EARLY) listOf(correct, if (first % 2 == 0) correct + 1 else correct - 1).sorted()
                else List(it.size) { index -> it[(index + first + second + mission.activity.ordinal) % it.size] }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in options) OutlinedButton(onClick = { picked = option },
                    enabled = !busy, modifier = Modifier.heightIn(min = size)) { Text(option.toString()) }
            }
            picked?.let { guess ->
                Text(uiText(if (guess == correct) "That checks out. Now test it with a model." else "Try again. Draw the groups or compare the two numbers."),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (picked == correct) KidsPrimaryButton(onClick = { onDone(stop, correct, "") }, enabled = !busy,
                modifier = Modifier.heightIn(min = size)) { Text(uiText("Try it")) }
        }
        KidsAdventureStop.MAKE -> {
            var triedModel by rememberSaveable(page.day.toString(), mission.activity.name) { mutableStateOf(false) }
            val task = when (mission.activity) {
                KidsStemActivity.BIRD_FEET, KidsStemActivity.WING_PAIRS, KidsStemActivity.TRACK_SETS ->
                    "Add one pair at a time. Count the pairs, then count the individual marks."
                KidsStemActivity.BUILD_ARRAY -> "Count the dots in each row. Rotate the grid, count again, and see what changed."
                KidsStemActivity.SHADOW_COMPARE -> "Line up both shadows at the same starting point. Compare where they end."
                KidsStemActivity.FOSSIL_LAYERS -> "Uncover the lower layer and count the shell marks across both layers."
                KidsStemActivity.LEAF_SORT -> "Sort the leaves by their edges. Check whether the total changed."
                KidsStemActivity.SORT_COLLECTIONS -> "Combine the two groups. Count again without adding or removing any shapes."
            }
            Text(uiText(when (mission.activity) {
                KidsStemActivity.BUILD_ARRAY -> "Test your grid"
                KidsStemActivity.SHADOW_COMPARE -> "Compare the shadows"
                KidsStemActivity.LEAF_SORT -> "Sort the leaves"
                KidsStemActivity.FOSSIL_LAYERS -> "Explore the layers"
                KidsStemActivity.SORT_COLLECTIONS -> "Join the groups"
                else -> "Count in pairs"
            }),
                style = MaterialTheme.typography.titleLarge)
            Text(uiText(task))
            if (mission.activity == KidsStemActivity.BUILD_ARRAY) KidsStemGrid(mission, size, busy) { triedModel = true }
            else KidsStemModel(mission, size, busy) { triedModel = true }
            KidsPrimaryButton(onClick = { onDone(stop, null, "") }, enabled = !busy && triedModel,
                modifier = Modifier.heightIn(min = size)) { Text(uiText("I tried it")) }
        }
        KidsAdventureStop.FIND -> {
            var note by rememberSaveable(page.day.toString(), mission.activity.name) { mutableStateOf("") }
            Text(uiText("Record what happened"), style = MaterialTheme.typography.titleLarge)
            HaloTextField(value = note, onValueChange = { note = it.take(240) }, kind = VoiceFieldKind.TEXT,
                label = { Text(uiText("What did you notice?")) }, enabled = !busy, maxChars = 240)
            KidsPrimaryButton(onClick = { onDone(stop, null, note) }, enabled = !busy && note.isNotBlank(),
                modifier = Modifier.heightIn(min = size)) { Text(uiText("Save my observation")) }
        }
        KidsAdventureStop.TELL -> {
            Text(uiText("Explain your result"), style = MaterialTheme.typography.titleLarge)
            Text(uiText("Tell someone what you predicted, how you checked it, and what you would change next time."))
            Text(page.observation)
            KidsPrimaryButton(onClick = { onDone(stop, null, "") }, enabled = !busy,
                modifier = Modifier.heightIn(min = size)) { Text(uiText("Finish my mission")) }
        }
    }
}

@Composable
private fun KidsStemGrid(mission: KidsStemMission, minimumTarget: androidx.compose.ui.unit.Dp, busy: Boolean, onTried: () -> Unit) {
    var rotated by rememberSaveable(mission.first, mission.second) { mutableStateOf(false) }
    val rows = if (rotated) mission.second else mission.first
    val columns = if (rotated) mission.first else mission.second
    val dots = MaterialTheme.colorScheme.onPrimaryContainer
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(uiText("%1\$d rows of %2\$d dots", rows, columns), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Canvas(Modifier.size(162.dp)) {
                val step = size.minDimension / maxOf(rows, columns)
                val left = (size.width - step * (columns - 1)) / 2
                val top = (size.height - step * (rows - 1)) / 2
                repeat(rows) { row ->
                    repeat(columns) { column ->
                        drawCircle(dots, radius = step * 0.22f, center = Offset(left + column * step, top + row * step))
                    }
                }
            }
            OutlinedButton(onClick = { rotated = !rotated; onTried() }, enabled = !busy, modifier = Modifier.heightIn(min = minimumTarget)) {
                Text(uiText("Rotate grid"))
            }
        }
    }
}
