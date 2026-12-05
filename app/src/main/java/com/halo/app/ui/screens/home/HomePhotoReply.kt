package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.nativeactions.stringRes
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.cognition.language.NativePhotoStatus

@Composable
internal fun HomePhotoReply(target: HomePhotoTarget, originalReply: String, viewModel: HomeViewModel,
    onOpenCapture: (String) -> Unit) {
    val photo = key(target) {
        remember(target, viewModel) { viewModel.observePhoto(target) }
            .collectAsStateWithLifecycle(initialValue = null).value
    }
    val status = photo?.status?.takeUnless { it == NativePhotoStatus.UNKNOWN && target.captureInteractionId == null }
    Text(
        text = status?.let { stringResource(it.stringRes) } ?: originalReply,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    )
    photo?.objectId?.let { id ->
        TextButton(onClick = { onOpenCapture(id) }, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(HaloGlyph.CAMERA, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.halo_photo_open))
        }
    }
}
