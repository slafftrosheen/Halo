package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.*
import kotlinx.coroutines.*

@Composable
internal fun AlbumSetReview(library: List<HaloAlbumPhoto>, initial: List<HaloAlbumPhoto>, query: String,
                            close: () -> Unit, select: (List<String>) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val owner = remember {
        runCatching { AlbumSetOwner(context.applicationContext, HaloRecordAuthority.current(Graph.haloPause)) }.getOrNull()
    }
    val repository = Graph.notebookOrganizationRepository
    val collections by remember(repository) { repository.observeCollections() }.collectAsStateWithLifecycle(emptyList())
    val members by remember(repository) { repository.observeOrderedMembers() }.collectAsStateWithLifecycle(emptyMap())
    var search by remember { mutableStateOf(query) }
    var name by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf(AlbumStoryEdit(initial, null)) }
    var browsing by remember { mutableStateOf(query.isNotBlank() || initial.isEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember(draft) { mutableStateOf<String?>(null) }
    var copies by remember(draft) { mutableStateOf<List<AlbumPicture>?>(null) }
    var failure by remember(draft) { mutableStateOf<Int?>(null) }
    val valid = owner != null && draft.photos.isNotEmpty() &&
        draft.current(draft.ids.mapNotNull { id -> library.firstOrNull { it.id == id } })
    val available = remember(collections, members, library, search) { matchingAlbumSets(collections, members, library, search) }
    fun submit(message: Int = R.string.editor_sets_error, action: suspend AlbumSetOwner.() -> Unit) {
        if (owner == null || busy || !valid) return
        busy = true
        failure = null
        scope.launch {
            try { owner.action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure = message }
            finally { busy = false }
        }
    }
    val review = copies
    var viewed by remember(review) { mutableStateOf(setOf<Int>()) }
    val choosing = review != null
    val confirm = when {
        choosing -> stringResource(R.string.editor_sets_share, draft.photos.size)
        browsing -> null
        else -> stringResource(R.string.editor_sets_open)
    }
    EditorReview(stringResource(R.string.editor_sets_title), close, confirm,
        enabled = valid && (!choosing || viewed.size == draft.photos.size), busy = busy,
        onApply = {
            if (review == null) select(draft.ids)
            else submit { choose(context, lifecycle, draft.photos, review); copies = null }
        }) {
        failure?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (!valid && draft.photos.isNotEmpty()) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        if (review != null) {
            TextButton({ copies = null }, enabled = !busy) { Text(stringResource(R.string.editor_facts_reselect)) }
            Text(stringResource(R.string.editor_sets_privacy), style = MaterialTheme.typography.bodyMedium)
            if (valid) AlbumCopyReview(review, viewed, { viewed += it }, { failure = R.string.editor_sets_error })
        } else {
            EditorStrip {
                FilterChip(!browsing, { browsing = false }, enabled = !busy && draft.photos.isNotEmpty(),
                    label = { Text(stringResource(R.string.editor_sets_order) + " · " + draft.photos.size) })
                FilterChip(browsing, { browsing = true }, enabled = !busy,
                    label = { Text(stringResource(R.string.editor_sets_library)) })
            }
            if (browsing) {
                if (draft.photos.isEmpty()) Text(stringResource(R.string.editor_sets_empty))
                HaloTextField(search, { search = it }, kind = VoiceFieldKind.SEARCH, clearable = true, maxChars = 60,
                    label = { Text(stringResource(R.string.editor_sets_find)) }, modifier = Modifier.fillMaxWidth())
                if (available.isEmpty()) Text(stringResource(R.string.editor_sets_found_none))
                EditorResultPage(available) { set ->
                    Surface(onClick = { draft = AlbumStoryEdit(set.photos, null); browsing = false; name = "" },
                        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(set.collection.name, style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                set.photos.forEach { AsyncImage(it.uri, null, Modifier.weight(1f).height(78.dp)
                                    .clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop) }
                            }
                        }
                    }
                }
            } else {
                draft.photos.forEachIndexed { index, photo ->
                    key(photo.id) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (valid) AsyncImage(photo.uri, null, Modifier.size(60.dp).clip(MaterialTheme.shapes.medium),
                                contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f)) {
                                Text("${index + 1}  " + photo.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row {
                                    IconButton({ draft = draft.move(index, -1) }, enabled = !busy && index > 0) {
                                        HaloIcon(R.drawable.halo_control_arrow_up, stringResource(R.string.album_earlier, index + 1))
                                    }
                                    IconButton({ draft = draft.move(index, 1) }, enabled = !busy && index < draft.photos.lastIndex) {
                                        HaloIcon(R.drawable.halo_control_arrow_down, stringResource(R.string.album_later, index + 1))
                                    }
                                    IconButton({ draft = draft.remove(index) }, enabled = !busy && draft.photos.size > 1) {
                                        HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.album_remove_shot, index + 1))
                                    }
                                }
                            }
                        }
                    }
                }
                val clear = draft.photos.all { it.canSharePicture() }
                if (!clear) Text(stringResource(R.string.editor_sets_blocked))
                FilledTonalButton({ submit { copies = this.review(draft.photos) } }, Modifier.fillMaxWidth(), enabled = valid && clear && !busy) {
                    Text(stringResource(R.string.editor_sets_preview))
                }
                HorizontalDivider()
                saved?.let { Text(stringResource(R.string.editor_sets_saved, it), color = MaterialTheme.colorScheme.primary) }
                HaloTextField(name, { name = it }, enabled = !busy, maxChars = 60, kind = VoiceFieldKind.TEXT,
                    label = { Text(stringResource(R.string.editor_sets_name)) }, modifier = Modifier.fillMaxWidth())
                val duplicate = collections.any { it.name == name.trim() }
                if (duplicate) Text(stringResource(R.string.editor_sets_save_error), color = MaterialTheme.colorScheme.error)
                OutlinedButton({ submit(R.string.editor_sets_save_error) { saved = keep(name, draft.photos).name; name = "" } },
                    Modifier.fillMaxWidth(), enabled = valid && !busy && !duplicate && name.isNotBlank()) {
                    Text(stringResource(R.string.editor_sets_keep))
                }
            }
        }
    }
}

@Composable
private fun AlbumCopyReview(pictures: List<AlbumPicture>, viewed: Set<Int>, seen: (Int) -> Unit, failed: () -> Unit) {
    var page by remember(pictures) { mutableIntStateOf(0) }
    val context = LocalContext.current
    val item = pictures[page]
    val index = page
    EditorStrip {
        pictures.forEachIndexed { i, _ ->
            FilterChip(page == i, { page = i }, label = { Text("${i + 1}" + if (i in viewed) " ✓" else "") })
        }
    }
    val request = remember(item, context) {
        ImageRequest.Builder(context).data(item.bytes).memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED).build()
    }
    Text("Halo ${page + 1}.jpg   ·   ${item.width} × ${item.height}   ·   ${item.bytes.size / 1024} KiB",
        style = MaterialTheme.typography.labelLarge)
    key(item) {
        AsyncImage(request, "Halo ${page + 1}.jpg", Modifier.fillMaxWidth().height(266.dp),
            contentScale = ContentScale.Fit, onSuccess = { seen(index) }, onError = { failed() })
    }
    if (pictures.size > 1) EditorStrip {
        OutlinedButton({ page-- }, enabled = page > 0) { Text(uiText("Previous")) }
        OutlinedButton({ page++ }, enabled = page < pictures.lastIndex) { Text(uiText("Next")) }
    }
}
