package com.halo.app.ui.toolkit

import android.app.KeyguardManager
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.stateDescription
import com.halo.app.R
import com.halo.app.ui.instruments.EditorCompare
import com.halo.app.ui.instruments.EditorReview
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.room.withTransaction
import coil.compose.AsyncImage
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloVoiceTextActions
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar
import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.screens.notebook.ToolZoneHeader
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AlbumShareReview(val video: AlbumStoryVideo, val adultRevision: Long)
private val albumMint = Color(0xFF6EEBC8)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HaloAlbumScreen(onBack: () -> Unit, onOpen: (String) -> Unit, kidsMode: Boolean = false) {
    if (kidsMode) {
        ToolZoneHeader(uiText("Album"), onBack)
        return
    }
    val context = LocalContext.current
    val index = remember(context) { HaloAlbumIndex(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var photoRows by remember { mutableStateOf(emptyList<HaloAlbumPhoto>()) }
    var people by remember { mutableStateOf(emptyList<AlbumPerson>()) }
    val currentPeople = remember(people) { people.toSet() }
    val library = remember(photoRows, currentPeople) { photoRows.map { it.withVisiblePeople(currentPeople) } }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var spokenRequest by remember { mutableLongStateOf(0L) }
    var showGuide by rememberSaveable { mutableStateOf(false) }
    var customize by rememberSaveable { mutableStateOf(false) }
    var largePhotos by rememberSaveable { mutableStateOf(false) }
    var customColumns by rememberSaveable { mutableIntStateOf(0) }
    var showGridZoom by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selection by remember { mutableStateOf(emptyList<String>()) }
    var browse by rememberSaveable { mutableStateOf(false) }
    var searchPanel by rememberSaveable { mutableStateOf(false) }
    val photoEdits: AlbumPhotoEdits = androidx.lifecycle.viewmodel.compose.viewModel()
    val photoEditor = photoEdits.target
    var duplicates by rememberSaveable { mutableStateOf(false) }
    var photoSets by remember { mutableStateOf<String?>(null) }
    var comparingPhoto by remember { mutableStateOf<Pair<HaloAlbumPhoto, HaloAlbumPhoto>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }
    val busy by remember(photoEdits) { derivedStateOf { working || photoEdits.saving } }
    var notice by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<HaloAlbumPhoto?>(null) }
    var tagDraft by remember { mutableStateOf("") }
    var story by remember { mutableStateOf(emptyList<HaloAlbumPhoto>()) }
    var storyTitle by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<AlbumStoryEdit?>(null) }
    var music by rememberSaveable { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<AlbumShareReview?>(null) }
    var showPickerChoice by remember { mutableStateOf(false) }
    var personSettings by remember { mutableStateOf(false) }
    var personReference by remember { mutableStateOf<HaloAlbumPhoto?>(null) }
    var personName by remember { mutableStateOf("") }
    var personProgress by remember { mutableStateOf<Float?>(null) }
    var rendered by remember { mutableStateOf<AlbumStoryVideo?>(null) }
    var rendering by remember { mutableStateOf(false) }
    var exportBusy by remember { mutableStateOf(false) }
    var keptVideo by remember { mutableStateOf<String?>(null) }
    var retryRender by remember { mutableIntStateOf(0) }
    var pickerAuthority by remember { mutableStateOf<Long?>(null) }
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    fun addSelected(values: List<Uri>) {
        val revision = pickerAuthority
        pickerAuthority = null
        if (revision != null && values.isNotEmpty()) scope.launch {
            working = true
            notice = null
            var kept = 0
            try {
                for (uri in values.take(12)) {
                    try {
                        index.add(uri, revision)
                        kept++
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { Graph.kidsPreferences.requireAdultAction(revision) }
                }
                photoRows = index.photos()
                var matched = true
                if (kept > 0 && people.isNotEmpty()) {
                    try {
                        index.refreshPeople(revision) { done, total -> personProgress = done.toFloat() / total }
                        photoRows = index.photos()
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { matched = false }
                    finally { personProgress = null }
                }
                notice = when {
                    kept < values.size -> "Some photos could not be added. Choose readable photos and try again."
                    !matched -> "Photos were kept. People matches could not be refreshed."
                    else -> null
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { notice = "Could not add these photos." }
            finally { working = false }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12), ::addSelected)
    val originalFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::addSelected)
    LaunchedEffect(index) {
        try {
            if (!Graph.kidsPreferences.getEnabled()) {
                val adult = Graph.kidsPreferences.adultActionRevision()
                photoRows = index.photos()
                index.refreshPlaces(adult)
                photoRows = index.photos()
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { notice = "Could not open the album." }
        finally { loading = false }
    }
    LaunchedEffect(index) {
        try {
            index.observePeople().collect { current ->
                // Update the identity projection before any suspended image lookup. Old
                // pane and search snapshots immediately stop resolving withdrawn people.
                people = current
                photoRows = index.photos()
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) {
            people = emptyList()
            notice = "Could not open the Album people index."
        }
    }
    LaunchedEffect(index) {
        val owners = Graph.workspaceRepository.observe()
        val versions = Graph.workspaceFileRepository.observeFiles()
        combine(owners, versions) { objects, files ->
            val active = objects.mapTo(hashSetOf()) { it.id.value }
            files.filter { it.objectId.value in active }.associateBy { it.objectId.value }
        }.collectLatest { current ->
            fun currentSource(photo: HaloAlbumPhoto) = current[photo.id]?.let { it.uri == photo.uri && it.version == photo.version } == true
            photoRows = photoRows.filter(::currentSource)
            val retained = photoRows.mapTo(hashSetOf()) { it.id }
            selection = selection.filter { it in retained }
            selected = selected?.takeIf(::currentSource)
            personReference = personReference?.takeIf(::currentSource)
            if (photoEdits.target?.let { !currentSource(it.first) } == true) photoEdits.close()
            comparingPhoto = comparingPhoto?.takeIf { currentSource(it.first) && currentSource(it.second) }
            if (story.any { !currentSource(it) }) {
                playing = false
                review = null
                story = emptyList()
                val stale = rendered
                rendered = null
                keptVideo = null
                stale?.let { AlbumStoryShares.remove(it.file) }
            }
            try { photoRows = index.photos() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { notice = "Could not refresh the album." }
        }
    }

    fun addPhotos(original: Boolean) {
        try {
            pickerAuthority = Graph.kidsPreferences.adultActionRevision()
            if (original) originalFiles.launch(arrayOf("image/*"))
            else pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: Exception) { pickerAuthority = null; notice = "Could not open photo selection." }
    }

    val results = remember(library, filter) { findAlbumPhotos(library, filter) }
    val chosenPhotos = remember(library, selection) {
        val byId = library.associateBy { it.id }
        selection.mapNotNull(byId::get)
    }
    fun toggleSelection() {
        selecting = !selecting
        selection = emptyList()
        storyTitle = ""
    }
    val grouped = remember(results) { results.groupBy { it.date } }
    val isStory = story.isNotEmpty()
    val dayDefault = uiText("A day to remember")
    val countLabel = uiText("%s photos", if (isStory) story.size else results.size)
    val storyDraft = if (!isStory) null else AlbumStory(story, storyTitle.trim().ifBlank { dayDefault }, countLabel, music)

    LaunchedEffect(storyDraft, retryRender) {
        if (rendered?.draft == storyDraft) return@LaunchedEffect
        playing = false
        keptVideo = null
        val previous = rendered
        rendered = null
        if (previous != null) withContext(Dispatchers.IO) { AlbumStoryShares.release(previous.file) }
        if (storyDraft == null) return@LaunchedEffect
        rendering = true
        notice = null
        try {
            rendered = renderAlbumStory(context, storyDraft, Graph.kidsPreferences.adultActionRevision())
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { notice = "Could not create this MP4 on this phone. Try again." }
        finally { rendering = false }
    }
    DisposableEffect(Unit) {
        onDispose { rendered?.file?.let(AlbumStoryShares::release) }
    }

    fun makeStory() {
        val photos = albumStoryPhotos(selecting, selection.toSet(), chosenPhotos, results)
        val beginning = photos.firstOrNull() ?: return
        story = photos
        storyTitle = if (selecting) storyTitle.ifBlank { dayDefault }
            else query.trim().ifBlank { beginning.date?.format(dateFormat) ?: dayDefault }.take(80)
        playing = false
    }

    fun leavePreview() {
        if (exportBusy) return
        playing = false
        review = null
        selection = story.map { it.id }
        selecting = true
        story = emptyList()
    }

    fun startReview() {
        try {
            val video = rendered?.takeIf { it.draft == storyDraft } ?: return
            review = AlbumShareReview(video, Graph.kidsPreferences.adultActionRevision())
            playing = false
        } catch (_: Exception) { notice = "Ask a grown-up to open Album." }
    }

    fun send(reviewed: AlbumShareReview) {
        scope.launch {
            var grant: Uri? = null
            try {
                val video = reviewed.video
                check(video == rendered && video.file.isFile)
                Graph.kidsPreferences.requireAdultAction(reviewed.adultRevision)
                val uri = Graph.appDatabase.withTransaction {
                    video.draft.requireCurrentSources()
                    Graph.kidsPreferences.requireAdultAction(reviewed.adultRevision)
                    Graph.haloPause.requireActive()
                    AlbumStoryShares.grant(context.applicationContext, video)
                }.also { grant = it }
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("Album story", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                Graph.kidsPreferences.requireAdultAction(reviewed.adultRevision)
                Graph.haloPause.requireActive()
                context.startActivity(Intent.createChooser(send, null))
                grant = null
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { notice = "Could not open sharing for this video." }
            finally { grant?.let { AlbumStoryShares.revoke(context.applicationContext, it) } }
        }
    }

    fun keepVideo() {
        val video = rendered?.takeIf { it.draft == storyDraft } ?: return
        if (exportBusy) return
        exportBusy = true
        scope.launch {
            try {
                val revision = Graph.kidsPreferences.adultActionRevision()
                val title = video.draft.title.replace(Regex("[\\p{Cntrl}/\\\\]+"), " ").trim().ifBlank { dayDefault }.take(110)
                Graph.kidsPreferences.requireAdultAction(revision)
                val input = withContext(Dispatchers.IO) {
                    video.draft.requireCurrentSources()
                    check(video.file.length() in 12..(64L * 1024 * 1024))
                    video.file.readBytes()
                }
                val source = video.draft.photos.first()
                val metadata = albumSourceProvenance("ALBUM_STORY_V1", video.draft.photos)
                val saved = try {
                    Graph.workspaceFileRepository.createManagedFile("$title.mp4", "video/mp4", input, source.id,
                        requireNotNull(source.version), metadata.toString(), validateSource = {
                            Graph.kidsPreferences.requireAdultAction(revision)
                            Graph.haloPause.requireActive()
                            video.draft.requireCurrentSources()
                        })
                } finally { input.fill(0) }
                Graph.kidsPreferences.requireAdultAction(revision)
                keptVideo = saved.objectId.value
                notice = "Video kept in Workspace."
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { notice = "Could not keep this video." }
            finally { exportBusy = false }
        }
    }

    fun canEdit(photo: HaloAlbumPhoto) = photo.version != null && photo.sourceLink.isBlank() && photo.sourceLicense.isBlank()

    LaunchedEffect(photoEdits.saved) {
        val copy = photoEdits.saved ?: return@LaunchedEffect
        try {
            requireAdultToolkit(context)
            val rows = index.photos()
            photoRows = rows
            if (rows.any { it.id == copy }) {
                selection = listOf(copy)
                selecting = true
                notice = context.getString(R.string.editor_copy_kept)
            }
            photoEdits.acknowledge(copy)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { notice = context.getString(R.string.editor_copy_refresh) }
    }

    fun openInStudio(photo: HaloAlbumPhoto) {
        if (busy || !canEdit(photo) || photo.version == null) return
        working = true
        scope.launch {
            try {
                val family = requireAdultToolkit(context)
                requireCurrentAlbumPhoto(photo)
                requireAdultToolkit(context, family)
                selected = null
                onOpen("studio?sourceId=${Uri.encode(photo.id)}&sourceVersion=${Uri.encode(photo.version)}")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { notice = "This photo is no longer available." }
            finally { working = false }
        }
    }

    val singlePhoto = chosenPhotos.singleOrNull()
    val selectedEdit = singlePhoto?.takeIf { it.editedFromId != null }
    val selectedOriginal = selectedEdit?.editedFromId?.let { id -> library.firstOrNull { it.id == id } }

    val photoLibraryEmpty = library.isEmpty()
    val primary = if (isStory) ({ startReview() }) else if (photoLibraryEmpty) ({ showPickerChoice = true }) else ({ makeStory() })
    val primaryLabel = if (!isStory && selecting && !photoLibraryEmpty)
        stringResource(R.string.dailytool_story_preview, chosenPhotos.size)
    else uiText(if (isStory) "Review family share" else if (photoLibraryEmpty) "Choose photos" else "Make a story")
    val primaryEnabled = !loading && !busy && !rendering && !exportBusy && editing == null &&
        when {
            isStory -> rendered?.draft == storyDraft
            photoLibraryEmpty -> true
            selecting -> selection.size in 1..5 && chosenPhotos.size == selection.size
            else -> results.isNotEmpty()
        }
    BindShellPageActions(ShellPageOwner("album", statusLabel = countLabel, guidanceBlocked = photoSets != null,
        canonicalToolIds = listOf("halo_album_find")),
        listOf(
            ShellPageAction("page.album.primary", primaryLabel, if (isStory) HaloGlyph.ACTION else HaloGlyph.FILE,
                primaryEnabled && photoSets == null, primary),
            ShellPageAction("page.album.appearance", uiText("Customize"), HaloGlyph.SETTINGS, !busy) { customize = true },
        ))

    val lifecycle = LocalLifecycleOwner.current
    val latestReviewActive by rememberUpdatedState(photoSets != null || busy || editing != null || review != null || photoEditor != null || rendering || exportBusy || isStory)
    LaunchedEffect(lifecycle, context) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            HaloAlbumFindRequests.pending.collect { pending ->
                val phrase = pending?.let { request ->
                    HaloAlbumFindRequests.consume(request) { revision ->
                        lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false &&
                            runCatching { Graph.kidsPreferences.requireAdultAction(revision) }.isSuccess
                    }
                } ?: return@collect
                if (latestReviewActive) return@collect
                if (pending?.collection == true) {
                    if (!isStory) photoSets = phrase
                    return@collect
                }
                playing = false
                story = emptyList()
                review = null
                selected = null
                selecting = false
                selection = emptyList()
                personReference = null
                personSettings = false
                showPickerChoice = false
                editing = null
                storyTitle = ""
                showGuide = false
                customize = false
                query = phrase
                filter = phrase
                duplicates = pending?.identicalOnly == true
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) playing = false }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = isStory && editing == null && review == null) { leavePreview() }
    Column(Modifier.fillMaxSize()) {
        ToolZoneHeader(uiText(if (isStory) "Make a story" else "Album"),
            onBack = if (isStory) ({ leavePreview() }) else onBack,
            onTitleLongClick = { customize = true }) {
            TextButton(onClick = { showGuide = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Show me")) }
        }
        HaloInstrumentBar("album", mapOf(
            "album.shared_sets" to HaloInstrumentAction({ photoSets = "" }, !busy && !loading && !isStory && library.isNotEmpty(),
                unavailableReason = R.string.editor_sets_empty),
            "album.duplicates" to HaloInstrumentAction({ duplicates = true }, !busy && !loading && !isStory && results.size >= 2),
            "album.places_map" to HaloInstrumentAction({ onOpen("maps?pane=photos") }, !busy && !loading && !isStory && library.isNotEmpty()),
            "album.people" to HaloInstrumentAction({ personSettings = true }, !busy && !loading && !isStory),
            "album.smart_search" to HaloInstrumentAction({ searchPanel = true }, !busy && !loading && !isStory),
            "album.edit_in_studio" to HaloInstrumentAction({ singlePhoto?.let(::openInStudio) }, !busy && !isStory &&
                singlePhoto?.version != null && canEdit(singlePhoto)),
            "album.library_sidebar" to HaloInstrumentAction({ browse = true }, !loading && !isStory),
            "album.search_by_memory" to HaloInstrumentAction({ searchPanel = true }, !loading && !isStory),
            "album.grid_zoom" to HaloInstrumentAction({ showGridZoom = true }, !isStory),
            "album.select" to HaloInstrumentAction(::toggleSelection, !loading && !busy && !photoLibraryEmpty && !isStory, selecting),
            "album.adjust" to HaloInstrumentAction({ singlePhoto?.takeIf(::canEdit)?.let { photoEdits.start(it, false) } },
                !busy && !isStory && singlePhoto?.let(::canEdit) == true),
            "album.crop" to HaloInstrumentAction({ singlePhoto?.takeIf(::canEdit)?.let { photoEdits.start(it, true) } },
                !busy && !isStory && singlePhoto?.let(::canEdit) == true),
            "album.compare" to HaloInstrumentAction({
                if (selectedEdit != null && selectedOriginal != null) comparingPhoto = selectedEdit to selectedOriginal
            }, !busy && !isStory && selectedEdit != null && selectedOriginal != null),
            "album.revert" to HaloInstrumentAction({
                if (selectedOriginal != null) {
                    selection = listOf(selectedOriginal.id)
                    selected = selectedOriginal
                    tagDraft = selectedOriginal.tags
                }
            }, !busy && !isStory && selectedOriginal != null),
            "album.make_a_story" to HaloInstrumentAction(::makeStory, !photoLibraryEmpty && !isStory && primaryEnabled, working = rendering),
            "album.info" to HaloInstrumentAction({
                val photo = singlePhoto
                if (photo != null) { selected = photo; tagDraft = photo.tags }
            }, singlePhoto != null && !isStory && !busy),
            "album.share" to HaloInstrumentAction(::startReview, rendered?.draft == storyDraft && rendered != null && primaryEnabled),
        ), modifier = Modifier.padding(horizontal = 16.dp), primary = "album.make_a_story")
        if (isStory) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val video = rendered?.takeIf { it.draft == storyDraft }
                Text(storyTitle, style = MaterialTheme.typography.titleMedium)
                StoryDuration(story.size)
                if (video != null) AlbumStoryPlayback(video, playing, { playing = false }) {
                    playing = false
                    notice = "Could not play this video."
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        if (rendering) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator()
                            Text(uiText("Creating a video on this phone"))
                        } else TextButton(onClick = { retryRender++ }, enabled = editing == null) { Text(uiText("Try again")) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { playing = !playing }, enabled = video != null) { Text(uiText(if (playing) "Pause" else "Play story")) }
                    FilterChip(selected = music, onClick = { music = !music }, enabled = !exportBusy, label = { Text(uiText("Soft music")) })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { playing = false; editing = AlbumStoryEdit(story, storyTitle) },
                        enabled = !exportBusy) { Text(stringResource(R.string.album_story_edit)) }
                    TextButton(onClick = ::leavePreview, enabled = !exportBusy) { Text(stringResource(R.string.album_change_photos)) }
                    TextButton(onClick = { val saved = keptVideo; if (saved == null) keepVideo() else onOpen("notebook/file/${Uri.encode(saved)}") },
                        enabled = video != null && !exportBusy) { Text(uiText(if (keptVideo == null) "Keep video" else "Open video")) }
                }
                notice?.let { Text(uiText(it)) }
            }
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                HaloVoiceTextActions(text = query, onText = { query = it; filter = it }, enabled = !busy, dictationRequest = spokenRequest,
                    appendDictation = false, showReadAction = false, maxChars = 180,
                    fieldContent = { voice ->
                        OutlinedTextField(query, { query = it.take(180); filter = query }, Modifier.fillMaxWidth(),
                            placeholder = { Text(uiText("Gran’s birthday last summer")) }, trailingIcon = voice,
                            singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { filter = query }))
                    })
                if (!loading && !photoLibraryEmpty) {
                    AlbumSelectionControls(selecting, selection.size, filter.isNotBlank(), busy,
                        onToggle = ::toggleSelection, onClear = { filter = ""; query = "" })
                    val hidden = chosenPhotos.count { photo -> results.none { it.id == photo.id } }
                    if (selecting && hidden > 0) Text(stringResource(R.string.album_hidden_choices, hidden),
                        style = MaterialTheme.typography.labelLarge)
                    if (selecting && chosenPhotos.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ photoSets = "" }, enabled = !busy) { Text(stringResource(R.string.editor_sets_title)) }
                        TextButton(onClick = { showPickerChoice = true }, enabled = !busy) { Text(uiText("Choose photos")) }
                        TextButton(onClick = { personSettings = true }, enabled = !busy) { Text(uiText("People")) }
                    }
                }
                personProgress?.let { progress -> LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()) }
                    ?: if (busy || loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Unit
            }
            if (results.isEmpty() && !loading) item {
                Text(uiText(if (photoLibraryEmpty) "Choose photos to search dates, words, nearby cities, and people you add."
                    else "No matching photos. Try a name, a date, or a word."), style = MaterialTheme.typography.bodyLarge)
            }
            grouped.forEach { (date, rows) ->
                item {
                    Text("${date?.format(dateFormat) ?: uiText("Date unknown")} · ${uiText("%s photos", rows.size)}",
                        style = MaterialTheme.typography.titleSmall)
                }
                val columns = if (customColumns == 0) (if (largePhotos) 2 else 3) else customColumns
                items(rows.chunked(columns)) { photos ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        photos.forEach { photo ->
                            val order = selection.indexOf(photo.id) + 1
                            val position = if (order > 0) stringResource(R.string.dailytool_story_order_index, order) else null
                            Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(13.dp))
                                .clickable(enabled = !busy && (!selecting || order > 0 || selection.size < 5)) {
                                    if (selecting) selection = toggleAlbumPhoto(selection.toSet(), photo.id).toList()
                                    else { selected = photo; tagDraft = photo.tags }
                                }.semantics {
                                    this.semanticsSelected = order > 0
                                    if (position != null) stateDescription = position
                                }) {
                            AsyncImage(model = photo.uri, contentDescription = photo.tags.ifBlank { photo.name },
                                modifier = Modifier.matchParentSize().background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentScale = ContentScale.Crop)
                                if (selecting && photo.id in selection) Surface(Modifier.align(Alignment.TopEnd).padding(4.dp),
                                    shape = RoundedCornerShape(8.dp), color = albumMint, contentColor = Color(0xFF16372E)) { Text(order.toString(), Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) }
                            }
                        }
                        repeat(columns - photos.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            item {
                Text(uiText("Search happens on this phone."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                notice?.let { Text(uiText(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            }
        }
        Surface(tonalElevation = 2.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (!isStory && selecting && chosenPhotos.isNotEmpty()) {
                    TextButton(onClick = { editing = AlbumStoryEdit(chosenPhotos, null) },
                        enabled = !busy && chosenPhotos.size == selection.size, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.weight(1f, fill = false).widthIn(max = (chosenPhotos.size * 31).dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            chosenPhotos.forEach { photo ->
                                AsyncImage(photo.uri, null, Modifier.weight(1f).size(28.dp).clip(MaterialTheme.shapes.small),
                                    contentScale = ContentScale.Crop)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.album_story_order))
                    }
                } else if (!isStory && !photoLibraryEmpty) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { spokenRequest++ }, enabled = !busy) { Text(uiText("Speak to search")) }
                    TextButton(onClick = { showPickerChoice = true }, enabled = !busy) { Text(uiText("Choose photos")) }
                    TextButton(onClick = { personSettings = true }, enabled = !busy) { Text(uiText("People")) }
                }
                Button(primary, enabled = primaryEnabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = albumMint, contentColor = Color(0xFF16372E))) {
                    Text(primaryLabel)
                }
            }
        }
    }

    photoSets?.let { initial ->
        AlbumSetReview(library, chosenPhotos, initial, { photoSets = null }) { ids ->
            selection = ids
            selecting = true
            photoSets = null
        }
    }
    if (browse) AlertDialog(onDismissRequest = { browse = false }, title = { Text(uiText("Album library")) },
        text = { Column {
            TextButton(onClick = { query = ""; filter = ""; browse = false }) { Text(uiText("All photos")) }
            TextButton(onClick = { browse = false; personSettings = true }) { Text(uiText("People")) }
            TextButton(onClick = { browse = false; showPickerChoice = true }) { Text(uiText("Choose photos")) }
        } }, confirmButton = { TextButton(onClick = { browse = false }) { Text(uiText("Done")) } })
    if (showGridZoom) AlertDialog(onDismissRequest = { showGridZoom = false }, title = { Text(uiText("Grid zoom")) },
        text = { Column {
            val count = if (customColumns == 0) (if (largePhotos) 2 else 3) else customColumns
            Text(uiText("%1\$d photos per row", count))
            Slider(count.toFloat(), { customColumns = it.toInt().coerceIn(2, 8) }, valueRange = 2f..8f, steps = 5)
        } }, confirmButton = { TextButton(onClick = { showGridZoom = false }) { Text(uiText("Done")) } })
    if (searchPanel) AlertDialog(onDismissRequest = { searchPanel = false }, title = { Text(uiText("Search by memory")) },
        text = { com.halo.app.ui.components.HaloTextField(query, { query = it.take(180); filter = query },
            com.halo.app.ui.components.VoiceFieldKind.SEARCH, label = { Text(uiText("Search")) }) },
        confirmButton = { TextButton(onClick = { searchPanel = false }) { Text(uiText("Done")) } })
    if (duplicates && !isStory && !loading) EditorReview(stringResource(R.string.editor_same_photos), { duplicates = false }) {
        val groups = remember(results) { identicalPhotos(results) }
        if (groups.isEmpty()) Text(stringResource(R.string.editor_no_identical))
        groups.forEach { photos ->
            Text(stringResource(R.string.editor_copy_count, photos.size), style = MaterialTheme.typography.titleSmall)
            com.halo.app.ui.instruments.EditorStrip {
                photos.forEach { photo ->
                    Surface(onClick = { duplicates = false; selected = photo; tagDraft = photo.tags },
                        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.width(130.dp).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            AsyncImage(photo.uri, photo.name, Modifier.fillMaxWidth().height(96.dp), contentScale = ContentScale.Fit)
                            Text(photo.name, style = MaterialTheme.typography.labelLarge, maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    comparingPhoto?.let { (edited, original) ->
        EditorReview(uiText("Compare photos"), { comparingPhoto = null }) {
            EditorCompare(uiText("Original"), uiText("Edited copy")) { after ->
                val item = if (after) edited else original
                AsyncImage(item.uri, item.name, Modifier.fillMaxWidth().height(270.dp), contentScale = ContentScale.Fit)
                Text(item.name, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    photoEditor?.let { (photo, crop) ->
        HaloAlbumPhotoEditor(photo, crop, busy, photoEdits.failed, session = photoEdits.session, onClose = photoEdits::close,
            onSave = { if (!busy) photoEdits.save(context, photo, it) })
    }
    selected?.withVisiblePeople(currentPeople)?.let { photo ->
        AlertDialog(
            onDismissRequest = { selected = null }, title = { Text(photo.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AsyncImage(photo.uri, photo.tags.ifBlank { photo.name },
                        Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 210.dp), contentScale = ContentScale.Fit)
                    if (photo.sourceCredit.isNotBlank()) Text(photo.sourceCredit, style = MaterialTheme.typography.bodyMedium)
                    if (photo.sourceLink.isNotBlank()) Text(photo.sourceLink, style = MaterialTheme.typography.bodySmall)
                    if (photo.sourceLicense.isNotBlank()) Text(photo.sourceLicense, style = MaterialTheme.typography.bodySmall)
                    if (photo.nearbyCity.isNotBlank()) Text(uiText("Near %s", photo.nearbyCity), style = MaterialTheme.typography.bodyMedium)
                    if (photo.suggestedPeople.isNotEmpty()) Text(uiText("People matches · %s", photo.suggestedPeople.joinToString(", ")),
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(tagDraft, { tagDraft = it.take(500) }, label = { Text(uiText("Names, places and words")) })
                    if (canEdit(photo) && photo.version != null) TextButton(onClick = { openInStudio(photo) }, enabled = !busy) {
                        Text(stringResource(R.string.editor_studio_open))
                    }
                    if (canEdit(photo)) TextButton(onClick = { selected = null; photoEdits.start(photo, false) }, enabled = !busy) {
                        Text(uiText("Edit photo"))
                    }
                    TextButton(onClick = {
                        selected = null
                        personName = ""
                        personReference = photo
                    }, enabled = !busy) { Text(uiText("Use this photo for People search")) }
                }
            },
            confirmButton = { TextButton(onClick = {
                val replacement = tagDraft
                selected = null
                scope.launch {
                    try {
                        index.putTags(photo.id, replacement, Graph.kidsPreferences.adultActionRevision())
                        photoRows = index.photos()
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { notice = "Could not save photo names and places." }
                }
            }) { Text(uiText("Keep")) } },
            dismissButton = { TextButton(onClick = { selected = null }) { Text(uiText("Cancel")) } },
        )
    }
    if (showPickerChoice) AlertDialog(
        onDismissRequest = { showPickerChoice = false }, title = { Text(uiText("Choose photos")) },
        text = { Text(uiText("Pick photos to add to Album. Choose original files to find nearby cities from any location information already in those files.")) },
        confirmButton = { TextButton(onClick = { showPickerChoice = false; addPhotos(original = false) }) { Text(uiText("Photo picker")) } },
        dismissButton = { TextButton(onClick = { showPickerChoice = false; addPhotos(original = true) }) { Text(uiText("Original files")) } },
    )
    personReference?.let { photo ->
        AlertDialog(
            onDismissRequest = { if (!busy) personReference = null }, title = { Text(uiText("Add someone to People search")) },
            text = {
                Column(Modifier.heightIn(max = 450.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AsyncImage(photo.uri, uiText("Selected reference photo"),
                        Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 210.dp), contentScale = ContentScale.Fit)
                    Text(uiText("Choose a clear photo of one person and enter the name you use for them. Halo looks for similar faces in your Album on this phone. You can remove the person at any time."))
                    OutlinedTextField(personName, { personName = it.take(60) }, Modifier.fillMaxWidth(),
                        label = { Text(uiText("Person's name")) }, singleLine = true, enabled = !busy)
                }
            },
            confirmButton = { TextButton(onClick = {
                val name = personName.trim()
                personReference = null
                working = true
                notice = null
                scope.launch {
                    try {
                        val revision = Graph.kidsPreferences.adultActionRevision()
                        index.enroll(photo, name, revision) { done, total -> personProgress = done.toFloat() / total }
                        photoRows = index.photos()
                        notice = "Person added. Search their name to see matches."
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: AlbumReferenceFaceUnavailable) { notice = "Choose a clear reference photo that shows one person." }
                    catch (_: Exception) { notice = "Could not match this person on this phone." }
                    finally { working = false; personProgress = null }
                }
            }, enabled = !busy && personName.isNotBlank()) { Text(uiText("Match this person")) } },
            dismissButton = { TextButton(onClick = { personReference = null }, enabled = !busy) { Text(uiText("Cancel")) } },
        )
    }
    if (personSettings) AlertDialog(
        onDismissRequest = { if (!busy) personSettings = false }, title = { Text(uiText("People search")) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(uiText("Open a clear photo of one person to add them to People search."))
                people.forEach { person ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(person.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = {
                            working = true
                            scope.launch {
                                try {
                                    index.removePerson(person.id, Graph.kidsPreferences.adultActionRevision())
                                    photoRows = index.photos()
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) { notice = "Could not remove this person from People search." }
                                finally { working = false }
                            }
                        }, enabled = !busy) { Text(uiText("Remove")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { personSettings = false }, enabled = !busy) { Text(uiText("Done")) } },
    )
    editing?.let { initial ->
        val source = if (initial.title != null) story else chosenPhotos
        if (!initial.current(source) || (initial.title != null) != isStory) {
            LaunchedEffect(initial) { editing = null }
        } else AlbumStoryEditDialog(initial, dismiss = { editing = null }) { draft ->
            if (!initial.current(if (initial.title != null) story else chosenPhotos) || busy || exportBusy) return@AlbumStoryEditDialog
            selection = draft.ids
            if (draft.title != null) {
                story = draft.photos
                storyTitle = draft.title.trim()
                selecting = true
                review = null
            }
            editing = null
        }
    }
    review?.let { reviewed ->
        val video = reviewed.video
        AlertDialog(
            onDismissRequest = { review = null }, title = { Text(uiText("Send to family?")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(video.draft.title, style = MaterialTheme.typography.titleMedium)
                    Text(uiText("MP4 · %s seconds", (video.durationMs + 500) / 1000), style = MaterialTheme.typography.labelLarge)
                    if (video.draft.music) Text(uiText("Includes soft music"), style = MaterialTheme.typography.bodySmall)
                    Text(uiText("Choose who receives this video on the next screen."))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        video.draft.photos.forEach { photo ->
                            AsyncImage(photo.uri, photo.tags.ifBlank { photo.name },
                                Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(7.dp)),
                                contentScale = ContentScale.Crop)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { review = null; send(reviewed) }) { Text(uiText("Choose app and person")) } },
            dismissButton = { TextButton(onClick = { review = null }) { Text(uiText("Cancel")) } },
        )
    }
    if (showGuide) AlertDialog(
        onDismissRequest = { showGuide = false }, title = { Text(uiText("Show me")) },
        text = { Text(uiText("Choose photos, then say or type what you remember. Open a clear photo of one person to add them to People search. Make a story creates a video you can play, keep, or share after review.")) },
        confirmButton = { TextButton(onClick = { showGuide = false }) { Text(uiText("Try it")) } },
    )
    if (customize) AlertDialog(
        onDismissRequest = { customize = false }, title = { Text(uiText("Customize")) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText("Larger photos"), Modifier.weight(1f))
                    Switch(largePhotos, { largePhotos = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText("Soft music"), Modifier.weight(1f))
                    Switch(music, { music = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { customize = false }) { Text(uiText("Done")) } },
        dismissButton = { TextButton(onClick = { customize = false; onOpen("notebook") }) { Text(uiText("Open Workspace")) } },
    )
}

@Composable
private fun AlbumStoryPlayback(video: AlbumStoryVideo, playing: Boolean, onComplete: () -> Unit, onFailure: () -> Unit) {
    val description = uiText("Story video preview")
    val completed by rememberUpdatedState(onComplete)
    val failed by rememberUpdatedState(onFailure)
    key(video.file.name) {
        AndroidView(
            factory = { context -> VideoView(context).apply {
                setOnPreparedListener { it.seekTo(1) }
                setOnCompletionListener { completed() }
                setOnErrorListener { _, _, _ -> failed(); true }
                setVideoPath(video.file.absolutePath)
            } },
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh).semantics { contentDescription = description },
            onRelease = { it.stopPlayback() },
            update = { view ->
                if (playing && !view.isPlaying) view.start()
                if (!playing && view.isPlaying) view.pause()
            },
        )
    }
}

internal fun toggleAlbumPhoto(selected: Set<String>, id: String): Set<String> = when {
    id in selected -> selected - id
    selected.size < 5 -> selected + id
    else -> selected
}

internal fun albumStoryPhotos(selecting: Boolean, selection: Set<String>, chosen: List<HaloAlbumPhoto>,
    results: List<HaloAlbumPhoto>): List<HaloAlbumPhoto> {
    if (selecting) return chosen.takeIf {
        it.size in 1..5 && it.map(HaloAlbumPhoto::id) == selection.toList()
    }.orEmpty()
    val first = results.firstOrNull() ?: return emptyList()
    return results.filter { it.date == first.date }.distinctBy(HaloAlbumPhoto::id).take(5)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlbumSelectionControls(selecting: Boolean, count: Int, filtered: Boolean, busy: Boolean,
    onToggle: () -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onToggle, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (selecting) R.string.dailytool_leave else R.string.dailytool_select))
            }
            if (filtered) TextButton(onClick = onClear, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.find_clear))
            }
        }
        if (selecting) Text(stringResource(R.string.dailytool_chosen, count),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(when {
            !selecting -> R.string.dailytool_story_auto
            count >= 5 -> R.string.dailytool_story_full
            else -> R.string.dailytool_story_order
        }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
