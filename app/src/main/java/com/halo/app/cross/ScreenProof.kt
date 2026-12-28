package com.halo.app.cross

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.language.uiText
import com.halo.cognition.language.ScenarioKind

internal val screenSwatches = listOf("FFFFFF","000000","FF0000","00FF00","0000FF","808080","FFE2B8","D5EEFF")
internal fun patchColor(hex: String): Int {
    require(hex.matches(Regex("[A-Fa-f0-9]{6}")))
    return hex.toInt(16) or 0xff000000.toInt()
}

internal fun patchReport(hex: String): ScenarioResult {
    val value = patchColor(hex)
    val levels = listOf("R" to (value shr 16 and 255),"G" to (value shr 8 and 255),"B" to (value and 255))
    val ink = if (contrastRatio(value,0) >= contrastRatio(value,-1)) "#000000" else "#FFFFFF"
    return ScenarioResult(listOf("Color" to colorLabel(value),"RGB" to levels.joinToString(" / ") { it.second.toString() },
        "Text" to ink),DataGrid(listOf("RGB","0–255"),levels.map { listOf(it.first,it.second.toString()) }),1)
}

@Composable
internal fun ScreenCheckButton(initial: String = "FFFFFF") {
    if (!canUseScenarios()) return
    var open by remember(initial) { mutableStateOf(false) }
    OutlinedButton({ open = true },Modifier.fillMaxWidth()) { Text(uiText("Screen check and light")) }
    if (open) Dialog({ open = false },properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp)) {
                Button({ open = false }) { Text(uiText("Close")) }
                androidx.compose.foundation.lazy.LazyColumn {
                    item { ScenarioCard(ScenarioKind.DISPLAY,listOf(initial)) }
                }
            }
        }
    }
}

@Composable
internal fun ScreenSwatches(choose: (String) -> Unit) {
    Strip {
        screenSwatches.forEach { hex ->
            Surface({ choose(hex) },Modifier.size(48.dp).semantics { contentDescription = "#$hex" },
                shape = MaterialTheme.shapes.medium,color = Color(patchColor(hex)),
                border = BorderStroke(1.dp,MaterialTheme.colorScheme.outline)) {}
        }
    }
}

@Composable
internal fun ShowPatch(hex: String) {
    var open by remember(hex) { mutableStateOf(false) }
    Text(uiText("Inspect by eye. Tap the color to close. Brightness stays unchanged."),style = MaterialTheme.typography.bodySmall)
    OutlinedButton({ open = true },Modifier.fillMaxWidth()) { Text(uiText("Show solid color")) }
    if (!open || !canUseScenarios()) return
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _,event -> if (event == Lifecycle.Event.ON_PAUSE) open = false }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Dialog({ open = false },properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false,securePolicy = SecureFlagPolicy.SecureOn)) {
        val close = uiText("Close")
        Surface(Modifier.fillMaxSize().clickable(onClickLabel = close) { open = false }
            .semantics { contentDescription = "#$hex" },color = Color(patchColor(hex))) {}
    }
}
