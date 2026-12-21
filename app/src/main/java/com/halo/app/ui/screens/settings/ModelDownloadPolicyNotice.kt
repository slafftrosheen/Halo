package com.halo.app.ui.screens.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.ui.components.rememberModeChangeAction
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.ai.OnlineFeature
import com.halo.app.ai.PrivacyMode
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText

/** Presentation of the one global policy. The transport still rechecks every request. */
@Composable
internal fun modelDownloadsAllowed(): Boolean {
    val mode by Graph.privacyModes.mode.collectAsStateWithLifecycle()
    val revision by Graph.privacyModes.profileChanges.collectAsStateWithLifecycle()
    val ready by Graph.kidsPreferences.loadedState.collectAsStateWithLifecycle()
    return remember(mode, revision, ready) {
        mode == PrivacyMode.CLOUD && Graph.privacyModes.sharingAcknowledged && ready &&
            OnlineFeature.CONNECTED_SERVICES in Graph.privacyModes.profile(PrivacyMode.CLOUD).onlineFeatures
    }
}

internal val LocalOpenDownloadSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun ModelDownloadPolicyNotice(allowed: Boolean = modelDownloadsAllowed(), inline: Boolean = false) {
    if (allowed) return
    if (LocalInspectionMode.current) {
        Text(stringResource(R.string.model_access_local))
        return
    }
    val ready by Graph.kidsPreferences.loadedState.collectAsStateWithLifecycle()
    val kids by Graph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val mode by Graph.privacyModes.mode.collectAsStateWithLifecycle()
    val settings = LocalOpenDownloadSettings.current
    val needPower = mode != PrivacyMode.CLOUD || !Graph.privacyModes.sharingAcknowledged
    if (!ready) return
    if (kids) {
        Text(uiText("A grown-up must allow Power mode in Kids settings."), style = MaterialTheme.typography.bodySmall)
        return
    }
    val changeMode = rememberModeChangeAction()
    val open = { if (needPower) changeMode(PrivacyMode.CLOUD) else settings?.invoke(); Unit }
    val label = stringResource(if (needPower) R.string.model_access_power else R.string.model_access_services)
    if (inline) {
        OutlinedButton(onClick = open, enabled = needPower || settings != null) { Text(label) }
        return
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(stringResource(if (needPower) R.string.model_access_local else R.string.model_access_online),
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = open, enabled = needPower || settings != null) { Text(label) }
        }
    }
}
