package com.halo.app.ui.screens.settings

import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.ai.CuratedLocalCatalog
import com.halo.app.ai.CuratedLocalRole
import com.halo.app.ai.LocalModelDeviceFit

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import com.halo.app.ui.fx.HaloProgressRing
import com.halo.app.ui.fx.HaloFxAnimation
import com.halo.app.ui.fx.HaloFxMoment
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.halo.providers.litert.runtime.LocalModelRoleQualification
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.halo.app.ui.design.HaloScreenHeader
import com.halo.app.ui.design.HaloSpacing
import com.halo.app.ui.theme.HaloPastelMint
import com.halo.providers.litert.LiteRtToolProbeResult
import com.halo.providers.litert.LiteRtToolQualification
import com.halo.providers.litert.runtime.LiteRtControlProbeResult
import com.halo.providers.litert.models.DownloadState
import com.halo.providers.litert.models.LiteRtCatalogAccess
import com.halo.providers.litert.models.LiteRtCatalogModel
import com.halo.providers.litert.models.LiteRtModelFailureRecord
import com.halo.providers.litert.models.LocalModelDescriptor
import com.halo.providers.litert.models.LocalModelValidation
import com.halo.providers.litert.models.ModelVerificationResult
import com.halo.providers.litert.runtime.LocalModelBenchmarkResult
import com.halo.providers.litert.runtime.LocalModelDevelopmentRunner
import com.halo.providers.litert.runtime.LocalModelSmokeTestResult
import com.halo.sdk.provider.LocalComputeBackend

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnDeviceModelsScreen(viewModel: IntelligenceViewModel, onBack: () -> Unit, onConfigureRoles: () -> Unit = {}, onAudioLab: () -> Unit = {}, onVisionLab: () -> Unit = {}, onLocalSearch: () -> Unit = {}, technical: Boolean = false) {
    SettingsChildZone(if (technical) "Local model lab" else "On-device models", onBack, listOf(settingsChildLink("onConfigureRoles", "Model roles", onConfigureRoles), settingsChildLink("onLocalSearch", "Find related notes", onLocalSearch)))
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val downloadsAllowed = modelDownloadsAllowed()
    val hubStatus by (viewModel.hubSyncState ?: remember { kotlinx.coroutines.flow.MutableStateFlow("Offline catalog") }).collectAsStateWithLifecycle()
    val deviceContext = androidx.compose.ui.platform.LocalContext.current
    var capacityRevision by remember { mutableStateOf(0) }
    // Refresh on transfer stage/inventory/pressure changes, not every downloaded byte.
    val memory by rememberLocalModelCapacity(deviceContext, listOf(
        ui.downloadStates.mapValues { it.value.javaClass.name }, ui.localModels, ui.memoryPressure, capacityRevision))
    val freeStorage = memory.freeStorage
    val intentSettings = remember { com.halo.app.di.ManualDependencyGraph.storage }
    val starterPack = remember { com.halo.app.di.ManualDependencyGraph.localRolePackInstaller }
    val starterPackState by starterPack.state.collectAsStateWithLifecycle()
    var starterPreview by remember { mutableStateOf<com.halo.app.ai.LocalRolePackDownloadPreview?>(null) }
    LaunchedEffect(starterPack, starterPackState.phase, starterPackState.transactionId, capacityRevision) {
        starterPreview = null
        if (!starterPackState.busy && !starterPackState.recoveryRequired &&
            starterPackState.phase != com.halo.app.ai.LocalRolePackPhase.COMPLETE) {
            starterPreview = try { starterPack.downloadPreview() }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { null }
        }
    }
    var localIntentEnabled by rememberSaveable {
        mutableStateOf(com.halo.app.ai.LocalIntentModelRouter.isEnabled(intentSettings))
    }
    var intentModelId by rememberSaveable {
        mutableStateOf(intentSettings.getString(com.halo.app.ai.LocalIntentModelRouter.MODEL_KEY)
            ?: com.halo.app.ai.LocalIntentModelRouter.DEFAULT_ID)
    }
    // Technical benchmarking is available only after enabling Developer tools in Settings.
    val developerToolsEnabled = CuratedLocalCatalog.allowsDiscovery(technical, remember {
        com.halo.app.di.ManualDependencyGraph.storage.getBoolean("halo_developer_tools_enabled", false)
    })
    var advanced by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var modelUse by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(LocalModelUse.ALL) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var scope by rememberSaveable { mutableStateOf(DownloadScope.ALL) }
    var removal by remember { mutableStateOf<ModelRemoval?>(null) }
    val focusManager = LocalFocusManager.current
    val browseScope = rememberCoroutineScope()
    var licensedModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var showVoiceSetup by rememberSaveable { mutableStateOf(false) }
    var detailsFor by rememberSaveable { mutableStateOf<String?>(null) }

    val importMessage by viewModel.modelOperationNotice.collectAsStateWithLifecycle()
    val importProgress by (viewModel.importStatus ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsStateWithLifecycle()
    val tokenApplied by (viewModel.hubTokenApplied ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsStateWithLifecycle()
    val inventory by (viewModel.localInventoryState ?: remember { kotlinx.coroutines.flow.MutableStateFlow<com.halo.providers.litert.models.LocalModelInventoryState>(com.halo.providers.litert.models.LocalModelInventoryState.Loading) }).collectAsStateWithLifecycle()
    val inventoryReady = inventory is com.halo.providers.litert.models.LocalModelInventoryState.Ready
    var filesFilter by rememberSaveable { mutableStateOf(LocalInventoryFilter.ALL) }
    var sizeLimit by rememberSaveable { mutableStateOf(ModelSizeLimit.ANY) }
    var comparingFiles by rememberSaveable { mutableStateOf(false) }
    val effectiveSize = if (developerToolsEnabled) ModelSizeLimit.ANY else sizeLimit
    val effectiveFilesFilter = if (developerToolsEnabled || filesFilter == LocalInventoryFilter.TRANSFERRING ||
        filesFilter == LocalInventoryFilter.ATTENTION) filesFilter else LocalInventoryFilter.ALL
    var accessOpen by rememberSaveable { mutableStateOf(false) }
    var accessToken by remember { mutableStateOf("") }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            // Some document providers grant only temporary access; import immediately in that case.
            runCatching { deviceContext.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            viewModel.importModelUri(uri)
        }
    }

    val purpose by viewModel.candidatePurpose.collectAsStateWithLifecycle()
    val effectiveUse = if (developerToolsEnabled || modelUse != LocalModelUse.TOOLS)
        modelUse else LocalModelUse.ALL
    val retainedIds = buildSet {
        addAll(ui.localModels.map { it.id })
        addAll(ui.downloadStates.filterValues { it != DownloadState.NotInstalled }.keys)
        addAll(listOfNotNull(ui.activeModelId, ui.residentModelId, intentModelId))
    }
    val visibleCatalog = if (developerToolsEnabled) ui.catalogModels
        else CuratedLocalCatalog.visible(ui.catalogModels, retainedIds)
    val installedIds = ui.localModels.mapTo(hashSetOf()) { it.id }
    val transfers = transferCounts(ui.downloadStates, ui.localModels, visibleCatalog.mapTo(hashSetOf()) { it.id } + installedIds)
    val downloadScope = if (developerToolsEnabled) DownloadScope.ALL else scope
    val catalogModels = browseLocalModels(visibleCatalog, query, effectiveUse).filter { model ->
        effectiveSize.matches(model.expectedBytes) &&
            downloadScope.matches(model, model.id in installedIds, ui.downloadStates[model.id]) &&
            (!developerToolsEnabled || purpose == null || purpose in model.evaluationPurposes) &&
            effectiveFilesFilter.matches(ui.localModels.firstOrNull { it.id == model.id }, ui.downloadStates[model.id] ?: DownloadState.NotInstalled) &&
            (inventoryReady || effectiveFilesFilter == LocalInventoryFilter.ALL)
    }
    .sortedWith(compareBy<LiteRtCatalogModel> {
        if (downloadScope == DownloadScope.MINE) transferPriority(ui.downloadStates[it.id]) else 0
    }.thenBy {
        when {
            localGenerationIsCurrent(ui.localModels.firstOrNull { local -> local.id == it.id }, it.id in ui.generationProvenIds) -> -2
            ui.localModels.any { local -> local.id==it.id && local.valid } -> -1
            else -> com.halo.app.ai.LocalModelDeviceFit.assess(it.expectedBytes,freeStorage,memory.availMem,memory.totalMem,it.minDeviceRamGb).ordinal
        }
    }.thenBy { it.expectedBytes })
    val evidence by (viewModel.roleEvidence?.state ?: remember { kotlinx.coroutines.flow.MutableStateFlow(com.halo.app.ai.LocalRoleEvidenceState()) }).collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.roleEvidence?.invalidate() }
    val catalogIds = ui.catalogModels.mapTo(hashSetOf()) { it.id }
    val importedModels = ui.localModels.filter { local -> local.id !in catalogIds &&
        effectiveSize.matches(local.bytes) && downloadScope.matches(null, true, null) &&
        (effectiveUse != LocalModelUse.TEXT || local.supportsText) &&
        effectiveUse.matches(local.supportsVision, local.supportsAudio, local.supportsTools || local.supportsText) &&
        effectiveFilesFilter.matches(local, ui.downloadStates[local.id] ?: DownloadState.NotInstalled) &&
        (query.isBlank() || local.displayName.contains(query.trim(), true) || local.id.contains(query.trim(), true)) }

    if (comparingFiles && !developerToolsEnabled && catalogModels.isNotEmpty()) {
        ModelQuickList(catalogModels, ui.downloadStates, ui.localModels.filter { it.valid }.mapTo(hashSetOf()) { it.id },
            memory, close = { comparingFiles = false }) { id ->
            comparingFiles = false
            catalogScrollIndex(catalogModels, id)?.let { index ->
                browseScope.launch { listState.scrollToItem(index) }
            }
        }
    }
    removal?.let { request ->
        val current = ui.localModels.singleOrNull { it.id == request.id }
        val state = ui.downloadStates[request.id]
        if (!request.stillApplies(current, state)) {
            LaunchedEffect(request) { removal = null }
        } else {
            ModelRemovalDialog(request, selected = request.id == ui.activeModelId,
                blocked = !inventoryReady || request.id == ui.busyModelId || request.id == ui.verifyingModelId ||
                    (!request.partial && request.id == ui.residentModelId),
                onDismiss = { removal = null },
                onConfirm = {
                    removal = null
                    if (request.partial) viewModel.discardPartialDownload(request.id)
                    else request.file?.let(viewModel::deleteModel)
                })
        }
    }
    visibleCatalog.singleOrNull { it.id == licensedModelId && canRequestHubAccess(it, developerToolsEnabled) }?.let { model ->
        GatedModelDialog(model, tokenApplied, downloadsAllowed,
            onDownload = { token ->
                viewModel.downloadLicensedHubModel(model, token)
                licensedModelId = null
            },
            onDismiss = { licensedModelId = null })
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(HaloSpacing.screen), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "browse_controls") { Column {
        if (!com.halo.app.ui.presence.LocalShellHaloOrb.current) HaloScreenHeader(uiText(if (developerToolsEnabled) "Local model lab" else "On-device models"),
            uiText(if (developerToolsEnabled) "Inspect model files and measured results" else "Download models for answers on this phone."), navigation = onBack)
        if (!developerToolsEnabled) {
            ModelShelfHeading(R.drawable.halo_ic_on_device, uiText("On-device models"),
                if (inventoryReady && freeStorage >= 0) stringResource(R.string.model_access_storage, ui.localModels.count { it.valid },
                    android.text.format.Formatter.formatShortFileSize(deviceContext, freeStorage))
                else stringResource(R.string.hub_download_intro))
            Spacer(Modifier.height(10.dp))
        }
        ModelDownloadPolicyNotice(downloadsAllowed)
        if (!developerToolsEnabled) {
            TextButton(onClick = { capacityRevision++; viewModel.refreshLocalInventory() }, enabled = importProgress == null) {
                Text(uiText("Refresh on-device files"))
            }
        }
        if (developerToolsEnabled) {
            OutlinedButton(onClick = {
                runCatching {
                    deviceContext.startActivity(android.content.Intent(
                        deviceContext,
                        com.halo.app.lab.bridge.HaloLabConsentActivity::class.java,
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.halo_lab_consent_manage))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (developerToolsEnabled) TextButton(onClick = onConfigureRoles) { Text(uiText("Configure model roles")) }
            if (developerToolsEnabled) TextButton(onClick = { accessOpen = !accessOpen }) {
                Text(uiText(if (accessOpen) "Hide advanced details" else "Other model sources"))
            }
        }
        if (accessOpen && developerToolsEnabled) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) },
                    enabled = importProgress == null) { Text(uiText("Import file")) }
                OutlinedButton(onClick = { capacityRevision++; viewModel.refreshLocalInventory() },
                    enabled = importProgress == null) { Text(uiText("Refresh on-device files")) }
                OutlinedButton(onClick = { viewModel.syncHubModels(query) },
                    enabled = downloadsAllowed && hubStatus != "Syncing models…") { Text(uiText("Sync Hugging Face")) }
            }
            Text(uiText("Import a fully downloaded .litertlm file. GGUF and .tflite files are not supported by this runtime."),
                style = MaterialTheme.typography.bodySmall)
            Text(uiText(hubStatus), style = MaterialTheme.typography.bodySmall)
            HaloTextField(accessToken, { accessToken = it.take(512) }, kind = VoiceFieldKind.SECRET,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                label = { Text(uiText("Hugging Face read token")) }, singleLine = true, maxChars = 512)
            Text(uiText(if (tokenApplied) "A token is applied for this app session. It is not saved to disk."
                else "No token applied. Public models can still be downloaded."), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { viewModel.applyHubToken(accessToken); accessToken = "" },
                    enabled = com.halo.providers.litert.models.isHuggingFaceReadToken(accessToken)) { Text(uiText("Apply token")) }
                TextButton(onClick = { viewModel.clearHubToken(); accessToken = "" }, enabled = tokenApplied) { Text(uiText("Clear token")) }
            }
            Text(uiText("A token does not accept a model license. Accept the publisher's license using the same Hugging Face account."),
                style = MaterialTheme.typography.bodySmall)
        }
        importProgress?.let { Text(uiText(it)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        importMessage?.let { Text(uiText(it), style = MaterialTheme.typography.bodyMedium) }
        if (!inventoryReady) Text(uiText(if (inventory is com.halo.providers.litert.models.LocalModelInventoryState.Failed)
            "Could not check on-device files. Tap Refresh on-device files to retry." else "Checking on-device model files…"),
            style = MaterialTheme.typography.bodyMedium)
        if (developerToolsEnabled) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LocalInventoryFilter.entries.forEach { filter ->
                    FilterChip(filesFilter == filter, { filesFilter = filter },
                        label = { Text(uiText(filter.label)) }, enabled = inventoryReady || filter == LocalInventoryFilter.ALL)
                }
            }
            Text(uiText("On-device files") + ": ${ui.localModels.size} · " + uiText("Verified artifacts") +
                ": ${ui.localModels.count { it.verified }}", style = MaterialTheme.typography.labelLarge)
        }

        if (developerToolsEnabled && purpose != null) Row {
            Text(uiText("Candidates for %1\$s testing", purpose?.name?.lowercase()?.replace('_', ' ') ?: "—"))
            TextButton(onClick = { viewModel.candidatePurpose.value = null }) { Text(uiText("Show all")) }
        }
        val activeSetup = starterPackState.busy || starterPackState.recoveryRequired ||
            starterPackState.canResume || starterPackState.canRollback || starterPackState.canKeepFiles
        if (!developerToolsEnabled && !activeSetup) {
            Surface(onClick = { showVoiceSetup = !showVoiceSetup }, shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Box(Modifier.padding(10.dp)) {
                    ModelShelfHeading(R.drawable.halo_ic_voice,
                        stringResource(if (showVoiceSetup) R.string.hub_hide_voice else R.string.hub_show_voice))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (developerToolsEnabled || showVoiceSetup || activeSetup) {
        Spacer(Modifier.height(HaloSpacing.sm))
        Surface(shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(uiText("Understand requests locally"),
                            style = MaterialTheme.typography.titleSmall)
                        Text(uiText("A small on-device model helps Halo distinguish actions from questions. It cannot perform actions itself."),
                            style = MaterialTheme.typography.bodySmall)
                        Text(uiText("halo uses this model only after it passes the request check on this phone and is already ready. Standard commands remain available."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = localIntentEnabled, onCheckedChange = { enabled ->
                        intentSettings.putBoolean(com.halo.app.ai.LocalIntentModelRouter.ENABLED_KEY,enabled)
                        localIntentEnabled = enabled
                    })
                }
                val tinyCandidates = visibleCatalog.filter { model ->
                    (developerToolsEnabled || CuratedLocalCatalog.entry(model)?.role == CuratedLocalRole.INTENT_CANDIDATE || model.id == intentModelId) &&
                    model.task == com.halo.providers.litert.models.LiteRtArtifactTask.GENERATION &&
                    model.tier == com.halo.providers.litert.models.LiteRtModelTier.SMALL &&
                    ui.localModels.any { local -> local.id == model.id && local.valid && local.verified &&
                        local.sha256 == model.sha256 }
                }
                if (tinyCandidates.isEmpty())
                    Text(uiText("Install a small local model to try on-device request recognition. Standard commands work without it."),
                        style = MaterialTheme.typography.bodySmall)
                else tinyCandidates.forEach { model ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(
                            selected = intentModelId == model.id,
                            enabled = localIntentEnabled,
                            onClick = {
                                intentSettings.putString(com.halo.app.ai.LocalIntentModelRouter.MODEL_KEY,model.id)
                                intentModelId = model.id
                            })
                        Text(model.displayName,Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(uiText("Intent recognition stays on this phone and uses no cloud provider. Uncertain requests are not executed automatically."),
                    style = MaterialTheme.typography.bodySmall)
            }
        }

        Surface(shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(uiText("Private voice and intent starter bundle"), style = MaterialTheme.typography.titleSmall)
                Text(uiText("Optionally download the Qwen intent candidate, Whisper Small, Silero VAD and Supertonic voice files together. Halo checks the files but does not select models or claim device quality."),
                    style = MaterialTheme.typography.bodySmall)
                PrivateOfflinePackDetails(memory.totalMem, starterPack, downloadsAllowed)
                if (!starterPack.available) Text(uiText("The starter bundle is unavailable."),
                    style = MaterialTheme.typography.bodySmall)
                starterPreview?.let { preview ->
                    Text(uiText("Download: about %1\$s", android.text.format.Formatter.formatFileSize(deviceContext, preview.downloadBytes)),
                        style = MaterialTheme.typography.bodySmall)
                    Text(uiText("Additional free space needed: about %1\$s", android.text.format.Formatter.formatFileSize(deviceContext, preview.requiredStorageBytes)),
                        style = MaterialTheme.typography.bodySmall)
                    if (!preview.hasEnoughStorage) Text(uiText("Not enough free space for this bundle."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                when (starterPackState.phase) {
                    com.halo.app.ai.LocalRolePackPhase.IDLE -> Text(uiText("No starter bundle setup is active."), style = MaterialTheme.typography.bodySmall)
                    com.halo.app.ai.LocalRolePackPhase.PREFLIGHT -> Text(uiText("Checking available storage…"), style = MaterialTheme.typography.bodySmall)
                    com.halo.app.ai.LocalRolePackPhase.INSTALLING -> {
                        Text(uiText(when (starterPackState.stage) {
                            com.halo.app.ai.LocalRolePackStage.INTENT -> "Downloading intent candidate…"
                            com.halo.app.ai.LocalRolePackStage.SPEECH_RECOGNITION -> "Downloading listening model…"
                            com.halo.app.ai.LocalRolePackStage.SPEECH_ACTIVITY -> "Installing hands-free support…"
                            com.halo.app.ai.LocalRolePackStage.SPEECH_OUTPUT -> "Downloading voice pack…"
                            com.halo.app.ai.LocalRolePackStage.DONE -> "Verifying model files…"
                        }), style = MaterialTheme.typography.bodySmall)
                        if (starterPackState.totalBytes > 0L) LinearProgressIndicator(
                            progress = { (starterPackState.downloadedBytes.toFloat() / starterPackState.totalBytes).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    com.halo.app.ai.LocalRolePackPhase.PAUSED -> Text(uiText("Model setup is paused. Resume it or roll back only the files added by this setup."), style = MaterialTheme.typography.bodySmall)
                    com.halo.app.ai.LocalRolePackPhase.FAILED -> Text(if (starterPackState.message == com.halo.app.ai.LOCAL_ROLE_PACK_REPAIR_REQUIRED)
                        stringResource(R.string.offline59_repair) else if (starterPackState.message == com.halo.sdk.provider.MODEL_DOWNLOAD_BLOCKED_MESSAGE)
                        uiText(com.halo.sdk.provider.MODEL_DOWNLOAD_BLOCKED_MESSAGE) else uiText("Model setup did not finish. Check storage or connection, then resume or roll back the files added by this setup."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    com.halo.app.ai.LocalRolePackPhase.ROLLING_BACK -> Text(uiText("Removing models added by this setup…"), style = MaterialTheme.typography.bodySmall)
                    com.halo.app.ai.LocalRolePackPhase.ROLLBACK_FAILED -> Text(uiText(starterPackState.message
                        ?: "Some new models are still in use. Close the task using them, then retry rollback."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    com.halo.app.ai.LocalRolePackPhase.COMPLETE -> Text(uiText("Starter bundle files are installed and checked. Choose a listening model and audition a voice before use. The Qwen artifact remains an unselected candidate."),
                        style = MaterialTheme.typography.bodySmall)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!starterPackState.recoveryRequired && starterPackState.phase != com.halo.app.ai.LocalRolePackPhase.COMPLETE &&
                        starterPackState.phase != com.halo.app.ai.LocalRolePackPhase.ROLLING_BACK &&
                        starterPackState.phase != com.halo.app.ai.LocalRolePackPhase.ROLLBACK_FAILED) {
                        OutlinedButton(onClick = starterPack::startOrResume, enabled = !starterPackState.busy && starterPack.available && starterPreview?.hasEnoughStorage == true &&
                            (downloadsAllowed || starterPreview?.downloadBytes == 0L),
                            modifier = Modifier.fillMaxWidth()) {
                            Text(uiText(if (starterPackState.canResume) "Resume private starter bundle" else "Install private starter bundle"))
                        }
                    }
                    if (starterPackState.phase == com.halo.app.ai.LocalRolePackPhase.INSTALLING ||
                        starterPackState.phase == com.halo.app.ai.LocalRolePackPhase.PREFLIGHT) {
                        TextButton(onClick = starterPack::pause, modifier = Modifier.fillMaxWidth()) { Text(uiText("Pause setup")) }
                    }
                    if (starterPackState.canRollback) {
                        TextButton(onClick = starterPack::rollback, enabled = !starterPackState.busy,
                            modifier = Modifier.fillMaxWidth()) {
                            Text(uiText(if (starterPackState.phase == com.halo.app.ai.LocalRolePackPhase.ROLLBACK_FAILED) "Retry rollback" else "Roll back starter bundle"))
                        }
                    }
                    if (starterPackState.canKeepFiles) {
                        TextButton(onClick = starterPack::keepDownloadedFiles, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.pack39_keep_files))
                        }
                        Text(stringResource(R.string.pack39_keep_explanation), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        }
        if (developerToolsEnabled) Text(uiText("Sorted for this phone. Memory estimates are guidance; test a model before relying on it."), style = MaterialTheme.typography.bodySmall)
        if (developerToolsEnabled) TextButton(onClick = { advanced = !advanced }) {
            Text(uiText(if (advanced) "Hide developer diagnostics" else "Developer diagnostics"))
        }
        if (advanced && developerToolsEnabled) {
        InstalledModelComparisonSection(viewModel, ui.localModels.filter { descriptor ->
            descriptor.verified && localGenerationIsCurrent(descriptor, descriptor.id in ui.generationProvenIds) &&
                ui.catalogModels.any { it.id == descriptor.id && it.task == com.halo.providers.litert.models.LiteRtArtifactTask.GENERATION }
        })
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = onAudioLab) { Text(uiText("Local audio test")) }
            TextButton(onClick = onVisionLab) { Text(uiText("Vision Lab")) }
        }
        if (com.halo.app.ai.MobileModelAdvice.isEightGbClass(memory.totalMem)) {
            Text(com.halo.app.ai.MobileModelAdvice.tierLabel(memory.totalMem) + " · " +
                com.halo.app.ai.MobileModelAdvice.computePlan(memory.totalMem),
                style = MaterialTheme.typography.bodySmall)
            Text(uiText("Conservative guidance, not model qualification. 4/6GB phones use CPU-first AUTO; an explicit GPU test is still available. Active heavy compute is serialized."),
                style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { viewModel.runModelMatrix() },
                enabled = !ui.runningMatrix && !ui.runningRoleMatrix,
                shape = com.halo.app.ui.design.HaloShapes.control
            ) {
                Text(uiText(if (ui.runningMatrix) "Running matrix…" else "Run smoke matrix"))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { viewModel.runRoleSuite() }, enabled = !ui.runningRoleMatrix && !ui.runningMatrix && ui.busyModelId == null) {
                Text(uiText("Run installed role matrix"))
            }
            if (ui.runningRoleMatrix) TextButton(onClick = viewModel::cancelRoleMatrix) { Text(uiText("Cancel")) }
        }
        if (evidence.history.isNotEmpty()) {
            Text(uiText("Current device · Durable role matrix"), style = MaterialTheme.typography.titleSmall)
            Text(uiText("Text and tool checks use English fixtures. Other languages require separate tests."), style = MaterialTheme.typography.bodySmall)
            Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                evidence.history.distinctBy { it.artifactId }.forEach { history ->
                    val row = evidence.current.firstOrNull { it.artifactId == history.artifactId }
                    Text("${history.artifactId} · ${row?.backend ?: history.backend} · " + if (row == null) "Needs retest" else
                        "FAST ${row.warmMedianMs ?: "—"} ms · CHAT ${row.chatPassed}/${row.chatTotal} · REASONING ${row.reasoningPassed}/${row.reasoningTotal} · AGENTIC ${row.toolProtocol} ${row.agenticVerdict} · ${if (row.stable) "Stable" else "Measured but unstable"} · Tested ${row.testedAtMs}", style = MaterialTheme.typography.bodySmall)
                    val suggested = evidence.recommendations.filterValues { it.recommended?.modelId == history.artifactId }.keys
                    if (suggested.isNotEmpty()) Text(uiText("Suggested roles: %1\$s", suggested.joinToString()), style = MaterialTheme.typography.labelSmall)
                    TextButton(onClick = { viewModel.runRoleSuite(history.artifactId) }, enabled = !ui.runningRoleMatrix && !ui.runningMatrix && ui.busyModelId == null) { Text(uiText("Retest")) }
                }
            }
            TextButton(onClick = { viewModel.roleEvidence?.report(com.halo.app.BuildConfig.HALO_SOURCE_ID)?.let { clipboard.setText(AnnotatedString(it)) } }) { Text(uiText("Copy current device results")) }
        }
        if (ui.roleRows.isNotEmpty()) {
            val report = LocalModelRoleQualification.report(ui.roleRows, com.halo.app.BuildConfig.HALO_SOURCE_ID)
            Text(report.trim(), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()))
            Row {
                TextButton(onClick = { clipboard.setText(AnnotatedString(report)) }) { Text(uiText("Copy role matrix")) }
                TextButton(onClick = onConfigureRoles) { Text(uiText("Configure model roles")) }
            }
            if (ui.roleRows.any { it.agentic?.verdict == com.halo.providers.litert.runtime.LocalRoleProbeVerdict.PASS && it.agentic?.provenanceRetained == false })
                Text(if (viewModel.roleEvidence != null) "Role evidence is separate from Benchmark calibration provenance" else "Session pass · run Benchmark to retain device/runtime provenance", style = MaterialTheme.typography.bodySmall)
        }

        if (ui.matrixRows.isNotEmpty()) {
            Spacer(Modifier.height(HaloSpacing.sm))
            Text(
                LocalModelDevelopmentRunner.formatTable(ui.matrixRows).trim(),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            )
        }

        }
        Spacer(Modifier.height(HaloSpacing.md))

        HaloTextField(
            value = query,
            onValueChange = { query = it.take(200) },
            clearable = true,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(if (developerToolsEnabled) uiText("Search catalog models") else stringResource(R.string.curated_models_search_label)) }, kind = VoiceFieldKind.SEARCH)

        if (!developerToolsEnabled) {
            DownloadScopeControls(scope) { scope = it; filesFilter = LocalInventoryFilter.ALL }
            if (inventoryReady) TransferShortcuts(transfers, effectiveFilesFilter) { selected ->
                filesFilter = selected
                if (selected != LocalInventoryFilter.ALL) {
                    query = ""
                    scope = DownloadScope.MINE
                    modelUse = LocalModelUse.ALL
                    sizeLimit = ModelSizeLimit.ANY
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Gemma 4", "Gemma 3", "Qwen").filter { family ->
                browseLocalModels(visibleCatalog, family, LocalModelUse.ALL).isNotEmpty()
            }.forEach { family ->
                FilterChip(query.equals(family, ignoreCase = true), onClick = {
                    query = if (query.equals(family, ignoreCase = true)) "" else family
                    modelUse = LocalModelUse.ALL
                    filesFilter = LocalInventoryFilter.ALL
                    if (developerToolsEnabled) viewModel.candidatePurpose.value = null
                }, label = { Text(family) })
            }
        }
        if (developerToolsEnabled) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("LFM2.5", "Granite", "Bonsai", "embeddinggemma").forEach { family ->
                TextButton(onClick = { query = family; viewModel.syncHubModels(family) }) {
                    Text(uiText("Find %1\$s", family))
                }
            }
        }
        Text(uiText("Community discovery finds source artifacts, not certified phone compatibility. Check model details and test locally."),
            style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(HaloSpacing.md))

        if (developerToolsEnabled) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LocalModelUse.entries.forEach { use -> FilterChip(effectiveUse == use, onClick = { modelUse = use }, label = { Text(uiText(use.label)) }) }
        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModelCapabilityFilter(effectiveUse) { modelUse = it }
            ModelSizePicker(effectiveSize) { sizeLimit = it }
            if (catalogModels.size > 1) TextButton(onClick = {
                focusManager.clearFocus()
                comparingFiles = true
            }) { Text(stringResource(R.string.model_quick_list)) }
        }
        if (effectiveUse == LocalModelUse.TOOLS) Text(uiText("Candidates include Halo prompt tool loops. Native tool calling is separate and requires artifact-specific evidence."), style = MaterialTheme.typography.bodySmall)
        ModelResultsActions(
            count = catalogModels.size + importedModels.size,
            filtered = effectiveSize != ModelSizeLimit.ANY || query.isNotEmpty() || effectiveUse != LocalModelUse.ALL || downloadScope != DownloadScope.ALL ||
                effectiveFilesFilter != LocalInventoryFilter.ALL || (developerToolsEnabled && purpose != null),
            showResults = {
                focusManager.clearFocus()
                // All setup and search controls occupy a single item above the results.
                browseScope.launch { listState.scrollToItem(1) }
            },
            clearFilters = {
                sizeLimit = ModelSizeLimit.ANY
                scope = DownloadScope.ALL
                query = ""
                modelUse = LocalModelUse.ALL
                filesFilter = LocalInventoryFilter.ALL
                if (developerToolsEnabled) viewModel.candidatePurpose.value = null
            }
        )
        } }
            if (catalogModels.isEmpty() && importedModels.isEmpty()) item {
                Text(if (downloadScope == DownloadScope.MINE && query.isBlank() && effectiveUse == LocalModelUse.ALL &&
                    effectiveSize == ModelSizeLimit.ANY && effectiveFilesFilter == LocalInventoryFilter.ALL && inventoryReady)
                    stringResource(R.string.model_mine_empty)
                    else uiText("No local models match these filters. Try another capability or clear the search."), Modifier.padding(vertical = 12.dp))
            }
            items(catalogModels, key = { it.id }) { model ->
                val descriptor = ui.localModels.firstOrNull { it.id == model.id }
                val downloadState = ui.downloadStates[model.id] ?: DownloadState.NotInstalled
                val verification = ui.verifications[model.id]
                val requestedBackend = ui.requestedBackends[model.id] ?: model.runtimeProfile.preferredBackend
                val resident = ui.residentModelId == model.id
                val selected = ui.activeModelId == model.id

                val measured = evidence.current.firstOrNull { it.artifactId == model.id }
                if (developerToolsEnabled) com.halo.app.ai.MobileModelAdvice.forModel(model.id, memory.totalMem, android.os.Build.MODEL, model.sha256)?.let { advice ->
                    Text("${advice.role} · ${advice.explanation}",
                        style = MaterialTheme.typography.bodySmall)
                }
                ModelCard(
                    model = model,
                    consumerCatalog = !developerToolsEnabled,
                    allowImport = developerToolsEnabled,
                    deviceFit = LocalModelDeviceFit.assess(model.expectedBytes, freeStorage, memory.availMem,
                        memory.totalMem, model.minDeviceRamGb, installed = descriptor?.valid == true),
                    inventoryKnown = inventoryReady,
                    measuredRoles = measured,
                    needsRetest = evidence.history.any { it.artifactId == model.id } && measured == null,
                    descriptor = descriptor,
                    downloadState = downloadState,
                    verification = verification,
                    generationProven = localGenerationIsCurrent(descriptor, model.id in ui.generationProvenIds),
                    verifying = ui.verifyingModelId == model.id,
                    selected = selected,
                    resident = resident,
                    effectiveBackend = if (resident) ui.residentBackend else null,
                    effectiveContextTokens = if (resident) ui.residentContextTokens else null,
                    requestedBackend = requestedBackend,
                    contextOverride = viewModel.developerContext(model.id),
                    tuning = viewModel.modelTuning(model.id),
                    nativeThinkingSupported = viewModel.nativeThinkingSupported(model.id),
                    onTuning = { viewModel.setModelTuning(model.id, it) },
                    failureRecord = ui.modelFailureRecords[model.id],
                    smokeTest = currentSampleAnswer(descriptor, ui.smokeTests[model.id]),
                    benchmark = ui.benchmarkResults[model.id],
                    measuredProfile = ui.measuredProfiles[model.id],
                    memoryPressure = ui.memoryPressure,
                    toolProbe = ui.toolProbes[model.id],
                    controlProbe = ui.controlProbes[model.id],
                    toolQualification = ui.toolQualification[model.id]
                        ?: LiteRtToolQualification.NOT_APPLICABLE,
                    executionState = ui.nativeResources
                        .firstOrNull {
                            it.kind == com.halo.sdk.runtime.NativeResourceKind.HEAVY_LLM &&
                                it.ownerId == "litert_local"
                        }
                        ?.let { snapshot ->
                            when {
                                snapshot.executing -> "In use"
                                snapshot.state == com.halo.sdk.runtime.NativeResourceState.RESIDENT -> "Idle (resident)"
                                else -> snapshot.state.name.lowercase().replace('_', ' ')
                            }
                        },
                    busy = ui.busyModelId != null || ui.runningMatrix || ui.runningRoleMatrix,
                    checkingThisModel = ui.busyModelId == model.id,
                    detailsExpanded = developerToolsEnabled && detailsFor == model.id,
                    developerControls = advanced && developerToolsEnabled,
                    diagnosticsLine = listOfNotNull(
                        ui.litertLoadDiagnostics
                        ?.takeIf { it.modelId == model.id }
                        ?.technicalSummary()
                        ?: ui.litertAcquisitionDiagnostics
                            ?.takeIf { it.modelId == null || it.modelId == model.id }
                            ?.technicalSummary(),
                        ui.conversationDiagnostics?.takeIf { ui.residentModelId == model.id }?.summaryLine(),
                    ).joinToString("\n").takeIf { it.isNotEmpty() },
                    storagePreflightLine = ui.storagePreflightLines[model.id],
                    onDownload = { viewModel.downloadCatalogModel(model) },
                    downloadsAllowed = downloadsAllowed,
                    onResume = { viewModel.resumeCatalogDownload(model) },
                    onCancel = { viewModel.cancelDownload(model.id) },
                    onDiscardPartial = { removal = ModelRemoval(model.id, model.displayName, descriptor, downloadState, partial = true) },
                    onSelect = { viewModel.selectLocalModel(model.id) },
                    onSetUpEmbedding = onLocalSearch,
                    onVerify = { viewModel.verifyModel(model.id) },
                    onSmokeTest = { viewModel.smokeTestModel(model.id) },
                    onRoleSuite = { viewModel.runRoleSuite(model.id) },
                    onBenchmark = { viewModel.benchmarkModel(model.id) },
                    onProbeTools = { viewModel.probeModelTools(model.id) },
                    onProbeVision = { viewModel.probeModelVision(model.id) },
                    visionQualification = ui.visionQualification[model.id],
                    onControlProbe = { viewModel.runControlProbe(model.id) },
                    onGpuProbe = { viewModel.runGpuStabilityProbe(model.id) },
                    onUnload = { viewModel.unloadLocalModel() },
                    onDelete = { removal = ModelRemoval(model.id, model.displayName, descriptor, downloadState) },
                    onImport = {
                        if (canRequestHubAccess(model, developerToolsEnabled)) licensedModelId = model.id
                        else if (developerToolsEnabled) importLauncher.launch(arrayOf("*/*"))
                    },
                    onBackend = { backend -> viewModel.setDeveloperBackend(model.id, backend) },
                    onContext = { tokens -> viewModel.setDeveloperContext(model.id, tokens) },
                    onToggleDetails = { detailsFor = if (detailsFor == model.id) null else model.id },
                )
                if (advanced && developerToolsEnabled) {
                    val gpuReports by viewModel.gpuProbeStatus.collectAsStateWithLifecycle()
                    gpuReports[model.id]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                HorizontalDivider()
            }

            if (importedModels.isNotEmpty()) {
                item {
                    Text(
                        uiText("Imported models"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = HaloSpacing.md),
                    )
                }
                items(importedModels, key = { "imported-${it.id}" }) { descriptor ->
                    ImportedModelCard(
                        descriptor = descriptor,
                        developerControls = advanced && developerToolsEnabled,
                        measuredRoles = evidence.current.firstOrNull { it.artifactId == descriptor.id },
                        generationProven = localGenerationIsCurrent(descriptor, descriptor.id in ui.generationProvenIds),
                        selected = ui.activeModelId == descriptor.id,
                        resident = ui.residentModelId == descriptor.id,
                        failureRecord = ui.modelFailureRecords[descriptor.id],
                        measuredProfile = ui.measuredProfiles[descriptor.id],
                        memoryPressure = ui.memoryPressure,
                        onBenchmark = { viewModel.benchmarkModel(descriptor.id) },
                        onRoleSuite = { viewModel.runRoleSuite(descriptor.id) },
                        onSelect = { viewModel.selectLocalModel(descriptor.id) },
                    onDelete = { removal = ModelRemoval(descriptor.id, descriptor.displayName, descriptor, ui.downloadStates[descriptor.id]) },
                    )
                    HorizontalDivider()
                }
            }
    }
}

/** A known byte total is necessary for a determinate ring. Unknown totals
 * keep the native indeterminate indicator; bytes downloaded are never fake 0%.
 */
/** A sample answer is evidence for this card only. It never authorizes tools or enables a role. */
internal fun currentSampleAnswer(file: LocalModelDescriptor?, sample: LocalModelSmokeTestResult?): LocalModelSmokeTestResult? =
    sample?.takeIf { file?.verified == true && !file.sha256.isNullOrBlank() &&
        file.id == it.modelId && file.sha256 == it.artifactSha256 }

internal fun modelDownloadFraction(download: DownloadState): Float? {
    val (downloaded, total, fraction) = when (download) {
        is DownloadState.Downloading ->
            Triple(download.downloadedBytes, download.totalBytes, download.progress)
        is DownloadState.Verifying ->
            Triple(download.downloadedBytes, download.totalBytes, null)
        is DownloadState.Paused ->
            Triple(download.downloadedBytes, download.totalBytes, null)
        else -> return null
    }
    if (fraction != null && fraction.isFinite()) return fraction.coerceIn(0f, 1f)
    return total?.takeIf { it > 0L }?.let {
        (downloaded.toDouble() / it.toDouble()).toFloat().coerceIn(0f, 1f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelCard(
    model: LiteRtCatalogModel,
    measuredRoles: com.halo.app.data.models.LocalRoleQualificationEntity?,
    needsRetest: Boolean,
    descriptor: LocalModelDescriptor?,
    downloadState: DownloadState,
    verification: ModelVerificationResult?,
    generationProven: Boolean,
    verifying: Boolean,
    selected: Boolean,
    resident: Boolean,
    effectiveBackend: LocalComputeBackend?,
    effectiveContextTokens: Int?,
    requestedBackend: LocalComputeBackend,
    contextOverride: Int?,
    failureRecord: LiteRtModelFailureRecord?,
    smokeTest: LocalModelSmokeTestResult?,
    benchmark: LocalModelBenchmarkResult?,
    measuredProfile: com.halo.runtime.cognition.context.LocalInferenceRuntimeProfile?,
    memoryPressure: com.halo.sdk.runtime.NativeMemoryPressure,
    toolProbe: LiteRtToolProbeResult?,
    controlProbe: LiteRtControlProbeResult?,
    toolQualification: LiteRtToolQualification,
    executionState: String?,
    busy: Boolean,
    checkingThisModel: Boolean,
    detailsExpanded: Boolean,
    diagnosticsLine: String?,
    storagePreflightLine: String?,
    onDownload: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDiscardPartial: () -> Unit,
    onSelect: () -> Unit,
    onSetUpEmbedding: () -> Unit,
    onVerify: () -> Unit,
    onSmokeTest: () -> Unit,
    onRoleSuite: () -> Unit,
    onBenchmark: () -> Unit,
    onProbeTools: () -> Unit,
    onProbeVision: () -> Unit,
    visionQualification: com.halo.providers.litert.VisionQualification?,
    onControlProbe: () -> Unit,
    onGpuProbe: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit,
    onImport: () -> Unit,
    onBackend: (LocalComputeBackend) -> Unit,
    onContext: (Int?) -> Unit,
    onToggleDetails: () -> Unit,
    tuning: com.halo.providers.litert.models.LiteRtUserTuning = com.halo.providers.litert.models.LiteRtUserTuning(),
    onTuning: (com.halo.providers.litert.models.LiteRtUserTuning?) -> Boolean = { false },
    nativeThinkingSupported: Boolean = false,
    inventoryKnown: Boolean = true,
    developerControls: Boolean = false,
    consumerCatalog: Boolean = false,
    allowImport: Boolean = true,
    deviceFit: LocalModelDeviceFit.Verdict = LocalModelDeviceFit.Verdict.UNKNOWN,
    downloadsAllowed: Boolean = true,
) {
    val installedAndVerified = descriptor?.validation == LocalModelValidation.VERIFIED_ARTIFACT
    val generationEligible = com.halo.providers.litert.models.LiteRtGenerationAdmission.permitted(
        model, model.filename)
    val damaged = descriptor != null && !descriptor.valid
    val downloadFailed = downloadState is DownloadState.Failed
    val inFlight = downloadState is DownloadState.Queued ||
        downloadState is DownloadState.Preparing ||
        downloadState is DownloadState.Downloading ||
        downloadState is DownloadState.Verifying
    val paused = downloadState is DownloadState.Paused
    val hasPartial = downloadState.hasSavedPartial()
    val importOnly = model.access != LiteRtCatalogAccess.OPEN_DIRECT
    var sawLiveDownload by remember(model.id) { mutableStateOf(false) }
    var installationBloom by remember(model.id) { mutableStateOf(false) }
    LaunchedEffect(downloadState, installedAndVerified) {
        when (downloadState) {
            is DownloadState.Queued, is DownloadState.Preparing,
            is DownloadState.Downloading, is DownloadState.Verifying -> {
                sawLiveDownload = true
                installationBloom = false
            }
            is DownloadState.Installed -> {
                if (sawLiveDownload && installedAndVerified) {
                    sawLiveDownload = false
                    installationBloom = true
                    delay(1000L) // supplied Bloom clip: 30 frames at 30 FPS
                    installationBloom = false
                }
            }
            is DownloadState.Failed, is DownloadState.Paused,
            DownloadState.NotInstalled -> {
                sawLiveDownload = false
                installationBloom = false
            }
        }
    }

    val answered = smokeTest?.let { it.success && !it.firstStep?.responseText.isNullOrBlank() } ?: generationProven
    val statusText = if (!developerControls) when {
        !inventoryKnown && descriptor == null -> "File status unavailable"
        checkingThisModel || verifying -> "Checking…"
        verification is ModelVerificationResult.Failed -> "Could not open this model"
        downloadState is DownloadState.Queued -> "Queued"
        downloadState is DownloadState.Preparing -> "Preparing…"
        downloadState is DownloadState.Downloading -> "Downloading…"
        downloadState is DownloadState.Verifying -> "Checking download…"
        downloadState is DownloadState.Paused -> "Download paused"
        damaged -> "Download again to repair this model"
        answered -> "Answered on this phone"
        installedAndVerified && selected -> "Selected"
        installedAndVerified -> "Downloaded"
        descriptor != null -> "Needs checking"
        else -> "Not downloaded"
    } else when {
        !inventoryKnown && descriptor == null -> "File status unavailable"
        checkingThisModel || verifying -> "Busy on device…"
        resident && generationProven -> "Resident on ${backendLabel(effectiveBackend ?: requestedBackend)} · generation proven"
        resident -> "Resident on ${backendLabel(effectiveBackend ?: requestedBackend)} · generation not yet proven"
        verification is ModelVerificationResult.Failed -> "Load failed (${verification.stage})"
        downloadState is DownloadState.Queued -> "Queued"
        downloadState is DownloadState.Preparing -> "Preparing…"
        downloadState is DownloadState.Downloading -> "Downloading ${percent(downloadState)}"
        downloadState is DownloadState.Verifying -> "Verifying…"
        downloadState is DownloadState.Paused -> "Partial ${modelFileSize(downloadState.downloadedBytes)} — resumable"
        damaged -> "Corrupt/stale — re-download"
        installedAndVerified && selected -> "Selected · cold (will load on request)"
        installedAndVerified -> "Installed · verified · cold"
        descriptor != null -> "Installed (unverified)"
        importOnly -> "Not installed · import a licensed file"
        else -> "Not installed"
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(model.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (consumerCatalog) CuratedLocalModelGuidance(model, deviceFit, installedAndVerified)
            Text(uiText(when(model.task) {
                com.halo.providers.litert.models.LiteRtArtifactTask.GENERATION -> "Answers and conversation"
                com.halo.providers.litert.models.LiteRtArtifactTask.EMBEDDING -> "Find related notes"
                com.halo.providers.litert.models.LiteRtArtifactTask.NON_GENERATIVE -> "Specialized features"
            }), style = MaterialTheme.typography.bodySmall)
            if (!generationEligible && model.task != com.halo.providers.litert.models.LiteRtArtifactTask.EMBEDDING) {
                Text(uiText("This model does not answer chats. Its other features need compatible support."),
                    style = MaterialTheme.typography.bodySmall)
            }
            Text(modelFileSize(model.expectedBytes), style = MaterialTheme.typography.bodyMedium)
            if (developerControls && detailsExpanded)
                Text(model.repoId, style = MaterialTheme.typography.bodySmall)
            if (model.task == com.halo.providers.litert.models.LiteRtArtifactTask.EMBEDDING) {
                val status = com.halo.providers.litert.models.LocalEmbeddingModalityPolicy.forCatalog(model)
                Text(uiText(status.userDescription), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(if (installedAndVerified) R.string.model_search_ready else R.string.model_search_privacy),
                    style = MaterialTheme.typography.bodySmall)
                if (installedAndVerified) TextButton(onClick = onSetUpEmbedding) {
                    Text(uiText("Find related notes"))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOfNotNull("Text", "Vision".takeIf { model.supportsVision }, "Audio".takeIf { model.supportsAudio },
                    "Tool candidates".takeIf { model.supportsTools || model.toolCallPreference != com.halo.providers.litert.models.LiteRtToolCallPreference.NONE }).forEach { capability ->
                    Text(uiText(capability), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (developerControls && detailsExpanded) {
            val testClipboard = LocalClipboardManager.current
            TextButton(onClick = { testClipboard.setText(AnnotatedString(model.id)) }) {
                Text(uiText("Copy model ID for device tests"))
            }
            measuredRoles?.let { row ->
                Text(uiText("Text and tool checks use English fixtures. Other languages require separate tests."), style = MaterialTheme.typography.bodySmall)
                Text(uiText("Measured roles · FAST %1\$s ms · CHAT %2\$s · REASONING %3\$s · AGENTIC %4\$s · VISION %5\$s",
                row.warmMedianMs ?: "—", "${row.chatPassed}/${row.chatTotal}", "${row.reasoningPassed}/${row.reasoningTotal}",
                "${row.toolProtocol} ${row.agenticVerdict}", row.visionVerdict), style = MaterialTheme.typography.bodySmall) }
                ?: Text(uiText(if (needsRetest) "Needs retest" else "Not measured on this device"), style = MaterialTheme.typography.bodySmall)
            com.halo.providers.litert.models.LiteRtCommunityModelGuide.guide(model.repoId, model.filename)?.let { note ->
                Text(note.description, style = MaterialTheme.typography.bodySmall)
            }
            if (model.evaluationPurposes.isNotEmpty()) Text(uiText("Candidate for: %1\$s testing",
                model.evaluationPurposes.joinToString { it.name.lowercase().replace('_', ' ') }), style = MaterialTheme.typography.labelSmall)
            Text(
                "${model.family} · ${model.quantizationLabel} · ${modelFileSize(model.expectedBytes)} · " +
                    "${model.contextWindowTokens} ctx · ${model.tier.name.lowercase()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOfNotNull("Text", "Vision".takeIf { model.supportsVision }, "Audio".takeIf { model.supportsAudio },
                    "Tools".takeIf { model.supportsTools }, "Thinking".takeIf { model.supportsThinking }).forEach { capability ->
                    Surface(shape = com.halo.app.ui.design.HaloShapes.control, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(capability, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // MINING-P0-001 compact truth indicators. Each is a separate fact: artifact,
            // selection, residency, execution lease, backend, generation proof, tool channel.
            Text(
                buildString {
                    append("Artifact: ")
                    append(
                        when (descriptor?.validation) {
                            LocalModelValidation.VERIFIED_ARTIFACT -> "Verified"
                            LocalModelValidation.UNVERIFIED -> "Unverified"
                            LocalModelValidation.CORRUPT -> "Corrupt"
                            LocalModelValidation.INCOMPATIBLE -> "Incompatible"
                            null -> "Not installed"
                        }
                    )
                    append(" · Selected: "); append(if (selected) "Yes" else "No")
                    append(" · Resident: "); append(if (resident) "Yes" else "No")
                    append(" · Execution: "); append(executionState ?: "Idle")
                    append(" · Backend: "); append(effectiveBackend?.let(::backendLabel) ?: "-")
                    append(" · Generation: "); append(if (generationProven) "Proven" else "Not proven")
                    append(" · Tools: "); append(toolQualification.label)
                    append(" · Vision: "); append(when (visionQualification) {
                        com.halo.providers.litert.VisionQualification.PROVEN -> "Proven"
                        com.halo.providers.litert.VisionQualification.FAILED -> "Last probe failed"
                        else -> if (model.supportsVision) "Probe required" else "Not supported"
                    })
                    append(" · Audio: "); append(if (model.supportsAudio) "Probe required" else "Not supported")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "requested=${backendLabel(requestedBackend)} · " +
                    "effective=${effectiveBackend?.let(::backendLabel) ?: "cold"} · " +
                    "context=${effectiveContextTokens ?: (if (descriptor?.useModelDefaultContext == true) "model default" else model.contextWindowTokens.toString())}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LocalComputeBackend.entries.forEach { backend ->
                    FilterChip(
                        selected = requestedBackend == backend,
                        onClick = { onBackend(backend) },
                        label = { Text(backendLabel(backend)) },
                    )
                }
            }


            ModelTuningSection(model.id, tuning, !busy && !resident && installedAndVerified, nativeThinkingSupported, onTuning)
            Text(uiText("Context budget for next model load (developer)"), style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val contextChoices = com.halo.providers.litert.runtime.LiteRtContextPresetPolicy.choicesFor(model.contextWindowTokens)
                (listOf<Int?>(null) + contextChoices.map { it }).forEach { tokens ->
                    FilterChip(
                        selected = contextOverride == tokens,
                        onClick = { onContext(tokens) },
                        enabled = !busy && !resident,
                        label = { Text(if (tokens == null) "Profile" else tokens.toString()) },
                    )
                }
            }
            Text(
                if (resident) "Unload this model before changing context."
                else "Smaller allocation may improve latency but limits conversation history. Rerun role and GPU tests after changing it.",
                style = MaterialTheme.typography.bodySmall,
            )

            Spacer(Modifier.height(8.dp))

            if (verification is ModelVerificationResult.Verified &&
                verification.loadBackend != verification.generationBackend
            ) {
                Text(
                    "${backendLabel(verification.loadBackend)} generation failed; " +
                        "${backendLabel(verification.generationBackend)} fallback succeeded",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (downloadFailed) stringResource(
                        if (hasPartial) R.string.model_transfer_saved else R.string.model_transfer_failed
                    ) else uiText(statusText),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (damaged || downloadFailed || verification is ModelVerificationResult.Failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                if (selected || resident) {
                    Surface(
                        shape = com.halo.app.ui.design.HaloShapes.control,
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            uiText(if (resident) "In use" else "Selected"),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (downloadState is DownloadState.Downloading || downloadState is DownloadState.Verifying || paused) {
                Row(Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val progress = modelDownloadFraction(downloadState)
                    Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                        if (progress != null)
                            HaloProgressRing(progress = progress,
                                accent = MaterialTheme.colorScheme.primary,
                                ringSize = 60.dp)
                        else if (!paused) CircularProgressIndicator(modifier = Modifier.size(48.dp))
                    }
                    val received = when (downloadState) {
                        is DownloadState.Downloading -> downloadState.downloadedBytes
                        is DownloadState.Paused -> downloadState.downloadedBytes
                        is DownloadState.Verifying -> downloadState.downloadedBytes
                        else -> 0L
                    }
                    Text("${modelFileSize(received)} / ${modelFileSize(model.expectedBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (downloadState is DownloadState.Paused && downloadState.downloadedBytes in 1L until model.expectedBytes) {
                    Text(stringResource(R.string.beta_left_to_get, modelFileSize(model.expectedBytes - downloadState.downloadedBytes)),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (installationBloom) {
                HaloFxAnimation(moment = HaloFxMoment.BLOOM,
                    modifier = Modifier.size(100.dp))
            }
            Spacer(Modifier.height(8.dp))

            val canTest = installedAndVerified && generationEligible && !inFlight && !paused && !downloadFailed
            if (canTest && !developerControls) {
                Text(stringResource(when {
                    !answered -> R.string.model_test_hint
                    selected -> R.string.model_answer_selected
                    else -> R.string.model_choose_hint
                }), style = MaterialTheme.typography.bodyMedium)
                if (!answered) Button(onClick = onSmokeTest, enabled = !busy && !verifying) {
                    Text(uiText("Test an answer"))
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    inFlight -> OutlinedButton(onClick = onCancel) { Text(uiText("Cancel")) }
                    !inventoryKnown && descriptor == null -> Text(uiText("Refresh on-device files before downloading."))
                    !installedAndVerified && !downloadsAllowed && (!importOnly || canRequestHubAccess(model, allowImport)) -> {
                        ModelDownloadPolicyNotice(allowed = false, inline = true)
                        if (hasPartial) OutlinedButton(onClick = onDiscardPartial) { Text(uiText("Discard partial")) }
                        if (descriptor != null) OutlinedButton(onClick = onDelete) { Text(uiText("Delete")) }
                    }
                    !installedAndVerified && canRequestHubAccess(model, allowImport) -> {
                        Button(onClick = onImport, enabled = downloadsAllowed) { Text(stringResource(R.string.hub_open_access)) }
                        if (hasPartial)
                            OutlinedButton(onClick = onDiscardPartial) { Text(uiText("Discard partial")) }
                        if (descriptor != null) OutlinedButton(onClick = onDelete) { Text(uiText("Delete")) }
                    }
                    importOnly && !installedAndVerified -> {
                        if (allowImport) Button(onClick = onImport) { Text(uiText("Import")) }
                        else Text(stringResource(R.string.curated_models_import_development))
                        if (hasPartial)
                            OutlinedButton(onClick = onDiscardPartial) { Text(uiText("Discard partial")) }
                        if (descriptor != null) OutlinedButton(onClick = onDelete) { Text(uiText("Delete")) }
                    }
                    hasPartial -> {
                        Button(onClick = onResume, enabled = downloadsAllowed) { Text(uiText("Resume")) }
                        OutlinedButton(onClick = onDiscardPartial) { Text(uiText("Discard partial")) }
                    }
                    damaged || downloadFailed -> {
                        Button(onClick = onDownload, enabled = downloadsAllowed) { Text(uiText("Re-download")) }
                    }
                    installedAndVerified -> {
                        if (!selected && generationEligible) {
                            if (answered || developerControls) Button(onClick = onSelect, enabled = !busy && !verifying) {
                                Text(uiText("Use for conversation"))
                            } else OutlinedButton(onClick = onSelect, enabled = !busy && !verifying) {
                                Text(uiText("Use for conversation"))
                            }
                        }
                        if (resident) OutlinedButton(onClick = onUnload) { Text(uiText("Unload")) }
                        OutlinedButton(onClick = onDelete) { Text(uiText("Delete")) }
                    }
                    else -> Button(onClick = onDownload, enabled = downloadsAllowed) { Text(uiText("Download")) }
                }
            }

            if (canTest) {
                if (developerControls) {
                    OutlinedButton(onClick = onGpuProbe, enabled = !busy && !resident) { Text(uiText("Test GPU for Automatic")) }
                    Text(uiText(if (resident) "Unload the model before testing GPU." else "Automatic uses CPU until this model passes the GPU test."), style = MaterialTheme.typography.bodySmall)
                }
                if (developerControls || answered) OutlinedButton(onClick = onSmokeTest, enabled = !busy && !verifying) {
                    Text(uiText("Test an answer"))
                }
                var developerTests by remember(model.id) { mutableStateOf(false) }
                if (developerControls) TextButton(onClick = { developerTests = !developerTests }) { Text(if (developerTests) "Developer tests ▴" else "Developer tests ▾") }
                if (developerControls && developerTests) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Three deliberately distinct levels: raw SDK probe, provider verification,
                        // native tool channel. Never presented as one action.
                        OutlinedButton(onClick = onControlProbe, enabled = !busy) {
                            Text(uiText("Direct runtime probe"))
                        }
                        OutlinedButton(onClick = onVerify, enabled = !busy) { Text(uiText("Verify model")) }
                        OutlinedButton(onClick = onSmokeTest, enabled = !busy) { Text(uiText("Smoke test")) }
                        OutlinedButton(onClick = onBenchmark, enabled = !busy) { Text(uiText("Benchmark")) }
                        OutlinedButton(onClick = onProbeTools, enabled = !busy) {
                            Text(uiText("Probe tool channel"))
                        }
                        if (model.supportsVision) OutlinedButton(onClick = onProbeVision, enabled = !busy) {
                            Text(uiText("Run synthetic vision probe"))
                        }
                        OutlinedButton(onClick = onRoleSuite, enabled = !busy) { Text(uiText("Run role suite")) }
                    }
                }
            }

            if (importOnly && allowImport && !model.requiresLicenseAcceptance) {
                Spacer(Modifier.height(4.dp))
                Text(
                    model.importGuidance ?: "Import a licensed artifact from this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (downloadState) {
                is DownloadState.Failed -> {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (model.requiresLicenseAcceptance && downloadState.kind == com.halo.providers.litert.models.ModelDownloadFailure.AUTH_REQUIRED)
                            stringResource(R.string.hub_access_error) else downloadState.userMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                else -> Unit
            }

            if (developerControls && detailsExpanded) {
            failureRecord?.let { record ->
                Spacer(Modifier.height(4.dp))
                Text(
                    record.summaryLine(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            smokeTest?.let { result ->
                Spacer(Modifier.height(4.dp))
                Text(
                    "Smoke: ${result.summaryLine()} · first=\"${result.firstStep?.responseText?.take(40) ?: "∅"}\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            benchmark?.let { result ->
                Spacer(Modifier.height(4.dp))
                Text(
                    result.summaryLine(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            toolProbe?.let { result ->
                Spacer(Modifier.height(4.dp))
                Text(
                    result.summaryLine(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            controlProbe?.let { result ->
                Spacer(Modifier.height(4.dp))
                Text(
                    result.summaryLine(),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (result.controlProbePassed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            }
            val validationDetail = descriptor?.validationDetail
            if (developerControls && damaged && validationDetail != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    validationDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (!developerControls && !checkingThisModel) smokeTest?.let { result ->
                Text(uiText("Answer from this phone"), style = MaterialTheme.typography.titleSmall)
                Text(result.firstStep?.responseText?.takeIf { it.isNotBlank() }
                    ?: uiText("No answer was received. Try again or choose another model."),
                    style = MaterialTheme.typography.bodyMedium)
            }

            if (developerControls) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onToggleDetails) {
                    Text(uiText(if (detailsExpanded) "Hide details" else "Technical details"))
                }
            }

            if (developerControls && detailsExpanded) {
                val liveHealth = liveLocalHealth(model.id)
                Text(
                    buildString {
                        appendLine("Artifact: ${model.filename}")
                        appendLine(localInteractionProfilePresentation(measuredProfile, memoryPressure, (descriptor?.contextWindowTokens ?: model.contextWindowTokens).toLong(), liveHealth))
                        appendLine()
                        appendLine("Task: ${model.task} (source-level classification; SDK metadata is authoritative)")
                        appendLine("Access: ${model.access} · maturity: ${model.maturity}")
                        appendLine("Pinned revision: ${model.revision}")
                        appendLine("Declared vision: ${model.supportsVision} · audio: ${model.supportsAudio} · tools: ${model.supportsTools}")
                        appendLine("Expected bytes: ${model.expectedBytes}")
                        appendLine("Expected SHA-256: ${model.sha256}")
                        appendLine("Runtime profile: preferred=${model.runtimeProfile.preferredBackend} " +
                            "cpuFallback=${model.runtimeProfile.allowCpuFallback} " +
                            "maxOutput=${model.runtimeProfile.defaultMaxOutputTokens} " +
                            "topK=${model.runtimeProfile.defaultTopK ?: "default"} " +
                            "topP=${model.runtimeProfile.defaultTopP ?: "default"} " +
                            "temp=${model.runtimeProfile.defaultTemperature ?: "default"}")
                        storagePreflightLine?.let { appendLine(it) }
                        descriptor?.let {
                            appendLine("On disk: ${it.bytes} bytes")
                            appendLine("On disk SHA-256: ${it.sha256 ?: "unknown"}")
                            appendLine("Validation: ${it.validation}")
                            appendLine(
                                "Context: " +
                                    if (it.useModelDefaultContext) {
                                        "model default"
                                    } else {
                                        "${it.contextWindowTokens} tokens"
                                    }
                            )
                        }
                        if (verification is ModelVerificationResult.Failed) {
                            appendLine("Verify failure (${verification.stage}): ${verification.reason}")
                            verification.technicalDetail?.let { appendLine("  $it") }
                        }
                        diagnosticsLine?.let { appendLine(it) }
                        controlProbe?.let { probe ->
                            appendLine("Direct runtime probe: ${probe.summaryLine()}")
                            probe.stages.forEach { stage ->
                                appendLine(
                                    "  ${stage.stage}: ${stage.status}" +
                                        (stage.durationMs?.let { " ${it}ms" } ?: "") +
                                        (stage.boundedDetail?.let { " — $it" } ?: "") +
                                        (stage.exceptionClass?.let { " ($it)" } ?: "")
                                )
                            }
                        }
                    }.trim(),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ImportedModelCard(
    descriptor: LocalModelDescriptor,
    developerControls: Boolean,
    measuredRoles: com.halo.app.data.models.LocalRoleQualificationEntity?,
    measuredProfile: com.halo.runtime.cognition.context.LocalInferenceRuntimeProfile?,
    memoryPressure: com.halo.sdk.runtime.NativeMemoryPressure,
    onBenchmark: () -> Unit,
    onRoleSuite: () -> Unit,
    generationProven: Boolean,
    selected: Boolean,
    resident: Boolean,
    failureRecord: LiteRtModelFailureRecord?,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(descriptor.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (developerControls) {
                measuredRoles?.let { row ->
                    Text(uiText("Text and tool checks use English fixtures. Other languages require separate tests."), style = MaterialTheme.typography.bodySmall)
                    Text(uiText("Measured roles · FAST %1\$s ms · CHAT %2\$s · REASONING %3\$s · AGENTIC %4\$s · VISION %5\$s",
                    row.warmMedianMs ?: "—", "${row.chatPassed}/${row.chatTotal}", "${row.reasoningPassed}/${row.reasoningTotal}",
                    "${row.toolProtocol} ${row.agenticVerdict}", row.visionVerdict), style = MaterialTheme.typography.bodySmall) }
                    ?: Text(uiText("Not measured on this device"), style = MaterialTheme.typography.bodySmall)
                Text(localInteractionProfilePresentation(measuredProfile, memoryPressure, descriptor.contextWindowTokens.toLong(), liveLocalHealth(descriptor.id)), style = MaterialTheme.typography.labelSmall)
                var developerTests by remember(descriptor.id) { mutableStateOf(false) }
                TextButton(onClick = { developerTests = !developerTests }) { Text(uiText("Developer tests")) }
                if (developerTests) {
                    TextButton(onClick = onBenchmark) { Text(uiText("Benchmark")) }
                    TextButton(onClick = onRoleSuite) { Text(uiText("Run role suite")) }
                }
            }
            if (!developerControls) {
                Text(stringResource(R.string.curated_models_owned), style = MaterialTheme.typography.labelMedium)
                Text(stringResource(R.string.curated_models_no_evidence), style = MaterialTheme.typography.bodySmall)
            }
            Text(
                if (developerControls) {
                    "${descriptor.bytes / 1_000_000} MB · imported · ${descriptor.validation.name}" +
                        if (generationProven) " · generation proven" else ""
                } else {
                    "${descriptor.bytes / 1_000_000} MB · " + uiText(when {
                        !descriptor.valid -> "On this phone · needs attention"
                        descriptor.verified -> "On this phone · file verified"
                        else -> "On this phone · runtime not checked"
                    })
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!com.halo.providers.litert.models.LiteRtGenerationAdmission.permitted(
                    null, java.io.File(descriptor.path).name)) {
                Text(uiText("This imported artifact is not a conversational generator. Use its dedicated task runtime when supported."),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (developerControls) descriptor.validationDetail?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (developerControls) failureRecord?.let {
                Text(it.summaryLine(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (descriptor.valid && !selected &&
                    com.halo.providers.litert.models.LiteRtGenerationAdmission.permitted(
                        null, java.io.File(descriptor.path).name)) {
                    OutlinedButton(onClick = onSelect) { Text(uiText("Use model")) }
                }
                if (resident) Text(uiText("Resident"), style = MaterialTheme.typography.labelMedium)
                OutlinedButton(onClick = onDelete) { Text(uiText("Delete")) }
            }
        }
    }
}

private fun percent(state: DownloadState.Downloading): String =
    state.progress?.let { "${(it * 100).toInt()}%" } ?: "${state.downloadedBytes / 1_000_000} MB"

private fun backendLabel(backend: LocalComputeBackend): String = when (backend) {
    LocalComputeBackend.GPU -> "GPU"
    LocalComputeBackend.CPU -> "CPU"
    LocalComputeBackend.AUTO -> "AUTO"
}

internal fun modelFileSize(bytes: Long): String =
    if (bytes >= 1_000_000_000L) "%.2f GB".format(bytes / 1_000_000_000.0)
    else "%d MB".format((bytes + 999_999L) / 1_000_000L)

@Composable
private fun liveLocalHealth(modelId: String): com.halo.runtime.cognition.context.LocalInferenceRuntimeHealth? {
    val samples by com.halo.app.di.ManualDependencyGraph.localInferenceRuntimeHealthTracker.snapshots.collectAsStateWithLifecycle()
    return if (samples.any { it.modelId == modelId })
        com.halo.app.di.ManualDependencyGraph.localInferenceProfileSource.runtimeHealth(com.halo.providers.litert.LiteRtLocalProvider.ProviderIds.LITERT, modelId)
    else null
}
