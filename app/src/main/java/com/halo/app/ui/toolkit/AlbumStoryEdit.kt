package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon

/** Order matters. Set equality silently discards a reorder of the same photos in Compose. */
internal data class AlbumStoryEdit(val photos: List<HaloAlbumPhoto>, val title: String?) {
    val ids get() = photos.map { it.id }

    fun move(index: Int, delta: Int): AlbumStoryEdit {
        val next = index + delta
        if (index !in photos.indices || next !in photos.indices || delta !in listOf(-1, 1)) return this
        return copy(photos = photos.toMutableList().apply { add(next, removeAt(index)) })
    }

    fun remove(index: Int): AlbumStoryEdit {
        if (index !in photos.indices || (photos.size == 1 && title != null)) return this
        return copy(photos = photos.filterIndexed { position, _ -> position != index })
    }

    // Reject a draft if the underlying selection changed while the dialog was open.
    fun current(source: List<HaloAlbumPhoto>) = photos.size == source.size && photos.indices.all { i ->
        val a = photos[i]
        val b = source[i]
        a.id == b.id && a.version == b.version && a.uri == b.uri
    }
}

@Composable
internal fun StoryDuration(count: Int) {
    val seconds = count * ALBUM_STORY_SCENE_MS / 1000.0
    Text(stringResource(R.string.album_playback_time, count, seconds),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun AlbumStoryEditDialog(initial: AlbumStoryEdit, dismiss: () -> Unit, apply: (AlbumStoryEdit) -> Unit) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val valid = draft.title?.isNotBlank() != false
    val changed = draft != initial
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(if (draft.title != null) R.string.album_story_edit else R.string.album_story_order)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                draft.title?.let { title ->
                    OutlinedTextField(title, { draft = draft.copy(title = it.take(80).dropLastWhile(Char::isHighSurrogate)) },
                        label = { Text(uiText("Title")) }, singleLine = true, isError = !valid,
                        supportingText = { Text(if (valid) "${title.length} / 80" else stringResource(R.string.album_title_required)) },
                        modifier = Modifier.fillMaxWidth())
                }
                StoryDuration(draft.photos.size)
                Text(stringResource(R.string.album_order_hint), style = MaterialTheme.typography.bodyMedium)
                draft.photos.forEachIndexed { index, photo ->
                    key(photo.id) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.medium) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(photo.uri, null, Modifier.size(48.dp).clip(MaterialTheme.shapes.small),
                                        contentScale = ContentScale.Crop)
                                    Text("${index + 1}. ${photo.name}", Modifier.weight(1f), maxLines = 2,
                                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    IconButton(onClick = { draft = draft.move(index, -1) }, enabled = index > 0) {
                                        HaloIcon(R.drawable.halo_control_arrow_up, stringResource(R.string.album_earlier, index + 1))
                                    }
                                    IconButton(onClick = { draft = draft.move(index, 1) }, enabled = index < draft.photos.lastIndex) {
                                        HaloIcon(R.drawable.halo_control_arrow_down, stringResource(R.string.album_later, index + 1))
                                    }
                                    IconButton(onClick = { draft = draft.remove(index) },
                                        enabled = draft.title == null || draft.photos.size > 1) {
                                        HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.album_remove_shot, index + 1))
                                    }
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = { draft = initial }, enabled = changed) {
                    Text(stringResource(R.string.album_reset_changes))
                }
            }
        },
        confirmButton = {
            Button(onClick = { apply(draft) }, enabled = changed && valid) { Text(stringResource(R.string.dailytool_apply)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
