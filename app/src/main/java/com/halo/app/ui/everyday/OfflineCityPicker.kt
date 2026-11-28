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
import androidx.compose.ui.unit.dp
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.everyday.collectors.*
import com.halo.app.everyday.collectors.android.PhoneCity
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.*

@Composable
internal fun OfflineCityPicker(busy: Boolean, error: String? = null, onDismiss: () -> Unit,
    weather: Boolean = false, onChoose: (OfflineCity) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<OfflineCity>>(emptyList()) }
    var looking by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var locationError by remember { mutableStateOf<String?>(null) }
    val choose by rememberUpdatedState(onChoose)
    fun locate() {
        if (locating || busy) return
        locating = true
        locationError = null
        scope.launch {
            try {
                val city = PhoneCity.resolve(context, Graph.offlineCities)
                if (city == null) locationError = "No nearby city found. Check phone location or search for a city."
                else choose(city)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                locationError = "Phone location could not be read. Search for a city instead."
            } finally {
                locating = false
            }
        }
    }
    val requestLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) locate() else locationError = "Location permission is off. You can still search for a city."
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
            OutlinedTextField(query, { query = it.take(120) }, label = { Text(uiText("City or country code")) },
                singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy && !locating,
                leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null) })
            if (looking || busy || locating) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (weather && query.isBlank()) item {
                    OutlinedButton(onClick = {
                        keyboard?.hide()
                        if (PhoneCity.permitted(context)) locate() else requestLocation.launch(PhoneCity.permission)
                    }, enabled = !busy && !locating, modifier = Modifier.fillMaxWidth()) {
                        HaloIcon(HaloGlyph.LOCAL, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(uiText(if (locating) "Finding nearby city…" else "Use phone location"))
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
