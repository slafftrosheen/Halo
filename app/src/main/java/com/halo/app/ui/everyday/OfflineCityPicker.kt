package com.halo.app.ui.everyday

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.everyday.collectors.*
import com.halo.app.everyday.collectors.android.PhoneCity
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.*

@Composable
internal fun OfflineCityPicker(busy: Boolean, error: String? = null, onDismiss: () -> Unit,
    weather: Boolean = false, onFollowPhone: ((OfflineCity) -> Unit)? = null, onChoose: (OfflineCity) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<OfflineCity>>(emptyList()) }
    var looking by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var locatingForFollow by remember { mutableStateOf<Boolean?>(null) }
    val locating = locatingForFollow != null
    var pendingFollow by rememberSaveable { mutableStateOf(false) }
    var locationError by remember { mutableStateOf<String?>(null) }
    val choose by rememberUpdatedState(onChoose)
    val follow by rememberUpdatedState(onFollowPhone)
    fun locate(followPhone: Boolean) {
        if (locating || busy) return
        locatingForFollow = followPhone
        locationError = null
        scope.launch {
            try {
                val city = PhoneCity.resolve(context, Graph.offlineCities)
                if (city == null) locationError = "No nearby city found. Check phone location or search for a city."
                else if (followPhone) follow?.invoke(city) else choose(city)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                locationError = "Phone location could not be read. Search for a city instead."
            } finally {
                locatingForFollow = null
            }
        }
    }
    val requestLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val followPhone = pendingFollow
        pendingFollow = false
        if (granted) locate(followPhone) else locationError = "Location permission is off. You can still search for a city."
    }
    fun useLocation(followPhone: Boolean) {
        keyboard?.hide()
        if (PhoneCity.permitted(context)) locate(followPhone) else {
            pendingFollow = followPhone
            requestLocation.launch(PhoneCity.permission)
        }
    }
    LaunchedEffect(query, retry) {
        rows = emptyList(); looking = true; failed = false
        try { delay(200); rows = Graph.offlineCities.search(query, limit = 30); looking = false }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { looking = false; failed = true }
    }
    EverydaySheet({ if (!busy) onDismiss() }) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.92f).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiText("Find a city"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onDismiss, enabled = !busy) { Text(uiText("Cancel")) }
            }
            HaloTextField(query, { query = it.take(120) }, kind = VoiceFieldKind.SEARCH,
                label = { Text(uiText("City or country code")) }, maxChars = 120, clearable = true,
                modifier = Modifier.fillMaxWidth(), enabled = !busy && !locating,
                leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null) })
            if (looking || busy || locating) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (weather && query.isBlank()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onFollowPhone != null) {
                            FilledTonalButton(onClick = { useLocation(true) }, enabled = !busy && !locating,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                HaloIcon(HaloGlyph.LOCAL, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (locatingForFollow == true) uiText("Finding nearby city…")
                                    else stringResource(R.string.city_follow_phone))
                            }
                            Text(stringResource(R.string.city_follow_phone_explanation),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = { useLocation(false) }, enabled = !busy && !locating,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (locatingForFollow == false) uiText("Finding nearby city…")
                                else if (onFollowPhone != null) stringResource(R.string.city_use_phone_once)
                                else uiText("Use phone location"))
                        }
                    }
                }
                locationError?.let { message -> item { EverydayMessage(message, true) } }
                error?.let { message -> item { EverydayMessage(message, true) } }
                if (failed) item {
                    EverydayMessage("City search could not be opened. Try again.", true)
                    TextButton({ retry++ }, Modifier.heightIn(min = 56.dp)) { Text(uiText("Retry")) }
                } else if (!looking && rows.isEmpty()) item {
                    Text(uiText("No matching city. Try another spelling or a larger nearby city."))
                }
                items(rows, key = { it.id }) { city ->
                    TextButton({
                        keyboard?.hide()
                        onChoose(city)
                    }, enabled = !busy && !locating, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("${city.name} · ${city.countryCode}", style = MaterialTheme.typography.titleSmall)
                            Text(city.zoneId, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    Text(OfflineCityCatalogue.ATTRIBUTION, style = MaterialTheme.typography.bodySmall)
                    Text(OfflineCityCatalogue.ATTRIBUTION_URL, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
