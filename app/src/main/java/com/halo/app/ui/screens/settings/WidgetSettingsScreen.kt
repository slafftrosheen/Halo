package com.halo.app.ui.screens.settings

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText
import com.halo.app.nativeactions.EverydayWidgetPicker
import com.halo.app.nativeactions.HaloNativeWidget
import com.halo.app.ui.adaptive.AdaptiveLearningSettings
import com.halo.app.ui.design.HaloScreenHeader
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

@Composable
internal fun WidgetSettingsScreen(onBack: () -> Unit, onManage: () -> Unit) {
    val context = LocalContext.current
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var useLauncherPicker by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HaloScreenHeader(uiText("Widgets"), navigation = onBack)
        Button(onClick = onManage, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(HaloGlyph.TOOL, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(uiText("Build and manage Today widgets"))
        }
        OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(HaloGlyph.HOME, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(uiText("Add an Android home-screen widget"))
        }
        SettingsLink(HaloGlyph.PHONE, "Add the Mini Halo widget", "Open Halo from your Android home screen", {
            useLauncherPicker = runCatching {
                val manager = AppWidgetManager.getInstance(context)
                !manager.isRequestPinAppWidgetSupported ||
                    !manager.requestPinAppWidget(ComponentName(context, HaloNativeWidget::class.java), null, null)
            }.getOrDefault(true)
        })
        if (useLauncherPicker) Text(uiText("Add Halo from your launcher's widget picker."),
            style = MaterialTheme.typography.bodySmall)
        AdaptiveLearningSettings()
    }
    if (showPicker) EverydayWidgetPicker(onDismiss = { showPicker = false })
}
